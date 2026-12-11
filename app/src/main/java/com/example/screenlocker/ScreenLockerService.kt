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
    private var savedPolicy: NotificationManager.Policy? = null
    private var upDown = false
    private var downDown = false
    private var matchers = listOf<PatternMatcher>()
    private val unlockNow = Runnable { unlock() }

    val dimmer by lazy { Dimmer(this) }
    val clicker by lazy { AutoClicker(this) }
    val volume by lazy { VolumeControl(this) }

    /** Set by the app while it records a volume pattern, so the keys reach it. */
    @Volatile var bypassVolume = false

    override fun onServiceConnected() {
        instance = this
        refreshPanels()
    }

    /** Re-post or remove the status panel notifications to match the settings. */
    fun refreshPanels() { Panels.refresh(this); dimmer.refreshPanel() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        stopRepeat(); unlock(); removePending(); dimmer.close(); volume.hide(); clicker.close(); Panels.cancelAll(this); instance = null
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val view = overlay
        if (view == null) {
            // Not locked: optionally handle the volume keys ourselves, with our own slider instead of the system popup.
            if (bypassVolume || !getSharedPreferences("p", MODE_PRIVATE).getBoolean("vol_on", false)) return false
            when {
                event.action == KeyEvent.ACTION_UP -> stopRepeat()
                event.repeatCount == 0 -> startRepeat(up)
                // Auto-repeat events (if the system sends any) are ignored: we drive our own repeat below.
            }
            return true
        }
        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (up) upDown = pressed else downDown = pressed

        if (pressed && event.repeatCount == 0) {
            // Double-tap the lock button, then any volume key.
            if (view.armed) { unlock(); return true }
            // Double-press Volume Down and/or the user-recorded pattern.
            val now = SystemClock.uptimeMillis()
            val key = if (up) 'U' else 'D'
            if (matchers.map { it.press(key, now) }.any { it }) { unlock(); return true }
        }
        // Hold both volume keys: the lock button fills up.
        if (Unlock.HOLD_VOLUMES in view.methods) {
            if (upDown && downDown) view.startHold() else view.cancelHold()
        }
        return true // volume keys do nothing else while locked
    }

    private var repeater: Runnable? = null

    /** Step once now, then keep stepping every 90 ms after a short delay, until the key is released. */
    private fun startRepeat(up: Boolean) {
        stopRepeat()
        volume.step(up)
        val r = object : Runnable {
            override fun run() { volume.step(up); handler.postDelayed(this, 90) }
        }
        repeater = r
        handler.postDelayed(r, 400)
    }

    private fun stopRepeat() { repeater?.let { handler.removeCallbacks(it) }; repeater = null }

    fun dismissShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else @Suppress("DEPRECATION") sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
    }

    /** Start a lock from one of the entry points; whether it asks for the extra floating-button step is set per entry. */
    fun lockFrom(entry: LockEntry) {
        val p = getSharedPreferences("p", MODE_PRIVATE)
        start(p.getInt("minutes", 0), p.getBoolean("blackout", false), p.getBoolean("dnd", false),
            LockConfig.extraStep(p, entry))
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
        stopRepeat(); removePending(); clicker.close()
        val p = getSharedPreferences("p", MODE_PRIVATE)
        val methods = Unlock.parseList(p.getString("unlock_list", Unlock.DEFAULT_LIST))
            .ifEmpty { listOf(Unlock.HOLD_BUTTON) }.toSet()
        matchers = buildList {
            if (Unlock.DOUBLE_VOLUME_DOWN in methods) add(PatternMatcher("DD"))
            if (Unlock.VOLUME_PATTERN in methods) add(PatternMatcher(p.getString("pattern", "UUDD") ?: "UUDD"))
        }
        upDown = false; downDown = false
        val holdMs = p.getInt("hold_ms", 2000).coerceIn(500, 10000).toLong()
        val indicator = p.getBoolean("indicator", true)

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val endsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        val view = LockView(this, blackoutBars, endsAt, methods, indicator, holdMs, p.getBoolean("block_nav", true)) { unlock() }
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
            savedPolicy = nm.notificationPolicy
            // Priority-only, allowing just media and alarms: notification sounds and heads-up
            // popups are suppressed but whatever is playing keeps playing.
            @Suppress("DEPRECATION")
            nm.notificationPolicy = NotificationManager.Policy(
                NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS,
                0, 0,
                NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT
            )
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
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
        if (nm.isNotificationPolicyAccessGranted) {
            savedPolicy?.let { nm.notificationPolicy = it }
            savedFilter?.let { nm.setInterruptionFilter(it) }
        }
        savedFilter = null; savedPolicy = null
    }

    companion object {
        @Volatile var instance: ScreenLockerService? = null
        private const val CHANNEL = "locked"
        private const val NOTIF_ID = 1
    }
}
