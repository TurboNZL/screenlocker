package com.example.screenlocker

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/**
 * Invisible activity that starts a lock and goes away. Reach it from the "Lock screen" launcher icon,
 * the icon long-press shortcut, or by assigning that app to the side key's "Press and hold".
 */
class LockShortcutActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = ScreenLockerService.instance
        if (s == null) {
            Toast.makeText(this, "Enable the Screen Locker accessibility service first", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } else s.lockFrom(LockEntry.SHORTCUT)
        finish()
        overridePendingTransition(0, 0)
    }
}
