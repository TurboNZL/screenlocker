package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * While the screen is locked, the volume keys can change the volume (media, or call volume during a call)
 * without the system popup; a small Material 3 pill shows the level, or the unlock progress.
 */
class VolumeControl(svc: AccessibilityService) {
    private val am = svc.getSystemService(AudioManager::class.java)
    private val pill = VolumePill(svc)

    class Snapshot(val stream: Int, val index: Int)

    private fun stream() =
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION) AudioManager.STREAM_VOICE_CALL
        else AudioManager.STREAM_MUSIC

    private fun fraction(): Float {
        val s = stream(); val min = am.getStreamMinVolume(s); val max = am.getStreamMaxVolume(s)
        return if (max <= min) 0f else (am.getStreamVolume(s) - min).toFloat() / (max - min)
    }

    fun snapshot() = stream().let { Snapshot(it, am.getStreamVolume(it)) }

    /** Put the volume back, e.g. after the key presses turned out to be an unlock pattern. */
    fun restore(s: Snapshot?) { if (s != null) runCatching { am.setStreamVolume(s.stream, s.index, 0) } }

    fun step(up: Boolean) {
        // flags = 0: no system volume UI
        runCatching { am.adjustStreamVolume(stream(), if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }
    }

    fun showLevel() { val f = fraction(); pill.show(f, false, "${(f * 100).roundToInt()}") }

    fun showProgress(f: Float, label: String, animate: Boolean) = pill.show(f, true, label, animate)

    fun hide() = pill.remove()
}
