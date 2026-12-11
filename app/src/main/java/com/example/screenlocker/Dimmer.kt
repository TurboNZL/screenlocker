package com.example.screenlocker

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Screen dimmer: a touch-through black layer over everything. Because it is an accessibility
 * overlay it also dims the status bar and the notification shade.
 */
class Dimmer(private val svc: AccessibilityService) {
    private var view: View? = null
    val isOn get() = view != null
    private val wm get() = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs get() = svc.getSharedPreferences("p", Context.MODE_PRIVATE)
    private val panel = SliderPanel(svc, Gravity.START)
    private val persistent get() = prefs.getBoolean("dim_panel", false)

    /** A draggable brightness slider on the left edge. Dragging turns the dimmer on if it was off. */
    fun showSlider() {
        panel.view.onChange = { f ->
            val pct = (f * 90).toInt()
            prefs.edit().putInt("dim_level", pct).apply()
            if (isOn) setLevel(pct) else { show(pct, prefs.getBoolean("dim_status", true)); panel.toFront() }
        }
        panel.view.onTouched = { panel.keepAlive() }
        panel.view.onIconTap = {
            if (isOn) hide() else { show(prefs.getInt("dim_level", 40), prefs.getBoolean("dim_status", true)); panel.toFront() }
            panel.view.icon = if (isOn) "🌙" else "☀"
        }
        panel.show(prefs.getInt("dim_level", 40) / 90f, if (isOn) "🌙" else "☀")
    }

    /** Keep the notification in step with the "always show dimmer controls" setting. */
    fun refreshPanel() { if (isOn) postNotification(prefs.getInt("dim_level", 40)) else if (persistent) postOffNotification() else cancelNotification() }

    fun show(percent: Int, includeStatusBar: Boolean) {
        hide()
        val v = View(svc).apply { setBackgroundColor(color(percent)) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP
        if (!includeStatusBar) {
            val id = svc.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) lp.y = svc.resources.getDimensionPixelSize(id)
        }
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(v, lp)
        view = v
        postNotification(percent)
    }

    fun setLevel(percent: Int) {
        view?.setBackgroundColor(color(percent))
        if (view != null) postNotification(percent.coerceIn(0, 90))
    }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        if (persistent) postOffNotification() else cancelNotification()
    }

    fun close() { hide(); panel.hide(); cancelNotification() }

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
            .addAction(action(ON, "On")).addAction(action(SLIDER, "Slider")).build())
    }

    /** Ongoing notification with Less / More / Slider (Off: tap the notification), since apps can't add to the system brightness slider. */
    private fun postNotification(percent: Int) = runCatching {
        val nm = svc.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen dimmer", NotificationManager.IMPORTANCE_LOW))
        val off = PendingIntent.getBroadcast(svc, OFF.hashCode(), Intent(svc, DimActionReceiver::class.java).setAction(OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIF_ID, Notification.Builder(svc, CHANNEL)
            .setSmallIcon(R.drawable.ic_dim).setContentTitle("Screen dimmer").setContentText("Dim level: $percent%  ·  tap to turn off").setContentIntent(off)
            .setProgress(90, percent, false).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(action(LESS, "Less")).addAction(action(MORE, "More")).addAction(action(SLIDER, "Slider"))
            .build())
    }

    companion object {
        const val LESS = "com.example.screenlocker.DIM_LESS"
        const val MORE = "com.example.screenlocker.DIM_MORE"
        const val OFF = "com.example.screenlocker.DIM_OFF"
        const val ON = "com.example.screenlocker.DIM_ON"
        const val SLIDER = "com.example.screenlocker.DIM_SLIDER"
        private const val CHANNEL = "dimmer"
        private const val NOTIF_ID = 2
    }

    private fun color(percent: Int) = Color.argb(percent.coerceIn(0, 90) * 255 / 100, 0, 0, 0)
}

class DimActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = ScreenLockerService.instance ?: return
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        var level = p.getInt("dim_level", 40)
        when (intent.action) {
            Dimmer.LESS -> level -= 10
            Dimmer.MORE -> level += 10
            Dimmer.OFF -> { s.dimmer.hide(); return }
            Dimmer.ON -> { s.dimmer.show(level, p.getBoolean("dim_status", true)); return }
            Dimmer.SLIDER -> {
                s.dismissShade()
                Handler(Looper.getMainLooper()).postDelayed({ s.dimmer.showSlider() }, 350)
                return
            }
            else -> return
        }
        level = level.coerceIn(0, 90)
        p.edit().putInt("dim_level", level).apply()
        s.dimmer.setLevel(level)
    }
}
