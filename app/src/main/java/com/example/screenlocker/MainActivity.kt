package com.example.screenlocker

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var durations: RadioGroup
    private lateinit var blackout: CheckBox
    private lateinit var dndBox: CheckBox
    private lateinit var deferBox: CheckBox
    private lateinit var removeBtn: Button
    private val choices = listOf("15 minutes" to 15, "30 minutes" to 30, "60 minutes" to 60, "Until I unlock it" to 0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        fun btn(t: String, onClick: () -> Unit) = Button(this).apply { text = t; setOnClickListener { onClick() } }
        root.addView(TextView(this).apply { text = "Screen Locker"; textSize = 28f; setTextColor(0xFFFFFFFF.toInt()) })
        status = TextView(this).apply { setPadding(0, pad / 2, 0, pad / 2) }
        root.addView(status)
        root.addView(btn("Enable Screen Locker accessibility service") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        durations = RadioGroup(this).apply { setPadding(0, pad, 0, 0) }
        val saved = prefs.getInt("minutes", 30)
        choices.forEachIndexed { i, (label, min) ->
            durations.addView(RadioButton(this).apply { id = 100 + i; text = label; isChecked = (min == saved) })
        }
        root.addView(durations)
        blackout = CheckBox(this).apply { text = "Black out status bar and nav buttons"; isChecked = prefs.getBoolean("blackout", true) }
        root.addView(blackout)
        dndBox = CheckBox(this).apply {
            text = "Do Not Disturb while locked (hides notification popups)"
            isChecked = prefs.getBoolean("dnd", false)
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("dnd", on).apply()
                if (on && !getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
                    toast("Allow Screen Locker on the next screen")
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
            }
        }
        root.addView(dndBox)
        deferBox = CheckBox(this).apply {
            text = "Show a movable on-screen button to tap when ready (applies to the Quick Settings tile too). Off = lock instantly"
            isChecked = prefs.getBoolean("floating", true)
        }
        root.addView(deferBox)

        root.addView(btn("LOCK SCREEN") {
            val svc = ScreenLockerService.instance
            if (svc == null) { toast("Enable the accessibility service first "); return@btn }
            val min = choices[durations.checkedRadioButtonId - 100].second
            prefs.edit().putInt("minutes", min).putBoolean("blackout", blackout.isChecked).putBoolean("dnd", dndBox.isChecked).putBoolean("floating", deferBox.isChecked).apply()
            svc.start(min, blackout.isChecked, dndBox.isChecked, deferBox.isChecked)
            moveTaskToBack(true) // return to the previous app; the shield stays on top
        }.apply { textSize = 20f })
        removeBtn = btn("Remove floating button") { ScreenLockerService.instance?.removePending(); onResume() }
        root.addView(removeBtn)
        root.addView(TextView(this).apply {
            setPadding(0, pad, 0, 0)
            text = "To unlock: double-tap the screen to reveal a small lock button (drag it wherever you like), double-tap that button, then press a volume button. Or hold both volume buttons until the lock icon fills up."
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val a11y = ScreenLockerService.instance != null
        val dnd = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        status.text = "Accessibility service: " + (if (a11y) "ON" else "OFF (required)") +
            "\nDo Not Disturb access: " + (if (dnd) "granted" else "not granted (optional)")
        if (dndBox.isChecked && !dnd) dndBox.isChecked = false
        removeBtn.visibility = if (ScreenLockerService.instance?.isPending == true) View.VISIBLE else View.GONE
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
