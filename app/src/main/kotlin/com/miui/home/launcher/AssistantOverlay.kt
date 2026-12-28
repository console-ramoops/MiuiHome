package com.miui.home.launcher

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.miui.home.home

internal class AssistantOverlay(launcher: Launcher) :
    LauncherOverlayConnection(launcher, "com.miui.personalassistant") {
    // Ordinals are the protocol values sent by Personal Assistant.
    enum class Blur { VIEW, WINDOW, BLACK, NONE }

    var blurMode by mutableStateOf(Blur.NONE)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var active by mutableStateOf(false)
        private set
    private val hasHinge by lazy {
        launcher.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
    }
    val overlap: Boolean
        get() = launcher.resources.configuration.smallestScreenWidthDp >= 600 && !launcher.isInMultiWindowMode && hasHinge
    private var scrolling = false

    override fun onCall(method: String?, extras: Bundle?) = launcher.assistantWidgets.call(method, extras)
    override fun onInvoke(method: String?, extras: Bundle?) = launcher.assistantWidgets.invoke(method, extras)

    override fun onReady() {
        send { invoke("pa_scroll_blur", null, Bundle().apply { putBoolean("scroll_blur", false) }) }
    }

    override fun onProgress(progress: Float, finished: Boolean) {
        if (this.progress == 0f && progress > 0f && !scrolling) launcher.home.transitions.finishIconReturns()
        // The pane spring also runs while the finger is down.
        this.progress = when {
            !finished -> progress
            progress >= .5f -> 1f
            else -> 0f
        }
        active = if (active) this.progress > .60f else this.progress >= .70f
    }

    fun setBlur(mode: Int) {
        launcher.runOnUiThread { blurMode = Blur.entries.getOrNull(mode) ?: Blur.NONE }
    }

    fun bind() {
        if (launcher.checkSelfPermission("miui.personalassistant.ACCESS_PROVIDER") == PackageManager.PERMISSION_GRANTED) {
            connect()
        }
    }

    fun checkWidgetAccess() {
        launcher.home.themeStore.checkAuthority(remote)
    }

    fun startScroll(): Boolean {
        if (!ready || scrolling) return false
        // The Assistant is a separate window. Return icon ownership to the
        // workspace before that window can move over the animation surfaces.
        launcher.home.transitions.finishIconReturns()
        send {
            this.startScroll()
            scrolling = true
        }
        return scrolling
    }

    fun scroll(fraction: Float) {
        if (scrolling) send { onScroll(fraction.coerceIn(0f, 1f)) }
    }

    fun endScroll() {
        if (!scrolling) return
        scrolling = false
        send { this.endScroll() }
    }

    override fun reset() {
        blurMode = Blur.NONE
        scrolling = false
        progress = 0f
        active = false
    }

    fun handleHomeIntent(intent: Intent): Boolean {
        if (!ready || progress == 0f && !scrolling) return false
        endScroll()
        // Assistant handles its own expanded stack and search before hiding the pane.
        send { onNewIntent(intent) }
        return ready
    }

    fun close() {
        endScroll()
        send { closeOverlay(1) }
    }
}
