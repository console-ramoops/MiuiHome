package com.miui.home.model

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.graphics.drawable.Drawable
import com.miui.home.BuildConfig
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.LayerDrawable
import androidx.core.graphics.createBitmap
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile
import kotlin.math.abs
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

internal object ThemeIcons {
    private val builtIn = File("/product/media/theme/miui_mod_icons")
    private val animated = File("/system/media/theme/default/dynamicicons")
    private val generated = File("/data/system/theme/ai_icon")
    private val aliases = mapOf(
        "com.xiaomi.market" to "com.miui.supermarket",
        "com.miui.themestore" to "com.android.thememanager",
        "com.xiaomi.misettings" to "com.android.settings",
        "com.miui.securitymanager" to "com.miui.securitycenter"
    )

    fun timeKey(packageName: String, time: LocalDateTime?) = if (time == null) -1 else when (packageName) {
        "com.android.calendar", "com.xiaomi.calendar" -> time.dayOfMonth
        "com.android.deskclock" -> time.hour * 60 + time.minute
        "com.miui.weather2" -> time.hour * 6 + time.minute / 10
        else -> -1
    }

    private val getIcon by lazy {
        if (BuildConfig.FLAVOR != "system") null else runCatching {
            Class.forName("miui.content.res.IconCustomizer").getMethod("getIcon", Context::class.java,
                String::class.java, String::class.java, Integer.TYPE, ApplicationInfo::class.java, java.lang.Boolean.TYPE)
        }.getOrNull()
    }

