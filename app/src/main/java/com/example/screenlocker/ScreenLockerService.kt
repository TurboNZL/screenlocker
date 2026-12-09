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
 * Unlock: hold Volume Up + Volume Down together for 3 seconds (or the optional timer ends).
 */
class ScreenLockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var savedFilter: Int? = null
    private var upDown = false
    private var downDown = false
    private val unlockNow = Runnable { unlock() }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        unlock(); instance = null
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (overlay == null) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> upDown = down
            KeyEvent.KEYCODE_VOLUME_DOWN -> downDown = down
            else -> return false
        }
        handler.removeCallbacks(comboCheck)
        if (upDown && downDown) handler.postDelayed(comboCheck, 3000)
        return true // swallow volume keys while locked
    }
    private val comboCheck = Runnable { unlock() }

    val isLocked get() = overlay != null

    fun lock(minutes: Int, blackoutBars: Boolean) {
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
        if (nm.isNotificationPolicyAccessGranted) {
            savedFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        }
        if (minutes > 0) handler.postDelayed(unlockNow, minutes * 60_000L)
    }

    fun unlock() {
        handler.removeCallbacks(unlockNow); handler.removeCallbacks(comboCheck)
        upDown = false; downDown = false
        overlay?.let { runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } }
        overlay = null
        savedFilter?.let {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(it)
        }
        savedFilter = null
    }

    companion object { @Volatile var instance: ScreenLockerService? = null }
}

private class LockView(ctx: Context, blackout: Boolean, endsAt: Long) : FrameLayout(ctx) {
    private val hint = TextView(ctx).apply {
        val end = if (endsAt > 0) "\nAuto-unlocks at " +
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(endsAt)) else ""
        text = "Screen locked\nHold both volume buttons for 3 seconds to unlock$end"
        setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
        setPadding(48, 32, 48, 32)
        background = GradientDrawable().apply { setColor(0xDD000000.toInt()); cornerRadius = 32f }
        alpha = 0f
    }
    private val fadeOut = Runnable { hint.animate().alpha(0f).setDuration(400).start() }

    init {
        addView(hint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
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

    // Swallow everything; just flash the hint on touch.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            removeCallbacks(fadeOut); hint.animate().cancel(); hint.alpha = 1f
            postDelayed(fadeOut, 2500)
        }
        return true
    }
}
