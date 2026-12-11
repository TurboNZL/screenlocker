package com.example.screenlocker

import android.app.NotificationManager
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
                    s.lockFrom(LockEntry.APP)
                    moveTaskToBack(true) // return to the previous app; the shield stays on top
                }
            },
            removeFloating = { svc()?.removePending(); refresh() },
            askDnd = {
                toast("Allow Screen Locker on the next screen")
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            },
            askNotifications = { requestNotificationPermission() },
            toggleRecording = { toggleRecording() },
            toggleDimmer = {
                val s = svc()
                if (s == null) toast("Enable the accessibility service first")
                else {
                    if (s.dimmer.isOn) s.dimmer.hide()
                    else { requestNotificationPermission(); s.dimmer.show(store.dimLevel.value, store.dimStatus.value) }
                    refresh()
                }
            },
            showDimSlider = { svc()?.dimmer?.showSlider() ?: toast("Enable the accessibility service first") },
            showVolumePanel = { svc()?.volume?.show() ?: toast("Enable the accessibility service first") },
            panelsChanged = { requestNotificationPermission(); svc()?.refreshPanels() },
            dimLevelChanged = { svc()?.dimmer?.let { d -> if (d.isOn) d.setLevel(it) } },
            dimStatusChanged = { svc()?.dimmer?.let { d -> if (d.isOn) d.show(store.dimLevel.value, store.dimStatus.value) } },
            toggleClicker = {
                val s = svc()
                if (s == null) toast("Enable the accessibility service first")
                else { if (s.clicker.isShown) s.clicker.close() else s.clicker.show(); refresh() }
            },
            checkUpdate = { checkUpdate(false) },
            installUpdate = { installUpdate() }
        )
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { MainScreen(store, ui, actions) } }
        checkUpdate(true)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }

    private fun toggleRecording() {
        if (!ui.recording) { ui.recording = true; ui.recorded = "" }
        else if (ui.recorded.isEmpty()) toast("Press at least one volume key")
        else { store.pattern.value = ui.recorded; ui.recording = false }
        svc()?.bypassVolume = ui.recording // let the volume keys reach this screen while recording
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (ui.recording && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.repeatCount == 0 && ui.recorded.length < 10)
                ui.recorded += if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 'U' else 'D'
            return true
        }
        return super.onKeyDown(keyCode, event)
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
        if (store.dnd.value && !ui.dndGranted) store.dnd.value = false
        ui.pending = s?.isPending == true
        ui.dimOn = s?.dimmer?.isOn == true
        ui.clickerOn = s?.clicker?.isShown == true
        store.dimLevel.reload()
    }

    override fun onResume() { super.onResume(); refresh(); svc()?.bypassVolume = ui.recording }
    override fun onPause() { svc()?.bypassVolume = false; super.onPause() }
}
