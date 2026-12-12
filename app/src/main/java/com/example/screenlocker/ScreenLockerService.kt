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
    private var matchers = listOf<SequenceMatcher>()
    private var seqVolume: VolumeControl.Snapshot? = null
    private var lastKeyAt = 0L
    private val unlockNow = Runnable { unlock() }

    val dimmer by lazy { Dimmer(this) }
    val clicker by lazy { AutoClicker(this) }
    val volume by lazy { VolumeControl(this) }

    override fun onServiceConnected() {
        instance = this
        refreshPanels()
    }

    /** Re-post or remove the status panel notifications to match the settings. */
    fun refreshPanels() { Panels.refresh(this); dimmer.refreshPanel() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        stopRepeat(); unlock(); removeDying(); removePending(); dimmer.close(); volume.hide(); clicker.close(); Panels.cancelAll(this); instance = null
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        // Not locked: leave the volume keys to the system.
        if (overlay == null) return false
        val replace = getSharedPreferences("p", MODE_PRIVATE).getBoolean("vol_on", true)
        val key = if (up) 'U' else 'D'
        val now = SystemClock.uptimeMillis()

        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                // Remember the volume from before a run of presses so an unlock pattern can leave it untouched.
                if (now - lastKeyAt > 1000 || seqVolume == null) seqVolume = volume.snapshot()
                lastKeyAt = now
                if (matchers.map { it.down(key, now) }.any { it }) { unlockWithPattern(); return true }
                if (matchers.any { it.isHolding }) { handler.removeCallbacks(ticker); handler.post(ticker) }
                if (replace) startRepeat(up)
                refreshPill(now, true)
            }
        } else {
            matchers.forEach { it.up(key) }
            stopRepeat()
            refreshPill(now, true)
        }
        return replace // false: the system handles the volume (and shows its own slider)
    }

    private fun unlockWithPattern() { volume.restore(seqVolume); unlock() }

    /** The lock pill (and the lock button, if showing) fill green with how far through an unlock pattern the user is. */
    private fun refreshPill(now: Long, animate: Boolean) {
        val best = matchers.filter { it.active }.maxByOrNull { it.progress(now) }
        if (best == null) { overlay?.setPatternProgress(0f); return }
        overlay?.setPatternProgress(best.progress(now), animate)
        handler.removeCallbacks(expire); handler.postDelayed(expire, 1100)
    }

    private val expire = Runnable {
        val now = SystemClock.uptimeMillis()
        matchers.forEach { if (it.expired(now)) it.reset() }
        overlay?.setPatternProgress(0f)
    }

    /** Drives holds in an unlock pattern: fills the pill smoothly and completes the hold. */
    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (matchers.map { it.tick(now) }.any { it }) { unlockWithPattern(); return }
            refreshPill(now, false)
            if (matchers.any { it.isHolding }) handler.postDelayed(this, 30)
        }
    }

    private var repeater: Runnable? = null

    /** Step once now, then keep stepping every 90 ms after a short delay, until the key is released. */
    private fun startRepeat(up: Boolean) {
        stopRepeat()
        volume.step(up); volume.showLevel()
        val r = object : Runnable {
            override fun run() { volume.step(up); volume.showLevel(); handler.postDelayed(this, 90) }
        }
        repeater = r
        handler.postDelayed(r, 400)
    }

    private fun stopRepeat() { repeater?.let { handler.removeCallbacks(it) }; repeater = null }

    fun dismissShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else @Suppress("DEPRECATION") sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
    }

    /** The LOCK NOW button in the app: always instant. */
    fun lockNow() {
        val p = getSharedPreferences("p", MODE_PRIVATE)
        lock(LockDuration.fromPrefs(p), p.getBoolean("blackout", false), p.getBoolean("dnd", true))
    }

    /** Start a lock from an entry point (if that entry point is enabled); whether it asks for the extra step is set per entry. */
    fun lockFrom(entry: LockEntry) {
        val p = getSharedPreferences("p", MODE_PRIVATE)
        if (!LockConfig.enabled(p, entry)) return
        start(LockDuration.fromPrefs(p), p.getBoolean("blackout", false), p.getBoolean("dnd", true), LockConfig.extraStep(p, entry))
    }

    /** The side key's press-and-hold launched the (pretend) digital assistant. */
    fun onAssist() {
        val view = overlay
        if (view != null) { if (Unlock.SIDE_HOLD in view.methods) unlock(); return }
        lockFrom(LockEntry.SIDE)
    }

    val isLocked get() = overlay != null
    val isPending get() = pending != null

    /** Lock now, or (deferred) show a small movable button that locks when tapped. */
    fun start(durationMs: Long, blackoutBars: Boolean, dnd: Boolean, deferred: Boolean) {
        if (!deferred) { lock(durationMs, blackoutBars, dnd); return }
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
                removePending(); lock(durationMs, blackoutBars, dnd); return true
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

    fun lock(durationMs: Long, blackoutBars: Boolean, dnd: Boolean) {
        if (overlay != null) return
        stopRepeat(); removeDying(); removePending(); clicker.close()
        val p = getSharedPreferences("p", MODE_PRIVATE)
        val methods = Unlock.parseList(p.getString("unlock_list", Unlock.DEFAULT_LIST))
            .toSet()
        var patterns = Patterns.load(p).map { Patterns.parse(it) }.filter { it.isNotEmpty() }
        if (patterns.isEmpty() && methods.isEmpty()) patterns = listOf(Patterns.DOUBLE_DOWN) // never lock someone in
        matchers = patterns.map { SequenceMatcher(it) }
        seqVolume = null; lastKeyAt = 0L
        val holdMs = p.getInt("hold_ms", 2000).coerceIn(300, 10000).toLong()
        val indicator = p.getBoolean("ind_notif", false)

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val endsAt = if (durationMs > 0) System.currentTimeMillis() + durationMs else 0L
        val view = LockView(this, LockOptions(
            blackout = blackoutBars, endsAt = endsAt, methods = methods, patterns = patterns,
            pill = p.getBoolean("ind_pill", true), hintOnTap = p.getBoolean("hint_tap", true),
            emojiOnTap = p.getBoolean("tap_emoji", false), blockSwipes = p.getBoolean("block_nav", true), holdMs = holdMs
        )) { unlock() }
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
        if (durationMs > 0) handler.postDelayed(unlockNow, durationMs)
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

    private var dying: LockView? = null

    private fun removeDying() {
        dying?.let { runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } }
        dying = null
    }

    fun unlock() {
        handler.removeCallbacks(unlockNow); handler.removeCallbacks(ticker); handler.removeCallbacks(expire)
        stopRepeat(); volume.hide()
        val v = overlay
        overlay = null
        if (v != null) {
            v.cleanup()
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            removeDying()
            // Touches go straight through from now on; the pill plays its evaporate animation, then the window goes.
            runCatching {
                val lp = v.layoutParams as WindowManager.LayoutParams
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                wm.updateViewLayout(v, lp)
            }
            dying = v
            v.evaporate { if (dying === v) removeDying() }
        }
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
