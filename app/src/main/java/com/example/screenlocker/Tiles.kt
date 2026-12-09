package com.example.screenlocker

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

abstract class BaseTile : TileService() {
    abstract fun isOn(svc: ScreenLockerService): Boolean
    abstract fun toggle(svc: ScreenLockerService)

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
        toggle(svc)
        refresh()
        Handler(Looper.getMainLooper()).postDelayed({ refresh() }, 700)
    }

    private fun refresh() {
        val t = qsTile ?: return
        val on = ScreenLockerService.instance?.let { isOn(it) } == true
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }
}

/** Lock: shows the on-screen button (default) or locks instantly, per the app setting. */
class LockTileService : BaseTile() {
    override fun isOn(svc: ScreenLockerService) = svc.isLocked || svc.isPending
    override fun toggle(svc: ScreenLockerService) {
        if (svc.isPending) { svc.removePending(); return }
        if (svc.isLocked) return
        val p = getSharedPreferences("p", MODE_PRIVATE)
        svc.dismissShade()
        Handler(Looper.getMainLooper()).postDelayed({
            svc.start(p.getInt("minutes", 30), p.getBoolean("blackout", false),
                p.getBoolean("dnd", false), p.getBoolean("floating", true))
        }, 350)
    }
}

class DimTileService : BaseTile() {
    override fun isOn(svc: ScreenLockerService) = svc.dimmer.isOn
    override fun toggle(svc: ScreenLockerService) {
        val p = getSharedPreferences("p", MODE_PRIVATE)
        if (svc.dimmer.isOn) svc.dimmer.hide()
        else svc.dimmer.show(p.getInt("dim_level", 40), p.getBoolean("dim_status", true))
    }
}

class ClickerTileService : BaseTile() {
    override fun isOn(svc: ScreenLockerService) = svc.clicker.isShown
    override fun toggle(svc: ScreenLockerService) {
        if (svc.clicker.isShown) { svc.clicker.close(); return }
        svc.dismissShade()
        Handler(Looper.getMainLooper()).postDelayed({ svc.clicker.show() }, 350)
    }
}
