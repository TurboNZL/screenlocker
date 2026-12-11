package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * While the screen is locked, the volume keys change the volume (media, or call volume during a call)
 * without the system popup; a small Material 3 pill shows the level instead.
 */
class VolumeControl(private val svc: AccessibilityService) {
    private val am = svc.getSystemService(AudioManager::class.java)
    private val pill = VolumePill(svc)

    private fun stream() =
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION) AudioManager.STREAM_VOICE_CALL
        else AudioManager.STREAM_MUSIC

    private fun fraction(): Float {
        val s = stream(); val min = am.getStreamMinVolume(s); val max = am.getStreamMaxVolume(s)
        return if (max <= min) 0f else (am.getStreamVolume(s) - min).toFloat() / (max - min)
    }

    val level get() = (fraction() * 100).roundToInt()

    fun step(up: Boolean, showPill: Boolean = true) {
        // flags = 0: no system volume UI
        runCatching { am.adjustStreamVolume(stream(), if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }
        if (showPill) show() else Panels.updateVolume(svc)
    }

    fun show() { pill.show(fraction()); Panels.updateVolume(svc) }

    fun hide() = pill.hide()
}
