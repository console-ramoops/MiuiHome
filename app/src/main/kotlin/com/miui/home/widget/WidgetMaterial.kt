package com.miui.home.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Bundle
import android.os.Process
import com.miui.home.HomeApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val BLUR = "background_blur_enable"
private const val STYLE = "material_style"

internal enum class WidgetMaterial(val style: Int) {
    Off(-1), Classic(0), Glass(1);

    val enabled get() = this != Off
    val glass get() = this == Glass

    fun options(supported: Boolean, into: Bundle = Bundle()): Bundle = into.apply {
        putBoolean(BLUR, false)
        putInt(STYLE, Off.style)
    }
}

/** Always disable blur and glass materials on low-end msm8937 targets. */
internal class WidgetMaterials(private val app: HomeApplication) {
    private val current = MutableStateFlow(WidgetMaterial.Off)
    val material = current.asStateFlow()

    fun start() = Unit

    @Suppress("UNUSED_PARAMETER")
    fun sync(id: Int, info: AppWidgetProviderInfo, supportsBlur: Boolean) {
        val manager = AppWidgetManager.getInstance(app)
        val options = manager.getAppWidgetOptions(id)
        if (!options.getBoolean(BLUR) && options.getInt(STYLE, Int.MIN_VALUE) == WidgetMaterial.Off.style) return
        manager.updateAppWidgetOptions(id, WidgetMaterial.Off.options(false))
        if (info.profile == Process.myUserHandle()) {
            app.sendBroadcast(Intent("miui.appwidget.action.APPWIDGET_UPDATE")
                .setComponent(info.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id)))
        }
    }
}
