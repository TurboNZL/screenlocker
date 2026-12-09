package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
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
        unlock(); instance = null
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val view = overlay ?: return false
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (event.action == KeyEvent.ACTION_DOWN && view.armed) unlock()
        return true // volume keys do nothing else while locked
    }

    val isLocked get() = overlay != null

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

    fun cleanup() { removeCallbacks(hideHint); removeCallbacks(hideButton); removeCallbacks(disarm) }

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
