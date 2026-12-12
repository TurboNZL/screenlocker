package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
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
import android.view.animation.DecelerateInterpolator

/**
 * Compact Material 3 style indicator: icon, a rounded track with a handle, and a label.
 * Purple = volume level. Green = unlock progress (it shows how far through the unlock pattern you are).
 */
internal class VolumePillView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    // Material 3 dark baseline roles: surface container high, primary, surface variant, on surface.
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2211F26.toInt() }
    private val active = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inactive = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF49454F.toInt() }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE6E0E9.toInt(); textSize = 14 * d; textAlign = Paint.Align.RIGHT
    }
    private val speaker = context.getDrawable(R.drawable.ic_volume)?.mutate()
    private val lock = context.getDrawable(R.drawable.ic_lock)?.mutate()
    private var anim: ValueAnimator? = null
    private var shown = 0f

    var progressMode = false
        set(v) { field = v; invalidate() }
    var label = ""
        set(v) { field = v; invalidate() }

    /** Slide the handle to [f] (smoothly unless [animate] is false). */
    fun setFraction(f: Float, animate: Boolean) {
        anim?.cancel()
        val t = f.coerceIn(0f, 1f)
        if (!animate) { shown = t; invalidate(); return }
        anim = ValueAnimator.ofFloat(shown, t).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val tint = if (progressMode) 0xFF81C995.toInt() else 0xFFD0BCFF.toInt()
        active.color = tint
        c.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, surface)
        val icon = (24 * d).toInt(); val left = (16 * d).toInt(); val top = ((h - icon) / 2).toInt()
        (if (progressMode) lock else speaker)?.apply { setTint(tint); setBounds(left, top, left + icon, top + icon); draw(c) }

        val tl = left + icon + 12 * d; val tr = w - 52 * d
        val th = 16 * d; val cy = h / 2
        val x = tl + (tr - tl) * shown
        val gap = 6 * d
        // M3 slider: active part, a gap around the handle, inactive part.
        if (x - gap > tl) c.drawRoundRect(RectF(tl, cy - th / 2, x - gap, cy + th / 2), th / 2, th / 2, active)
        if (x + gap < tr) c.drawRoundRect(RectF(x + gap, cy - th / 2, tr, cy + th / 2), th / 2, th / 2, inactive)
        c.drawRoundRect(RectF(x - 2 * d, cy - 14 * d, x + 2 * d, cy + 14 * d), 2 * d, 2 * d, active)
        c.drawText(label, w - 16 * d, cy + 5 * d, labelPaint)
    }
}

/** Shows [VolumePillView] under the status bar for a moment. Never takes touches. */
internal class VolumePill(private val svc: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val wm get() = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val view = VolumePillView(svc)
    private var attached = false
    private var hiding = false
    private val hideNow = Runnable { hide() }

    fun show(fraction: Float, progress: Boolean, label: String, animate: Boolean = true, lingerMs: Long = 1500) {
        view.progressMode = progress
        view.label = label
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
            view.setFraction(fraction, false)
            view.alpha = 0f
            runCatching { wm.addView(view, lp); attached = true }
            view.animate().alpha(1f).setDuration(120).start()
        } else {
            if (hiding) { hiding = false; view.animate().cancel(); view.alpha = 1f }
            view.setFraction(fraction, animate)
        }
        handler.removeCallbacks(hideNow); handler.postDelayed(hideNow, lingerMs)
    }

    fun hide() {
        handler.removeCallbacks(hideNow)
        if (!attached || hiding) return
        hiding = true
        view.animate().alpha(0f).setDuration(160).withEndAction {
            if (hiding) { runCatching { wm.removeView(view) }; attached = false; hiding = false }
        }.start()
    }

    /** Remove immediately (used when the lock goes away). */
    fun remove() {
        handler.removeCallbacks(hideNow)
        view.animate().cancel()
        if (attached) runCatching { wm.removeView(view) }
        attached = false; hiding = false
    }
}
