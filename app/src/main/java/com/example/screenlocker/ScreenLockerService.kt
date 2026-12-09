package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/**
 * Holds an invisible, full-screen TYPE_ACCESSIBILITY_OVERLAY window. That window type sits above the
 * status bar, notification shade and navigation bar, so it swallows touches on all of them.
 *
 * Unlock: double-tap the screen -> a movable lock button appears -> double-tap the button ->
 * press a volume button within a few seconds. (Or the optional timer ends.)
 */
class ScreenLockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: LockView? = null
    private var savedFilter: Int? = null
    private val unlockNow = Runnable { unlock() }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        unlock(); removePending(); instance = null
        return super.onUnbind(intent)
    }

    private var upDown = false
    private var downDown = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val view = overlay ?: return false
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (up) upDown = pressed else downDown = pressed
        // Path 1: double-tap screen, double-tap lock button, then any volume button.
        if (pressed && view.armed) { unlock(); return true }
        // Path 2: hold both volume buttons; the lock icon fills up on screen.
        if (upDown && downDown) view.startHold(2500) { unlock() } else view.cancelHold()
        return true // volume keys do nothing else while locked
    }

    fun dismissShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else @Suppress("DEPRECATION") sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
    }

    val isLocked get() = overlay != null
    val isPending get() = pending != null
    private var pending: View? = null

    /** Lock now, or (deferred) show a small movable button that locks when double-tapped. */
    fun start(minutes: Int, blackoutBars: Boolean, dnd: Boolean, deferred: Boolean) {
        if (!deferred) { lock(minutes, blackoutBars, dnd); return }
        if (overlay != null || pending != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        val size = (60 * dm.density).toInt()
        val btn = TextView(this).apply {
            text = "\uD83D\uDD12"; textSize = 24f; gravity = Gravity.CENTER; alpha = 0.85f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xDD333333.toInt()) }
        }
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dm.widthPixels - size - (24 * dm.density).toInt(); lp.y = dm.heightPixels / 2
        val dbl = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                removePending(); lock(minutes, blackoutBars, dnd); return true
            }
        })
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        btn.setOnTouchListener { _, ev ->
            dbl.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = ev.rawX; sy = ev.rawY; ox = lp.x; oy = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (ox + ev.rawX - sx).toInt().coerceIn(0, dm.widthPixels - size)
                    lp.y = (oy + ev.rawY - sy).toInt().coerceIn(0, dm.heightPixels - size)
                    runCatching { wm.updateViewLayout(btn, lp) }
                }
            }
            true
        }
        wm.addView(btn, lp)
        pending = btn
    }

    fun removePending() {
        pending?.let { runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } }
        pending = null
    }

    fun lock(minutes: Int, blackoutBars: Boolean, dnd: Boolean) {
        if (overlay != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val endsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        val view = LockView(this, blackoutBars, endsAt)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(view, lp)
        overlay = view

        // Silence popups/heads-up if the user granted Do Not Disturb access.
        val nm = getSystemService(NotificationManager::class.java)
        if (dnd && nm.isNotificationPolicyAccessGranted) {
            savedFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        }
        if (minutes > 0) handler.postDelayed(unlockNow, minutes * 60_000L)
    }

    fun unlock() {
        handler.removeCallbacks(unlockNow)
        upDown = false; downDown = false
        overlay?.let {
            it.cleanup()
            runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) }
        }
        overlay = null
        savedFilter?.let {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(it)
        }
        savedFilter = null
    }

    companion object { @Volatile var instance: ScreenLockerService? = null }
}

private class LockView(ctx: Context, blackout: Boolean, private val endsAt: Long) : FrameLayout(ctx) {
    @Volatile var armed = false
    private val density = resources.displayMetrics.density
    private val size = (60 * density).toInt()
    private val grey = 0xDD333333.toInt()
    private val green = 0xFF2E9E4F.toInt()
    private var placed = false
    private var dragging = false
    private var offX = 0f
    private var offY = 0f