    // MIUI can replace the launcher drawable with a flat themed bitmap. Read the
    // original adaptive-icon XML so its monochrome layer keeps its own bounds.
    fun monochrome(context: Context, info: LauncherActivityInfo, color: Int): Bitmap? = runCatching {
        val resources = context.packageManager.getResourcesForApplication(info.applicationInfo)
        val icon = info.activityInfo.iconResource.takeIf { it != 0 } ?: info.applicationInfo.icon
        if (icon == 0) return null
        val mask = resources.getXml(icon).use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG || xml.name != "monochrome") continue
                val namespace = "http://schemas.android.com/apk/res/android"
                val id = xml.getAttributeResourceValue(namespace, "drawable", 0)
                    .takeIf { it != 0 } ?: xml.getAttributeResourceValue(namespace, "src", 0)
                if (id != 0) return@use resources.getDrawable(id, null)
                if (xml.nextTag() == XmlPullParser.START_TAG) {
                    return@use Drawable.createFromXmlInner(resources, xml, xml, null)
                }
                break
            }
            null
        }?.mutate() ?: return null
        val side = maxOf(mask.intrinsicWidth, mask.intrinsicHeight).coerceIn(144, 256)
        val bitmap = createBitmap(side, side)
        bitmap.eraseColor(color)
        mask.setBounds(0, 0, side, side)
        mask.setTint(Color.BLACK)
        mask.draw(Canvas(bitmap))
        bitmap
    }.getOrNull()

    fun load(context: Context, info: LauncherActivityInfo, time: LocalDateTime?): Bitmap? {
        val component = info.componentName
        val pkg = component.packageName
        val candidates = listOfNotNull(component.className, pkg, aliases[pkg]).distinct()
        val generatedIcon = File(generated, "$pkg.png")
        if (generatedIcon.canRead()) return BitmapFactory.decodeFile(generatedIcon.path)
        if (time != null && timeKey(pkg, time) >= 0 && animated.canRead()) {
            val dynamic = runCatching { renderDynamic(context, pkg, time) }.getOrNull()
            if (dynamic != null) return dynamic
        }
        for (name in candidates) {
            val directory = File(builtIn, "dynamic/$name")
            if (!directory.isDirectory) continue
            val layers = buildList {
                for (level in 0 until 5) {
                    val source = File(directory, "$level.png")
                    if (!source.isFile) break
                    val bitmap = BitmapFactory.decodeFile(source.path) ?: break
                    add(BitmapDrawable(context.resources, bitmap))
                }
            }
            if (layers.size >= 2) {
                val foreground = LayerDrawable(layers.drop(1).toTypedArray())
                return AdaptiveIconDrawable(layers.first(), foreground).toIconBitmap()
            }
        }
        val themed = runCatching {
            val drawable = getIcon?.invoke(null, context, pkg, component.className,
                info.activityInfo.iconResource, info.applicationInfo, false) as? Drawable
            drawable?.toIconBitmap()
        }.getOrNull()
        if (themed != null) return themed
        for (name in candidates) {
            val file = File(builtIn, "$name.png")
            if (file.isFile) return BitmapFactory.decodeFile(file.path)
        }
        return null
    }

    internal data class LargeArtwork(val image: Bitmap, val masked: Boolean)

    val largeIconRevision = MutableStateFlow(0L)

    fun refreshLargeIcons() {
        largeIconRevision.update { it + 1 }
    }

    internal fun largeIcon(context: Context, entry: AppEntry, mode: String, shape: String): LargeArtwork? {
        val root = File("/data/system/theme/large_icons")
        val userId = android.os.Process.myUid() / 100000
        val config = File(root, "$userId/apps/$mode/runtime_largeicon.config")
        if (!config.canRead() || config.length() !in 1L..2_000_000L) return null
        val map = JSONObject(config.readText())
        val primary = entry.packageName
        val full = "$primary-${entry.key.component.className}"
        val record = map.optJSONObject(full) ?: map.optJSONObject(primary)
            ?: map.keys().asSequence().mapNotNull { map.optJSONObject(it) }.firstOrNull {
                it.optString("associatedPackage").split(',').any { alias -> alias.trim() in setOf(primary, full) }
            } ?: return null
        val location = record.optString("path").takeIf { it.isNotEmpty() } ?: return null
        val resource = File(location).canonicalFile
        if (!resource.path.startsWith(root.canonicalPath + "/")) return null
        val directory = File(resource, shape).canonicalFile
        if (directory.parentFile != resource) return null
        val pkg = record.optString("packageName", primary)
        if ('/' in pkg) return null
        val density = context.resources.displayMetrics.densityDpi
        val directories = File(directory, "res").listFiles().orEmpty().filter { it.isDirectory }
            .sortedBy { folder ->
                val dpi = when {
                    "nxhdpi" in folder.name -> 520
                    "xxxhdpi" in folder.name -> 640
                    "xxhdpi" in folder.name -> 480
                    "xhdpi" in folder.name -> 320
                    "hdpi" in folder.name -> 240
                    else -> 160
                }
                abs(dpi - density)
            }
        val image = directories.asSequence().map { File(it, "$pkg.png") }.firstOrNull { it.isFile }
            ?: listOf("animating_icons/$pkg/quietImage.png", "fancy_icons/$pkg/quietImage.png",
                "layer_animating_icons/$pkg/quietImage.png", "quietImage.png")
                .map { File(directory, it) }.firstOrNull { it.isFile } ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 512) options.inSampleSize *= 2
        val bitmap = BitmapFactory.decodeFile(image.path, options) ?: return null
        return LargeArtwork(bitmap, enableIconMask(File(resource, "transform_config.xml")))
    }

    private fun enableIconMask(config: File): Boolean {
        if (config.length() !in 1..262144L) return true
        return runCatching {
            config.inputStream().use { input ->
                val xml = android.util.Xml.newPullParser()
                xml.setInput(input, null)
                while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && xml.name == "Config" &&
                        xml.getAttributeValue(null, "name") == "enableIconMask") {
                        return@use xml.getAttributeValue(null, "value") != "false"
                    }
                }
                true
            }
        }.getOrDefault(true)
    }

    // The theme's 351 px design canvas extends beyond the 234 px visible viewport.
    private fun renderDynamic(context: Context, pkg: String, time: LocalDateTime): Bitmap? = ZipFile(animated).use { zip ->
        fun layer(path: String): Bitmap? {
            val file = zip.getEntry("layer_animating_icons/$pkg/$path") ?: return null
            return zip.getInputStream(file).use { BitmapFactory.decodeStream(it) }
        }
        val bg = layer("0/fancy/bg.png") ?: return null
        val bitmap = Bitmap.createBitmap(234, 234, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.translate(117f, 117f)
        fun draw(image: Bitmap, y: Float = 0f, rotation: Float = 0f) {
            canvas.save()
            canvas.rotate(rotation)
            canvas.drawBitmap(image, -image.width * .5f, y - image.height * .5f, paint)
            canvas.restore()
        }
        draw(bg)
        if (pkg == "com.miui.weather2") {
            val degrees = listOf("actualWeatherData/4", "weatherData/4/").firstNotNullOfOrNull { path ->
                runCatching {
                    context.contentResolver.query(Uri.parse("content://weather/$path"), null, null, null, null)?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val value = cursor.getString(cursor.getColumnIndexOrThrow("temperature")) ?: return@use null
                        Regex("-?[0-9]+").find(value)?.value?.toIntOrNull()
                    }
                }.getOrNull()
            } ?: return null
            draw(layer("1/fancy/bg.png") ?: return null)
            var x = -bg.width * (84f / 351f)
            val y = -bg.height * (102f / 351f)
            for (character in "$degrees°") {
                val digit = layer("1/fancy/num_$character.png") ?: return null
                canvas.drawBitmap(digit, x, y, paint)
                x += digit.width
            }
        } else if (pkg == "com.android.deskclock") {
            draw(layer("1/fancy/bg.png") ?: return null)
            draw(layer("1/fancy/m.png") ?: return null, rotation = time.minute * 6f)
            draw(layer("1/fancy/h.png") ?: return null, rotation = time.hour % 12 * 30f + time.minute / 2f)
        } else {
            draw(layer("1/fancy/num_${time.dayOfMonth}.png") ?: return null, 18f)
            paint.color = Color.rgb(52, 130, 255)
            paint.typeface = Typeface.create("mipro-semibold", Typeface.NORMAL)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 44f
            val label = time.format(DateTimeFormatter.ofPattern("E"))
            paint.textScaleX = minOf(1f, 190f / paint.measureText(label))
            canvas.drawText(label, 0f, -72f - (paint.ascent() + paint.descent()) * .5f, paint)
        }
        bitmap
    }
}
