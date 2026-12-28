package com.miui.home.ui

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
import com.caverock.androidsvg.SVG
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Use the system image's illustrations when present. Only decode resources for visible pages. */
internal object FactoryArt {
    private const val MATCH_FACTORY_ONLY = 0x00200000L
    private const val ROOT = "assets/flutter_assets/assets/"
    private val images = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun clear() = images.evictAll()

    private fun <T> read(context: Context, file: String, decode: (InputStream) -> T): T? = runCatching {
        val flags = PackageManager.PackageInfoFlags.of(MATCH_FACTORY_ONLY)
        val path = context.packageManager.getPackageInfo("com.miui.home", flags).applicationInfo?.sourceDir
            ?: return null
        ZipFile(path).use { archive ->
            val entry = archive.getEntry(ROOT + file) ?: return null
            archive.getInputStream(entry).use(decode)
        }
    }.getOrNull()

    fun animation(context: Context, name: String) = read(context, "lottie/$name.json") {
        it.bufferedReader().readText()
    }

    fun bitmap(context: Context, file: String, width: Int): Bitmap? {
        val vector = file.endsWith(".svg")
        val key = if (vector) "$file:$width" else file
        images.get(key)?.let { return it }
        val bitmap = read(context, "images/$file") { input ->
            if (vector) {
                val svg = SVG.getFromInputStream(input)
                val ratio = svg.documentAspectRatio.takeIf { it > 0f } ?: 1f
                val height = (width / ratio).roundToInt().coerceIn(1, 1024)
                val result = createBitmap(width, height)
                svg.documentWidth = width.toFloat()
                svg.documentHeight = height.toFloat()
                svg.renderToCanvas(Canvas(result))
                result
            } else BitmapFactory.decodeStream(input)
        } ?: return null
        if (bitmap.allocationByteCount <= images.maxSize()) images.put(key, bitmap)
        return bitmap
    }
}

@Composable
internal fun launcherIllustration(file: String?, width: Int = 432): Bitmap? {
    if (file == null) return null
    val context = LocalContext.current.applicationContext
    return key(file, width) {
        val bitmap by produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) { FactoryArt.bitmap(context, file, width) }
        }
        bitmap
    }
}

@Composable
internal fun Illustration(file: String?, modifier: Modifier, width: Int = 432, fallback: @Composable () -> Unit) {
    val bitmap = launcherIllustration(file, width)
    if (bitmap != null) Image(bitmap.asImageBitmap(), null, modifier, contentScale = ContentScale.FillBounds)
    else fallback()
}

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun MotionIllustration(name: String, modifier: Modifier, fallback: @Composable () -> Unit) {
    fallback()
}
