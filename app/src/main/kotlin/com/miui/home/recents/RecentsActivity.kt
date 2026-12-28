package com.miui.home.recents

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import com.miui.home.ui.enableWallpaperEdges
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.draw.drawWithContent
import com.miui.home.model.toIconBitmap
import com.miui.home.ui.IconImage
import com.miui.home.ui.RelayBanner
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import com.kyant.capsule.ContinuousCapsule
import com.kyant.shapes.RoundedRectangle
import com.miui.home.R
import com.miui.home.HomeHaptics
import com.miui.home.home
import com.miui.home.model.AppEntry
import com.miui.home.model.HomeState
import com.miui.home.model.isLauncherTablet
import com.miui.home.launcher.Launcher
import com.miui.home.model.Preference
import com.miui.home.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.abs
import kotlin.math.roundToInt

class RecentsActivity : ComponentActivity() {
    private var generation by mutableIntStateOf(0)

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        display?.displayId == android.view.Display.DEFAULT_DISPLAY && home.recentsKeyboard.onKeyEvent(event) ||
            super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWallpaperEdges()
        home.overview.value = true
        setContent {
            HomeTheme {
                val state by home.state.collectAsStateWithLifecycle()
                val visible by home.overview.collectAsStateWithLifecycle()
                LaunchedEffect(visible) { if (!visible) finish() }
                val entering = remember { Animatable(0f) }
                LaunchedEffect(Unit) { entering.animateTo(1f, spring(.87f, 370f)) }
                state?.let { Overview(it, generation, null, { entering.value }, false, ::finish) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        home.wallpaperMotion.animateTo(WallpaperMotion.OVERVIEW)
        generation++
    }

    override fun onStop() {
        home.recentsKeyboard.cancel()
        home.overview.value = false
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

}

private fun ComponentActivity.pinPair(first: AppEntry, second: AppEntry, onFinish: () -> Unit) {
    val horizontal = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val item = home.splitScreen.shortcut(first, second, horizontal)
    home.scope.launch {
        val saved = runCatching {
            home.change { state ->
                if (state.locked || state.workspace.items.any { it.intent == item.intent }) return@change state
                state.copy(workspace = state.workspace.add(item, home.activeScreen.value))
            }
        }.getOrNull()
        val page = saved?.workspace?.items?.find { it.intent == item.intent }?.cell?.screen
        withContext(Dispatchers.Main) {
            when {
                saved?.locked == true -> home.toast(R.string.locked)
                page == null -> home.toast(R.string.save_failed)
                else -> {
                    home.openPage.value = page
                    startActivity(Intent(this@pinPair, Launcher::class.java)
                        .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    onFinish()
                }
            }
        }
    }
}

private val LocalOverviewRotation = staticCompositionLocalOf<WindowRotation?> { null }

@Composable
internal fun ComponentActivity.Overview(
    state: HomeState,
    generation: Int,
    drag: OverviewDrag?,
    progress: () -> Float,
    sceneBlur: Boolean,
    onFinish: () -> Unit,
) {
    val rotation = when {
        this !is Launcher -> null
        drag != null -> drag.rotation
        else -> home.overviewMotion.rotation
    }
    CompositionLocalProvider(LocalDensity provides launcherDensity(), LocalOverviewRotation provides rotation) {
        OverviewContent(state, generation, drag, progress, sceneBlur, onFinish)
    }
}

// Home stays portrait while a landscape app hands off to overview. Measure
// the entire carousel in task coordinates so drawing and touch agree.
private fun Modifier.overviewOrientation(rotation: WindowRotation?): Modifier {
    if (rotation == null) return this
    return layout { measurable, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val child = measurable.measure(Constraints.fixed(height, width))
        layout(width, height) {
            child.placeWithLayer((width - height) / 2, (height - width) / 2) {
                rotationZ = rotation.direction * 90f
            }
        }
    }
}

@Composable
private fun ComponentActivity.OverviewContent(
    state: HomeState,
    generation: Int,
    drag: OverviewDrag?,
    progress: () -> Float,
    sceneBlur: Boolean,
    onFinish: () -> Unit,
) {
    val repository = remember(this) { TaskRepository(this) }
    DisposableEffect(repository) { onDispose { repository.release() } }
    val host = home.overviewMotion
    val embedded = this is Launcher
    val tablet = remember(home) { home.isLauncherTablet() }
    val splitStage = if (tablet) home.splitScreen.homeStage.collectAsStateWithLifecycle().value else null
    val visible = !embedded || host.inline
    val hideStatus by remember(visible, drag) {
        derivedStateOf { visible || (drag?.neighborOpacity ?: 0f) > .1f }
    }
    if (hideStatus) {
        LifecycleStartEffect(Unit) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val status = WindowInsetsCompat.Type.statusBars()
            val manager = getSystemService("statusbar")
            // During a transient launch the foreground app still controls window insets.
            val disable = runCatching {
                val type = requireNotNull(manager).javaClass
                val flags = listOf("DISABLE_CLOCK", "DISABLE_SYSTEM_INFO", "DISABLE_NOTIFICATION_ICONS")
                    .fold(0) { mask, name -> mask or type.getField(name).getInt(null) }
                type.getMethod("disable", Integer.TYPE).also { it.invoke(manager, flags) }
            }.getOrNull()
            if (disable == null) bars.hide(status)
            onStopOrDispose {
                if (disable == null) bars.show(status)
                else {
                    runCatching { disable.invoke(manager, 0) }.onFailure { bars.show(status) }
                }
            }
        }
    }
    val catalog by home.catalog.collectAsStateWithLifecycle()
    var tasks by remember { mutableStateOf(drag?.initialTasks) }
    var leaving by remember { mutableStateOf(emptySet<Int>()) }
    var selected by remember { mutableStateOf<SelectedTask?>(null) }
    var focusTask by remember { mutableStateOf<Int?>(null) }
    var pairing by remember { mutableStateOf<RecentTask?>(null) }
    val blurred = state.entries(Preference.BLURRED)
    val scope = rememberCoroutineScope()
    val style = state.get(Preference.RECENTS)
    val source = if (embedded && drag == null) host.sourceId else drag?.taskId
    val navigation by home.navigationActions.options.collectAsStateWithLifecycle()

    LaunchedEffect(generation, catalog, source, splitStage?.taskId) {
        val entries = repository.tasks(source)
        tasks = if (source == null || entries.firstOrNull()?.contains(source) == true) entries
            else entries.sortedByDescending { it.contains(source) }
    }
    SideEffect { drag?.taskCount = tasks.orEmpty().size }
    if (!visible && drag != null && !drag.fromHome && !drag.prepareCards) return

    suspend fun dismiss(entries: List<RecentTask>): Boolean {
        val removed = withContext(Dispatchers.IO) {
            entries.filter { task -> runCatching { repository.dismiss(task) }.getOrDefault(false) }.mapTo(mutableSetOf()) { it.id }
        }
        val remaining = if (entries.any { it.panes.isNotEmpty() && it.id !in removed }) repository.tasks(source)
            else tasks.orEmpty().filterNot { it.id in removed }
        if (removed.isEmpty() && entries.isNotEmpty()) home.toast(R.string.task_remove_failed)
        tasks = remaining
        if (tablet && removed.isNotEmpty()) host.tasksChanged()
        if (remaining.isEmpty()) onFinish()
        return removed.isNotEmpty()
    }
    fun open(entry: RecentTask, bounds: Rect? = null) {
        home.recentsKeyboard.cancel()
        if (splitStage != null && entry.panes.isEmpty() && entry.id >= 0) {
            if (entry.dockable && home.splitScreen.start(entry.id, first = splitStage.position == 0)) {
                onFinish()
            } else {
                scope.launch {
                    if (!entry.dockable) {
                        home.toast(R.string.unsupported_split)
                        home.splitScreen.exitBeforeLaunch()
                    }
                    if (repository.open(entry)) onFinish() else home.toast(R.string.not_available)
                }
            }
            return
        }
        if (entry.panes.isEmpty() && embedded && home.transitions.gestures?.reopenCard(entry.id) == true) return
        val options = bounds?.takeIf { entry.panes.isEmpty() }?.let { home.transitions.taskOptions(it)?.toBundle() }
        val opened = repository.open(entry, options) || (options != null && repository.open(entry))
        if (!opened) home.toast(R.string.not_available)
        else if (!embedded) onFinish()
    }
    fun protect(entry: RecentTask) {
        scope.launch {
            val result = runCatching { repository.protect(entry, !entry.locked(state)) }.getOrDefault(false)
            if (!result) home.toast(R.string.permission_required)
            tasks = repository.tasks(source)
        }
    }
    BackHandler(enabled = visible) {
        val running = tasks?.firstOrNull { it.contains(source) }
        if (running == null) onFinish() else open(running)
    }
    val background = Modifier.fillMaxSize().drawBehind {
        if (sceneBlur) return@drawBehind
        val shade = if (drag == null || drag.fromHome) progress()
            else maxOf(drag.settling, drag.neighborOpacity * .74f)
        drawRect(Color.Black.copy(alpha = .34f * shade.coerceIn(0f, 1f)))
    }
    val backdrop = if (visible) background.combinedClickable(
        interactionSource = null, indication = null, onClick = onFinish
    ) else background
    val pane = if (splitStage == null) Modifier else with(LocalDensity.current) {
        val root = splitStage.root
        val free = splitStage.bounds
        Modifier.absolutePadding((free.left - root.left).toDp(), (free.top - root.top).toDp(),
            (root.right - free.right).toDp(), (root.bottom - free.bottom).toDp())
    }
    BoxWithConstraints(Modifier.overviewOrientation(LocalOverviewRotation.current).then(backdrop).then(pane),
        contentAlignment = Alignment.Center) {
        val loaded = tasks ?: return@BoxWithConstraints
        val entries = remember(loaded, splitStage) {
            val occupied = splitStage?.taskId
            if (occupied == null) loaded else loaded.flatMap { entry ->
                if (entry.contains(occupied)) entry.panes.map { it.task }.filterNot { it.id == occupied }
                else listOf(entry)
            }.distinctBy { it.id }
        }
        val pageHeight = maxHeight
        val density = LocalDensity.current
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val statusBar = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
        val navigationBar = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
        val pad = if (tablet) remember(width, height, density, statusBar, navigationBar, entries.size == 1) {
            PadTaskGrid(width, height, density.density, statusBar, navigationBar, entries.size == 1)
        } else null
        val layout = remember(style, constraints, density, navigation.buttons, pad) {
            RecentLayout(style, width, height, density.density, navigation.buttons, pad)
        }
        val radius = remember(home, LocalConfiguration.current, layout) {
            if (pad != null) pad.radius / layout.scale
            else home.screenCorners().taskRadius(resources.displayMetrics.density)
        }
        val corners = remember(layout, radius) { TaskCorners(radius * layout.scale) }
        if (entries.isEmpty() && visible) Text(stringResource(R.string.no_recents), color = Color.White)
        val vertical = layout.vertical
        val keyboard = home.recentsKeyboard
        val keyboardFocus = keyboard.focus
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        if (visible && keyboardFocus != null && tasks != null) {
            LaunchedEffect(entries, keyboardFocus, vertical, rtl, layout.columns, pad) {
                if (entries.isEmpty()) {
                    keyboard.cancel()
                    onFinish()
                    return@LaunchedEffect
                }
                keyboard.update(entries.map { it.id }, if (vertical) layout.columns else 1, rtl, pad != null)
                if (keyboardFocus.launch) {
                    val target = keyboard.focus?.taskId
                    entries.firstOrNull { it.id == target }?.let { open(it) }
                }
            }
        }
        val cards = Modifier.fillMaxSize().graphicsLayer {
            val amount = if (drag == null) progress() else 1f
            val dock = host.dock
            val opacity = amount * (1f - home.transitions.motion.taskExpansion) * if (dock?.selected != null) 0f else 1f
            alpha = (opacity * (1f - (selected?.progress?.value ?: 0f))).coerceIn(0f, 1f)
            translationX = if (vertical || visible || drag != null) 0f else -size.width * (1f - amount)
            scaleX = if (drag == null && !visible && !vertical) 1f else .84f + .16f * amount
            scaleY = scaleX
        }
        val cardHeight = pageHeight * layout.scale
        val drawTask: @Composable (RecentTask, Modifier, () -> Float) -> Unit = { entry, modifier, depth ->
            TaskCard(repository, entry, entry.locked(state), entry.blurred(blurred), cardHeight,
                if (selected?.task?.id == entry.id) modifier.graphicsLayer { alpha = 0f } else modifier,
                { open(entry, it) }, {
                    focusTask = null
                    selected = it
                }, { dismiss(listOf(entry)) },
                { protect(entry) }, depth, layout, corners, visible, splitStage != null && !entry.dockable) { departing ->
                leaving = if (departing) leaving + entry.id else leaving - entry.id
            }
        }
        val grid = if (vertical || pad != null) rememberLazyGridState() else null
        if (grid != null) LaunchedEffect(keyboardFocus?.taskId) {
            val index = entries.indexOfFirst { it.id == keyboardFocus?.taskId }
            if (index >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.animateScrollToItem(index)
        }
        if (pad != null && grid != null) {
            val cardWidth = with(density) { pad.cardWidth.toDp() }
            LazyHorizontalGrid(
                rows = GridCells.Fixed(pad.rows), modifier = cards, state = grid, reverseLayout = true,
                contentPadding = with(density) {
                    PaddingValues(start = pad.start.toDp(), end = pad.end.toDp(),
                        top = pad.top.toDp(), bottom = pad.bottom.toDp())
                },
                horizontalArrangement = Arrangement.spacedBy(with(density) { pad.gap.toDp() }, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(with(density) { pad.rowGap.toDp() }),
            ) {
                itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
                    val modifier = Modifier.width(cardWidth).animateItem(fadeInSpec = null)
                    val moving = if (drag == null) modifier else modifier.graphicsLayer {
                        val x = pad.left(index) + pad.cardWidth / 2
                        val y = pad.imageTop(index) + (pad.cardHeight - pad.header) / 2
                        enterOverview(layout, drag, index, rtl, if (rtl) pad.width - x else x, y)
                    }
                    drawTask(entry, moving) { 0f }
                }
            }
        } else if (grid != null) {
            val gap = with(density) { layout.gap.toDp() }
            val rowGap = with(density) { layout.rowGap.toDp() }
            LazyVerticalGrid(GridCells.Fixed(layout.columns), modifier = cards, state = grid,
                contentPadding = PaddingValues(
                    start = gap,
                    end = gap,
                    top = with(density) { layout.top(entries.size).toDp() },
                    bottom = with(density) { layout.bottom(entries.size).toDp() },
                ),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(rowGap)) {
                itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
                    val modifier = Modifier.fillMaxWidth().animateItem(fadeInSpec = null)
                    val moving = if (drag == null) modifier else modifier.graphicsLayer {
                        val column = index % layout.columns
                        val row = index / layout.columns
                        val origin = layout.gap + column * (layout.cardWidth + layout.gap) + layout.cardWidth / 2
                        val centerX = if (rtl) layout.width - origin else origin
                        val itemHeight = layout.cardHeight + layout.header
                        val centerY = layout.top(entries.size) + row * (itemHeight + layout.rowGap) + itemHeight / 2
                        enterOverview(layout, drag, index, rtl, centerX, centerY)
                    }
                    drawTask(entry, moving) { 0f }
                }
            }
        } else {
            val initialPage = when {
                !embedded -> layout.firstPage(false, entries.size)
                visible -> host.initialPage
                else -> 0
            }
            RecentCarousel(entries, layout, initialPage, keyboardFocus?.taskId ?: focusTask, drag, visible,
                host::takeCards, leaving, cards, drawTask)
        }
        if (selected == null && (visible || hideStatus && !tablet)) {
            val reveal = Modifier.graphicsLayer {
                alpha = if (visible) (drag?.settling ?: progress()).coerceIn(0f, 1f) else 0f
            }
            val clear: () -> Unit = {
                home.haptics.play(HomeHaptics.Effect.CLEAR)
                scope.launch { dismiss(entries.filterNot { it.locked(state) }) }
            }
            if (tablet) {
                PadOverviewButtons(repository, Modifier.align(Alignment.TopCenter).then(reveal), splitStage == null, clear)
            } else {
                if (visible && !isInMultiWindowMode && pairing == null && display?.displayId == 0) {
                    RelayBanner(state, catalog, grid, Modifier.align(Alignment.TopStart).then(reveal))
                }
                if (state.enabled(Preference.MEMORY)) {
                    MemoryInfo(generation, Modifier.align(Alignment.TopEnd).then(reveal))
                }
                ClearTasks(Modifier.align(Alignment.BottomCenter).then(reveal), visible, clear)
            }
        }
        pairing?.let { first ->
            Sheet(stringResource(R.string.split_screen), { pairing = null }) {
                val candidates = entries.filter { it.id >= 0 && it.panes.isEmpty() && it.packageName != first.packageName }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = pageHeight * .55f)) {
                    items(candidates, key = { it.id }) { other ->
                        Row(Modifier.fillMaxWidth().pressScale {
                            if (home.splitScreen.pair(first.id, other.id)) {
                                pairing = null
                            } else home.toast(R.string.not_available)
                        }.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            other.app?.let { AppIcon(it, 36.dp) }
                            Text(other.title, modifier = Modifier.weight(1f), fontSize = 16.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (first.app != null && other.app != null && !state.locked) {
                                Icon(MiuixIcons.Symbol.Add.toImageVector(), stringResource(R.string.pin_pair, first.title, other.title),
                                    Modifier.size(44.dp).pressScale {
                                        pairing = null
                                        pinPair(first.app, other.app, onFinish)
                                    }.padding(10.dp), tint = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
        selected?.let { selection ->
            val task = selection.task
            val split = task.id >= 0 && task.panes.isEmpty() && home.splitScreen.available &&
                entries.any { it.id >= 0 && it.panes.isEmpty() && it.packageName != task.packageName }
            TaskActions(selection, repository, task.blurred(blurred), task.locked(state), split, radius,
                onFocus = { focusTask = task.id }, onClose = { selected = null }) { action ->
                selected = null
                when (action) {
                    TaskAction.LOCK, TaskAction.UNLOCK -> protect(task)
                    TaskAction.CIRCULATE -> if (!repository.circulate(task)) home.toast(R.string.not_available)
                    TaskAction.SPLIT -> {
                        if (android.os.Build.VERSION.SDK_INT >= 37) pairing = task
                        else if (!home.splitScreen.start(task.id)) home.toast(R.string.not_available)
                    }
                    TaskAction.WINDOW -> {
                        if (repository.windowed(task)) onFinish() else home.toast(R.string.not_available)
                    }
                    TaskAction.INFO -> {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${task.packageName}"))
                        if (!runCatching { startActivity(intent) }.isSuccess) home.toast(R.string.not_available)
                    }
                }
            }
        }
    }
}

@Composable
private fun ComponentActivity.TaskCard(repository: TaskRepository, task: RecentTask, locked: Boolean, blurred: Boolean, height: Dp, modifier: Modifier,
    open: (Rect) -> Unit, options: (SelectedTask) -> Unit, dismiss: suspend () -> Boolean, lock: () -> Unit,
    depth: () -> Float, layout: RecentLayout, corners: TaskCorners, interactive: Boolean,
    unsupported: Boolean, onLeaving: (Boolean) -> Unit) {
    val verticalGrid = layout.vertical
    val motion = home.overviewMotion
    val running = task.contains(motion.drag?.taskId)
    val capture = running && motion.inline
    var preview by remember(repository, task.id, task.panes) { mutableStateOf(repository.cachedSnapshot(task)) }
    LaunchedEffect(repository, task.id, task.panes, running, capture) {
        if (capture || !running && preview == null) {
            repository.snapshot(task, captureRunning = capture)?.let { preview = it }
        }
    }
    var coordinates by remember(task.id) { mutableStateOf<LayoutCoordinates?>(null) }
    val rotation = LocalOverviewRotation.current
    fun cardBounds(): Rect? {
        val position = coordinates?.takeIf { it.isAttached } ?: return null
        return position.findRootCoordinates().localBoundingBoxOf(position, clipBounds = false)
    }
    fun menuBounds(): Rect? {
        val bounds = cardBounds() ?: return null
        return rotation?.overviewBounds(bounds) ?: bounds
    }
    val privacy = stringResource(R.string.hide_preview)
    var displacement by remember(task.id) { mutableFloatStateOf(0f) }
    var leaving by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val velocity = remember(task.id) { VelocityTracker() }
    fun startDrag() {
        restoring?.cancel()
        motion.takeCards()
        velocity.resetTracking()
    }
    fun updateDisplacement(delta: Float, threshold: Float) {
        val previous = displacement
        displacement += delta
        if (abs(previous) < threshold && abs(displacement) >= threshold) {
            home.haptics.play(HomeHaptics.Effect.LIGHT)
        }
    }
    fun restore(speed: Float = 0f) {
        restoring?.cancel()
        restoring = scope.launch {
            animate(displacement, 0f, speed, spring(.85f, 510f)) { value, _ -> displacement = value }
        }
    }
    fun glideOut(target: Float, speed: Float) {
        if (leaving) return
        leaving = true
        onLeaving(true)
        scope.launch {
            var removed = false
            try {
                val exit = Animatable(displacement)
                if (target < 0f) exit.updateBounds(lowerBound = target)
                else exit.updateBounds(upperBound = target)
                val carry = if (target * speed > 0f) speed else 0f
                exit.animateTo(target * 1.25f, spring(.87f, 540f), initialVelocity = carry) {
                    displacement = value
                }
                removed = dismiss()
            } finally {
                onLeaving(false)
                if (!removed) {
                    leaving = false
                    restore()
                }
            }
        }
    }
    val position = modifier.graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        if (verticalGrid) {
            translationX = displacement
            alpha = (1f - abs(displacement) / size.width).coerceIn(0f, 1f)
        } else {
            translationY = displacement
            alpha = (1f + displacement / size.height).coerceIn(0f, 1f)
        }
    }
    val card = if (!interactive) position else position.pointerInput(locked, task.id, verticalGrid, leaving) {
        if (leaving) return@pointerInput
        if (verticalGrid) {
            detectHorizontalDragGestures(
                onDragStart = { startDrag() },
                onDragCancel = { restore() },
                onDragEnd = {
                    val speed = velocity.calculateVelocity().x
                    if (abs(displacement) > 60.dp.toPx() && !locked) {
                        glideOut(if (displacement < 0) -size.width.toFloat() else size.width.toFloat(), speed)
                    } else restore(speed)
                }
            ) { change, amount ->
                change.consume()
                updateDisplacement(if (locked) amount * .24f else amount, 60.dp.toPx())
                velocity.addPosition(change.uptimeMillis, Offset(displacement, 0f))
            }
        } else detectVerticalDragGestures(
            onDragStart = { startDrag() },
            onDragCancel = { restore() },
            onDragEnd = {
                val speed = velocity.calculateVelocity().y
                if (displacement < -68.dp.toPx() && !locked) {
                    glideOut(-size.height.toFloat(), speed)
                } else {
                    if (displacement > 65.dp.toPx()) lock()
                    restore(speed)
                }
            }
        ) { change, amount ->
            change.consume()
            updateDisplacement(if (locked && amount < 0) amount * .24f else amount,
                if (displacement < 0f) 68.dp.toPx() else 65.dp.toPx())
            velocity.addPosition(change.uptimeMillis, Offset(0f, displacement))
        }
    }
    Column(card) {
        val tablet = layout.pad != null
        val headerHeight = with(LocalDensity.current) { layout.header.toDp() }
        val iconSize = if (tablet) 32.dp else 28.dp
        Row(Modifier.height(headerHeight).padding(start = if (tablet) 5.dp else 6.dp,
            bottom = 5.dp).graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            val distance = ((-depth() - .35f) * 6f).coerceIn(0f, 1f)
            val reveal = motion.drag?.settling?.let { (it * 2f).coerceIn(0f, 1f) } ?: 1f
            alpha = reveal * (1f - distance)
        }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (task.panes.isEmpty()) TaskHeaderIcon(task, depth, iconSize)
            else for (pane in task.panes) key(pane.task.id) { TaskHeaderIcon(pane.task, depth, iconSize) }
            val fade = Modifier.graphicsLayer { alpha = layout.titleAlpha(depth()) }
            if (task.panes.isEmpty()) Text(task.title, color = Color.White, fontSize = if (tablet) 14.sp else 13.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false).then(fade))
            if (locked) Icon(MiuixIcons.Symbol.Lock.toImageVector(), null, Modifier.size(14.dp).then(fade), tint = Color.White)
        }
        val image = Modifier.fillMaxWidth().height(height).onPlaced { coordinates = it }.graphicsLayer {
            alpha = if (home.transitions.motion.openingTask == task.id) 0f else 1f
        }
        val actions = if (!interactive || leaving) image else image.semantics {
            customActions = listOf(CustomAccessibilityAction(privacy) {
                home.edit { state -> state.toggleEntry(Preference.BLURRED, task.packageName) }
                true
            })
        }.combinedClickable(
            interactionSource = null, indication = null,
            onLongClick = { menuBounds()?.let { options(SelectedTask(task, it, preview, ::menuBounds)) } },
            onClick = { cardBounds()?.let(open) },
        )
        val focus = if (home.recentsKeyboard.focus?.taskId == task.id) {
            val radius = with(LocalDensity.current) { corners.radius.toDp() }
            Modifier.border(3.dp, Color.White.copy(.5f), RoundedRectangle(radius))
        } else Modifier
        if (unsupported) {
            Box(actions.then(focus), contentAlignment = Alignment.TopCenter) {
                TaskImage(task, preview, blurred, corners, Modifier.fillMaxSize(), depth)
                Text(stringResource(R.string.task_no_split), color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.padding(8.dp).background(Color.Black.copy(.32f), ContinuousCapsule)
                        .padding(horizontal = 10.dp, vertical = 7.dp))
            }
        } else TaskImage(task, preview, blurred, corners, actions.then(focus), depth)
    }
}

@Composable
private fun ComponentActivity.PadOverviewButtons(
    repository: TaskRepository,
    modifier: Modifier,
    showDevices: Boolean,
    onClear: () -> Unit,
) {
    val devices by produceState<Intent?>(null, repository, showDevices) {
        value = if (showDevices) repository.deviceWorld() else null
    }
    val clear = stringResource(R.string.clear_all)
    val world = stringResource(R.string.circulate_task)
    Row(modifier.fillMaxWidth().padding(horizontal = 40.dp).padding(top = 42.dp),
        verticalAlignment = Alignment.CenterVertically) {
        devices?.let { target ->
            WorkspaceGlass(Modifier.size(98.dp, 44.dp).semantics { contentDescription = world }.pressScale {
                runCatching { startActivity(target) }.onFailure { home.toast(R.string.not_available) }
            }, 22.dp, ContinuousCapsule, recentsGlass) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val icon = Modifier.size(28.dp, 24.dp)
                    Illustration("recents/ic_task_world_circulate.svg", icon, 104) {
                        TaskActionIcon(TaskAction.CIRCULATE, icon)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        WorkspaceGlass(Modifier.height(44.dp).semantics { contentDescription = clear }.pressScale(onClear),
            22.dp, ContinuousCapsule, recentsGlass) {
            Row(Modifier.fillMaxHeight().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val broom = launcherIllustration("recents/recent_clear_broom_icon.svg", 84)
                if (broom != null) {
                    Image(broom.asImageBitmap(), null, Modifier.size(20.dp),
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White))
                } else Icon(MiuixIcons.Symbol.Close1.toImageVector(), null, Modifier.size(20.dp), tint = Color.White)
                Text(stringResource(R.string.pad_clear_all), fontSize = 14.sp, color = Color.White, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ClearTasks(modifier: Modifier, visible: Boolean, onClear: () -> Unit) {
    val label = stringResource(R.string.clear_all)
    val glass = LocalWorkspaceMaterial.current.glass
    val dark = glass || androidx.compose.foundation.isSystemInDarkTheme()
    val variant = if (dark) "night" else "day"
    val name = if (glass) "icon_recents_clear_all" else "btn_clear_all"
    // Warm the glass and artwork during hold without a live click target.
    val action = if (visible) Modifier.semantics { contentDescription = label }.pressScale(onClear) else Modifier
    val inset = if (LocalOverviewRotation.current == null) Modifier.navigationBarsPadding() else Modifier.padding(bottom = 8.dp)
    val button = modifier.then(inset).size(92.dp).then(action)
    Box(button.padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
        val icon: @Composable () -> Unit = {
            Illustration("3.0x/${name}_$variant.webp", Modifier.size(if (glass) 23.dp else 62.dp)) {
                Icon(MiuixIcons.Symbol.Close1.toImageVector(), null, Modifier.size(23.dp),
                    tint = if (dark) Color.White else Color.Black)
            }
        }
        if (glass) {
            WorkspaceGlass(Modifier.size(52.dp), 26.dp, ContinuousCapsule, recentsGlass) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { icon() }
            }
        } else icon()
    }
}

@Composable
private fun ComponentActivity.MemoryInfo(generation: Int, modifier: Modifier) {
    val memory by produceState<RecentMemory?>(null, generation) {
        value = withContext(Dispatchers.IO) { recentMemory() }
    }
    val data = memory ?: return
    val ink = Color.White.copy(alpha = .8f)
    Row(
        modifier.windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .padding(end = 16.dp).height(59.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(stringResource(R.string.memory_usage, data.free), color = ink, fontSize = 12.sp, maxLines = 1)
        Spacer(Modifier.width(1.dp).height(12.dp).background(ink))
        val label = if (data.extra > 0) stringResource(R.string.memory_extended, data.total, data.extra)
            else stringResource(R.string.memory_total, data.total)
        Text(label, color = ink, fontSize = 12.sp, maxLines = 1)
    }
}

internal class RecentMemory(val free: Float, val total: Float, val extra: Float) {
    val usedMiB = ((total + extra - free) * 1024f).toInt().coerceAtLeast(0)
    val percent = (usedMiB * 100f / ((total + extra) * 1024f).coerceAtLeast(1f)).toInt().coerceIn(0, 100)
}

internal fun Context.recentMemory(): RecentMemory {
    val gib = 1_073_741_824f
    val fallback by lazy { ActivityManager.MemoryInfo().also { getSystemService<ActivityManager>()!!.getMemoryInfo(it) } }
    val hardware = runCatching { Class.forName("miui.util.HardwareInfo") }.getOrNull()
    fun bytes(method: String) = runCatching { (hardware?.getMethod(method)?.invoke(null) as? Number)?.toLong() }
        .getOrNull()?.takeIf { it > 0 }
    val physical = bytes("getTotalPhysicalMemory") ?: fallback.totalMem
    val free = bytes("getFreeMemory") ?: fallback.availMem
    val extended = Settings.Global.getInt(contentResolver, "isExternalRamOn", 0) == 1
    val extra = if (extended) {
        bytes("getExtendedMemoryExtraSize")?.let { it / gib } ?: runCatching {
            val value = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
                .invoke(null, "persist.miui.extm.bdsize") as String
            value.toFloat() / 1024f
        }.getOrDefault(0f)
    } else 0f
    val extraFree = if (extended) bytes("getExtendedMemoryExtraFree") ?: 0L else 0L
    return RecentMemory((free + extraFree) / gib, physical / gib, extra)
}

@Composable
@Suppress("UNUSED_PARAMETER")
private fun TaskHeaderIcon(task: RecentTask, depth: () -> Float, size: Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (task.app != null) AppIcon(task.app, size) else {
            val context = LocalContext.current
            val image by produceState<Bitmap?>(null, task.component, task.userId) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        val pm = context.packageManager
                        val launcher = context.getSystemService(android.content.pm.LauncherApps::class.java)
                        val user = android.os.UserHandle.getUserHandleForUid(task.userId * 100000)
                        val info = launcher.getApplicationInfo(task.packageName, 0, user)
                        info.loadIcon(pm).toIconBitmap()
                    }.getOrNull()
                }
            }
            image?.let { IconImage(it, 7.dp, Modifier.fillMaxSize(), bloom = false) }
        }
    }
}

internal class TaskCorners(val radius: Float)

// TaskThumbnail rotates an old snapshot into the current display orientation
// before cropping. Keep the hardware bitmap intact across orientation changes.
private fun TaskPreview.shader(size: Size, displayRotation: Int): BitmapShader {
    val landscape = size.width > size.height
    val turn = if (rotation == null || landscape == (bitmap.width > bitmap.height)) 0 else {
        val delta = (rotation - displayRotation) and 3
        when (delta) {
            1 -> 90
            3 -> -90
            else -> 0
        }
    }
    val width = if (turn == 0) bitmap.width else bitmap.height
    val height = if (turn == 0) bitmap.height else bitmap.width
    val scale = maxOf(size.width / width, size.height / height)
    val crop = Matrix().apply {
        if (turn != 0) {
            setRotate(turn.toFloat())
            if (turn == 90) postTranslate(width.toFloat(), 0f) else postTranslate(0f, height.toFloat())
        }
        postScale(scale, scale)
        postTranslate((size.width - width * scale) / 2f, 0f)
    }
    return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        setLocalMatrix(crop)
    }
}

@Composable
internal fun TaskPreviewImage(frame: TaskPreview, title: String?, blurred: Boolean) {
    if (blurred) {
        Spacer(Modifier.fillMaxSize().background(if (isSystemInDarkTheme()) Color(0xFF26262A) else Color(0xFFF7F7F8))
            .semantics { if (title != null) contentDescription = title })
        return
    }
    val rotation = LocalOverviewRotation.current?.rootRotation ?: LocalView.current.display?.rotation ?: 0
    val content = Modifier.fillMaxSize().semantics { if (title != null) contentDescription = title }
    Spacer(content.drawWithCache {
        val fill = ShaderBrush(frame.shader(size, rotation))
        onDrawBehind { drawRect(fill) }
    })
}

@Composable
internal fun TaskImage(task: RecentTask, frame: TaskPreview?, blurred: Boolean, corners: TaskCorners,
    modifier: Modifier, depth: () -> Float = { 0f }) {
    val background = if (isSystemInDarkTheme()) Color(0xFF26262A) else Color(0xFFF7F7F8)
    val surface = if (frame != null) modifier.semantics { contentDescription = task.title } else modifier
    fun dim() = .5f * ((-depth() - .23f) * 2.5f).coerceIn(0f, 1f)
    Box(surface.clip(WindowCorners(corners.radius).shape()).drawWithContent {
        drawContent()
        val amount = dim()
        if (amount > 0f) drawRect(Color.Black.copy(alpha = amount))
    }.background(background), contentAlignment = Alignment.Center) {
        // Never expose unblurred content when a task is marked private/blurred.
        if (frame != null && !blurred) TaskPreviewImage(frame, null, blurred = false)
        else task.app?.let { AppIcon(it, 58.dp) }
    }
}
