package com.example.screenlocker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.DisplayMetrics
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/** Real screen size in pixels. */
fun screenSize(ctx: Context): Pair<Int, Int> {
    val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    return if (Build.VERSION.SDK_INT >= 30) {
        val b = wm.maximumWindowMetrics.bounds
        b.width() to b.height()
    } else {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        dm.widthPixels to dm.heightPixels
    }
}

/** Round lock button. Fills green as [progress] goes 0..1; shrinks, lightens and buzzes while pressed. */
class LockButton(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v; invalidate() }
    var armed = false
        set(v) { field = v; invalidate() }
    private var down = false
    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E9E4F.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * d; color = 0x99FFFFFF.toInt()
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun press(on: Boolean) {
        if (on == down) return
        down = on
        invalidate()
        animate().cancel()
        if (on) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            animate().scaleX(0.8f).scaleY(0.8f).setDuration(60).start()
        } else {
            animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val m = ring.strokeWidth
        val r = RectF(m, m, w - m, h - m)
        bg.color = when {
            armed -> 0xFF2E9E4F.toInt()
            down -> 0xFF777777.toInt()
            else -> 0xDD333333.toInt()
        }
        c.drawOval(r, bg)
        if (progress > 0f) c.drawArc(r, -90f, 360f * progress, true, fill)
        c.drawOval(r, ring)
        glyph.textSize = w * 0.45f
        c.drawText("🔒", w / 2f, h / 2f - (glyph.ascent() + glyph.descent()) / 2f, glyph)
    }
}
