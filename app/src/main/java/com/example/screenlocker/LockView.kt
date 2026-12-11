package com.example.screenlocker

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.WindowInsets
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import java.text.DateFormat
import java.util.Date
import kotlin.math.hypot

/** The full-screen touch shield plus its unlock handling. */
internal class LockView(
    ctx: Context,
    blackout: Boolean,
    private val endsAt: Long,
    val methods: Set<Unlock>,
    indicator: Boolean,
    private val holdMs: Long,
    private val blockNav: Boolean,
    private val onUnlock: () -> Unit
) : FrameLayout(ctx) {
    private val density = resources.displayMetrics.density
    private val size = (60 * density).toInt()
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
    private val canReveal = Unlock.TAP_THEN_VOLUME in methods || Unlock.HOLD_BUTTON in methods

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

    val armed: Boolean get() = lockBtn.armed

    private val hideHint = Runnable { hint.visibility = GONE }
    private val hideButton = Runnable {
        if (!lockBtn.armed && holdAnim == null && !dragging) lockBtn.visibility = GONE
    }
    private val disarm = Runnable {
        lockBtn.armed = false
        showHint("Cancelled", 1500)
        scheduleHide()
    }
    private val startButtonHold = Runnable { btnHolding = true; startHold() }

    private val screenTap = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { if (canReveal) revealButton(); return true }
    })
    private val buttonTap = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { arm(); return true }
    })

    init {
        addView(hint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(lockBtn, LayoutParams(size, size, Gravity.TOP or Gravity.START))
        if (indicator) {
            addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dimen("status_bar_height") + (4 * density).toInt() })
            pill.start()
        }
        if (blackout) {
            addView(View(ctx).apply { setBackgroundColor(Color.BLACK) },
                LayoutParams(LayoutParams.MATCH_PARENT, dimen("status_bar_height"), Gravity.TOP))
            addView(View(ctx).apply { setBackgroundColor(Color.BLACK) },
                LayoutParams(LayoutParams.MATCH_PARENT, dimen("navigation_bar_height"), Gravity.BOTTOM))
        }
    }

    // Best effort against the swipe-up that reveals the navigation bar: claim the whole screen from the
    // system gesture detector, and black out the nav bar area whenever the window sees it appear.
    private val navCover = View(ctx).apply { setBackgroundColor(Color.BLACK); visibility = GONE }

    init {
        if (blockNav) {
            addView(navCover, LayoutParams(LayoutParams.MATCH_PARENT, dimen("navigation_bar_height"), Gravity.BOTTOM))
            setOnApplyWindowInsetsListener { v, insets ->
                val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
                navCover.visibility = if (bottom > 0) VISIBLE else GONE
                v.onApplyWindowInsets(insets)
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (blockNav && Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, r - l, b - t))
    }

    private fun dimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun instructions(): String {
        val parts = mutableListOf<String>()
        if (Unlock.TAP_THEN_VOLUME in methods) parts += "double-tap the lock button, then press a volume key"
        if (Unlock.DOUBLE_VOLUME_DOWN in methods) parts += "double-press Volume Down"
        if (Unlock.HOLD_BUTTON in methods) parts += "press and hold the lock button"
        if (Unlock.HOLD_VOLUMES in methods) parts += "hold both volume keys"
        if (Unlock.VOLUME_PATTERN in methods) parts += "enter your volume key pattern"
        val end = if (endsAt > 0) "\nAuto-unlocks at " +
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(endsAt)) else ""
        return "To unlock: " + parts.joinToString(", or ") + end
    }

    private fun showHint(text: String, ms: Long) {
        hint.text = text; hint.visibility = VISIBLE
        removeCallbacks(hideHint); postDelayed(hideHint, ms)
    }

    private fun scheduleHide() { removeCallbacks(hideButton); postDelayed(hideButton, 6000) }

    /** Show the lock button (also used while holding the volume keys). */
    fun showButton() {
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

    private fun arm() {
        lockBtn.armed = true
        removeCallbacks(hideButton); removeCallbacks(disarm)
        showHint("Now press a volume key", 6000)
        postDelayed(disarm, 6000)
    }

    /** Fill the lock button over [ms]; unlock when it completes. */
    fun startHold(ms: Long = holdMs) {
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

    fun cancelHold() { holdCanceled = true; holdAnim?.cancel() }

    fun cleanup() {
        cancelHold(); pill.stop()
        removeCallbacks(hideHint); removeCallbacks(hideButton)
        removeCallbacks(disarm); removeCallbacks(startButtonHold)
    }

    private fun onButton(ev: MotionEvent) {
        if (Unlock.TAP_THEN_VOLUME in methods) buttonTap.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true; moved = false
                downX = ev.x; downY = ev.y
                offX = ev.x - lockBtn.x; offY = ev.y - lockBtn.y
                lockBtn.press(true)
                removeCallbacks(hideButton)
                if (Unlock.HOLD_BUTTON in methods) postDelayed(startButtonHold, 350)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                if (!moved && hypot(ev.x - downX, ev.y - downY) > slop) {
                    moved = true
                    removeCallbacks(startButtonHold)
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
                removeCallbacks(startButtonHold)
                if (btnHolding) { cancelHold(); btnHolding = false }
                if (!lockBtn.armed) scheduleHide()
            }
        }
    }

    // Swallow everything. Only the unlock methods do anything.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val onBtn = lockBtn.visibility == VISIBLE &&
            ev.x >= lockBtn.x && ev.x <= lockBtn.x + size && ev.y >= lockBtn.y && ev.y <= lockBtn.y + size
        if (dragging || (ev.actionMasked == MotionEvent.ACTION_DOWN && onBtn)) {
            onButton(ev)
        } else {
            if (!canReveal && ev.actionMasked == MotionEvent.ACTION_DOWN) showHint(instructions(), 2500)
            screenTap.onTouchEvent(ev)
        }
        return true
    }
}
