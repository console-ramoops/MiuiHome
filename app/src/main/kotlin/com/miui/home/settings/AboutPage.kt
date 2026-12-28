package com.miui.home.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miui.home.BuildConfig
import com.miui.home.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.VerticalScrollBar
import top.yukonga.miuix.kmp.basic.rememberScrollBarAdapter
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private const val REPOSITORY = "https://github.com/NEORUAA/OpenMiuiHome"

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun AboutPage(tablet: Boolean, back: () -> Unit, open: (String) -> Unit) {
    var license by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    if (license) {
        BackHandler { license = false }
        LicensePage(tablet) { license = false }
        return
    }
    val colors = MiuixTheme.colorScheme
    val scroll = MiuixScrollBehavior(canScroll = { false })
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val side = if (tablet) with(density) { settingsExtraPadding(window.width.toDp(), window.height.toDp()) } else 0.dp
    val name = stringResource(R.string.project_name)
    val version = stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
    var headerHeight by remember { mutableIntStateOf(0) }
    val gap = 218.dp
    val gapPx = with(density) { gap.roundToPx() }
    val progress: () -> Float = remember(list, gapPx) {
        {
            when {
                list.firstVisibleItemIndex > 0 -> 1f
                headerHeight == 0 -> 0f
                else -> (list.firstVisibleItemScrollOffset.toFloat() / (headerHeight + gapPx)).coerceIn(0f, 1f)
            }
        }
    }
    Scaffold(topBar = {
        GlassTopAppBar(
            title = stringResource(R.string.about),
            titleAlpha = progress,
            backdrop = null,
            isContentScrolled = list.canScrollBackward,
            expandable = false,
            progressiveBlur = false,
            scrollBehavior = scroll,
            navigationIcon = {
                GlassIconButton(onClick = back) {
                    Icon(rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward), stringResource(R.string.back),
                        Modifier.size(28.dp).graphicsLayer { scaleX = if (rtl) -1f else 1f }, tint = colors.onSurface)
                }
            },
        )
    }) { insets ->
        val safeWidth = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        val padding = PaddingValues(start = side, end = side, top = insets.calculateTopPadding(),
            bottom = insets.calculateBottomPadding())
        Box(Modifier.fillMaxSize()) {
            AboutBackground(progress)
            Column(Modifier.fillMaxWidth().then(safeWidth).clearAndSetSemantics {}
                .padding(top = insets.calculateTopPadding() + 92.dp, start = 12.dp, end = 12.dp)
                .onSizeChanged { headerHeight = it.height }, horizontalAlignment = Alignment.CenterHorizontally) {
                val context = LocalContext.current
                Box(Modifier.size(88.dp).recede(progress, .35f), contentAlignment = Alignment.Center) {
                    Image(painterResource(context.applicationInfo.icon), null, Modifier.size(80.dp))
                }
                Text(name, Modifier.padding(top = 12.dp, bottom = 5.dp).recede(progress, .20f),
                    textAlign = TextAlign.Center, fontSize = 35.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                Text(version, Modifier.recede(progress, .05f), textAlign = TextAlign.Center,
                    fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
            }
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().then(safeWidth).overScrollVertical().nestedScroll(scroll.nestedScrollConnection),
                overscrollEffect = null,
                contentPadding = padding,
            ) {
                item {
                    Spacer(Modifier.fillMaxWidth().height(with(density) { headerHeight.toDp() } + gap)
                        .semantics { contentDescription = "$name, $version" })
                }
                item {
                    Column(Modifier.fillParentMaxHeight().fillMaxWidth()) {
                        SmallTitle(stringResource(R.string.about))
                        GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            ArrowPreference(title = stringResource(R.string.about_source),
                                summary = "NEORUAA/OpenMiuiHome", onClick = { open(REPOSITORY) })
                            ArrowPreference(title = stringResource(R.string.about_licenses),
                                summary = stringResource(R.string.about_license_name), onClick = { license = true })
                            ArrowPreference(title = stringResource(R.string.about_update),
                                summary = stringResource(R.string.about_update_summary),
                                onClick = { open("$REPOSITORY/releases/tag/prerelease") })
                        }
                    }
                }
            }
            VerticalScrollBar(
                adapter = rememberScrollBarAdapter(list),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().then(safeWidth),
                trackPadding = padding,
            )
        }
    }
}

private fun Modifier.recede(progress: () -> Float, start: Float) = graphicsLayer {
    val amount = ((progress() - start) / .15f).coerceIn(0f, 1f)
    alpha = 1f - amount
    scaleX = 1f - amount * .05f
    scaleY = scaleX
}

@Composable
private fun LicensePage(tablet: Boolean, back: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(emptyList<String>(), assets) {
        value = withContext(Dispatchers.IO) {
            assets.open("LICENSE").bufferedReader().use { it.readText() }.trim().split(Regex("\\n\\s*\\n"))
        }
    }
    SettingsScaffold(stringResource(R.string.about_licenses), back, tablet = tablet, wideMargins = true) {
        items(paragraphs.size) { index ->
            SelectionContainer {
                Text(paragraphs[index].trimIndent(), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 7.dp),
                    fontSize = 15.sp, lineHeight = 22.sp, color = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun AboutBackground(progress: () -> Float) {
    val dark = isSystemInDarkTheme()
    val brush = remember(dark) {
        if (dark) Brush.verticalGradient(listOf(Color(0xD8121F5E), Color(0x90211A42), Color.Transparent))
        else Brush.verticalGradient(listOf(Color(0xD8A3C4FF), Color(0x90D6CFFF), Color.Transparent))
    }
    Spacer(Modifier.fillMaxSize().graphicsLayer {
        alpha = (1f - progress()).coerceIn(0f, 1f)
    }.background(brush))
}
