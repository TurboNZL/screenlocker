package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** Compact Material 3 style volume indicator: speaker icon, rounded track with a handle, and the number. */
internal class VolumePillView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    // Material 3 dark baseline roles: surface container high, primary, surface variant, on surface.
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2211F26.toInt() }
    private val active = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD0BCFF.toInt() }
    private val inactive = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF49454F.toInt() }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE6E0E9.toInt(); textSize = 14 * d; textAlign = Paint.Align.RIGHT
    }
    private val speaker = context.getDrawable(R.drawable.ic_volume)?.mutate()?.apply { setTint(0xFFE6E0E9.toInt()) }

    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, surface)
        val icon = (24 * d).toInt(); val left = (16 * d).toInt(); val top = ((h - icon) / 2).toInt()
        speaker?.setBounds(left, top, left + icon, top + icon); speaker?.draw(c)

        val tl = left + icon + 12 * d; val tr = w - 52 * d
        val th = 16 * d; val cy = h / 2
        val x = tl + (tr - tl) * fraction
        val gap = 6 * d
        // M3 slider: active part, a gap around the handle, inactive part.
        if (x - gap > tl) c.drawRoundRect(RectF(tl, cy - th / 2, x - gap, cy + th / 2), th / 2, th / 2, active)
        if (x + gap < tr) c.drawRoundRect(RectF(x + gap, cy - th / 2, tr, cy + th / 2), th / 2, th / 2, inactive)
        c.drawRoundRect(RectF(x - 2 * d, cy - 14 * d, x + 2 * d, cy + 14 * d), 2 * d, 2 * d, active)
        c.drawText("${(fraction * 100).toInt()}", w - 16 * d, cy + 5 * d, label)
    }
}

/** Shows [VolumePillView] under the status bar for a moment. Never takes touches. */
internal class VolumePill(private val svc: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val wm get() = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val view = VolumePillView(svc)
    private var attached = false
    private val hideNow = Runnable { hide() }

    fun show(fraction: Float) {
        view.fraction = fraction
        if (!attached) {
            val d = svc.resources.displayMetrics.density
            val id = svc.resources.getIdentifier("status_bar_height", "dimen", "android")
            val lp = WindowManager.LayoutParams(
                (240 * d).toInt(), (48 * d).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT)
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            lp.y = (if (id > 0) svc.resources.getDimensionPixelSize(id) else 0) + (8 * d).toInt()
            runCatching { wm.addView(view, lp); attached = true }
        }
        handler.removeCallbacks(hideNow); handler.postDelayed(hideNow, 1500)
    }

    fun hide() {
        handler.removeCallbacks(hideNow)
        if (attached) runCatching { wm.removeView(view) }
        attached = false
    }
}