    private fun circle(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    private val hint = TextView(ctx).apply {
        setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
        setPadding(40, 28, 40, 28)
        background = GradientDrawable().apply { setColor(0xDD000000.toInt()); cornerRadius = 32f }
        visibility = GONE
    }
    private val lockBtn = TextView(ctx).apply {
        text = "🔒"; textSize = 24f; gravity = Gravity.CENTER
        background = circle(grey); visibility = GONE
    }

    private val holdView = HoldView(ctx).apply { visibility = GONE }
    private val hideHint = Runnable { hint.visibility = GONE }
    private val hideButton = Runnable { if (!armed) lockBtn.visibility = GONE }
    private val disarm = Runnable {
        armed = false; lockBtn.background = circle(grey)
        showHint("Cancelled", 1500)
        postDelayed(hideButton, 4000)
    }

    private val screenTap = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { showButton(); return true }
    })
    private val buttonTap = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { arm(); return true }
    })

    init {
        addView(hint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(lockBtn, LayoutParams(size, size, Gravity.TOP or Gravity.START))
        addView(holdView, LayoutParams((120 * density).toInt(), (120 * density).toInt(), Gravity.CENTER))
        if (blackout) {
            addView(View(ctx).apply { setBackgroundColor(Color.BLACK) },
                LayoutParams(LayoutParams.MATCH_PARENT, dimen("status_bar_height"), Gravity.TOP))
            addView(View(ctx).apply { setBackgroundColor(Color.BLACK) },
                LayoutParams(LayoutParams.MATCH_PARENT, dimen("navigation_bar_height"), Gravity.BOTTOM))
        }
    }

    private fun dimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun showHint(text: String, ms: Long) {
        hint.text = text; hint.visibility = VISIBLE
        removeCallbacks(hideHint); postDelayed(hideHint, ms)
    }

    private fun showButton() {
        if (!placed) { lockBtn.x = (width - size - 24 * density); lockBtn.y = height / 2f; placed = true }
        lockBtn.visibility = VISIBLE
        removeCallbacks(hideButton); postDelayed(hideButton, 6000)
        val end = if (endsAt > 0) "\nAuto-unlocks at " +
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(endsAt)) else ""
        showHint("Double-tap the lock button, then press a volume button$end", 3000)
    }

    private fun arm() {
        armed = true; lockBtn.background = circle(green)
        removeCallbacks(hideButton); removeCallbacks(disarm)
        showHint("Now press a volume button", 6000)
        postDelayed(disarm, 6000)
    }

    private var holdAnim: ValueAnimator? = null
    private var holdCanceled = false

    fun startHold(ms: Long, onDone: () -> Unit) {
        if (holdAnim != null) return
        holdCanceled = false
        holdView.visibility = VISIBLE
        holdAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            addUpdateListener { holdView.progress = it.animatedValue as Float; holdView.invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    holdAnim = null; holdView.visibility = GONE
                    if (!holdCanceled) onDone()
                }
            })
            start()
        }
    }

    fun cancelHold() { holdCanceled = true; holdAnim?.cancel() }

    fun cleanup() { cancelHold(); removeCallbacks(hideHint); removeCallbacks(hideButton); removeCallbacks(disarm) }

    private fun onButton(ev: MotionEvent) {
        buttonTap.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; offX = ev.x - lockBtn.x; offY = ev.y - lockBtn.y }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                lockBtn.x = (ev.x - offX).coerceIn(0f, (width - size).toFloat())
                lockBtn.y = (ev.y - offY).coerceIn(0f, (height - size).toFloat())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        if (!armed) { removeCallbacks(hideButton); postDelayed(hideButton, 6000) }
    }

    // Swallow everything. Only a double-tap on the screen, then a double-tap on the button, does anything.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val onBtn = lockBtn.visibility == VISIBLE &&
            ev.x >= lockBtn.x && ev.x <= lockBtn.x + size && ev.y >= lockBtn.y && ev.y <= lockBtn.y + size
        if (dragging || (ev.actionMasked == MotionEvent.ACTION_DOWN && onBtn)) onButton(ev)
        else screenTap.onTouchEvent(ev)
        return true
    }
}

/** Circle that fills with green as progress goes 0 -> 1, with a lock icon in the middle. */
private class HoldView(ctx: Context) : View(ctx) {
    var progress = 0f
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDD333333.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E9E4F.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 56 * resources.displayMetrics.density }
    override fun onDraw(c: Canvas) {
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        c.drawOval(r, bg)
        c.drawArc(r, -90f, 360f * progress, true, fill)
        c.drawText("\uD83D\uDD12", width / 2f, height / 2f - (txt.ascent() + txt.descent()) / 2f, txt)
    }
}
