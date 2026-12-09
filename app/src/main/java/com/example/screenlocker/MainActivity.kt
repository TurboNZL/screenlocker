package com.example.screenlocker

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var status: TextView
    private lateinit var durations: RadioGroup
    private lateinit var dndBox: CheckBox
    private lateinit var removeBtn: Button
    private lateinit var patternText: TextView
    private lateinit var recordBtn: Button
    private lateinit var dimBtn: Button
    private lateinit var clickerBtn: Button
    private var recording = false
    private val rec = StringBuilder()
    private var pad = 0
    private val choices = listOf("15 minutes" to 15, "30 minutes" to 30, "60 minutes" to 60, "Until I unlock it" to 0)

    private fun svc() = ScreenLockerService.instance
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun btn(t: String, onClick: () -> Unit) = Button(this).apply { text = t; setOnClickListener { onClick() } }
    private fun header(t: String) = TextView(this).apply {
        text = t; textSize = 20f; setTextColor(0xFF7CC4FF.toInt()); setPadding(0, pad, 0, pad / 3)
    }
    private fun note(t: String) = TextView(this).apply { text = t; setTextColor(0xFFBBBBBB.toInt()) }
    private fun toggle(t: String, key: String, def: Boolean, after: (Boolean) -> Unit = {}) = CheckBox(this).apply {
        text = t; isChecked = prefs.getBoolean(key, def)
        setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(key, on).apply(); after(on) }
    }
    private fun numberField(key: String, def: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(prefs.getInt(key, def).toString())
        addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putInt(key, s.toString().toIntOrNull() ?: def).apply()
            }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
    }
    private fun unlockSpinner(key: String, def: Unlock): Spinner {
        val all = Unlock.values()
        return Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, all.map { it.label })
            setSelection(all.indexOf(Unlock.from(prefs.getString(key, def.name))))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    prefs.edit().putString(key, all[pos].name).apply()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
    }
    private fun arrows(s: String) = s.map { if (it == 'U') '▲' else '▼' }.joinToString(" ")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("p", MODE_PRIVATE)
        pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        root.addView(TextView(this).apply { text = "Screen Locker"; textSize = 28f; setTextColor(0xFFFFFFFF.toInt()) })
        status = TextView(this).apply { setPadding(0, pad / 2, 0, pad / 2) }
        root.addView(status)
        root.addView(btn("Enable Screen Locker accessibility service") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        // ---------- Lock ----------
        root.addView(header("Touch lock"))
        durations = RadioGroup(this)
        val saved = prefs.getInt("minutes", 30)
        choices.forEachIndexed { i, (label, min) ->
            durations.addView(RadioButton(this).apply { id = 100 + i; text = label; isChecked = (min == saved) })
        }
        durations.setOnCheckedChangeListener { _, id ->
            prefs.edit().putInt("minutes", choices[id - 100].second).apply()
        }
        root.addView(durations)
        root.addView(toggle("Show a movable on-screen button to tap when ready (Quick Settings tile too). Off = lock instantly",
            "floating", true))
        root.addView(toggle("Lock indicator: status bar icon and a small timer pill", "indicator", true) { on ->
            if (on && Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        })
        root.addView(toggle("Black out status bar and nav buttons", "blackout", false))
        dndBox = toggle("Do Not Disturb while locked (hides notification popups)", "dnd", false) { on ->
            if (on && !getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
                toast("Allow Screen Locker on the next screen")
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
        root.addView(dndBox)

        root.addView(header("Unlock methods (pick two)"))
        root.addView(unlockSpinner("unlock1", Unlock.TAP_THEN_VOLUME))
        root.addView(unlockSpinner("unlock2", Unlock.HOLD_VOLUMES))
        patternText = note("")
        recordBtn = btn("Record my volume pattern") { toggleRecording() }
        root.addView(patternText)
        root.addView(recordBtn)
        showPattern()

        removeBtn = btn("Remove floating button") { svc()?.removePending(); onResume() }
        root.addView(btn("LOCK SCREEN") {
            val s = svc()
            val none = listOf("unlock1" to Unlock.TAP_THEN_VOLUME, "unlock2" to Unlock.HOLD_VOLUMES)
                .all { Unlock.from(prefs.getString(it.first, it.second.name)) == Unlock.NONE }
            when {
                s == null -> toast("Enable the accessibility service first")
                none -> toast("Pick at least one unlock method")
                else -> {
                    s.start(prefs.getInt("minutes", 30), prefs.getBoolean("blackout", false),
                        prefs.getBoolean("dnd", false), prefs.getBoolean("floating", true))
                    moveTaskToBack(true) // return to the previous app; the shield stays on top
                }
            }
        }.apply { textSize = 20f })
        root.addView(removeBtn)

        // ---------- Dimmer ----------
        root.addView(header("Screen dimmer"))
        root.addView(note("Dims everything below your minimum brightness, including the status bar and notification panel. Touches pass straight through."))
        val level = TextView(this)
        fun levelText(p: Int) { level.text = "Dim level: $p%" }
        levelText(prefs.getInt("dim_level", 40))
        root.addView(level)
        root.addView(SeekBar(this).apply {
            max = 90; progress = prefs.getInt("dim_level", 40)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.edit().putInt("dim_level", p).apply(); levelText(p)
                    svc()?.dimmer?.let { if (it.isOn) it.setLevel(p) }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        root.addView(toggle("Include the status bar", "dim_status", true) {
            svc()?.dimmer?.let { if (it.isOn) it.show(prefs.getInt("dim_level", 40), it.let { _ -> prefs.getBoolean("dim_status", true) }) }
        })
        dimBtn = btn("") {
            val s = svc()
            if (s == null) toast("Enable the accessibility service first")
            else {
                if (s.dimmer.isOn) s.dimmer.hide()
                else s.dimmer.show(prefs.getInt("dim_level", 40), prefs.getBoolean("dim_status", true))
                onResume()
            }
        }
        root.addView(dimBtn)

        // ---------- Auto clicker ----------
        root.addView(header("Auto clicker"))
        root.addView(note("Drag the numbered markers onto what you want tapped. Use + for more targets (multi-target taps them in order, one per interval), ▶ to start, ✕ to close."))
        root.addView(note("Interval between taps (ms, minimum 50)"))
        root.addView(numberField("ac_interval", 500))
        root.addView(note("Stop after this many taps (0 = never)"))
        root.addView(numberField("ac_max", 0))
        clickerBtn = btn("") {
            val s = svc()
            if (s == null) toast("Enable the accessibility service first")
            else {
                if (s.clicker.isShown) s.clicker.close() else s.clicker.show()
                onResume()
            }
        }
        root.addView(clickerBtn)

        root.addView(note("\nAll three also have Quick Settings tiles: edit your panel and add Screen Locker, Screen dimmer and Auto clicker."))
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun showPattern() {
        val p = prefs.getString("pattern", "UUDD") ?: "UUDD"
        patternText.text = "Pattern: " + arrows(p)
        recordBtn.text = "Record my volume pattern"
    }

    private fun toggleRecording() {
        if (!recording) {
            recording = true; rec.clear()
            patternText.text = "Press your volume keys now (3 to 10 presses), then tap Save"
            recordBtn.text = "Save pattern"
        } else if (rec.length < 3) {
            toast("Use at least 3 presses")
        } else {
            recording = false
            prefs.edit().putString("pattern", rec.toString()).apply()
            showPattern()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (recording && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.repeatCount == 0 && rec.length < 10) rec.append(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 'U' else 'D')
            patternText.text = "Recording: " + arrows(rec.toString())
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        val s = svc()
        val dnd = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        status.text = "Accessibility service: " + (if (s != null) "ON" else "OFF (required)") +
            "\nDo Not Disturb access: " + (if (dnd) "granted" else "not granted (optional)")
        if (dndBox.isChecked && !dnd) dndBox.isChecked = false
        removeBtn.visibility = if (s?.isPending == true) View.VISIBLE else View.GONE
        dimBtn.text = if (s?.dimmer?.isOn == true) "Turn dimmer off" else "Turn dimmer on"
        clickerBtn.text = if (s?.clicker?.isShown == true) "Close clicker controls" else "Show clicker controls"
    }
}
