package com.miui.home.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import com.kyant.shapes.RoundedRectangle
import com.miui.home.home
import com.miui.home.launcher.Launcher
import com.miui.home.model.Item
import com.miui.home.model.ItemType

private val pixels = Density(1f)

/** Use the configured grid's dp unit even when display zoom is overridden. */
@Composable
internal fun workspaceRadius(item: Item, width: Dp, height: Dp): Dp {
    val large = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val unfolded = large && (LocalContext.current as? Launcher)?.assistant?.overlap == true
    val grid = LocalContext.current.home.state.value?.workspace?.grid
    val unit = launcherDensity().density / LocalDensity.current.density
    return workspaceRadius(item, minOf(width, height).value, unit, grid?.columns == 5, large, unfolded).dp
}

internal fun workspaceRadius(
    item: Item, side: Float, unit: Float, dense: Boolean, large: Boolean, unfolded: Boolean,
): Float {
    if (item.type == ItemType.FOLDER) return side * (16f / 60)
    if (item.isLargeIcon && item.spanX == 1 && item.spanY == 1) return side * (17.87f / 67f)
    if (large && !unfolded) {
        // _getPadRadius requests the dimensions of one cell for every span.
        val span = minOf(item.spanX, item.spanY).coerceAtLeast(1)
        return side * .8f / (span - .2f) * .16f
    }
    val expanded = item.spanX == 2 && item.spanY in 2..3 ||
        item.spanX == 4 && (item.spanY == 2 || item.spanY == 4)
    val radius = when {
        dense && (!item.isFolder || expanded) -> 16f
        unfolded -> if (expanded) 22f else 18f
        expanded -> 24f
        else -> 20f
    }
    return minOf(side * .5f, radius * unit)
}

/** Clip directly now that low-resolution blur layers are disabled. */
internal fun Modifier.smoothMask(shape: Shape): Modifier = clip(shape)

/** Preview canvases are already scaled into their own coordinate system. */
internal fun continuousPath(size: Size, radius: Float): Path {
    if (size.isEmpty()) return Path()
    val shape = if (radius >= size.minDimension / 2f) ContinuousCapsule else RoundedRectangle(radius.coerceAtLeast(0f).dp)
    val outline = shape.createOutline(size, LayoutDirection.Ltr, pixels)
    return if (outline is Outline.Generic) outline.path else Path().apply { addOutline(outline) }
}

internal fun DrawScope.drawContinuousRect(
    color: Color,
    topLeft: Offset = Offset.Zero,
    size: Size = this.size,
    radius: Float,
    style: DrawStyle = Fill,
) {
    translate(topLeft.x, topLeft.y) { drawPath(continuousPath(size, radius), color, style = style) }
}

internal fun Canvas.drawContinuousRect(bounds: RectF, radius: Float, paint: Paint) {
    if (bounds.isEmpty) return
    if (radius <= 0f) return drawRect(bounds, paint)
    val path = continuousPath(Size(bounds.width(), bounds.height()), radius)
    val level = save()
    translate(bounds.left, bounds.top)
    drawPath(path.asAndroidPath(), paint)
    restoreToCount(level)
}
