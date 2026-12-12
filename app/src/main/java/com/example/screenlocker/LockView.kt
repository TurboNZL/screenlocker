package com.example.screenlocker

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import java.text.DateFormat
import java.util.Date
import kotlin.math.hypot

internal data class LockOptions(
    val blackout: Boolean,
    val endsAt: Long,
    val methods: Set<Unlock>,
    val pill: Boolean,
    val hintOnTap: Boolean,
    val emojiOnTap: Boolean,
    val blockSwipes: Boolean,
    val holdMs: Long
)

/** The full-screen touch shield plus its unlock handling. */
internal class LockView(
    ctx: Context,
    private val o: LockOptions,
    private val onUnlock: () -> Unit
) : FrameLayout(ctx) {
    val methods get() = o.methods
    private val density = resources.displayMetrics.density
    private val size = (60 * density).toInt()
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
    private val canReveal = Unlock.HOLD_BUTTON in o.methods
    private val emojiSize = (44 * density).toInt()

    private val lockBtn = LockButton(ctx).apply { visibility = GONE }
    private val hint = TextView(ctx).apply {
        setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
        setPadding(40, 28, 40, 28)
        background = GradientDrawable().apply { setColor(0xDD000000.toInt()); cornerRadius = 32f }
        visibility = GONE
    }
    private val pill = Chronometer(ctx).apply {
        format = "🔒 Locked  %s"
        setTextColor(Color.WHITE); textSize = 11f; alpha = 0.7f
        setPadding(28, 8, 28, 8)
        background = GradientDrawable().apply { setColor(0x99000000.toInt()); cornerRadius = 40f }
        base = SystemClock.elapsedRealtime()
    }
    private val blocked = TextView(ctx).apply {
        text = "🚫"; textSize = 26f; gravity = Gravity.CENTER; visibility = GONE
    }
    private val black = Paint().apply { color = Color.BLACK }

    private var placed = false
    private var dragging = false
    private var moved = false
    private var btnHolding = false
    private var offX = 0f
    private var offY = 0f
    private var downX = 0f
    private var downY = 0f
    private var holdAnim: ValueAnimator? = null
    private var holdCanceled = false

    // System bar areas (rotation aware), blacked out always or briefly after an edge swipe.
    private var bars = listOf<Rect>()
    private var statusTop = 0
    private var swipeCover = false
    private var edgeDown = false
    private var edgeX = 0f
    private var edgeY = 0f

    private val hideHint = Runnable { hint.visibility = GONE }
    private val hideButton = Runnable {
        if (holdAnim == null && !dragging) lockBtn.visibility = GONE
    }
    private val clearCover = Runnable { swipeCover = false; invalidate() }

    private val screenTap = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { if (canReveal) revealButton(); return true }
    })

    init {
        setWillNotDraw(false)
        addView(hint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(lockBtn, LayoutParams(size, size, Gravity.TOP or Gravity.START))
        addView(blocked, LayoutParams(emojiSize, emojiSize, Gravity.TOP or Gravity.START))
        if (o.pill) {
            addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dimen("status_bar_height") + (4 * density).toInt() })
            pill.start()
        }
    }

    private fun dimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    /** Where the status and navigation bars sit right now, including in landscape. */
    private fun computeBars() {
        val w = width; val h = height
        if (w == 0 || h == 0) return
        if (Build.VERSION.SDK_INT >= 30) {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val ins = wm.currentWindowMetrics.windowInsets
            val s = ins.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
            val n = ins.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
            statusTop = s.top
            bars = listOfNotNull(
                if (s.top > 0) Rect(0, 0, w, s.top) else null,
                if (n.bottom > 0) Rect(0, h - n.bottom, w, h) else null,
                if (n.left > 0) Rect(0, 0, n.left, h) else null,
                if (n.right > 0) Rect(w - n.right, 0, w, h) else null
            )
        } else {
            statusTop = dimen("status_bar_height")
            bars = listOf(
                Rect(0, 0, w, statusTop),
                if (w < h) Rect(0, h - dimen("navigation_bar_height"), w, h)
                else Rect(w - dimen("navigation_bar_width"), 0, w, h)
            )
        }
        (pill.layoutParams as? LayoutParams)?.let { it.topMargin = statusTop + (4 * density).toInt() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeBars()
        if (placed) { // keep the button on screen after a rotation
            lockBtn.x = lockBtn.x.coerceIn(0f, (w - size).coerceAtLeast(0).toFloat())
            lockBtn.y = lockBtn.y.coerceIn(0f, (h - size).coerceAtLeast(0).toFloat())
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // Also claim the screen from the system's edge gestures (back swipes).
        if (o.blockSwipes && Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, r - l, b - t))
    }

    override fun onDraw(c: Canvas) {
        if (o.blackout || swipeCover) bars.forEach { c.drawRect(it, black) }
    }

    private fun instructions(): String {
        val parts = mutableListOf<String>()
        if (Unlock.DOUBLE_VOLUME_DOWN in o.methods) parts += "double-press Volume Down"
        if (Unlock.VOLUME_PATTERN in o.methods) parts += "enter your volume key pattern"
        if (Unlock.SIDE_HOLD in o.methods) parts += "hold the side key"
        if (Unlock.HOLD_BUTTON in o.methods) parts += "double-tap the screen, then hold the lock button"
        val end = if (o.endsAt > 0) "\nAuto-unlocks at " +
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(o.endsAt)) else ""
        return "To unlock: " + parts.joinToString(", or ") + end
    }

    private fun showHint(text: String, ms: Long) {
        hint.text = text; hint.visibility = VISIBLE
        removeCallbacks(hideHint); postDelayed(hideHint, ms)
    }

    private fun showBlocked(x: Float, y: Float) {
        blocked.animate().cancel()
        blocked.x = x - emojiSize / 2f; blocked.y = y - emojiSize / 2f
        blocked.alpha = 1f; blocked.visibility = VISIBLE
        blocked.animate().alpha(0f).setStartDelay(200).setDuration(450).withEndAction { blocked.visibility = GONE }.start()
    }

    private fun scheduleHide() { removeCallbacks(hideButton); postDelayed(hideButton, 6000) }

    private fun showButton() {
        if (!placed) {
            lockBtn.x = width - size - 24 * density
            lockBtn.y = height / 2f
            placed = true
        }
        lockBtn.visibility = VISIBLE
        scheduleHide()
    }

    private fun revealButton() {
        showButton()
        showHint(instructions(), 4000)
    }

    /** Fill the lock button with how far through an unlock pattern the user is (only if the button is showing). */
    fun setPatternProgress(f: Float) {
        if (lockBtn.visibility == VISIBLE && holdAnim == null) lockBtn.progress = f
    }

    /** Fill the lock button over [ms]; unlock when it completes. */
    private fun startHold(ms: Long = o.holdMs) {
        if (holdAnim != null) return
        showButton()
        removeCallbacks(hideButton)
        holdCanceled = false
        holdAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = LinearInterpolator()
            addUpdateListener { lockBtn.progress = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    holdAnim = null
                    if (holdCanceled) { lockBtn.progress = 0f; scheduleHide() } else onUnlock()
                }
            })
            start()
        }
    }

    private fun cancelHold() { holdCanceled = true; holdAnim?.cancel() }

    fun cleanup() {
        cancelHold(); pill.stop(); blocked.animate().cancel()
        removeCallbacks(hideHint); removeCallbacks(hideButton); removeCallbacks(clearCover)
    }

    private fun onButton(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true; moved = false
                downX = ev.x; downY = ev.y
                offX = ev.x - lockBtn.x; offY = ev.y - lockBtn.y
                lockBtn.press(true)
                removeCallbacks(hideButton)
                btnHolding = true; startHold() // the fill starts at once; dragging the button cancels it
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                if (!moved && hypot(ev.x - downX, ev.y - downY) > slop) {
                    moved = true
                    if (btnHolding) { cancelHold(); btnHolding = false }
                }
                if (moved) {
                    lockBtn.x = (ev.x - offX).coerceIn(0f, (width - size).toFloat())
                    lockBtn.y = (ev.y - offY).coerceIn(0f, (height - size).toFloat())
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                lockBtn.press(false)
                if (btnHolding) { cancelHold(); btnHolding = false }
                scheduleHide()
            }
        }
    }

    /** A swipe that starts at a screen edge is what makes the system reveal its bars: cover them for a moment. */
    private fun watchEdgeSwipe(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val e = 32 * density
                edgeDown = ev.y < e || ev.y > height - e || ev.x < e || ev.x > width - e
                edgeX = ev.x; edgeY = ev.y
            }
            MotionEvent.ACTION_MOVE ->
                if (edgeDown && hypot(ev.x - edgeX, ev.y - edgeY) > slop) { coverBars(); edgeDown = false }
            MotionEvent.ACTION_CANCEL -> { if (edgeDown) coverBars(); edgeDown = false }
            MotionEvent.ACTION_UP -> edgeDown = false
        }
    }

    private fun coverBars() {
        computeBars()
        swipeCover = true; invalidate()
        removeCallbacks(clearCover); postDelayed(clearCover, 3500)
    }

    // Swallow everything. Only the unlock methods do anything.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (o.blockSwipes) watchEdgeSwipe(ev)
        val onBtn = lockBtn.visibility == VISIBLE &&
            ev.x >= lockBtn.x && ev.x <= lockBtn.x + size && ev.y >= lockBtn.y && ev.y <= lockBtn.y + size
        if (dragging || (ev.actionMasked == MotionEvent.ACTION_DOWN && onBtn)) {
            onButton(ev)
        } else {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                if (o.hintOnTap) showHint(instructions(), 2500)
                if (o.emojiOnTap) showBlocked(ev.x, ev.y)
            }
            screenTap.onTouchEvent(ev)
        }
        return true
    }
}
