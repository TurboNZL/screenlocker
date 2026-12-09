package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * One accessibility service hosts every overlay feature: the touch lock, the screen dimmer and the
 * auto clicker. TYPE_ACCESSIBILITY_OVERLAY windows sit above the status bar, notification shade and
 * navigation bar.
 */
class ScreenLockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: LockView? = null
    private var pending: View? = null
    private var savedFilter: Int? = null
    private var upDown = false
    private var downDown = false
    private val seq = StringBuilder()
    private var lastKey = 0L
    private var pattern = "UUDD"
    private val unlockNow = Runnable { unlock() }

    val dimmer by lazy { Dimmer(this) }
    val clicker by lazy { AutoClicker(this) }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        unlock(); removePending(); dimmer.hide(); clicker.close(); instance = null
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val view = overlay ?: return false
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (up) upDown = pressed else downDown = pressed

        if (pressed && event.repeatCount == 0) {
            // Double-tap the lock button, then any volume key.
            if (view.armed) { unlock(); return true }
            // User-recorded pattern of volume keys.
            if (Unlock.VOLUME_PATTERN in view.methods) {
                val now = SystemClock.uptimeMillis()
                if (now - lastKey > 4000) seq.clear()
                lastKey = now
                seq.append(if (up) 'U' else 'D')
                if (seq.length > 16) seq.deleteCharAt(0)
                if (pattern.isNotEmpty() && seq.endsWith(pattern)) { unlock(); return true }
            }
        }
        // Hold both volume keys: the lock button fills up.
        if (Unlock.HOLD_VOLUMES in view.methods) {
            if (upDown && downDown) view.startHold(2500) else view.cancelHold()
        }
        return true // volume keys do nothing else while locked
    }

    fun dismissShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else @Suppress("DEPRECATION") sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
    }

    val isLocked get() = overlay != null
    val isPending get() = pending != null

    /** Lock now, or (deferred) show a small movable button that locks when tapped. */
    fun start(minutes: Int, blackoutBars: Boolean, dnd: Boolean, deferred: Boolean) {
        if (!deferred) { lock(minutes, blackoutBars, dnd); return }
        if (overlay != null || pending != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val size = (60 * density).toInt()
        val (sw, sh) = screenSize(this)
        val btn = LockButton(this)
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = sw - size - (24 * density).toInt(); lp.y = sh / 2
        val tap = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                removePending(); lock(minutes, blackoutBars, dnd); return true
            }
        })
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        btn.setOnTouchListener { _, ev ->
            tap.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { btn.press(true); sx = ev.rawX; sy = ev.rawY; ox = lp.x; oy = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (ox + ev.rawX - sx).toInt().coerceIn(0, sw - size)
                    lp.y = (oy + ev.rawY - sy).toInt().coerceIn(0, sh - size)
                    runCatching { wm.updateViewLayout(btn, lp) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> btn.press(false)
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
        removePending(); clicker.close()
        val p = getSharedPreferences("p", MODE_PRIVATE)
        var methods = setOf(
            Unlock.from(p.getString("unlock1", Unlock.TAP_THEN_VOLUME.name)),
            Unlock.from(p.getString("unlock2", Unlock.HOLD_VOLUMES.name))
        ) - Unlock.NONE
        if (methods.isEmpty()) methods = setOf(Unlock.TAP_THEN_VOLUME)
        pattern = p.getString("pattern", "UUDD") ?: "UUDD"
        seq.clear(); upDown = false; downDown = false
        val indicator = p.getBoolean("indicator", true)

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val endsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        val view = LockView(this, blackoutBars, endsAt, methods, indicator) { unlock() }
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

        val nm = getSystemService(NotificationManager::class.java)
        if (dnd && nm.isNotificationPolicyAccessGranted) {
            savedFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        }
        if (indicator) postIndicator(nm)
        if (minutes > 0) handler.postDelayed(unlockNow, minutes * 60_000L)
    }

    /** Quiet ongoing notification: a small lock icon in the status bar plus a running timer. */
    private fun postIndicator(nm: NotificationManager) = runCatching {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen lock status", NotificationManager.IMPORTANCE_LOW))
        nm.notify(NOTIF_ID, Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_lock)
            .setContentTitle("Screen locked")
            .setContentText("Touch input is blocked")
            .setOngoing(true).setShowWhen(true).setUsesChronometer(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(Notification.CATEGORY_STATUS)
            .build())
    }

    fun unlock() {
        handler.removeCallbacks(unlockNow)
        upDown = false; downDown = false
        overlay?.let {
            it.cleanup()
            runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) }
        }
        overlay = null
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(NOTIF_ID)
        savedFilter?.let { if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(it) }
        savedFilter = null
    }

    companion object {
        @Volatile var instance: ScreenLockerService? = null
        private const val CHANNEL = "locked"
        private const val NOTIF_ID = 1
    }
}
