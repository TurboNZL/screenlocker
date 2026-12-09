package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Screen dimmer: a touch-through black layer over everything. Because it is an accessibility
 * overlay it also dims the status bar and the notification shade.
 */
class Dimmer(private val svc: AccessibilityService) {
    private var view: View? = null
    val isOn get() = view != null
    private val wm get() = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    fun show(percent: Int, includeStatusBar: Boolean) {
        hide()
        val v = View(svc).apply { setBackgroundColor(color(percent)) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP
        if (!includeStatusBar) {
            val id = svc.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) lp.y = svc.resources.getDimensionPixelSize(id)
        }
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(v, lp)
        view = v
    }

    fun setLevel(percent: Int) { view?.setBackgroundColor(color(percent)) }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    private fun color(percent: Int) = Color.argb(percent.coerceIn(0, 90) * 255 / 100, 0, 0, 0)
}
