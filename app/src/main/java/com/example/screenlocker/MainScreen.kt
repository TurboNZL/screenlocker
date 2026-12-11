package com.example.screenlocker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Accent = Color(0xFF7CC4FF)

private val tabs = listOf("Lock", "Dimmer", "Clicker", "About")

@Composable
fun MainScreen(store: SettingsStore, ui: UiState, a: Actions) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
                Text("Screen Locker", fontSize = 28.sp, color = Color.White)
                // Only show what still needs doing; once a permission is detected its prompt disappears.
                if (!ui.serviceOn) {
                    Spacer(Modifier.height(8.dp))
                    Text("Accessibility service is OFF (required)", Modifier.testTag("status"))
                    Button(onClick = a.openAccessibility, modifier = Modifier.testTag("enable_service")) {
                        Text("Enable Screen Locker accessibility service")
                    }
                }
            }
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Color.Black, contentColor = Accent, edgePadding = 12.dp) {
                tabs.forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, modifier = Modifier.testTag("tab_$i"),
                        text = { Text(t) })
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp)) {
                when (tab) {
                    0 -> LockTab(store, ui, a)
                    1 -> DimmerTab(store, ui, a)
                    2 -> ClickerTab(store, ui, a)
                    else -> AboutTab(ui, a)
                }
            }
        }
    }
}

@Composable
private fun Note(t: String) = Text(t, color = Color(0xFFBBBBBB))

@Composable
private fun LockTab(store: SettingsStore, ui: UiState, a: Actions) {
    Header("Touch lock", first = true)
    listOf("15 minutes" to 15, "30 minutes" to 30, "60 minutes" to 60, "Until I unlock it" to 0).forEach { (label, min) ->
        Row(
            Modifier.fillMaxWidth().selectable(store.minutes.value == min, role = Role.RadioButton) { store.minutes.value = min },
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = store.minutes.value == min, onClick = null, modifier = Modifier.testTag("dur_$min"))
            Text(label, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp))
        }
    }
    SwitchRow("Lock indicator: status bar icon and a small timer pill", store.indicator.value, "sw_indicator") {
        store.indicator.value = it; if (it) a.askNotifications()
    }
    SwitchRow("Black out status bar and nav buttons", store.blackout.value, "sw_blackout") { store.blackout.value = it }
    SwitchRow("Block the swipe-up that reveals the navigation bar (covers it if it appears)", store.blockNav.value, "sw_block_nav") { store.blockNav.value = it }
    SwitchRow("Do Not Disturb while locked (hides notification popups; media keeps playing)", store.dnd.value, "sw_dnd") {
        store.dnd.value = it; if (it && !ui.dndGranted) a.askDnd()
    }

    Header("Ways to start a lock")
    Note("Each entry point can add an extra step: a small movable button you tap to start the lock. Off = it locks instantly.")
    LockEntry.values().forEach { e ->
        SwitchRow("${e.label}: extra step", store.extra.getValue(e).value, "sw_extra_${e.name.lowercase()}") { store.extra.getValue(e).value = it }
    }
    SwitchRow("Status panel button: keep a notification with a Lock button", store.lockPanel.value, "sw_lock_panel") {
        store.lockPanel.value = it; a.panelsChanged()
    }
    Note("Side key (Samsung): Settings → Apps → Choose default apps → Digital assistant app → Screen Locker, then Settings → Advanced features → " +
        "Side key → Press and hold → Wake Bixby. Holding the side key then locks. (Screen Locker is not a real assistant; it only borrows that slot.) " +
        "There is also a \"Lock screen\" icon, and long-pressing the app icon offers it too.")

    Header("Volume controls")
    Note("Takes over the hardware volume keys: the volume changes without the system popup, and a slider appears on the right edge instead. " +
        "Drag it, or tap the icon at its foot to switch between Media and Ring. During calls the keys control call volume. Locked, the keys only unlock.")
    SwitchRow("Use my own volume slider instead of the system one", store.volOn.value, "sw_vol_on") { store.volOn.value = it }
    SwitchRow("Status panel button: keep a notification with Volume Down / Up", store.volPanel.value, "sw_vol_panel") {
        store.volPanel.value = it; a.panelsChanged()
    }
    Button(onClick = a.showVolumePanel, modifier = Modifier.testTag("vol_show")) { Text("Show the slider now") }

    Header("Unlock methods")
    Note("Use as many as you like. Any one of them unlocks.")
    store.methods.forEachIndexed { i, m ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            MethodPicker(m, i, Modifier.weight(1f)) { picked -> store.methods = store.methods.toMutableList().also { it[i] = picked }.distinct() }
            TextButton(enabled = store.methods.size > 1, onClick = {
                store.methods = store.methods.toMutableList().also { it.removeAt(i) }
            }, modifier = Modifier.testTag("remove_$i")) { Text("Remove") }
        }
    }
    val unused = Unlock.choices.filter { it !in store.methods }
    Button(enabled = unused.isNotEmpty(), onClick = { store.methods = store.methods + unused.first() },
        modifier = Modifier.testTag("add_method")) { Text("Add unlock method") }
    NumField("Hold time for the hold methods (ms)", store.holdMs.value, "hold_ms") { store.holdMs.value = it }
    Text("Volume key pattern: " + store.pattern.value.map { if (it == 'U') '▲' else '▼' }.joinToString(" "),
        Modifier.testTag("pattern"))
    if (ui.recording) {
        Text("Press your volume keys now: " + ui.recorded.map { if (it == 'U') '▲' else '▼' }.joinToString(" "))
    }
    OutlinedButton(onClick = a.toggleRecording, modifier = Modifier.testTag("record")) {
        Text(if (ui.recording) "Save pattern" else "Record my volume pattern (1 to 10 presses)")
    }

    Spacer(Modifier.height(12.dp))
    Button(onClick = a.lock, modifier = Modifier.fillMaxWidth().testTag("lock")) { Text("LOCK SCREEN", fontSize = 20.sp) }
    if (ui.pending) OutlinedButton(onClick = a.removeFloating) { Text("Remove floating button") }
}

