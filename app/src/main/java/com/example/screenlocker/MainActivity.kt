package com.example.screenlocker

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var store: SettingsStore
    private val ui = UiState()

    private fun svc() = ScreenLockerService.instance
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("p", MODE_PRIVATE)
        store = SettingsStore(prefs)
        @Suppress("DEPRECATION")
        ui.currentVersion = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"

        val actions = Actions(
            openAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            lock = {
                val s = svc()
                if (s == null) toast("Enable the accessibility service first")
                else {
                    s.lockNow()
                    moveTaskToBack(true) // return to the previous app; the shield stays on top
                }
            },
            removeFloating = { svc()?.removePending(); refresh() },
            askDnd = {
                toast("Allow Screen Locker on the next screen")
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            },
            askNotifications = { requestNotificationPermission() },
            toggleRecording = { toggleRecording(it) },
            accentChanged = { applyIcon() },
            toggleDimmer = {
                val s = svc()
                if (s == null) toast("Enable the accessibility service first")
                else {
                    if (s.dimmer.isOn) s.dimmer.hide()
                    else { requestNotificationPermission(); s.dimmer.turnOn() }
                    refresh()
                }
            },
            panelsChanged = { requestNotificationPermission(); svc()?.refreshPanels() },
            sideKeyToggled = { on -> if (on) { guideStage = 0; advanceSideKeyGuide() } else guideStage = -1 },
            openAssistantSettings = { openAssistantSettings() },
            openSideKeySettings = { openSideKeySettings() },
            dimLevelChanged = { svc()?.dimmer?.refresh() },
            dimStatusChanged = { svc()?.dimmer?.restart() },
            toggleClicker = {
                val s = svc()
                if (s == null) toast("Enable the accessibility service first")
                else { if (s.clicker.isShown) s.clicker.close() else s.clicker.show(); refresh() }
            },
            checkUpdate = { checkUpdate(false) },
            installUpdate = { installUpdate() }
        )
        setContent {
            val c = Color(Accent.from(store.accent.value).argb)
            MaterialTheme(colorScheme = darkColorScheme(primary = c, onPrimary = Color.Black, secondary = c, tertiary = c)) {
                MainScreen(store, ui, actions)
            }
        }
        checkUpdate(true)
    }

    // Side key set-up walks through two Settings pages: pick the assistant, then assign it to the side key.
    private var guideStage = -1

    private fun assistantSelected(): Boolean {
        val cr = contentResolver
        fun get(k: String) = runCatching { Settings.Secure.getString(cr, k) }.getOrNull() ?: ""
        return get("assistant").startsWith(packageName) || get("voice_interaction_service").startsWith(packageName)
    }

    private fun openAssistantSettings() {
        toast("Choose Screen Locker as the Digital assistant app")
        runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun openSideKeySettings() {
        toast("Side key → Press and hold → Digital assistant")
        // There's no public page for this one; open Settings and describe the way.
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }

    private fun advanceSideKeyGuide() {
        when (guideStage) {
            0 -> if (assistantSelected()) { guideStage = 1; advanceSideKeyGuide() } else { guideStage = 1; openAssistantSettings() }
            1 -> if (assistantSelected()) { guideStage = 2; openSideKeySettings() } else {
                guideStage = -1; toast("Screen Locker isn't the digital assistant yet. Use the buttons under Side key to try again")
            }
            2 -> guideStage = -1
        }
    }

    /** Switch the launcher icon to the one matching the accent (enable the new alias first so there is always one). */
    private fun applyIcon() {
        if (!store.iconFollows.value) return
        val chosen = Accent.from(store.accent.value)
        fun set(a: Accent, on: Boolean) = packageManager.setComponentEnabledSetting(
            ComponentName(packageName, "$packageName.Icon${a.alias}"),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
        runCatching {
            set(chosen, true)
            Accent.values().filter { it != chosen }.forEach { set(it, false) }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }

    private fun toggleRecording(i: Int) {
        if (ui.recordingIndex != i) { ui.recordingIndex = i; ui.recorded = "" }
        else if (ui.recorded.isEmpty()) toast("Press at least one volume key")
        else {
            store.patterns = store.patterns.toMutableList().also { if (i in it.indices) it[i] = ui.recorded }
            ui.recordingIndex = -1
        }
    }

    private var keyDownAt = 0L

    private fun isVolume(k: Int) = k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN

    // Recording: a quick press is a tap, a press held for a quarter second or more is a hold (with its length).
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (ui.recording && isVolume(keyCode)) {
            if (event.repeatCount == 0) keyDownAt = event.eventTime
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (ui.recording && isVolume(keyCode)) {
            val steps = Patterns.parse(ui.recorded)
            if (steps.size < 10) {
                val held = event.eventTime - keyDownAt
                steps.plus(PatternStep(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 'U' else 'D',
                    if (held >= Patterns.HOLD_THRESHOLD_MS) held / 50 * 50 else 0L)).let { ui.recorded = Patterns.serialize(it) }
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun checkUpdate(silent: Boolean) {
        if (!silent) ui.updateStatus = "Checking..."
        Thread {
            val r = runCatching { Updater.fetchLatest() }
            runOnUiThread {
                val info = r.getOrNull()
                when {
                    r.isFailure -> ui.updateStatus = if (silent) "" else "Couldn't check (no connection?)"
                    info != null && Versions.isNewer(info.version, ui.currentVersion) -> {
                        ui.update = info; ui.updateStatus = "Update available: ${info.version}"
                    }
                    else -> { ui.update = null; ui.updateStatus = if (silent) "" else "You're up to date" }
                }
            }
        }.start()
    }

    private fun installUpdate() {
        val info = ui.update ?: return
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Allow installs from Screen Locker, then press Install again")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        ui.updateStatus = "Downloading..."
        Thread {
            val r = runCatching { Updater.download(this, info.url) { p -> runOnUiThread { ui.updateStatus = "Downloading $p%" } } }
            runOnUiThread {
                val file = r.getOrNull()
                if (file == null) ui.updateStatus = "Download failed"
                else runCatching { Updater.install(this, file) }
                    .onSuccess { ui.updateStatus = "Installing..." }
                    .onFailure { ui.updateStatus = "Couldn't start install: ${it.message}" }
            }
        }.start()
    }

    private fun refresh() {
        val s = svc()
        ui.serviceOn = s != null
        ui.dndGranted = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        ui.assistantSet = assistantSelected()
        ui.pending = s?.isPending == true
        ui.dimOn = s?.dimmer?.isOn == true
        ui.clickerOn = s?.clicker?.isShown == true
        store.dimLevel.reload()
    }

    override fun onResume() { super.onResume(); refresh(); svc()?.refreshPanels(); if (guideStage > 0) advanceSideKeyGuide() }
}
