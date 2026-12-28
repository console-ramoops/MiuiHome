package com.miui.home.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp

/** The icon fill and the compositor snapshot use the same antialiased outline.
 * Badges and labels are separate layers and never contribute to the light mask.
 */
internal const val ICON_BLOOM_RADIUS = 16f / 67f

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun IconImage(bitmap: Bitmap, radius: Dp, modifier: Modifier, bloom: Boolean) {
    Spacer(modifier.drawWithCache {
        val corner = minOf(radius.toPx(), size.minDimension * .5f)
        val outline = continuousPath(size, corner).asAndroidPath()
        val fill = iconPaint(bitmap, size)
        onDrawBehind {
            drawIntoCanvas { it.nativeCanvas.drawPath(outline, fill) }
        }
    })
}

@Suppress("UNUSED_PARAMETER")
internal fun surfaceIcon(bitmap: Bitmap, side: Int, bloom: Boolean): Bitmap {
    val size = Size(side.toFloat(), side.toFloat())
    val radius = size.width * ICON_BLOOM_RADIUS
    val picture = Picture()
    val canvas = picture.beginRecording(side, side)
    canvas.drawPath(continuousPath(size, radius).asAndroidPath(), iconPaint(bitmap, size))
    picture.endRecording()
    return Bitmap.createBitmap(picture, side, side, Bitmap.Config.HARDWARE)
}

private fun iconPaint(bitmap: Bitmap, size: Size): Paint {
    val image = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        setLocalMatrix(Matrix().apply { setScale(size.width / bitmap.width, size.height / bitmap.height) })
    }
    return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = image }
}

@Suppress("UNUSED_PARAMETER")
internal fun widgetBloom(width: Int, height: Int, radius: Float, token: FloatArray): RenderEffect? = null
