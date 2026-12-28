package com.miui.home.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import com.miui.home.R
import com.miui.home.home
import com.miui.home.model.HomeState
import com.miui.home.model.Preference
import com.miui.home.ui.Illustration
import com.miui.home.ui.drawContinuousRect
import com.miui.home.ui.settingLabel
import com.miui.home.ui.wallpaperImage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.preference.SliderPreference

@Composable
internal fun SettingsScreen.DrawerAppearance(state: HomeState, modifier: Modifier, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(state.get(Preference.DRAWER_COLOR)) }
    var opacity by rememberSaveable {
        mutableFloatStateOf(state.get(Preference.DRAWER_ALPHA).toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f)
    }
    val image = wallpaperImage()
    val colors = MiuixTheme.colorScheme
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = 610.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(top = 4.dp, start = 12.dp, end = 12.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(164.dp).aspectRatio(.49f).clip(RoundedRectangle(18.dp))) {
                DrawerSample(selected, image, true, opacity)
            }
            Spacer(Modifier.height(20.dp))
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp).fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (mode in listOf("light", "dark", "system")) {
                        val checked = mode == selected
                        Column(Modifier.weight(1f).selectable(checked, role = Role.RadioButton, onClick = { selected = mode }),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            val shape = RoundedRectangle(14.dp)
                            Box(Modifier.fillMaxWidth().height(60.dp)
                                .border(2.5.dp, if (checked) colors.primary else Color.Transparent, shape)
                                .padding(6.dp).clip(RoundedRectangle(9.dp)).border(.75.dp,
                                    colors.onSurface.copy(.07f), RoundedRectangle(9.dp))) {
                                DrawerSample(mode, image, false)
                            }
                            Text(settingLabel(Preference.DRAWER_COLOR, mode),
                                Modifier.padding(top = 8.dp), fontSize = 16.sp,
                                color = if (checked) colors.primary else colors.onSurface)
                        }
                    }
                }
            }
            if (selected != "system") {
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    SliderPreference(title = stringResource(R.string.drawer_transparency),
                        value = 1f - opacity, onValueChange = { opacity = 1f - it })
                }
            }
        }
        GlassDialogButton(onClick = {
            val picked = selected
            val alpha = opacity
            home.edit { current ->
                current.copy(preferences = current.preferences + mapOf(
                    Preference.DRAWER_COLOR to picked,
                    Preference.DRAWER_ALPHA to alpha.toString(),
                ))
            }
            close()
        }, modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 30.dp, vertical = 12.dp),
            role = GlassDialogButtonRole.Primary) { Text(stringResource(R.string.apply)) }
    }
}

private val sampleColors = listOf(
    0xFF3DCB42, 0xFFF4F4F4, 0xFFBF61DE, 0xFFFF922E,
    0xFFFFFFFF, 0xFF49C58A, 0xFFFFC221, 0xFF128DFF,
    0xFF0B9BFF, 0xFFFF414C, 0xFF242426, 0xFFFFFFFF,
)

@Composable
private fun DrawerSample(mode: String, image: ImageBitmap?, large: Boolean, opacity: Float = 1f) {
    val tint = when (mode) {
        "light" -> Color.White
        "dark" -> Color.Black
        else -> Color(0xFF9296B8)
    }
    Box(Modifier.fillMaxSize().background(tint)) {
        if (image != null && (mode == "system" || large)) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (mode != "system") Spacer(Modifier.fillMaxSize().background(tint.copy(alpha = opacity)))
        if (large) Illustration("uimode_drawer_icon.webp",
            Modifier.fillMaxWidth().padding(top = 20.dp).aspectRatio(660f / 528f)) {
            Canvas(Modifier.fillMaxSize()) {
                val unit = size.width / 164f
                val side = unit * 27f
                sampleColors.forEachIndexed { i, rgb ->
                    val corner = Offset((14f + i % 4 * 36.3f) * unit, (28f + i / 4 * 44f) * unit)
                    drawContinuousRect(Color(rgb), corner, Size(side, side), side * .24f)
                }
            }
        }
    }
}