@Composable
private fun DimmerTab(store: SettingsStore, ui: UiState, a: Actions) {
    Header("Screen dimmer", first = true)
    Note("Dims everything below your minimum brightness, including the status bar and notification panel. Touches pass straight through. " +
        "Android notifications can't hold a slider, so the notification has Less / More / Slider buttons: Slider pops up a draggable brightness slider on the left edge.")
    Text("Dim level: ${store.dimLevel.value}%", Modifier.testTag("dim_text"))
    Slider(value = store.dimLevel.value.toFloat(), valueRange = 0f..90f, modifier = Modifier.testTag("dim_slider"),
        onValueChange = { store.dimLevel.value = it.toInt(); a.dimLevelChanged(it.toInt()) })
    SwitchRow("Include the status bar", store.dimStatus.value, "sw_dim_status") { store.dimStatus.value = it; a.dimStatusChanged() }
    SwitchRow("Status panel button: keep the dimmer notification even when it's off", store.dimPanel.value, "sw_dim_panel") {
        store.dimPanel.value = it; a.panelsChanged()
    }
    Button(onClick = a.toggleDimmer, modifier = Modifier.testTag("dim_toggle")) {
        Text(if (ui.dimOn) "Turn dimmer off" else "Turn dimmer on")
    }
    OutlinedButton(onClick = a.showDimSlider, modifier = Modifier.testTag("dim_slider_show")) { Text("Show the slider now") }
}

@Composable
private fun ClickerTab(store: SettingsStore, ui: UiState, a: Actions) {
    Header("Auto clicker", first = true)
    Note("Drag the numbered markers onto what you want tapped. Use + for more targets (multi-target taps them in order, one per interval), " +
        "▶ to start, ✕ to close.")
    NumField("Interval between taps (ms, minimum 50)", store.acInterval.value, "ac_interval") { store.acInterval.value = it }
    NumField("Stop after this many taps (0 = never)", store.acMax.value, "ac_max") { store.acMax.value = it }
    Button(onClick = a.toggleClicker, modifier = Modifier.testTag("clicker_toggle")) {
        Text(if (ui.clickerOn) "Close clicker controls" else "Show clicker controls")
    }
}

@Composable
private fun AboutTab(ui: UiState, a: Actions) {
    Header("Updates", first = true)
    Text("Installed: ${ui.currentVersion}", Modifier.testTag("version"))
    OutlinedButton(onClick = a.checkUpdate, modifier = Modifier.testTag("check_update")) { Text("Check for updates") }
    ui.update?.let {
        Button(onClick = a.installUpdate, modifier = Modifier.testTag("install_update")) { Text("Install ${it.version}") }
    }
    if (ui.updateStatus.isNotEmpty()) Text(ui.updateStatus, Modifier.testTag("update_status"))
    Spacer(Modifier.height(16.dp))
    Note("Tiles: edit your Quick Settings panel and add Screen Locker, Screen dimmer and Auto clicker. Hold a tile to open this app.")
}

@Composable
private fun Header(t: String, first: Boolean = false) {
    if (!first) Spacer(Modifier.height(20.dp))
    Text(t, fontSize = 20.sp, color = Accent)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun MethodPicker(current: Unlock, index: Int, modifier: Modifier, onPick: (Unlock) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().testTag("method_$index")) { Text(current.label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Unlock.choices.forEach {
                DropdownMenuItem(text = { Text(it.label) }, onClick = { open = false; onPick(it) })
            }
        }
    }
}

@Composable
private fun NumField(label: String, value: Int, tag: String, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text, singleLine = true, label = { Text(label) },
        onValueChange = { s -> text = s.filter(Char::isDigit); onChange(text.toIntOrNull() ?: 0) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}

@Suppress("unused")
private val keepTheme = MaterialTheme
