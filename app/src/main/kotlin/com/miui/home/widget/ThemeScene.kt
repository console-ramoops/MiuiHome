package com.miui.home.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import com.miui.home.ui.drawContinuousRect
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import android.util.Xml
import com.miui.home.model.Item
import com.miui.home.model.parsedIntent
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.xmlpull.v1.XmlPullParser

private data class ThemeNode(
    val kind: String,
    val attributes: Map<String, String>,
    val children: MutableList<ThemeNode> = mutableListOf(),
) {
    operator fun get(name: String) = attributes[name]
}

internal data class ThemeOption(
    val name: String, val title: String, val colors: List<String> = emptyList(), val switches: List<String> = emptyList(),
    val editor: ThemeEditorAction? = null, val choices: List<Pair<String, String>> = emptyList(),
    val selected: String? = null,
) {
    val key get() = "open_home.config.$name"
}

internal data class ThemeEditorAction(
    val action: String, val uri: String?, val provider: String?, val activity: String?,
)

internal data class ThemeAction(
    val bounds: RectF, val packageName: String, val activity: String?, val disableMotion: Boolean,
)

internal data class ThemeFrame(val picture: Picture, val actions: List<ThemeAction>, val delayMillis: Long, val glass: Boolean)

internal class ThemeScene private constructor(
    private val root: ThemeNode?,
    private val strings: Map<String, String>,
    private val images: Map<String, ByteArray>,
    private val preview: Bitmap?,
    private val fonts: ThemeFonts? = null,
    private val artwork: CalendarArtwork? = null,
    private val summary: ActivitySummary? = null,
    val options: List<ThemeOption> = emptyList(),
) {
    val clipCorners get() = root?.get("disableCutRoundCorner") != "true"

    private val bitmaps = object : LruCache<String, Bitmap>(MAX_RESOURCE) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private val measuresText = root?.referencesTextSize() == true

    private fun ThemeNode.usesSeconds(): Boolean =
        this["useVariableUpdater"]?.contains("DateTime.Second") == true ||
            this["strPara"]?.contains("DateTime.Second") == true || children.any { it.usesSeconds() }

    private val secondHand = root?.usesSeconds() == true

    private fun ThemeNode.referencesTextSize(): Boolean =
        attributes.values.any { ".text_width" in it || ".text_height" in it } || children.any { it.referencesTextSize() }

    private fun bitmap(name: String): Bitmap? {
        bitmaps[name]?.let { return it }
        val data = images[name] ?: images[name.substringBeforeLast('.') + ".webp"] ?: return null
        return decode(data)?.also { bitmaps.put(name, it) }
    }

    fun render(
        width: Int, height: Int, screenWidth: Int, time: LocalDateTime, use24Hour: Boolean,
        light: Boolean, weather: Weather?, elapsed: Long, dark: Boolean, tablet: Boolean,
        configuration: Map<String, String>, material: WidgetMaterial, radius: Float, previewMode: Boolean, localId: String,
    ): ThemeFrame? {
        if (width <= 0 || height <= 0 || screenWidth <= 0) return null
        val scene = root
        val picture = Picture()
        val canvas = picture.beginRecording(width, height)
        val designWidth = scene?.get("screenWidth")?.toFloatOrNull()?.coerceIn(320f, 4096f) ?: 1080f
        val scale = screenWidth / designWidth
        val backgroundBlur = material.enabled && scene?.get("supportBackgroundBlur").toBoolean()
        val effects = if (material.enabled) 1 else 0
        val glass = if (material.glass) 1 else 0
        val epoch = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val locale = Locale.getDefault()
        val values = mutableMapOf<String, Any>(
            "view_width" to width / scale, "view_height" to height / scale,
            "screen_width" to designWidth, "time_sys" to epoch, "time_format" to if (use24Hour) 1 else 0,
            "time" to elapsed, "time_sys_at_start" to epoch - elapsed,
            "wifi_state" to if (weather?.wireless == true) 1 else 0,
            "data_state" to if (weather?.mobile == true) 1 else 0,
            "year" to time.year, "month" to time.monthValue - 1, "date" to time.dayOfMonth,
            "day_of_week" to time.dayOfWeek.value % 7 + 1, "ampm" to time.hour / 12,
            "hour" to time.hour % 12, "hour12" to ((time.hour + 11) % 12 + 1), "hour24" to time.hour,
            "minute" to time.minute, "second" to time.second,
            "applied_light_wallpaper" to if (light) 1 else 0, "desktop_pure_blur" to 0,
            "weather_temperature" to weather?.temperature.orEmpty(), "weather_type" to (weather?.type ?: 0),
            "weather_sunrise" to (weather?.sky?.rise ?: 0L), "weather_sunset" to (weather?.sky?.set ?: 0L),
            "weather_description" to weather?.description.orEmpty(),
            "weather_city" to weather?.city.orEmpty(), "weather_city_name" to weather?.city.orEmpty(),
            "weather_temperature_high" to weather?.high.orEmpty(), "weather_temperature_low" to weather?.low.orEmpty(),
            "weather_aqi" to weather?.air.orEmpty(), "weather_data_valid" to if (weather == null) 0 else 1,
            "state.scale" to designWidth / 360f, "state.scaleY" to designWidth / 360f,
            "enable_hyper_material" to effects, "hyper_material_view_type" to material.style,
            "enable_background_blur" to if (backgroundBlur) 1 else 0,
            "hyper_material_blur_enable" to effects, "hyper_material_blend_enable" to effects,
            "hyper_material_bloom_stroke_enable" to effects, "hyper_material_glass_enable" to glass,
            "hyper_material_glass_bloom_stroke_enable" to effects,
            "widget_radius" to radius, "__scale_factor" to scale, "customEditLocalId" to localId,
            "__darkmode" to if (dark) 1 else 0, "deviceType" to if (tablet) "tablet" else "phone",
            "language" to locale.toString(), "__package_name" to "com.miui.home",
            "isPreviewMode" to previewMode.toString(), "local" to locale.country,
            "RTL" to android.text.TextUtils.getLayoutDirectionFromLocale(locale).toString()
        )
        values.putAll(strings)
        for (option in options) {
            val value = configuration[option.name] ?: continue
            if (value in option.colors) values[option.name] = value
            else if (option.switches.size == value.length) {
                values[option.name] = value.map { if (it == '1') 1 else 0 }
            }
        }
        val frame = Frame(canvas, values, epoch, elapsed, weather)
        try {
            if (scene != null) {
                val saved = canvas.save()
                canvas.scale(scale, scale)
                frame.prepare(scene)
                frame.visit(scene, 1f)
                canvas.restoreToCount(saved)
            }
            if (frame.drawn == 0) {
                if (preview == null) return null
                canvas.drawBitmap(preview, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), null)
            }
        } finally {
            picture.endRecording()
        }
        val delay = when {
            frame.animating -> 33L
            secondHand -> 1000L - epoch % 1000L
            else -> 0L
        }
        return ThemeFrame(picture, frame.actions, delay, backgroundBlur || material.glass && frame.glass)
    }

    private inner class Frame(
        private val canvas: Canvas, private val vars: MutableMap<String, Any>,
        private val time: Long, private val elapsed: Long, private val weather: Weather?
    ) {
        var drawn = 0
        var glass = false
        var animating = false
        val actions = mutableListOf<ThemeAction>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val playing = mutableSetOf<String>()
        private val functions = mutableMapOf<String, ThemeNode>()
        private val binders = mutableMapOf<String, ThemeNode>()
        private val refreshed = mutableSetOf<String>()
        private val states = mutableMapOf<String, ThemeNode>()
        private val triggers = mutableMapOf<String, ThemeNode>()
        private val watchers = mutableMapOf<String, ThemeNode>()
        private val boundImages = mutableMapOf<String, Bitmap>()
        private val opacityOverride = mutableMapOf<String, Float>()
        private var work = 0
        private var initializing = true

        private fun evaluate(source: String): Any? = runCatching { MamlExpression(source, vars).evaluate() }.getOrNull()

        private fun ThemeNode.number(name: String, fallback: Float = 0f): Float {
            val raw = this[name]?.takeIf { it.isNotEmpty() } ?: return fallback
            val value = raw.toFloatOrNull() ?: evaluate(raw)?.let { MamlExpression.number(it).toFloat() } ?: return fallback
            return if (value.isFinite()) value.coerceIn(-100000f, 100000f) else fallback
        }

        private fun ThemeNode.string(name: String): String {
            this["${name}Exp"]?.let { return MamlExpression.text(evaluate(it)) }
            val literal = this[name].orEmpty()
            return if (literal.startsWith('@')) MamlExpression.text(vars[literal.drop(1)]) else literal
        }

        private fun ThemeNode.color(name: String, fallback: Int): Int {
            val raw = string(name)
            if (raw.isEmpty()) return fallback
            val result = when {
                raw.startsWith("#") && raw.length in listOf(4, 5, 7, 9) &&
                    raw.drop(1).all { it.digitToIntOrNull(16) != null } -> {
                    if (raw.length <= 5) "#" + raw.drop(1).map { "$it$it" }.joinToString("") else raw
                }
                raw.startsWith("@") || '(' in raw || raw.startsWith('#') -> evaluate(raw)
                else -> raw
            }
            if (result is Number) return result.toLong().toInt()
            val text = MamlExpression.text(result)
            return text.toLongOrNull()?.toInt() ?: runCatching { Color.parseColor(text) }.getOrDefault(fallback)
        }

        private fun ThemeNode.animation(kind: String, channel: String = "value"): Float? {
            val track = children.firstOrNull { it.kind == kind } ?: return null
            val frames = mutableListOf<Keyframe>()
            var previous = 0L
            for (sample in track.children) {
                if (sample.kind !in setOf("Item", "AniFrame") || sample[channel] == null) continue
                val instant = sample["time"]?.toLongOrNull() ?: previous + sample.number("dtime").toLong()
                if (instant < previous) continue
                frames += Keyframe(instant, sample.number(channel), sample["easeType"].orEmpty())
                previous = instant
            }
            if (frames.isEmpty()) return null
            val running = track["initPause"] != "true" || this["name"] in playing ||
                track["name"] in playing || track["tag"] in playing
            val now = if (running) elapsed - track.number("delay").toLong() else 0L
            val repeat = track["loop"] != "false"
            if (running && previous > 0 && (now < previous || repeat)) animating = true
            return interpolate(frames, now, repeat)
        }

        private fun assign(node: ThemeNode, depth: Int = 0) {
            val name = node["name"] ?: return
            if (node["const"] == "true" && vars.containsKey(name)) return
            if (node["size"] != null && node["type"]?.endsWith("[]") == true && node["values"] == null) {
                if (name !in vars) {
                    val fill: Any = if (node["type"] == "string[]") "" else 0.0
                    vars[name] = List(node.number("size").toInt().coerceIn(0, 512)) { fill }
                }
                return
            }
            val entries = node["values"]
            if (entries != null) {
                vars[name] = runCatching { MamlExpression(entries, vars).evaluateList() }.getOrDefault(emptyList())
                return
            }
            val value = node.animation("VariableAnimation") ?: node["expression"]?.let(::evaluate)
                ?: node["value"]?.let(::evaluate) ?: return
            val index = node["index"]?.let { node.number("index").toInt() }
            if (index != null) {
                val array = (vars[name] as? List<*>)?.map { it ?: 0 }?.toMutableList() ?: return
                if (index in array.indices) array[index] = value
                vars[name] = array
            } else {
                val previous = vars.put(name, value)
                if (initializing) return
                val watcher = watchers[name] ?: return
                val threshold = watcher.number("threshold")
                val changed = if (value is Number && previous is Number) {
                    value != previous && kotlin.math.abs(value.toDouble() - previous.toDouble()) >= threshold
                } else value != previous
                if (changed) watcher.children.filter { it.kind == "Trigger" }.forEach { commands(it, depth + 1) }
            }
        }

        private fun initializeVariables(node: ThemeNode) {
            for (child in node.children) {
                if (child.kind == "Var") assign(child)
                else if (child.kind in containers && child.kind != "Array") initializeVariables(child)
            }
        }

        private fun measureLabels(node: ThemeNode) {
            if (node.kind == "Var") {
                assign(node)
            } else if (node.kind in containers && node.kind != "Array") {
                node.children.forEach(::measureLabels)
            } else if (node.kind in labels && node["name"] != null) {
                val content = text(node) ?: return
                paint.reset()
                applyFont(node)
                val name = node["name"]
                vars["$name.text_width"] = paint.measureText(content)
                vars["$name.text_height"] = paint.descent() - paint.ascent()
            }
        }

        fun prepare(root: ThemeNode) {
            fun collect(node: ThemeNode) {
                node["name"]?.let { name ->
                    when (node.kind) {
                        "Function" -> functions[name] = node
                        "ContentProviderBinder" -> binders[name] = node
                        "FolmeState" -> states[name] = node
                        "Var" -> {
                            if (node.children.any { it.kind == "Trigger" }) watchers[name] = node
                            if (node["const"] == "true" || node["size"] != null) assign(node)
                        }
                        else -> node.children.firstOrNull { it.kind == "Triggers" }?.let { triggers[name] = it }
                    }
                }
                node.children.forEach(::collect)
            }
            collect(root)
            // Provider callbacks depend on time and geometry variables nested
            // inside template groups, before the first element is rendered.
            initializeVariables(root)
            initializing = false
            for (binder in binders.values) {
                val source = binder["uri"] ?: binder["uriFormat"]
                if (source?.startsWith("content://weather/") == true) refresh(binder, 0)
            }
            root.children.filter { it.kind == "ExternalCommands" || it.kind == "Triggers" }.forEach { list ->
                for (trigger in list.children) {
                    val events = trigger["action"]?.split(',').orEmpty()
                    if (events.any { it in setOf("init", "resume", "launcherResume") }) commands(trigger, 0)
                }
            }
            // Sibling text metrics can occur in the very first label's position expression.
            if (measuresText) measureLabels(root)
        }

        private fun weatherValues(uri: String): Map<String, Any> {
            val data = weather ?: return emptyMap()
            return when {
                uri.startsWith("content://weather/weatherData/") -> mapOf(
                    "city_id" to data.locationId, "city_name" to data.city, "temperature" to data.temperature,
                    "weather_type" to data.type, "description" to data.description,
                    "tmphighs" to data.high, "tmplows" to data.low, "aqilevel" to data.airIndex,
                    "humidity" to data.humidity, "wind" to data.wind,
                )
                uri.startsWith("content://weather/hourlyData/") && data.sky != null ->
                    mapOf("sunrise" to data.sky.rise, "sunset" to data.sky.set)
                else -> emptyMap()
            }
        }

        private fun refresh(binder: ThemeNode, depth: Int) {
            val name = binder["name"] ?: return
            if (!refreshed.add(name)) return
            val uri = binder["uri"] ?: binder["uriFormat"]?.let { pattern ->
                val parameter = binder["uriParas"]?.let(::evaluate) ?: return
                pattern.replace("%s", MamlExpression.text(parameter))
            } ?: return
            val rows: List<Map<String, Any>> = when {
                uri.startsWith("content://weather/") -> listOf(weatherValues(uri)).filter { it.isNotEmpty() }
                summary != null -> summary.query(uri, time)
                artwork != null -> listOf(artwork.query(uri, time, ::decode)).filter { it.isNotEmpty() }
                else -> return
            }
            binder["countName"]?.let { vars[it] = rows.size }
            for (binding in binder.children) {
                if (binding.kind != "Variable") continue
                val key = binding["name"] ?: continue
                val column = binding["column"] ?: continue
                val type = binding["type"]
                if (type?.endsWith("[]") == true) {
                    vars[key] = rows.map { it[column] ?: "" }
                    continue
                }
                val value = rows.firstOrNull()?.get(column) ?: continue
                if (value is Bitmap) {
                    boundImages[key] = value
                    vars["$key.bmp_width"] = value.width
                    vars["$key.bmp_height"] = value.height
                    vars["$key.has_bitmap"] = 1
                } else vars[key] = when (type) {
                    "int", "long", "float", "double", "number" -> MamlExpression.number(value)
                    else -> MamlExpression.text(value)
                }
            }
            for (trigger in binder.children) {
                if (trigger.kind == "Trigger" && trigger.number("condition", 1f) != 0f) commands(trigger, depth + 1)
            }
        }

        private fun applyState(node: ThemeNode) {
            val element = node["target"] ?: return
            val name = node["states"]?.let(::evaluate) as? String ?: return
            val state = states[name] ?: return
            if (state["alpha"] != null) opacityOverride[element] = state.number("alpha")
        }

        private fun commands(parent: ThemeNode, depth: Int, hit: RectF? = null) {
            if (depth >= 12) return
            for (node in parent.children) {
                if (++work > 12000) return
                if (node.kind != "IfCommand" && node.number("condition", 1f) == 0f) continue
                when (node.kind) {
                    "VariableCommand" -> if (hit == null) assign(node, depth)
                    "MethodCommand" -> if (node["method"] == "performAction" && node["class"] == null) {
                        val group = triggers[node["target"]] ?: continue
                        val event = node["params"]?.let(::evaluate)?.toString() ?: continue
                        for (entry in group.children) {
                            if (event in entry["action"]?.split(',').orEmpty() && entry.number("condition", 1f) != 0f) {
                                commands(entry, depth + 1, hit)
                            }
                        }
                    }
                    "BinderCommand" -> if (hit == null && node["command"] == "refresh") {
                        binders[node["name"]]?.let { refresh(it, depth) }
                    }
                    "FolmeCommand" -> if (hit == null) applyState(node)
                    "FunctionCommand" -> functions[node["target"]]?.let { commands(it, depth + 1, hit) }
                    "MultiCommand" -> commands(node, depth + 1, hit)
                    "LoopCommand" -> {
                        val index = node["indexName"] ?: "__i"
                        val original = vars[index]
                        val begin = node.number("begin").toInt()
                        val limit = node.number("count").toInt().coerceIn(0, 512)
                        for (i in 0 until limit) {
                            if (work >= 12000) break
                            vars[index] = begin + i
                            commands(node, depth + 1, hit)
                        }
                        if (original == null) vars.remove(index) else vars[index] = original
                    }
                    "AnimationCommand" -> {
                        val target = node["target"] ?: continue
                        if (node["command"]?.startsWith("play") == true) playing += target else playing -= target
                    }
                    "IfCommand" -> {
                        val branch = if (node.number("ifCondition", node.number("condition")) != 0f) "Consequent" else "Alternate"
                        node.children.firstOrNull { it.kind == branch }?.let { commands(it, depth + 1, hit) }
                    }
                    "IntentCommand" -> if (hit != null && node["type"] !in setOf("broadcast", "service")) {
                        val pkg = node.string("package")
                        if (pkg.isNotBlank()) actions += ThemeAction(
                            hit, pkg, node.string("class").ifEmpty { null }, node["disableMotionAnim"].toBoolean(),
                        )
                    }
                }
            }
        }

        private fun ThemeNode.left(width: Float) = when (this["align"]) {
            "center" -> -width / 2
            "right" -> -width
            else -> 0f
        }

        private fun ThemeNode.top(height: Float) = when (this["alignV"]) {
            "center" -> -height / 2
            "bottom" -> -height
            else -> 0f
        }

        fun visit(node: ThemeNode, alpha: Float) {
            if (++work > 12000) return
            if (node.kind == "Var") return assign(node)
            if (node.kind == "MaterialToken") {
                if (node.children.any { it.kind == "GlassConfig" && it.number("disableGlass") == 0f }) glass = true
                return
            }
            if (node.kind !in containers && node.kind !in shapes) return
            if (node.number("visibility", 1f) == 0f) return
            val fade = node.animation("AlphaAnimation") ?: 255f
            val ownAlpha = opacityOverride[node["name"]] ?: node.number("alpha", 255f)
            val opacity = (alpha * ownAlpha * fade / (255f * 255f)).coerceIn(0f, 1f)
            if (opacity == 0f) return
            val width = node.animation("SizeAnimation", "w") ?: node.number("w", node.number("width"))
            val height = node.animation("SizeAnimation", "h") ?: node.number("h", node.number("height"))
            val x = node.number("x") + (node.animation("PositionAnimation", "x") ?: 0f)
            val y = node.number("y") + (node.animation("PositionAnimation", "y") ?: 0f)
            val pivotX = node.left(width) + node.number("pivotX")
            val pivotY = node.top(height) + node.number("pivotY")
            val base = node.number("scale", 1f)
            val sx = node.number("scaleX", base) * (node.animation("ScaleAnimation", "x") ?: 1f)
            val sy = node.number("scaleY", base) * (node.animation("ScaleAnimation", "y") ?: 1f)
            val angle = node.number("rotation", node.number("angle")) + (node.animation("RotationAnimation", "angle") ?: 0f)
            val saved = canvas.save()
            canvas.translate(x, y)
            canvas.scale(sx, sy, pivotX, pivotY)
            canvas.rotate(angle, pivotX, pivotY)
            node["name"]?.let { name ->
                vars["$name.actual_x"] = x
                vars["$name.actual_y"] = y
                vars["$name.actual_w"] = width
                vars["$name.actual_h"] = height
            }
            if (node.kind in containers) {
                canvas.translate(node.left(width), node.top(height))
                if (node["clip"] == "true" && width > 0f && height > 0f) canvas.clipRect(0f, 0f, width, height)
                if (node["layered"] == "true" && width > 0f && height > 0f) {
                    canvas.saveLayer(0f, 0f, width, height, null)
                }
                when (node.kind) {
                    "Button" -> registerButton(node, width, height)
                    "Array" -> {
                        val name = node["indexName"] ?: "__i"
                        val previous = vars[name]
                        repeat(node.number("count").toInt().coerceIn(0, 512)) { i ->
                            vars[name] = i
                            node.children.forEach { visit(it, opacity) }
                        }
                        if (previous == null) vars.remove(name) else vars[name] = previous
                    }
                }
                if (node.kind != "Array") node.children.forEach { visit(it, opacity) }
            } else draw(node, width, height, opacity)
            canvas.restoreToCount(saved)
        }

        @Suppress("DEPRECATION")
        private fun registerButton(node: ThemeNode, width: Float, height: Float) {
            val area = RectF(0f, 0f, width, height)
            if (area.isEmpty) return
            canvas.matrix.mapRect(area)
            for (group in node.children.filter { it.kind == "Triggers" }) {
                val taps = group.children.filter { it["action"]?.split(',')?.contains("up") == true }
                for (tap in taps) commands(tap, 0, area)
            }
        }

        private fun gradient(node: ThemeNode, channel: String): Shader? {
            val gradients = node.children.firstOrNull { it.kind == channel } ?: return null
            val spec = gradients.children.firstOrNull() ?: return null
            val stops = spec.children.filter { it.kind == "GradientStop" }.take(32)
            if (stops.size < 2) return null
            val colors = IntArray(stops.size) { stops[it].color("color", Color.TRANSPARENT) }
            val positions = FloatArray(stops.size) { index ->
                stops[index].number("position", index.toFloat() / stops.lastIndex).coerceIn(0f, 1f)
            }
            val tile = when (spec["tile"]) {
                "mirror" -> Shader.TileMode.MIRROR
                "repeat" -> Shader.TileMode.REPEAT
                else -> Shader.TileMode.CLAMP
            }
            val x = spec.number("x")
            val y = spec.number("y")
            return when (spec.kind) {
                "RadialGradient" -> RadialGradient(x, y, spec.number("r", spec.number("rX")).coerceAtLeast(1f),
                    colors, positions, tile)
                "SweepGradient" -> SweepGradient(x, y, colors, positions)
                else -> LinearGradient(x, y, spec.number("x1"), spec.number("y1"), colors, positions, tile)
            }
        }

        private fun text(node: ThemeNode): String? = when (node.kind) {
            "DateTime", "Time" -> {
                val format = node.string("format").ifBlank { "H:mm" }.take(128)
                val millis = node["value"]?.let(::evaluate)?.let(MamlExpression::number)?.toLong() ?: time
                runCatching { SimpleDateFormat(format, Locale.getDefault()).format(Date(millis)) }.getOrNull()
            }
            "Text" -> node.string("text").take(1024)
            else -> null
        }

        private fun applyFont(node: ThemeNode) {
            val weight = node.number("fontPathWeight", if (node["bold"] == "true") 700f else 0f).toInt()
            paint.typeface = fonts?.resolve(node.string("fontPath"), weight)
                ?: Typeface.create(node.string("fontFamily").ifBlank { "sans-serif" },
                    if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
            paint.textSize = node.number("size", 36f).coerceIn(1f, 1500f)
            paint.letterSpacing = node.number("letterSpacing")
        }

        private fun draw(node: ThemeNode, width: Float, height: Float, alpha: Float) {
            paint.reset()
            paint.isAntiAlias = true
            paint.isFilterBitmap = true
            paint.blendMode = when (node["xfermodeNum"]) {
                "5" -> BlendMode.SRC_IN
                "6" -> BlendMode.DST_IN
                "7" -> BlendMode.SRC_OUT
                "8" -> BlendMode.DST_OUT
                else -> null
            }
            paint.color = node.color("color", node.color("fillColor", Color.WHITE))
            paint.alpha = (alpha * paint.alpha).toInt().coerceIn(0, 255)
            var w = width
            var h = height
            val image = if (node.kind == "Image") {
                val path = node.string("src")
                val chosen = if (node["srcid"] != null) {
                    val base = path.substringBeforeLast('.')
                    base + "_" + node.number("srcid").toInt() + "." + path.substringAfterLast('.')
                } else path
                boundImages[node["name"]] ?: bitmap(chosen) ?: return
            } else null
            val text = text(node)
            if (node.kind in labels && text == null) return
            if (image != null) {
                if (w <= 0) w = image.width.toFloat()
                if (h <= 0) h = image.height.toFloat()
            }
            if (text != null) {
                if (text.isBlank()) return
                applyFont(node)
                val measured = paint.measureText(text)
                if (w <= 0) w = measured
                if (h <= 0) h = paint.descent() - paint.ascent()
                node["name"]?.let {
                    vars["$it.text_width"] = measured
                    vars["$it.text_height"] = h
                }
            }
            val left = node.left(w)
            val top = node.top(h)
            val rect = RectF(left, top, left + w, top + h)
            when {
                image != null -> {
                    val source = if (node["srcW"] != null && node["srcH"] != null) {
                        val x = node.number("srcX").toInt().coerceIn(0, image.width - 1)
                        val y = node.number("srcY").toInt().coerceIn(0, image.height - 1)
                        Rect(x, y, (x + node.number("srcW").toInt()).coerceIn(x + 1, image.width),
                            (y + node.number("srcH").toInt()).coerceIn(y + 1, image.height))
                    } else null
                    canvas.drawBitmap(image, source, rect, paint)
                }
                text != null -> {
                    val shadow = node.number("shadowRadius")
                    if (shadow > 0f) paint.setShadowLayer(shadow, node.number("shadowDx"), node.number("shadowDy"),
                        node.color("shadowColor", Color.BLACK))
                    val baseline = top + (h - paint.descent() - paint.ascent()) / 2f
                    canvas.drawText(text, left, baseline, paint)
                }
                else -> {
                    val strokeOnly = node.kind == "Line" || node.kind == "Arc" ||
                        (node["fillColor"] == null && node["strokeColor"] != null)
                    paint.strokeCap = when (node["cap"]) {
                        "round" -> Paint.Cap.ROUND
                        "square" -> Paint.Cap.SQUARE
                        else -> Paint.Cap.BUTT
                    }
                    fun shape() {
                        when (node.kind) {
                            "Rectangle" -> {
                                val r = node.number("cornerRadiusExp", node.number("cornerRadius"))
                                canvas.drawContinuousRect(rect, r, paint)
                            }
                            "Circle" -> canvas.drawCircle(0f, 0f, node.number("r").coerceAtLeast(0f), paint)
                            "Ellipse" -> canvas.drawOval(rect, paint)
                            "Arc" -> canvas.drawArc(-w / 2f, -h / 2f, w / 2f, h / 2f,
                                node.number("startAngle"), node.number("sweep", 360f), node["close"] == "true", paint)
                            "Line" -> canvas.drawLine(0f, 0f, node.number("x1") - node.number("x"),
                                node.number("y1") - node.number("y"), paint)
                        }
                    }
                    if (!strokeOnly) {
                        paint.shader = gradient(node, "FillShaders")
                        shape()
                    }
                    if (strokeOnly || node["strokeColor"] != null || node["weight"] != null) {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = node.number("weight", 1f).coerceAtLeast(0f)
                        paint.color = node.color("strokeColor", Color.WHITE)
                        paint.alpha = (alpha * paint.alpha).toInt().coerceIn(0, 255)
                        paint.shader = gradient(node, "StrokeShaders")
                        shape()
                    }
                }
            }
            drawn++
        }
    }

    companion object {
        private val containers = setOf("Widget", "Screen", "Group", "ElementGroup", "Button", "Root", "Array", "Layer", "MusicControl")
        private val labels = setOf("Time", "DateTime", "Text")
        private val shapes = labels + setOf("Image", "Rectangle", "Circle", "Arc", "Ellipse", "Line")
        private val tags = containers + shapes + setOf(
            "Var", "Function", "FunctionCommand", "VariableCommand", "MultiCommand", "IfCommand", "LoopCommand", "MethodCommand",
            "Consequent", "Alternate", "IntentCommand", "AnimationCommand", "Triggers", "Trigger",
            "ExternalCommands", "VariableAnimation", "AlphaAnimation", "ScaleAnimation", "RotationAnimation",
            "PositionAnimation", "SizeAnimation", "Item", "AniFrame", "FillShaders", "StrokeShaders",
            "GradientStop", "LinearGradient", "RadialGradient", "SweepGradient",
            "MaterialToken", "GlassConfig", "VariableBinders", "ContentProviderBinder", "Variable",
            "BinderCommand", "FolmeCommand", "FolmeState", "ExternCommand",
            "WidgetConfig", "ColorGroup", "MultiImageSelect", "item", "Language", "Config", "Variables",
            "Intent", "DropDown", "CustomEditLink"
        )
        private const val MAX_RESOURCE = 2 * 1024 * 1024

        private fun parse(bytes: ByteArray): ThemeNode? {
            val content = bytes.decodeToString()
            if ("<!DOCTYPE" in content) return null
            val parser = Xml.newPullParser()
            parser.setInput(content.reader())
            val stack = ArrayDeque<ThemeNode>()
            val root = ThemeNode("Root", emptyMap())
            stack.add(root)
            var count = 0
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                require(parser.depth < 64 && ++count <= 10000)
                if (parser.eventType == XmlPullParser.START_TAG) {
                    val attributes = buildMap {
                        for (i in 0 until parser.attributeCount) put(parser.getAttributeName(i), parser.getAttributeValue(i))
                    }
                    val node = ThemeNode(if (parser.name == "var") "Var" else parser.name, attributes)
                    if (node.kind in tags) stack.last().children += node
                    stack.add(node)
                } else if (parser.eventType == XmlPullParser.END_TAG && stack.size > 1) stack.removeLast()
            }
            return root.children.firstOrNull()
        }

        internal fun decode(bytes: ByteArray): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            options.inJustDecodeBounds = false
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 512) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }

        fun load(context: Context, item: Item): ThemeScene? {
            val intent = item.parsedIntent() ?: return null
            val path = item.installedTheme(context, intent) ?: return null
            val pkg = item.themePackage()
            val artwork = if (pkg == "com.android.calendar") CalendarArtwork(context.applicationContext) else null
            val summary = if (pkg == "com.mi.health") ActivitySummary(context.applicationContext) else null
            val size = item.mamlSize(intent)
            ZipFile(path).use { file ->
                if (file.getEntry("manifest.xml") != null) {
                    return path.inputStream().use { loadContents(it, null, path, artwork, summary) }
                }
                val resource = file.widgetEntry(context, size)
                val key = resource?.name ?: size.name
                val preview = file.getEntry("preview/$key.png")?.let { entry ->
                    file.getInputStream(entry).use { decode(it.readNBytes(MAX_RESOURCE)) }
                }
                val widget = resource ?: return ThemeScene(null, emptyMap(), emptyMap(), preview)
                if (widget.size > 32 * 1024 * 1024) return ThemeScene(null, emptyMap(), emptyMap(), preview)
                return file.getInputStream(widget).use { loadContents(it, preview, path, artwork, summary) }
            }
        }

        internal fun readConfiguration(bytes: ByteArray): Map<String, String> {
            if (bytes.isEmpty()) return emptyMap()
            val text = bytes.decodeToString().trimStart()
            if (text.startsWith("{")) return readWidgetSettings(org.json.JSONObject(text))
            val root = parse(bytes)?.takeIf { it.kind == "Config" } ?: return emptyMap()
            val variables = root.children.firstOrNull { it.kind == "Variables" } ?: return emptyMap()
            return buildMap {
                for (variable in variables.children) {
                    if (variable.kind != "Variable") continue
                    val name = variable["name"]?.takeIf { it.length in 1..128 } ?: continue
                    val value = variable["value"]?.takeIf { it.length <= 4096 } ?: continue
                    put(name, value)
                }
            }
        }

        // WidgetEditSave serializes modern controls as OneConfig. Older MAML
        // widgets still supply a ConfigFile XML document.
        private fun readWidgetSettings(config: org.json.JSONObject): Map<String, String> = buildMap {
            fun collect(values: org.json.JSONObject?) {
                if (values == null) return
                for (key in values.keys()) {
                    if (key.length !in 1..128) continue
                    val raw = values.opt(key)
                    val text = when (raw) {
                        is Number, is String -> raw.toString()
                        is Boolean -> if (raw) "1" else "0"
                        is org.json.JSONArray -> (0 until raw.length()).joinToString("") {
                            if (raw.optDouble(it, 0.0) > 0.0) "1" else "0"
                        }
                        else -> continue
                    }
                    if (text.length <= 4096) put(key, text)
                }
            }
            collect(config.optJSONObject("colorGroupConfig")?.optJSONObject("selectColors"))
            for (key in listOf("multiImageConfig", "colorConfig", "textConfig", "onOffConfig",
                "stringVarSaveConfig", "dropDownSaveConfig")) {
                collect(config.optJSONObject(key))
            }
            val commands = config.optJSONObject("intentSaveConfig")
            if (commands != null) for (key in commands.keys()) {
                val command = commands.optJSONObject(key) ?: continue
                collect(command.optJSONObject("returnValueString"))
                collect(command.optJSONObject("returnValueNumber"))
            }
        }

        internal fun options(bytes: ByteArray, locale: Locale): List<ThemeOption> {
            val root = parse(bytes) ?: return emptyList()
            fun ThemeNode.localized(key: String): String {
                val language = children.firstOrNull { it.kind == "Language" && it["locale"] == locale.toString() }
                return language?.get(key)?.takeIf { it.isNotEmpty() } ?: this[key].orEmpty()
            }
            return buildList {
                for (field in root.children) {
                    val title = field.localized("displayTitle")
                    when (field.kind) {
                        "Intent" -> {
                            val name = field["name"] ?: continue
                            val action = field["action"]?.takeIf { it.isNotBlank() } ?: continue
                            if (title.isNotBlank()) add(ThemeOption(name, title,
                                editor = ThemeEditorAction(action, field["uri"], field["package"], field["class"])))
                        }
                        "DropDown" -> {
                            val name = field["name"] ?: continue
                            val entries = field.children.filter { it.kind == "item" }.mapNotNull { choice ->
                                val value = choice["value"] ?: return@mapNotNull null
                                value to choice.localized("displayTitle").ifBlank { value }
                            }
                            if (entries.isNotEmpty()) add(ThemeOption(name, title, choices = entries, selected = field["default"]))
                        }
                        "ColorGroup" -> for (variable in field.children) {
                            if (variable.kind != "Var") continue
                            val name = variable["name"] ?: continue
                            val colors = variable["values"].orEmpty().split(',').map { it.trim() }.filter {
                                runCatching { Color.parseColor(it) }.isSuccess
                            }
                            if (colors.isNotEmpty()) add(ThemeOption(name, title, colors = colors))
                        }
                        "MultiImageSelect" -> {
                            val name = field["name"] ?: continue
                            val labels = field.children.filter { it.kind == "item" }.map { it.localized("contentDescription") }
                            if (labels.isNotEmpty() && labels.none { it.isBlank() }) add(ThemeOption(name, title, switches = labels))
                        }
                    }
                }
            }
        }

        private fun readString(parser: XmlPullParser): String {
            parser.getAttributeValue(null, "value")?.let { return it }
            val depth = parser.depth
            // Android resource strings may contain nested xliff:g formatting slots.
            val value = StringBuilder()
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.END_TAG && parser.depth == depth) break
                if (parser.eventType == XmlPullParser.TEXT) value.append(parser.text)
            }
            return value.toString().trim()
        }

        private fun loadContents(
            input: InputStream, preview: Bitmap?, theme: File, artwork: CalendarArtwork?, summary: ActivitySummary?,
        ): ThemeScene {
            val fonts = mutableMapOf<String, ByteArray>()
            val images = mutableMapOf<String, ByteArray>()
            val strings = mutableMapOf<String, String>()
            var bytes = 0
            var root: ThemeNode? = null
            var settings = emptyList<ThemeOption>()
            var localized = false
            val locale = Locale.getDefault()
            val localFiles = setOf("strings/strings_$locale.xml", "strings/strings_${locale.language}.xml")
            ZipInputStream(input.buffered()).use { archive ->
                while (bytes < 32 * 1024 * 1024) {
                    val entry = archive.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val data = archive.readNBytes(MAX_RESOURCE + 1)
                    bytes += data.size
                    if (data.size > MAX_RESOURCE) break
                    val name = entry.name
                    when {
                        name == "manifest.xml" -> root = parse(data)
                        name == "var_config.xml" -> settings = runCatching { options(data, locale) }.getOrDefault(emptyList())
                        name in localFiles || !localized && name == "strings/strings.xml" -> {
                            val xml = data.decodeToString()
                            if ("<!DOCTYPE" in xml) continue
                            val reader = Xml.newPullParser().apply { setInput(xml.reader()) }
                            while (reader.next() != XmlPullParser.END_DOCUMENT) {
                                if (reader.eventType != XmlPullParser.START_TAG || reader.name != "string") continue
                                val key = reader.getAttributeValue(null, "name") ?: continue
                                strings[key] = readString(reader)
                            }
                            if (name in localFiles) localized = true
                        }
                        name.substringAfterLast('.') in setOf("ttf", "otf") -> fonts[name] = data
                        name.substringAfterLast('.') in setOf("png", "webp", "jpg") -> images[name] = data
                    }
                }
            }
            return ThemeScene(root, strings, images, preview, ThemeFonts(theme, fonts), artwork, summary, settings)
        }
    }
}
