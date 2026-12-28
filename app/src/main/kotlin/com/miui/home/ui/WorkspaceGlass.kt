package com.miui.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.material.GlassStyle

internal val sceneBlurSupported get() = false

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun Modifier.sceneSource(enabled: Boolean, reduced: () -> Boolean): Modifier = this

internal enum class SceneFilter(val linear: Int, val lab: Int) {
    Recents(0x6B6B6B, 0x1AB300),
    Folder(0x828282, 0x1ACC00),
    Workbench(0x828282, 0x1ACC00),
}

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun SceneBlurLayer(
    modifier: Modifier,
    amount: () -> Float,
    style: SceneFilter = SceneFilter.Recents,
    unit: Float = 1f,
    onFailure: () -> Unit,
) = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun WorkspaceGlassLayer(
    modifier: Modifier,
    radius: Dp,
    token: GlassStyle,
    fallback: @Composable () -> Unit,
) {
    fallback()
}

// Blend mode ids are part of the MIUI View contract (including Lab mode 106).
internal enum class ClassicBlur(val blur: Dp, val light: List<Pair<Int, Int>>, val dark: List<Pair<Int, Int>>) {
    Folder(50.dp,
        listOf(0xE6747474.toInt() to 15, 0x99525252.toInt() to 18, 0x33D1D1D1 to 3),
        listOf(0x66777777 to 19, 0x33747474 to 15, 0x33000000 to 3)),
    Indicator(18.dp,
        listOf(0x80666666.toInt() to 15, 0x26F1F1F1 to 18, 0x1AD1D1D1 to 3),
        listOf(0x1A666666 to 19, 0x33585858 to 12, 0x33585858 to 16)),
    Widget(8.dp,
        listOf(0xFFADADAD.toInt() to 100, 0xFFEBFF00.toInt() to 106),
        listOf(0x80474747.toInt() to 100, 0xFF336B00.toInt() to 106, 0x663D3D3D to 3)),
}

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun ClassicBlurLayer(
    modifier: Modifier,
    radius: Dp,
    token: ClassicBlur,
    dark: Boolean,
    fallback: @Composable () -> Unit,
) {
    fallback()
}
