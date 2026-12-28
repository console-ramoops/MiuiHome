package com.miui.home.ui

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousCapsule
import com.miui.home.R
import com.miui.home.model.DrawerCategory
import com.miui.home.settings.AllAppsSettingsActivity
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.toImageVector
import kotlin.math.hypot
import kotlin.math.max

private val filterTints = listOf(
    Color.Transparent, Color(0xFFF94D4D), Color(0xFFFFCB18), Color(0xFF3BC47F),
    Color(0xFF5594F0), Color(0xFF9B62E9), Color(0xFF505050),
)

@Composable
internal fun DrawerTabs(
    categories: List<DrawerCategory>, pager: PagerState, ink: Color, openSettings: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tabs = rememberLazyListState()
    val active = pager.currentPage
    LaunchedEffect(active, categories) {
        if (active == 0) tabs.animateScrollToItem(0)
        else {
            val info = tabs.layoutInfo
            val tab = info.visibleItemsInfo.firstOrNull { it.index == active }
            val width = tab?.size ?: 0
            tabs.animateScrollToItem(active, -(info.viewportSize.width - width).coerceAtLeast(0) / 2)
        }
    }
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), state = tabs, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(categories.size + 1) { index ->
                val checked = index == active
                val label = if (index == 0) stringResource(R.string.all) else categories[index - 1].title
                val selection by animateFloatAsState(if (checked) 1f else 0f, spring(.92f, 480f), label = "Active tab")
                Glass(Modifier.height(40.dp).selectable(checked, role = Role.Tab, onClick = {
                    scope.launch { pager.animateScrollToPage(index, animationSpec = spring(.9f, 375f)) }
                }), 20.dp, ContinuousCapsule, opacity = .13f) {
                    Spacer(Modifier.matchParentSize().graphicsLayer { alpha = selection }.background(Color(0xFF0087FF)))
                    Text(label, Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        color = if (checked) Color.White else ink.copy(.83f))
                }
            }
        }
        if (openSettings) {
            Spacer(Modifier.width(12.dp))
            Glass(Modifier.size(40.dp).pressScale {
                context.startActivity(Intent(context, AllAppsSettingsActivity::class.java)
                    .putExtra("is_drawer_setting", true))
            }, 20.dp, ContinuousCapsule, opacity = .14f) {
                Icon(MiuixIcons.Symbol.Settings.toImageVector(), stringResource(R.string.drawer_settings_action),
                    Modifier.align(Alignment.Center).size(22.dp), tint = ink)
            }
        }
    }
}

@Composable
internal fun DrawerSearch(
    field: TextFieldState, focus: FocusRequester, ink: Color, modifier: Modifier,
    focused: () -> Unit, laptop: Boolean = false, submit: () -> Unit,
) {
    val hint = stringResource(R.string.drawer_local_search)
    val input: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { focus.requestFocus() }
            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (laptop) 8.dp else 7.dp)) {
            if (laptop) {
                val icon = launcherIllustration("icon_search_blue.webp")
                val tint = ink.copy(alpha = .5f)
                if (icon == null) Icon(MiuixIcons.Symbol.Search.toImageVector(), null, Modifier.size(24.dp), tint = tint)
                else Icon(icon.asImageBitmap(), null, Modifier.size(24.dp), tint = tint)
            } else Icon(MiuixIcons.Symbol.Search.toImageVector(), null, Modifier.size(20.dp), tint = ink)
            BasicTextField(field, Modifier.weight(1f).focusRequester(focus).onFocusChanged { if (it.isFocused) focused() },
                lineLimits = TextFieldLineLimits.SingleLine, textStyle = TextStyle(fontSize = 16.sp, color = ink),
                cursorBrush = SolidColor(ink), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { submit() }, decorator = { content ->
                    Box {
                        if (field.text.isEmpty()) Text(hint, fontSize = 16.sp, color = ink.copy(if (laptop) .30f else .88f))
                        content()
                    }
                })
            if (field.text.isNotEmpty()) Icon(MiuixIcons.Symbol.Close1.toImageVector(),
                stringResource(R.string.drawer_search_clear), Modifier.size(21.dp).clickable { field.clearText() }, tint = ink)
        }
    }
    if (laptop) {
        Box(modifier.height(44.dp).background(ink.copy(.12f), ContinuousCapsule)) { input() }
    } else Glass(modifier.height(44.dp), radius = 22.dp, shape = ContinuousCapsule, opacity = .14f) {
        input()
    }
}

@Composable
internal fun DrawerFilters(
    selected: Int, ink: Color, onSelect: (Int, Offset) -> Unit, search: () -> Unit,
) {
    val names = listOf(R.string.all, R.string.drawer_red, R.string.drawer_yellow, R.string.drawer_green,
        R.string.drawer_blue, R.string.drawer_purple, R.string.drawer_black)
    val scroll = rememberLazyListState()
    LaunchedEffect(selected) {
        if (selected > 0) {
            val half = scroll.layoutInfo.viewportSize.width / 2
            val step = scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
            scroll.animateScrollToItem(selected, step / 2 - half)
        }
    }
    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Glass(Modifier.weight(1f).fillMaxHeight(), 22.dp, ContinuousCapsule, .13f) {
            LazyRow(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                items(filterTints.size) { index ->
                    val chosen = selected == index
                    val label = stringResource(names[index])
                    var center by remember { mutableStateOf(Offset.Zero) }
                    Box(Modifier.width(48.dp).fillMaxHeight().onGloballyPositioned { center = it.boundsInRoot().center }
                        .semantics { contentDescription = label }
                        .selectable(chosen, role = Role.RadioButton, onClick = { onSelect(if (chosen) 0 else index, center) }),
                        contentAlignment = Alignment.Center) {
                        val amount by animateFloatAsState(if (chosen) 1f else 0f, spring(.85f, 500f), label = "Filter")
                        Canvas(Modifier.size(32.dp)) {
                            drawCircle(Color.White.copy(.93f * amount), radius = size.width / 2f * amount)
                            if (index == 0) {
                                for (i in 0 until 6) {
                                    drawCircle(filterTints[i + 1], 1.5.dp.toPx(), Offset(
                                        size.width / 2 + (i % 3 - 1) * 5.dp.toPx(),
                                        size.height / 2 + (i / 3 - .5f) * 5.dp.toPx()))
                                }
                            } else drawCircle(filterTints[index], 3.dp.toPx())
                        }
                    }
                }
            }
        }
        Glass(Modifier.size(44.dp).pressScale(search), 22.dp, ContinuousCapsule, .14f) {
            Icon(MiuixIcons.Symbol.Search.toImageVector(), stringResource(R.string.search),
                Modifier.align(Alignment.Center).size(21.dp), tint = ink)
        }
    }
}

internal fun Modifier.revealFrom(point: Offset, fraction: () -> Float): Modifier = drawWithContent {
    val amount = fraction()
    if (amount >= 1f) {
        drawContent()
    } else if (amount > 0f) {
        val radius = hypot(max(point.x, size.width - point.x), max(point.y, size.height - point.y)) * amount
        val shape = Path().apply { addOval(Rect(point, radius)) }
        clipPath(shape) { this@drawWithContent.drawContent() }
    }
}
