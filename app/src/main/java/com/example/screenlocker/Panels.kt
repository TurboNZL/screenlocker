package com.example.screenlocker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper

/**
 * Persistent "status panel" notifications with buttons, one per overlay, each switched on or off in
 * its own tab. (The dimmer's lives in [Dimmer].)
 */
object Panels {
    const val LOCK = "com.example.screenlocker.PANEL_LOCK"
    const val VOL_UP = "com.example.screenlocker.PANEL_VOL_UP"
    const val VOL_DOWN = "com.example.screenlocker.PANEL_VOL_DOWN"
    const val VOL_SLIDER = "com.example.screenlocker.PANEL_VOL_SLIDER"
    private const val CHANNEL = "panel"
    private const val LOCK_ID = 3
    private const val VOL_ID = 4

    fun action(ctx: Context, a: String, label: String, icon: Int): Notification.Action {
        val pi = PendingIntent.getBroadcast(ctx, a.hashCode(), Intent(ctx, PanelActionReceiver::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(Icon.createWithResource(ctx, icon), label, pi).build()
    }

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).also {
        it.createNotificationChannel(NotificationChannel(CHANNEL, "Status panel controls", NotificationManager.IMPORTANCE_LOW))
    }

    /** Post or remove each panel notification to match the current settings. */
    fun refresh(ctx: Context) = runCatching {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val nm = nm(ctx)
        if (p.getBoolean("lock_panel", false)) {
            nm.notify(LOCK_ID, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_lock).setContentTitle("Screen Locker").setContentText("Tap Lock to lock the screen")
                .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
                .addAction(action(ctx, LOCK, "Lock", R.drawable.ic_lock)).build())
        } else nm.cancel(LOCK_ID)
        if (p.getBoolean("vol_panel", false)) updateVolume(ctx) else nm.cancel(VOL_ID)
    }

    fun updateVolume(ctx: Context) = runCatching {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        if (!p.getBoolean("vol_panel", false)) return@runCatching
        val level = ScreenLockerService.instance?.volume?.level
        nm(ctx).notify(VOL_ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_volume).setContentTitle("Volume")
            .setContentText(if (level != null) "$level%" else "Enable the accessibility service")
            .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
            .addAction(action(ctx, VOL_DOWN, "Down", R.drawable.ic_volume))
            .addAction(action(ctx, VOL_UP, "Up", R.drawable.ic_volume))
            .addAction(action(ctx, VOL_SLIDER, "Slider", R.drawable.ic_volume)).build())
    }

    fun cancelAll(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(LOCK_ID); nm.cancel(VOL_ID)
    }
}

class PanelActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = ScreenLockerService.instance ?: return
        when (intent.action) {
            Panels.LOCK -> {
                s.dismissShade()
                Handler(Looper.getMainLooper()).postDelayed({ s.lockFrom(LockEntry.PANEL) }, 350)
            }
            Panels.VOL_UP -> s.volume.step(true, showPanel = false)
            Panels.VOL_DOWN -> s.volume.step(false, showPanel = false)
            Panels.VOL_SLIDER -> { s.dismissShade(); Handler(Looper.getMainLooper()).postDelayed({ s.volume.show() }, 350) }
        }
    }
}
