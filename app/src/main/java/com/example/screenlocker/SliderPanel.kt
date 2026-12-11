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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** A vertical slider drawn by hand: dark rounded panel, white fill from the bottom, an icon at the foot. */
internal class SliderView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEE1C1C1E.toInt() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3C.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 22 * d; color = 0xFFFFFFFF.toInt() }
    private val pct = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 12 * d; color = 0xFFBBBBBB.toInt() }

    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var icon = "🔊"
        set(v) { field = v; invalidate() }
    var onChange: (Float) -> Unit = {}
    var onIconTap: () -> Unit = {}
    var onTouched: () -> Unit = {}

    private var dragging = false
    private var iconDown = false
    private val pad get() = 10 * d
    private val iconH get() = 52 * d
    private val labelH get() = 22 * d
    private val trackTop get() = pad + labelH
    private val trackBottom get() = height - iconH

    private fun fractionAt(y: Float) = 1f - ((y - trackTop) / (trackBottom - trackTop)).coerceIn(0f, 1f)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        c.drawRoundRect(RectF(0f, 0f, w, height.toFloat()), 28 * d, 28 * d, bg)
        c.drawText("${(fraction * 100).toInt()}", w / 2, pad + 12 * d, pct)
        val tw = 22 * d
        val tr = RectF((w - tw) / 2, trackTop, (w + tw) / 2, trackBottom)
        c.drawRoundRect(tr, tw / 2, tw / 2, track)
        val top = tr.bottom - (tr.height() * fraction)
        c.save(); c.clipRect(tr.left, top, tr.right, tr.bottom)
        c.drawRoundRect(tr, tw / 2, tw / 2, fill)
        c.restore()
        c.drawText(icon, w / 2, height - iconH / 2 + 8 * d, text)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        onTouched()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (ev.y > trackBottom) iconDown = true else { dragging = true; set(ev.y) }
            }
            MotionEvent.ACTION_MOVE -> if (dragging) set(ev.y)
            MotionEvent.ACTION_UP -> {
                if (iconDown && ev.y > trackBottom) onIconTap()
                dragging = false; iconDown = false
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; iconDown = false }
        }
        return true
    }

    private fun set(y: Float) { fraction = fractionAt(y); onChange(fraction) }
}

/** A small touchable slider window that floats at a screen edge and hides itself when left alone. */
internal class SliderPanel(private val svc: AccessibilityService, private val edge: Int) {
    private val handler = Handler(Looper.getMainLooper())
    private val wm get() = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val view = SliderView(svc)
    private var attached = false
    private val hideNow = Runnable { hide() }

    val isShown get() = attached
    private var params: WindowManager.LayoutParams? = null

    /** Move to the top of the window stack (e.g. after the dimmer layer was added over it). */
    fun toFront() {
        val lp = params ?: return
        if (!attached) return
        runCatching { wm.removeView(view); wm.addView(view, lp) }
    }

    fun show(fraction: Float, icon: String, idleMs: Long = 3000) {
        view.fraction = fraction; view.icon = icon
        if (!attached) {
            val d = svc.resources.displayMetrics.density
            val lp = WindowManager.LayoutParams(
                (64 * d).toInt(), (280 * d).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT)
            lp.gravity = edge or Gravity.CENTER_VERTICAL
            lp.x = (12 * d).toInt()
            params = lp
            runCatching { wm.addView(view, lp); attached = true }
        }
        keepAlive(idleMs)
    }

    fun keepAlive(idleMs: Long = 3000) { handler.removeCallbacks(hideNow); handler.postDelayed(hideNow, idleMs) }

    fun hide() {
        handler.removeCallbacks(hideNow)
        if (attached) runCatching { wm.removeView(view) }
        attached = false
    }
}
