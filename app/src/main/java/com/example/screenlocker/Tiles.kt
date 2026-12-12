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
    /** False greys the tile out (the matching setting in the app is off). */
    open fun enabled(): Boolean = true

    override fun onStartListening() = refresh()

    override fun onClick() {
        if (!enabled()) return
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
        t.state = if (!enabled()) Tile.STATE_UNAVAILABLE else if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }
}

/** Lock: locks instantly, or shows the on-screen button first if "Require extra step" is on for the tile. */
class LockTileService : BaseTile() {
    override fun enabled() = LockConfig.enabled(getSharedPreferences("p", MODE_PRIVATE), LockEntry.TILE)
    override fun isOn(svc: ScreenLockerService) = svc.isLocked || svc.isPending
    override fun toggle(svc: ScreenLockerService) {
        if (svc.isPending) { svc.removePending(); return }
        if (svc.isLocked) return
        svc.dismissShade()
        Handler(Looper.getMainLooper()).postDelayed({ svc.lockFrom(LockEntry.TILE) }, 350)
    }
}

class DimTileService : BaseTile() {
    override fun isOn(svc: ScreenLockerService) = svc.dimmer.isOn
    override fun toggle(svc: ScreenLockerService) {
        if (svc.dimmer.isOn) svc.dimmer.hide() else svc.dimmer.turnOn()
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
