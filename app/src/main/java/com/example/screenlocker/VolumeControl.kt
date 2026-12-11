package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.media.AudioManager
import android.view.Gravity
import kotlin.math.roundToInt

/**
 * Takes over the hardware volume keys: the volume changes without the system volume popup, and
 * our own slider appears instead. Tap the icon at the foot of the slider to switch Media / Ring.
 */
class VolumeControl(private val svc: AccessibilityService) {
    private val am = svc.getSystemService(AudioManager::class.java)
    private val panel = SliderPanel(svc, Gravity.END)
    private var ring = false

    private fun stream() = when {
        am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION -> AudioManager.STREAM_VOICE_CALL
        ring -> AudioManager.STREAM_RING
        else -> AudioManager.STREAM_MUSIC
    }

    private fun icon(s: Int) = when (s) { AudioManager.STREAM_VOICE_CALL -> "📞"; AudioManager.STREAM_RING -> "🔔"; else -> "🔊" }

    fun fraction(s: Int = stream()): Float {
        val min = am.getStreamMinVolume(s); val max = am.getStreamMaxVolume(s)
        return if (max <= min) 0f else (am.getStreamVolume(s) - min).toFloat() / (max - min)
    }

    val level get() = (fraction() * 100).roundToInt()

    fun step(up: Boolean, showPanel: Boolean = true) {
        // flags = 0: no system volume UI
        runCatching { am.adjustStreamVolume(stream(), if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }
        if (showPanel) show() else Panels.updateVolume(svc)
    }

    fun show() {
        panel.view.onChange = { f ->
            val s = stream(); val min = am.getStreamMinVolume(s); val max = am.getStreamMaxVolume(s)
            runCatching { am.setStreamVolume(s, min + (f * (max - min)).roundToInt(), 0) }
        }
        panel.view.onIconTap = { ring = !ring; show() }
        panel.view.onTouched = { panel.keepAlive() }
        panel.show(fraction(), icon(stream()))
        Panels.updateVolume(svc)
    }

    fun hide() = panel.hide()
}
