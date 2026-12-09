package com.example.screenlocker

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: tap it to lock the screen with your last-used settings. */
class LockTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        val svc = ScreenLockerService.instance
        if (svc == null) {
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34)
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION") startActivityAndCollapse(i)
            return
        }
        val p = getSharedPreferences("p", MODE_PRIVATE)
        svc.dismissShade()
        Handler(Looper.getMainLooper()).postDelayed({
            svc.start(p.getInt("minutes", 30), p.getBoolean("blackout", true), p.getBoolean("dnd", false), p.getBoolean("floating", true))
        }, 350)
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (ScreenLockerService.instance?.isLocked == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }
}
