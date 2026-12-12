package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Screen dimmer: a touch-through black layer over everything (status bar and notification shade included).
 * With "dark overlay remapping" the layer follows the system brightness slider: the lower the slider, the
 * darker the layer, so the normal slider effectively goes below its minimum.
 */
class Dimmer(private val svc: AccessibilityService) {
    private var view: View? = null
    val isOn get() = view != null
    private val handler = Handler(Looper.getMainLooper())
    private val wm get() = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs get() = svc.getSharedPreferences("p", Context.MODE_PRIVATE)
    private val persistent get() = prefs.getBoolean("dim_panel", false)
    private var lastPercent = -1
    private var observing = false
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { refresh() }
    }

    private fun brightness(): Int =
        runCatching { Settings.System.getInt(svc.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(255)

    /** Current overlay strength in percent. */
    fun percent(): Int =
        if (prefs.getBoolean("dim_remap", true)) Dimming.remap(brightness(), prefs.getInt("dim_strength", 60))
        else prefs.getInt("dim_level", 40).coerceIn(0, 90)

    private fun observe(on: Boolean) {
        if (on == observing) return
        observing = on
        val cr = svc.contentResolver
        if (on) {
            cr.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, observer)
            cr.registerContentObserver(Settings.System.getUriFor("screen_brightness_float"), false, observer)
        } else cr.unregisterContentObserver(observer)
    }

    fun turnOn() {
        removeView()
        val p = percent()
        val v = View(svc).apply { setBackgroundColor(color(p)) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP
        if (!prefs.getBoolean("dim_status", true)) {
            val id = svc.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) lp.y = svc.resources.getDimensionPixelSize(id)
        }
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(v, lp)
        view = v
        lastPercent = p
        observe(true)
        postNotification(p)
    }

    /** Settings changed (strength, fixed level, or the system brightness moved): re-apply. */
    fun refresh() {
        val v = view ?: return
        val p = percent()
        v.setBackgroundColor(color(p))
        if (p != lastPercent) { lastPercent = p; postNotification(p) }
    }

    /** The status-bar option changed: rebuild the layer. */
    fun restart() { if (isOn) turnOn() }

    fun hide() {
        observe(false)
        removeView()
        if (persistent) postOffNotification() else cancelNotification()
    }

    private fun removeView() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    fun close() { hide(); cancelNotification() }

    /** Keep the notification in step with the "always show dimmer controls" setting. */
    fun refreshPanel() { if (isOn) postNotification(percent()) else if (persistent) postOffNotification() else cancelNotification() }

    private fun cancelNotification() = svc.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)

    private fun action(a: String, label: String): Notification.Action {
        val pi = PendingIntent.getBroadcast(svc, a.hashCode(), Intent(svc, DimActionReceiver::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(Icon.createWithResource(svc, R.drawable.ic_dim), label, pi).build()
    }

    private fun postOffNotification() = runCatching {
        val nm = svc.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen dimmer", NotificationManager.IMPORTANCE_LOW))
        nm.notify(NOTIF_ID, Notification.Builder(svc, CHANNEL)
            .setSmallIcon(R.drawable.ic_dim).setContentTitle("Screen dimmer").setContentText("Off")
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(action(ON, "On")).build())
    }

    /** Ongoing notification with Less / More / Off. */
    private fun postNotification(percent: Int) = runCatching {
        val nm = svc.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen dimmer", NotificationManager.IMPORTANCE_LOW))
        val remap = prefs.getBoolean("dim_remap", true)
        nm.notify(NOTIF_ID, Notification.Builder(svc, CHANNEL)
            .setSmallIcon(R.drawable.ic_dim).setContentTitle("Screen dimmer")
            .setContentText(if (remap) "Extra darkness now: $percent% (follows the brightness slider)" else "Dim level: $percent%")
            .setProgress(90, percent, false).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(action(LESS, if (remap) "Weaker" else "Less")).addAction(action(MORE, if (remap) "Stronger" else "More"))
            .addAction(action(OFF, "Off"))
            .build())
    }

    companion object {
        const val LESS = "com.example.screenlocker.DIM_LESS"
        const val MORE = "com.example.screenlocker.DIM_MORE"
        const val OFF = "com.example.screenlocker.DIM_OFF"
        const val ON = "com.example.screenlocker.DIM_ON"
        private const val CHANNEL = "dimmer"
        private const val NOTIF_ID = 2
    }

    private fun color(percent: Int) = Color.argb(percent.coerceIn(0, 90) * 255 / 100, 0, 0, 0)
}

class DimActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = ScreenLockerService.instance ?: return
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val step = when (intent.action) {
            Dimmer.LESS -> -10
            Dimmer.MORE -> 10
            Dimmer.OFF -> { s.dimmer.hide(); return }
            Dimmer.ON -> { s.dimmer.turnOn(); return }
            else -> return
        }
        // Weaker / stronger adjusts the remapping strength; Less / More adjusts the fixed level.
        val key = if (p.getBoolean("dim_remap", true)) "dim_strength" else "dim_level"
        val def = if (key == "dim_strength") 60 else 40
        p.edit().putInt(key, (p.getInt(key, def) + step).coerceIn(0, 90)).apply()
        s.dimmer.refresh()
    }
}
