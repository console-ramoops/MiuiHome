package com.miui.home.ui

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.shapes.RoundedRectangle
import com.miui.home.home
import com.miui.home.widget.WidgetMaterial
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.material.GlassEdge
import top.yukonga.miuix.kmp.material.GlassStyle
import top.yukonga.miuix.kmp.material.GlassStyles
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

internal val LocalGlassBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalWorkspaceMaterial = staticCompositionLocalOf { WidgetMaterial.Off }
internal val LocalPanelBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalHomeInk = staticCompositionLocalOf { Color.White }

private fun WallpaperManager.usesDarkText(): Boolean = runCatching {
    val hints = getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.colorHints ?: 0
    hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
}.getOrDefault(false)

@Composable
fun HomeTheme(wallpaper: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val manager = remember { context.getSystemService<WallpaperManager>()!! }
    val dark = isSystemInDarkTheme()
    var systemDarkText by remember(wallpaper, dark) {
        mutableStateOf(if (wallpaper) manager.usesDarkText() else !dark)
    }
    if (wallpaper) {
        DisposableEffect(manager) {
            val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
                if (which and WallpaperManager.FLAG_SYSTEM != 0 && colors != null) {
                    systemDarkText = colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
                }
            }
            manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
            onDispose { manager.removeOnColorsChangedListener(listener) }
        }
    }
    val contrast = if (wallpaper) context.home.wallpaperPalette.colors.collectAsStateWithLifecycle().value else null
    val darkText = contrast?.darkText ?: systemDarkText
    val status = contrast?.statusBar(LocalConfiguration.current, darkText) ?: darkText
    SystemBarColor(context, darkText, status)
    val palette = remember(dark) { if (dark) darkColorScheme() else lightColorScheme() }
    MiuixTheme(colors = palette) {
        CompositionLocalProvider(LocalHomeInk provides if (darkText) Color.Black else Color.White) {
            if (wallpaper) {
                CompositionLocalProvider(
                    LocalPanelBackdrop provides null,
                    LocalGlassBackdrop provides null,
                    LocalWorkspaceMaterial provides WidgetMaterial.Off,
                ) {
                    content()
                }
            } else content()
        }
    }
}

/** AndroidX otherwise draws a separate contrast protection behind the three buttons. */
internal fun ComponentActivity.enableWallpaperEdges() {
    val transparent = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
    window.isNavigationBarContrastEnforced = false
}

@Composable
fun SystemBarColor(context: Context, darkText: Boolean, darkStatusText: Boolean = darkText) {
    SideEffect {
        val window = (context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = darkStatusText
            isAppearanceLightNavigationBars = darkText
        }
    }
}

/** FolderBlurUtils and LauncherIndicatorState select the same two Medium Thin
 * tokens. Their edge profile and lighting differ from the generic UI presets.
 */
private fun workspaceStyle(high: Boolean): GlassStyle {
    val base = if (high) GlassStyles.CommonMediumThinHigh else GlassStyles.CommonMediumThinLow
    return base.copy(
        blend = base.blend.copy(
            amount = if (high) .20f else .16f,
            saturation = if (high) 1.5f else 1.4f,
            brightness = if (high) .24f else .21f,
            darker = if (high) .10f else .12f,
        ),
        inner = base.inner.copy(
            bottom = 0f, tintStrength = .10f,
            colorMix = if (high) .30f else .20f,
            colorPow = if (high) 1.2f else 1.4f,
        ),
        edge = GlassEdge(width = 36f, pow = 2.2f, thickness = 100f, reflectOffset = 200f),
        light = base.light.copy(
            intensity = if (high) 1.2f else 1.5f,
            oppositeIntensity = if (high) .6f else 1f,
        ),
    )
}

private val thinHigh = workspaceStyle(high = true)
private val thinLow = workspaceStyle(high = false)
private val widgetEdge = GlassEdge(width = 36f, pow = 2.2f, thickness = 80f, reflectOffset = 200f)
internal val widgetLightGlass = GlassStyles.CommonMediumRegularHighLight.copy(edge = widgetEdge)
internal val widgetDarkGlass = GlassStyles.CommonMediumRegularDark.copy(
    edge = widgetEdge,
    blend = GlassStyles.CommonMediumRegularDark.blend.copy(darkerStart = .4f),
)
internal val editButtonGlass = GlassStyles.CommonSmallThin.copy(
    edge = GlassEdge(width = 30f, pow = 2.2f, thickness = 100f, reflectOffset = 200f),
    blur = GlassStyles.CommonMediumThinLow.blur,
)

// SearchBarContainerWidget uses Small Semibold even on dark wallpapers.
internal val searchBarGlass = GlassStyles.CommonSmallSemibold.run {
    copy(
        blend = blend.copy(brightness = .15f, darker = .10f),
        inner = inner.copy(tintStrength = .10f, colorPow = 1f),
        edge = edge.copy(width = 50f),
        reflect = reflect.copy(strength = 1f),
    )
}

// _RecentsGlassWidgetState.build supplies a separate filter. In particular,
// the backdrop saturation and the rim exponent occupy different arguments.
internal val recentsGlass = editButtonGlass.run {
    copy(
        blend = blend.copy(curveA = .42f, curveB = .22f, curveC = .24f, curveD = 0f,
            amount = .24f, saturation = 1.4f, brightness = .28f, darker = .4f, darkerEnd = 1f),
        inner = inner.copy(tintStrength = .1f, colorMix = .3f, colorPow = 1f, colorWhite = .2f),
        edge = edge.copy(thickness = 80f, pow = 1.6f),
        light = light.copy(intensity = 1.6f),
        reflect = reflect.copy(lighten = 1.2f, strength = 1f),
        refract = refract.copy(ior = 4f),
        background = background.copy(saturation = 2.6f),
        blur = blur.copy(small = 120f, big = 120f),
    )
}

@Composable
internal fun WorkspaceGlass(
    modifier: Modifier,
    radius: Dp,
    shape: Shape = RoundedRectangle(radius),
    token: GlassStyle = if (LocalHomeInk.current == Color.Black) thinHigh else thinLow,
    classic: ClassicBlur = ClassicBlur.Folder,
    dark: Boolean = isSystemInDarkTheme(),
    compactFolder: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val tint = when (classic) {
        ClassicBlur.Indicator -> if (dark) Color(0xB31A1A1A) else Color(0xB3EEEEEE)
        else -> when {
            dark -> Color(0xA6161616)
            compactFolder -> Color(0xA6FFFFFF)
            else -> Color(0xA6F3F3F3)
        }
    }
    Box(modifier.background(tint, shape), content = content)
}

@Composable
fun Glass(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    shape: Shape = RoundedRectangle(radius),
    opacity: Float = .32f,
    light: Boolean = LocalHomeInk.current == Color.Black,
    blur: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val popup = opacity > .5f
    val color = if (light) Color.White else Color(0xFF22232A)
    val effectiveAlpha = if (popup) opacity.coerceAtLeast(.92f) else opacity.coerceAtLeast(.32f)
    Box(modifier.clip(shape).background(color.copy(alpha = effectiveAlpha), shape), content = content)
}

@Suppress("UNUSED_PARAMETER")
internal fun androidx.compose.ui.graphics.GraphicsLayerScope.setHomeBlur(radiusDp: Float) {
    renderEffect = null
}

@Suppress("UNUSED_PARAMETER")
fun Modifier.homeBlur(radius: Dp): Modifier = this
