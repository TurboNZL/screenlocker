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

/** Persistent status panel notification with a Lock button (the dimmer's lives in [Dimmer]). */
object Panels {
    const val LOCK = "com.example.screenlocker.PANEL_LOCK"
    private const val CHANNEL = "panel"
    private const val LOCK_ID = 3

    /** Post or remove the notification to match the "Status panel button" entry point setting. */
    fun refresh(ctx: Context) = runCatching {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (LockConfig.enabled(p, LockEntry.PANEL)) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Status panel controls", NotificationManager.IMPORTANCE_LOW))
            val pi = PendingIntent.getBroadcast(ctx, LOCK.hashCode(), Intent(ctx, PanelActionReceiver::class.java).setAction(LOCK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(LOCK_ID, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_lock).setContentTitle("Screen Locker").setContentText("Tap Lock to lock the screen")
                .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
                .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_lock), "Lock", pi).build())
                .build())
        } else nm.cancel(LOCK_ID)
    }

    fun cancelAll(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(LOCK_ID)
}

class PanelActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = ScreenLockerService.instance ?: return
        if (intent.action == Panels.LOCK) {
            s.dismissShade()
            Handler(Looper.getMainLooper()).postDelayed({ s.lockFrom(LockEntry.PANEL) }, 350)
        }
    }
}
