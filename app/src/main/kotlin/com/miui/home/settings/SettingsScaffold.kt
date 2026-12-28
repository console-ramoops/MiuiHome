package com.miui.home.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.miui.home.R
import com.miui.home.ui.LocalPanelBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.VerticalScrollBar
import top.yukonga.miuix.kmp.basic.rememberScrollBarAdapter
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.roundToInt

// ExtraPaddingPolicy.createDefault uses the available window, in launcher dp.
internal fun settingsExtraPadding(width: Dp, height: Dp): Dp {
    if (height <= 550.dp) return 0.dp
    val inset = when {
        width > 800.dp -> 44
        width > 640.dp -> 16
        width > 420.dp -> 8
        else -> 0
    }
    return (inset + (width.value.roundToInt() - 1100).coerceAtLeast(0) / 2).dp
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun SettingsScaffold(
    title: String,
    back: () -> Unit,
    tablet: Boolean = false,
    wideMargins: Boolean = false,
    showBack: Boolean = true,
    expandTitle: Boolean = false,
    dialogs: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState()
    val scroll = MiuixScrollBehavior()
    val colors = MiuixTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val expandable = if (tablet) expandTitle else LocalConfiguration.current.screenWidthDp < 600
    val size = LocalWindowInfo.current.containerSize
    val extra = if (tablet && wideMargins) with(LocalDensity.current) {
        settingsExtraPadding(size.width.toDp(), size.height.toDp())
    } else 0.dp
    val onOverscroll: (Float) -> Unit = remember(scroll.state) { { scroll.state.overscrollOffset = it } }
    CompositionLocalProvider(LocalPanelBackdrop provides null) {
        Scaffold(
            bottomBar = bottomBar,
            topBar = {
                GlassTopAppBar(
                    title = title,
                    contentModifier = Modifier.graphicsLayer {
                        translationY = if (expandable) 12.dp.toPx() * (1f - scroll.state.collapsedFraction) else 0f
                    },
                    expandable = expandable,
                    backdrop = null,
                    progressiveBlur = false,
                    scrollBehavior = scroll,
                    navigationIcon = {
                        if (showBack) GlassIconButton(onClick = back, modifier = Modifier.graphicsLayer {
                            translationY = 2.dp.toPx() - if (expandable) 12.dp.toPx() * (1f - scroll.state.collapsedFraction) else 0f
                        }) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
                                contentDescription = stringResource(R.string.back),
                                modifier = Modifier.size(28.dp).graphicsLayer { scaleX = if (rtl) -1f else 1f },
                                tint = colors.onSurface,
                            )
                        }
                    },
                )
            },
        ) { inner ->
            val density = LocalDensity.current
            val buttons = WindowInsets.navigationBars.getBottom(density) > 24f * density.density
            val padding = PaddingValues(
                start = extra,
                end = extra,
                top = inner.calculateTopPadding() + when {
                    !tablet -> 16.dp
                    expandable -> 23.dp
                    else -> 1.dp
                },
                bottom = inner.calculateBottomPadding() + if (buttons) 40.dp else 14.dp,
            )
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize().overScrollVertical(onOffsetChanged = onOverscroll)
                        .nestedScroll(scroll.nestedScrollConnection),
                    overscrollEffect = null,
                    contentPadding = padding,
                    content = content,
                )
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(list),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = padding,
                )
            }
            dialogs()
        }
    }
}

internal fun LazyListScope.settingsCard(
    title: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    item {
        if (title != null) SmallTitle(stringResource(title))
        Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp), content = content)
    }
}
