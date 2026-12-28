package com.miui.home.ui

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import kotlin.math.roundToInt

@Composable
@Suppress("UNUSED_PARAMETER")
fun WallpaperBlurLayer(blur: Dp, corner: Dp, modifier: Modifier) = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
fun WallpaperBlurLayer(corner: Dp, modifier: Modifier, radiusDp: () -> Float) = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun WallpaperSample(source: LayerBackdrop, radiusDp: () -> Float, underlay: () -> Boolean, zoom: () -> Float) = Unit

/** A bounded low-memory sample for settings previews. */
@Composable
internal fun wallpaperImage(): ImageBitmap? {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(WallpaperManager::class.java) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(manager) {
        val listener = WallpaperManager.OnColorsChangedListener { _, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) revision++
        }
        manager.addOnColorsChangedListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        onDispose { manager.removeOnColorsChangedListener(listener) }
    }
    val image by produceState<ImageBitmap?>(null, context, revision) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (manager.wallpaperInfo != null) return@runCatching null
                if (context.checkSelfPermission(android.Manifest.permission.MANAGE_EXTERNAL_STORAGE) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED &&
                    context.checkSelfPermission("android.permission.READ_WALLPAPER_INTERNAL") !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) return@runCatching null
                // Standalone has neither system permission and renders without wallpaper reads.
                @android.annotation.SuppressLint("MissingPermission")
                val wallpaper = manager.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)
                wallpaper?.use { file ->
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)
                    if (options.outHeight < 1 || options.outWidth < 1) return@use null
                    options.inJustDecodeBounds = false
                    options.inPreferredConfig = Bitmap.Config.RGB_565
                    options.inSampleSize = 1
                    while (maxOf(options.outHeight, options.outWidth) / options.inSampleSize > 720) {
                        options.inSampleSize *= 2
                    }
                    BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    return image
}

internal fun DrawScope.drawWallpaper(image: ImageBitmap) {
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val width = (image.width * scale).roundToInt()
    val height = (image.height * scale).roundToInt()
    val offset = IntOffset(((size.width - width) / 2).roundToInt(), ((size.height - height) / 2).roundToInt())
    drawImage(image, dstOffset = offset, dstSize = IntSize(width, height))
}
