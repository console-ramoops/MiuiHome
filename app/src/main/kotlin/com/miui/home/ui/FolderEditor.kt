package com.miui.home.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import com.miui.home.R
import com.miui.home.model.*
import com.miui.home.widget.WidgetMaterial
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun FolderEditor(
    ui: Interactions, item: Item, catalog: Catalog,
    showPage: (Long) -> Unit = { ui.home.openPage.value = it },
) {
    val state = ui.launcherState
    val initial = FolderStyle.from(item.type)
    val tablet = ui.tablet
    val options = remember(state.workspace.grid, item.inDock, initial, tablet) {
        if (item.inDock) listOf(initial) else FolderStyle.choices(tablet).filter { it.fits(state.workspace.grid, tablet) }
    }
    val initialName = itemTitle(item)
    val editor = rememberTextFieldState(initialName)
    val originalPrediction = state.preferences[predictionKey(item.id)] == "1"
    var prediction by remember(item.id) { mutableStateOf(originalPrediction) }
    var selected by remember(item.id) { mutableStateOf(initial) }
    var visible by remember(item.id) { mutableStateOf(true) }
    val focus = LocalFocusManager.current
    val colors = MiuixTheme.colorScheme
    val viewport = ui.geometry
    val density = launcherDensity()
    val members = rememberVisibleChildren(state, catalog, item.id)
    val scroll = rememberScrollState()
    fun finish(save: Boolean) {
        if (!visible) return
        visible = false
        focus.clearFocus()
        if (!save) return
        val name = editor.text.toString().trim()
        val style = selected
        val predict = prediction && style != FolderStyle.Small
        val apps = LAPTOP_APPS
        ui.home.edit(onSaved = { saved ->
            val layout = if (ui.desktop != null) saved.savedLayouts[apps] else saved.workspace
            val folder = layout?.items?.firstOrNull { it.id == item.id && it.onDesktop && it.type == style.type }
            if (folder != null && saved.mode == state.mode && style != initial && folder.cell.screen != item.cell.screen) {
                showPage(folder.cell.screen)
            }
        }) { current ->
            var layout = if (ui.desktop != null) current.savedLayouts[apps] ?: return@edit current else current.workspace
            val original = layout.items.firstOrNull { it.id == item.id && it.isFolder }
            if (current.locked || original == null || current.mode != state.mode) return@edit current
            if (name.isNotEmpty() && name != initialName) layout = layout.rename(item.id, name)
            if (style != initial) layout = layout.convertFolder(item.id, style, tablet)
            val preferences = if (predict == originalPrediction) current.preferences
                else current.preferences + (predictionKey(item.id) to if (predict) "1" else "0")
            if (ui.desktop == null) current.copy(workspace = layout, preferences = preferences)
            else current.copy(savedLayouts = current.savedLayouts + (apps to layout), preferences = preferences)
        }
    }
    val title = stringResource(R.string.edit_folder)
    val dismissed = { if (ui.customize?.id == item.id) ui.customize = null }
    val header: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().padding(top = if (tablet) 8.dp else 6.dp, bottom = 12.dp).height(56.dp)) {
            Icon(MiuixIcons.Symbol.Close1.toImageVector(), stringResource(R.string.cancel),
                Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(42.dp)
                    .pressScale { finish(false) }.padding(7.dp), tint = colors.onSurface)
            Text(title, modifier = Modifier.align(Alignment.Center), fontSize = 20.sp,
                fontWeight = FontWeight.Medium, color = colors.onSurface)
            Icon(MiuixIcons.Symbol.Ok.toImageVector(), stringResource(R.string.confirm),
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(42.dp)
                    .pressScale { finish(true) }.padding(7.dp), tint = colors.onSurface)
        }
    }
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.padding(horizontal = 12.dp)) {
            BasicTextField(
                state = editor,
                modifier = Modifier.fillMaxWidth().heightIn(min = 55.dp).onFocusChanged { focused ->
                    if (focused.isFocused && editor.text.toString() == initialName) {
                        editor.edit { selection = TextRange(0, length) }
                    }
                }.background(colors.onSurface.copy(.06f), RoundedRectangle(15.dp)).padding(horizontal = 16.dp),
                decorator = { content -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) { content() } },
                inputTransformation = InputTransformation.maxLengthTrim(80),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { focus.clearFocus() },
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(fontSize = 16.sp, color = colors.onSurfaceVariantActions),
            )
            Spacer(Modifier.height(12.dp))
            val aspect = if (tablet) 17f / 12 else 46f / 27
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedRectangle(16.dp)),
                contentAlignment = Alignment.Center) {
                FolderPickerWallpaper()
                val unit = minOf(160.dp, maxWidth * (160f / 368f))
                Crossfade(selected, animationSpec = tween(180), label = "Folder size") { style ->
                    val width = when (style) {
                        FolderStyle.Small -> unit * .4875f
                        FolderStyle.Tall -> unit * .425f
                        FolderStyle.Ten, FolderStyle.Eighteen -> unit * 2.15f
                        FolderStyle.TabletTen, FolderStyle.TabletEighteen -> unit * (295f / 160f)
                        else -> unit
                    }
                    val previewHeight = when (style) {
                        FolderStyle.Small -> width
                        FolderStyle.Wide -> unit * .375f
                        FolderStyle.TabletTen, FolderStyle.TabletEighteen -> unit * .82f
                        else -> unit
                    }
                    val preview = item.copy(type = style.type, spanX = style.columnsOnGrid(tablet), spanY = style.rowsOnGrid(tablet))
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalWorkspaceMaterial provides WidgetMaterial.Off) {
                            FolderIcon(preview, members, catalog, width, previewHeight, viewport, prediction = prediction) {}
                        }
                    }
                }
            }
            if (item.onDesktop) {
                Box(Modifier.fillMaxWidth().heightIn(min = 35.dp).padding(start = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(stringResource(R.string.folder_size), fontSize = 14.sp, color = colors.onSurfaceVariantActions)
                }
                val start = if (initial.columnsOnGrid(tablet) * initial.rowsOnGrid(tablet) <= 2) 0 else options.indexOf(initial)
                val list = rememberLazyListState(start.coerceAtLeast(0))
                GlassCard(Modifier.fillMaxWidth()) {
                    LazyRow(Modifier.fillMaxWidth(), state = list,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 18.dp)) {
                        items(options, key = { it.type }) { style ->
                            FolderSizeOption(style, tablet, selected == style) {
                                focus.clearFocus()
                                selected = style
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth().height(if (tablet) 54.dp else 56.dp)) {
                    val enabled = selected != FolderStyle.Small
                    SwitchPreference(
                        title = stringResource(R.string.predict_frequent),
                        checked = enabled && prediction,
                        enabled = enabled,
                        onCheckedChange = { prediction = it },
                    )
                }
            }
            if (!tablet) Spacer(Modifier.height(24.dp))
        }
    }
    if (tablet) {
        // The popup is hosted by the root scaffold at display density. Its
        // content uses the same calibrated dp as the launcher grid.
        val ratio = density.density / viewport.density
        GlassDialog(
            show = visible, onDismissRequest = { finish(false) }, onDismissFinished = dismissed,
            backdrop = null, largeScreen = true, enableWindowDim = false, defaultWindowInsetsPadding = false,
            maxWidth = 392.dp * ratio, insideMargin = DpSize(0.dp, 0.dp),
            outsideMargin = DpSize(12.dp, (viewport.status / viewport.density).dp),
            cornerRadius = 36.dp * ratio, containerColor = colors.background.copy(alpha = .84f),
        ) {
            CompositionLocalProvider(LocalDensity provides density) {
                Column(Modifier.fillMaxWidth().imePadding()) {
                    header()
                    controls(Modifier.fillMaxWidth().verticalScroll(scroll))
                }
            }
        }
    } else {
        GlassBottomSheet(
            show = visible, backdrop = null, progressiveBlur = false, enableWindowDim = false,
            cornerRadius = (36f * density.density / viewport.density).dp,
            containerColor = colors.background.copy(alpha = .91f),
            insideMargin = DpSize(0.dp, 0.dp), scrollOffset = { scroll.value.toFloat() },
            onDismissRequest = { finish(false) }, onDismissFinished = dismissed,
        ) {
            CompositionLocalProvider(LocalDensity provides density) {
                val height = (viewport.size.height / density.density).dp
                Column(Modifier.fillMaxWidth().height((height - 100.dp).coerceAtLeast(160.dp)).imePadding()) {
                    header()
                    controls(Modifier.fillMaxWidth().verticalScroll(scroll).navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun FolderPickerWallpaper() {
    val dark = isSystemInDarkTheme()
    val file = if (dark) "ic_folder_picker_wallpaper_dark.webp" else "ic_folder_picker_wallpaper_light.webp"
    val bitmap = launcherIllustration("3.0x/$file")
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else {
        Spacer(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.linearGradient(listOf(Color(0xFF9CB9EF), Color(0xFF9688F0)),
                end = Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(0xFFFCDEF5), Color.Transparent),
                center = Offset(size.width * .35f, size.height), radius = size.width * .61f))
            if (dark) drawRect(Color.Black.copy(alpha = .55f))
        })
    }
}

@Composable
private fun FolderSizeOption(style: FolderStyle, tablet: Boolean, checked: Boolean, select: () -> Unit) {
    val label = stringResource(when (style) {
        FolderStyle.Small -> R.string.small_folder
        FolderStyle.Wide -> R.string.wide_folder
        FolderStyle.Tall -> R.string.tall_folder
        FolderStyle.Large -> R.string.large_folder
        FolderStyle.Dense -> R.string.dense_folder
        FolderStyle.Ten -> R.string.folder_10
        FolderStyle.Eighteen -> R.string.folder_18
        FolderStyle.TabletTen -> R.string.folder_tablet_10
        FolderStyle.TabletEighteen -> R.string.folder_tablet_18
    })
    val file = when (style) {
        FolderStyle.Small -> if (tablet) "ic_pad_folder_select_border_bg" else "ic_default_folder_select_border_bg"
        FolderStyle.Wide -> "ic_folder_select_2x1_border"
        FolderStyle.Tall -> "ic_folder_select_1x2_border"
        FolderStyle.Large -> "ic_folder_select_2x2_4_border"
        FolderStyle.Dense -> "ic_folder_select_2x2_9_border"
        FolderStyle.Ten, FolderStyle.TabletTen -> "ic_folder_select_2x4_10_border"
        FolderStyle.Eighteen, FolderStyle.TabletEighteen -> "ic_folder_select_2x4_18_border"
    }
    val side = when (style) {
        FolderStyle.Small, FolderStyle.Eighteen, FolderStyle.TabletEighteen -> 7.dp
        FolderStyle.Wide, FolderStyle.Tall -> 15.dp
        FolderStyle.Large -> 23.dp
        FolderStyle.Dense -> 15.dp
        FolderStyle.Ten, FolderStyle.TabletTen -> 11.dp
    }
    val gap = side * .21f
    val shape = RoundedRectangle(14.dp)
    val stroke = if (checked) MiuixTheme.colorScheme.primary else Color.Transparent
    Box(Modifier.size(112.dp, 102.dp)
        .semantics { contentDescription = label; selected = checked }
        .clickable(role = Role.RadioButton, onClick = select), contentAlignment = Alignment.Center) {
        val suffix = if (isSystemInDarkTheme()) "_dark" else ""
        Box(Modifier.size(if (tablet) 100.dp else 102.dp, 102.dp).border(2.5.dp, stroke, shape).clip(shape),
            contentAlignment = Alignment.Center) {
            Illustration("$file$suffix.svg", Modifier.size(if (tablet) 88.dp else 90.dp), 288) {
                val count = if (tablet && style == FolderStyle.Small) 4 else style.columns
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(if (style == FolderStyle.Small) count else style.rows) {
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            repeat(count) {
                                Spacer(Modifier.size(side).background(MiuixTheme.colorScheme.onSurfaceVariantActions.copy(.25f),
                                    RoundedRectangle(side * .24f)))
                            }
                        }
                    }
                }
            }
        }
    }
}
