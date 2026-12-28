package com.miui.home.recents

import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.TaskInfo
import android.graphics.Rect
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import kotlin.math.roundToInt
import kotlin.math.sqrt
import android.util.Log
import androidx.core.content.getSystemService
import com.miui.home.home
import com.miui.home.model.AppEntry
import com.miui.home.model.Preference
import com.miui.home.model.HomeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RecentPane(val task: RecentTask, val bounds: Rect)

internal class TaskPreview(val bitmap: Bitmap, val rotation: Int?)

data class RecentTask(
    val id: Int,
    val component: ComponentName,
    val title: String,
    val app: AppEntry?,
    val userId: Int = app?.userId ?: android.os.Process.myUid() / 100000,
    val systemLocked: Boolean = false,
    val topComponent: ComponentName = component,
    val panes: List<RecentPane> = emptyList(),
    val dockable: Boolean = true,
) {
    val packageName get() = component.packageName
    val lockKey get() = if (userId == 0) packageName else "$packageName@$userId"
    fun contains(taskId: Int?) = id == taskId || panes.any { it.task.id == taskId }
    fun locked(state: HomeState): Boolean {
        val keys = state.entries(Preference.PROTECTED)
        return systemLocked || lockKey in keys || panes.any { it.task.systemLocked || it.task.lockKey in keys }
    }

    fun blurred(packages: Set<String>) = packageName in packages || panes.any { it.task.packageName in packages }
}

internal fun supportsFreeform(context: Context, pkg: String): Boolean {
    if (com.miui.home.BuildConfig.FLAVOR != "system") return false
    return runCatching {
        Class.forName("android.util.MiuiMultiWindowUtils")
            .getMethod("packageSupportFreeform", Context::class.java, String::class.java)
            .invoke(null, context, pkg) == true
    }.getOrDefault(context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT))
}

internal fun freeformOptions(context: Context): ActivityOptions {
    val options = ActivityOptions.makeBasic()
    ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Integer.TYPE).invoke(options, 5)
    options.launchBounds = Class.forName("android.util.MiuiMultiWindowUtils")
        .getMethod("getFreeformRect", Context::class.java).invoke(null, context) as Rect
    return options
}

/** Filters applied by the launcher's RecentModel after the system supplies its task list. */
internal object RecentCardPolicy {
    private val skipped = setOf(
        "com.miui.home.com.miui.home.launcher.Launcher",
        "com.android.systemui.tv.pip.PipOnboardingActivity",
        "com.android.systemui.tv.pip.PipMenuActivity",
        "com.android.systemui.recents.RecentsActivity",
        "com.google.android.apps.googleassistant.AssistantActivity",
        "com.google.android.apps.gsa.staticplugins.deeplink.activity.DeeplinkActivity",
        "com.google.android.apps.bard.shellapp.ErrorActivity",
        "com.xiaomi.market.ui.minicard.DetailMiniCardActivity",
        "com.miui.AddClipboardAlertDialogActivity",
        "com.miui.circulate.world.AppCirculateActivity",
        "com.miui.personalassistant.maml.edit.EditMamlActivity",
        "com.miui.personalassistant.widget.edit.EditAppWidgetActivity",
        "com.miui.personalassistant.picker.business.filter.PickerReplaceWidgetActivity",
        "com.miui.personalassistant.picker.business.home.pages.PickerHomeActivity",
        "com.miui.personalassistant.picker.business.detail.PickerDetailActivity",
        "com.miui.personalassistant.homepage.stack.StackEditPreviewActivity",
        "com.android.browser.fullsearch.FullSearchActivity",
        "com.xiaomi.mirror.crossshare.ui.CrossShareActivity",
        "com.miui.mishare.activity.TransActivity",
        "com.netease.cloudmusic.activity.LockScreenActivity",
    )
    val phoneSearch = setOf(
        "com.android.quicksearchbox.SearchActivityTransparent",
        "com.android.quicksearchbox.SearchActivity",
    )

    fun acceptsActivity(activity: String, owner: String?, tablet: Boolean, simple: Boolean, split: Boolean): Boolean {
        if (!split && (activity in skipped || owner in skipped || !tablet && activity in phoneSearch)) return false
        return !simple || !activity.contains("com.miui.home.settings.")
    }

    // TaskStack filters the base component independently of RecentModel's top activity.
    fun acceptsBase(pkg: String, name: String): Boolean {
        if (pkg == "com.android.intentresolver" || name == "com.miui.home.launcher.Launcher") return false
        return pkg != "com.miui.securitycenter" || name != "com.miui.applicationlock.AppLockActivity"
    }

    fun excluded(id: Int, include: Int?, flags: Int, intentPackage: String?, basePackage: String?): Boolean {
        if (include == id) return false
        return flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0 ||
            intentPackage == "com.miui.home" || basePackage == "com.miui.home"
    }
}

class TaskRepository(private val context: Context) {
    private val manager = context.getSystemService<ActivityManager>()!!
    private val launcher = context.getSystemService<LauncherApps>()
    private val privileged get() = context.checkSelfPermission("android.permission.REAL_GET_TASKS") == PackageManager.PERMISSION_GRANTED
    private val processManager by lazy {
        if (!privileged) null else runCatching { Class.forName("miui.process.ProcessManager") }.getOrNull()
    }
    private val taskUser by lazy {
        runCatching { android.app.TaskInfo::class.java.getField("userId") }.getOrNull()
    }
    private val supportsSplit by lazy {
        runCatching { TaskInfo::class.java.getField("supportsSplitScreenMultiWindow") }.getOrNull()
    }
    private val service by lazy {
        runCatching { Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null) }.getOrNull()
    }
    // Keep the whole visible stack plus the adjacent cards resident. Full-resolution
    // ROM snapshots can otherwise evict each other during a single horizontal drag.
    // WindowManager owns the shared hardware buffers. Bound the references by
    // byte size, since full-resolution tasks vary across displays and folds.
    private val snapshots = object : LruCache<Int, TaskPreview>(16 * 1024) {
        override fun sizeOf(key: Int, value: TaskPreview) = (value.bitmap.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private val snapshotRotation by lazy {
        runCatching { Class.forName("android.window.TaskSnapshot").getMethod("getRotation") }.getOrNull()
    }
    private val reader = Dispatchers.IO.limitedParallelism(2)

    private fun systemLocks(user: Int): Set<String> {
        val service = processManager ?: return emptySet()
        return runCatching {
            val locked = service.getMethod("getLockedApplication", Integer.TYPE).invoke(null, user) as? List<*>
            locked.orEmpty().filterIsInstance<String>().toSet()
        }.getOrDefault(emptySet())
    }

    suspend fun protect(task: RecentTask, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (task.panes.isNotEmpty()) {
            return@withContext task.panes.distinctBy { it.task.lockKey }.all { protect(it.task, enabled) }
        }
        val system = processManager
        val synced = system != null && runCatching {
            system.getMethod("updateApplicationLockedState", String::class.java, Integer.TYPE, java.lang.Boolean.TYPE)
                .invoke(null, task.packageName, task.userId, enabled)
            system.getMethod("isLockedApplication", String::class.java, Integer.TYPE)
                .invoke(null, task.packageName, task.userId) == enabled
        }.getOrDefault(false)
        if (!synced && task.systemLocked && !enabled) return@withContext false
        context.home.change { state ->
            val selected = task.lockKey in state.entries(Preference.PROTECTED)
            if (selected != (enabled && !synced)) state.toggleEntry(Preference.PROTECTED, task.lockKey) else state
        }
        true
    }

    @Suppress("DEPRECATION")
    suspend fun tasks(includeRunningId: Int? = null): List<RecentTask> = withContext(Dispatchers.IO) {
        val catalog = context.home.catalog.value
        val simple = context.home.state.value?.simple == true
        val tablet = context.resources.configuration.smallestScreenWidthDp >= 600
        val users = context.getSystemService<UserManager>()
        val quiet = users?.userProfiles.orEmpty().filter { user ->
            runCatching { users?.isQuietModeEnabled(user) == true }.getOrDefault(false)
        }.toSet()
        val remote = if (privileged) context.home.transitions.gestures?.recentTasks else null
        val shell = ShellRecentTasks.read(remote)
        val recent = shell ?: activityGroups()
        val locked = mutableMapOf<Int, Set<String>>()
        fun card(task: TaskInfo, split: Boolean): RecentTask? {
            val base = task.baseIntent
            val component = task.baseActivity ?: base.component ?: task.topActivity ?: return null
            val pkg = component.packageName
            val top = task.topActivity
            val user = taskUser?.getInt(task) ?: android.os.Process.myUid() / 100000
            if (UserHandle.getUserHandleForUid(user * 100000) in quiet || base.hasCategory(Intent.CATEGORY_HOME)) return null
            val activity = top?.className ?: base.component?.className ?: component.className
            if (!RecentCardPolicy.acceptsActivity(activity, top?.packageName, tablet, simple, split)) return null
            if (!RecentCardPolicy.acceptsBase(base.component?.packageName ?: pkg, component.className)) return null
            if (pkg == context.packageName && component.className == RecentsActivity::class.java.name) return null
            // RecentsTaskLoader uses the top subpage for Settings and Security.
            // Other tasks keep the entry point chosen by their base intent.
            val labelSource = if (pkg == "com.android.settings" || pkg == "com.miui.securitycenter") {
                top?.takeIf { it.packageName == pkg } ?: component
            } else base.component?.takeIf { it.packageName == pkg } ?: component
            val exact = catalog.entries.firstOrNull { it.userId == user && it.key.component == labelSource }
            val app = exact ?: catalog.entries.firstOrNull { it.packageName == pkg && it.userId == user }
            val handle = UserHandle.getUserHandleForUid(user * 100000)
            val info = if (app == null) try {
                launcher?.getApplicationInfo(pkg, 0, handle)
            } catch (_: PackageManager.NameNotFoundException) {
                return null
            } catch (_: SecurityException) {
                null
            } else null
            val label = task.taskDescription?.label?.takeIf { it.isNotBlank() } ?: exact?.title
                ?: runCatching {
                    val pm = context.packageManager
                    val title = pm.getActivityInfo(labelSource, 0).loadLabel(pm)
                    pm.getUserBadgedLabel(title, handle).toString().takeIf { it.isNotBlank() }
                }.getOrNull() ?: app?.title ?: info?.loadLabel(context.packageManager)?.toString() ?: pkg
            return RecentTask(task.recentId, component, label, app, user,
                pkg in locked.getOrPut(user) { systemLocks(user) }, task.topActivity ?: component,
                dockable = supportsSplit?.getBoolean(task) != false)
        }
        val tasks = recent.mapNotNull { group ->
            // A split remains present while any pane is eligible. Do not turn a
            // hidden profile into a visible preview by dropping only its partner.
            if (group.tasks.all {
                    RecentCardPolicy.excluded(it.recentId, includeRunningId, it.baseIntent.flags,
                        it.baseIntent.`package`, (it.baseActivity ?: it.baseIntent.component)?.packageName)
                }) return@mapNotNull null
            val cards = group.tasks.map { card(it, group.split) ?: return@mapNotNull null }
            val main = cards.firstOrNull { it.id == includeRunningId } ?: cards.first()
            if (!group.split) return@mapNotNull main
            val panes = cards.map { RecentPane(it, group.bounds.getValue(it.id)) }
                .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            main.copy(title = panes.joinToString(" / ") { it.task.title }, panes = panes)
        }.distinctBy { it.id }
        if (com.miui.home.BuildConfig.DEBUG) {
            Log.d("HomeOverview", "Shell groups=${shell?.size} split=${recent.count { it.split }} source=$includeRunningId")
            Log.d("HomeOverview", "Visible task IDs: ${tasks.joinToString { it.id.toString() }}")
        }
        if (privileged || tasks.isNotEmpty()) return@withContext tasks
        val usage = context.getSharedPreferences("app_usage", 0).all
        val last = context.getSharedPreferences("app_last_open", 0).all
        catalog.entries.filter { it.key.key in usage }
            .sortedByDescending { last[it.key.key] as? Long ?: 0L }
            .mapIndexed { index, app -> RecentTask(-1 - index, app.key.component, app.title, app) }
    }

    @Suppress("DEPRECATION")
    private fun activityGroups(): List<RecentGroup> {
        val flags = if (privileged) ShellRecentTasks.FLAGS else ActivityManager.RECENT_IGNORE_UNAVAILABLE
        return runCatching { manager.getRecentTasks(Int.MAX_VALUE, flags) }.getOrElse {
            runCatching { manager.getRecentTasks(60, ActivityManager.RECENT_IGNORE_UNAVAILABLE) }.getOrDefault(emptyList())
        }.map { RecentGroup(listOf(it)) }
    }

    internal fun cachedSnapshot(task: RecentTask): TaskPreview? = if (task.panes.isEmpty()) snapshots[task.id] else null

    internal suspend fun snapshot(task: RecentTask, captureRunning: Boolean = false): TaskPreview? {
        if (task.panes.isEmpty()) return snapshot(task.id, captureRunning)
        val panes = task.panes.map { pane -> pane to snapshot(pane.task.id, captureRunning && pane.task.id == task.id)?.bitmap }
        if (panes.all { it.second == null }) return null
        return withContext(reader) {
            val bounds = Rect()
            for ((pane, _) in panes) bounds.union(pane.bounds)
            if (bounds.isEmpty) return@withContext null
            val scale = sqrt(480_000.0 / bounds.width() / bounds.height()).coerceAtMost(1.0).toFloat()
            val width = (bounds.width() * scale).roundToInt().coerceAtLeast(1)
            val height = (bounds.height() * scale).roundToInt().coerceAtLeast(1)
            val scene = Picture()
            val canvas = scene.beginRecording(width, height)
            canvas.drawColor(android.graphics.Color.BLACK)
            canvas.scale(scale, scale)
            canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            for ((pane, bitmap) in panes) {
                if (bitmap != null) canvas.drawBitmap(bitmap, null, pane.bounds, paint)
            }
            scene.endRecording()
            runCatching { TaskPreview(Bitmap.createBitmap(scene, width, height, Bitmap.Config.HARDWARE), null) }.getOrNull()
        }
    }

    private suspend fun snapshot(id: Int, captureRunning: Boolean): TaskPreview? = withContext(reader) {
        if (!privileged || id < 0) return@withContext null
        if (!captureRunning) snapshots[id]?.let { return@withContext it }
        runCatching {
            val snapshot = if (Build.VERSION.SDK_INT >= 37) {
                val type = Class.forName("android.window.TaskSnapshotManager")
                val instance = type.getMethod("getInstance").invoke(null)
                // The running app has no background snapshot yet. Let WM capture
                // its task before the Shell animation relinquishes the leash.
                val current = if (captureRunning) {
                    type.getMethod("takeTaskSnapshot", Integer.TYPE, java.lang.Boolean.TYPE).invoke(instance, id, true)
                } else null
                current ?: type.getMethod("getTaskSnapshot", Integer.TYPE, Integer.TYPE).invoke(instance, id, 3)
            } else {
                val target = service ?: return@withContext null
                val method = target.javaClass.methods.firstOrNull { it.name == "getTaskSnapshot" }
                    ?: return@withContext null
                if (method.parameterCount == 3) method.invoke(target, id, false, false)
                else method.invoke(target, id, false)
            } ?: return@withContext null
            val rotation = runCatching { snapshotRotation?.invoke(snapshot) as? Int }.getOrNull()
            val bitmap = if (Build.VERSION.SDK_INT >= 37) {
                try {
                    if (snapshot.javaClass.getMethod("hasProtectedContent").invoke(snapshot) == true) null
                    else snapshot.javaClass.getMethod("wrapToBitmap").invoke(snapshot) as? Bitmap
                } finally {
                    snapshot.javaClass.getMethod("closeBuffer").invoke(snapshot)
                }
            } else {
                val space = snapshot.javaClass.getMethod("getColorSpace").invoke(snapshot) as? ColorSpace
                val buffer = snapshot.javaClass.getMethod("getHardwareBuffer").invoke(snapshot) as? HardwareBuffer
                    ?: return@withContext null
                buffer.use { Bitmap.wrapHardwareBuffer(it, space) }
            }
            // Scale at draw time. createScaledBitmap on a hardware bitmap
            // schedules a synchronous GPU readback on the UI RenderThread.
            bitmap?.let { TaskPreview(it, rotation) }?.also { snapshots.put(id, it) }
        }.onFailure { android.util.Log.w("HomeOverview", "Cannot read task snapshot", it) }.getOrNull()
    }

    suspend fun deviceWorld(): Intent? = withContext(Dispatchers.IO) {
        if (!privileged || android.os.Process.myUid() / 100000 != 0) return@withContext null
        runCatching {
            val manager = context.packageManager
            val provider = "com.milink.service"
            val info = manager.getApplicationInfo(provider, PackageManager.GET_META_DATA)
            val level = info.metaData?.getString("miui.deviceLevels")
            if (level == "LiteV1" || level == "LiteV2") return@withContext null
            if (manager.getPackageInfo("com.xiaomi.mi_connect_service", 0).longVersionCode < 40 ||
                manager.getPackageInfo("com.xiaomi.mirror", 0).longVersionCode < 30700) return@withContext null
            Intent("com.milink.service.deviceworld").setPackage(provider)
                .addCategory(Intent.CATEGORY_DEFAULT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .takeIf { it.resolveActivity(manager) != null }
        }.getOrNull()
    }

    suspend fun canCirculate(): Boolean = withContext(Dispatchers.IO) {
        if (!privileged || android.os.Process.myUid() / 100000 != 0) return@withContext false
        runCatching {
            val uri = Uri.parse("content://com.milink.service.circulate")
            context.contentResolver.call(uri, "check_permission", "recentlist_app_task", null)
                ?.getBoolean("result") == true
        }.getOrDefault(false)
    }

    fun circulate(task: RecentTask): Boolean = runCatching {
        val intent = Intent("com.milink.service.circulate")
            .addCategory(Intent.CATEGORY_DEFAULT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .setPackage("com.milink.service")
            .putExtra("ref", "recentTask")
            .putExtra("id", task.id)
            .putExtra("uid", task.userId)
            .putExtra("packageName", task.packageName)
            .putExtra("componentName", task.component.shortClassName)
            .putExtra("className", task.component.className)
            .putExtra("topClassName", task.topComponent.className)
            .putExtra("topPackageName", task.topComponent.packageName)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun windowed(task: RecentTask): Boolean {
        if (task.id < 0 || !privileged) return false
        return runCatching {
            open(task, freeformOptions(context).toBundle())
        }.getOrDefault(false)
    }

    fun open(task: RecentTask, options: Bundle? = null): Boolean {
        if (task.panes.size == 2) {
            val (first, second) = task.panes
            if (context.home.splitScreen.pair(first.task.id, second.task.id)) return true
        }
        if (task.id >= 0) {
            if (privileged) context.home.mirror.notifyRecent(task.id, options)
            val result = runCatching {
                val target = service
                if (target != null && privileged) {
                    val status = target.javaClass.getMethod("startActivityFromRecents", Integer.TYPE, Bundle::class.java)
                        .invoke(target, task.id, options) as Int
                    return@runCatching status >= 0
                }
                manager.moveTaskToFront(task.id, 0)
                true
            }
            if (result.getOrNull() == true) return true
        }
        if (options != null) return false
        return runCatching {
            val entry = task.app ?: return false
            context.home.apps.start(entry.item(), entry, null, null)
            true
        }.getOrDefault(false)
    }

    fun dismiss(task: RecentTask): Boolean {
        if (task.locked(context.home.load()) || task.packageName in systemLocks(task.userId)) return false
        if (task.panes.isNotEmpty()) return task.panes.all { dismiss(it.task) }
        if (task.id < 0) {
            val key = task.app?.key?.key ?: return false
            context.getSharedPreferences("app_usage", 0).edit().remove(key).apply()
            context.getSharedPreferences("app_last_open", 0).edit().remove(key).apply()
            return true
        }
        if (!privileged) return false
        val canRemove = context.checkSelfPermission("android.permission.REMOVE_TASKS") == PackageManager.PERMISSION_GRANTED
        val removed = if (canRemove && service != null) {
            runCatching {
                val target = requireNotNull(service)
                target.javaClass.getMethod("removeTask", Integer.TYPE).invoke(target, task.id) as Boolean
            }.onFailure { Log.w("HomeOverview", "Window manager could not remove the task", it) }.getOrDefault(false)
        } else false
        val success = removed || !isPresent(task) || swipeClean(task)
        if (success) snapshots.remove(task.id)
        return success
    }

    @Suppress("DEPRECATION")
    private fun isPresent(task: RecentTask): Boolean =
        manager.getRecentTasks(80, ActivityManager.RECENT_IGNORE_UNAVAILABLE).any {
            it.persistentId == task.id && (it.baseActivity ?: it.baseIntent.component)?.packageName == task.packageName &&
                (taskUser?.getInt(it) ?: android.os.Process.myUid() / 100000) == task.userId
        }

    private fun swipeClean(task: RecentTask): Boolean {
        val manager = processManager ?: return false
        return runCatching {
            val type = Class.forName("miui.process.ProcessConfig")
            val config = type.getConstructor(Integer.TYPE, String::class.java, Integer.TYPE, Integer.TYPE)
                .newInstance(7, task.packageName, task.userId, task.id)
            type.getMethod("setRemoveTaskNeeded", java.lang.Boolean.TYPE).invoke(config, true)
            manager.getMethod("kill", type).invoke(null, config) == true || !isPresent(task)
        }.onFailure { Log.w("HomeOverview", "MIUI swipe cleanup failed", it) }.getOrDefault(false)
    }

    fun release() = snapshots.evictAll()
}
