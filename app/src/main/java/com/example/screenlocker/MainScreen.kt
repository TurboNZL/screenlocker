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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

@Composable
fun MainScreen(store: SettingsStore, ui: UiState, a: Actions) {
    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("Screen Locker", fontSize = 28.sp, color = Color.White)
            Spacer(Modifier.height(8.dp))
            // Only show what still needs doing; once a permission is detected its prompt disappears.
            if (!ui.serviceOn) {
                Text("Accessibility service is OFF (required)", Modifier.testTag("status"))
                Button(onClick = a.openAccessibility, modifier = Modifier.testTag("enable_service")) {
                    Text("Enable Screen Locker accessibility service")
                }
            }

            // ---------- Touch lock ----------
            Header("Touch lock")
            listOf("15 minutes" to 15, "30 minutes" to 30, "60 minutes" to 60, "Until I unlock it" to 0).forEach { (label, min) ->
                Row(
                    Modifier.fillMaxWidth().selectable(store.minutes.value == min, role = Role.RadioButton) { store.minutes.value = min },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = store.minutes.value == min, onClick = null, modifier = Modifier.testTag("dur_$min"))
                    Text(label, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp))
                }
            }
            SwitchRow("Show a movable on-screen button to tap when ready (applies to the Quick Settings tile). Off = lock instantly",
                store.floating.value, "sw_floating") { store.floating.value = it }
            SwitchRow("Lock indicator: status bar icon and a small timer pill", store.indicator.value, "sw_indicator") {
                store.indicator.value = it; if (it) a.askNotifications()
            }
            SwitchRow("Black out status bar and nav buttons", store.blackout.value, "sw_blackout") { store.blackout.value = it }
            SwitchRow("Do Not Disturb while locked (hides notification popups; media keeps playing)", store.dnd.value, "sw_dnd") {
                store.dnd.value = it; if (it && !ui.dndGranted) a.askDnd()
            }

            Header("Unlock methods")
            Text("Use as many as you like. Any one of them unlocks.", color = Color(0xFFBBBBBB))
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

            // ---------- Dimmer ----------
            Header("Screen dimmer")
            Text(
                "Dims everything below your minimum brightness, including the status bar and notification panel. " +
                    "Touches pass straight through. Android doesn't let apps add to the system brightness slider, so while the dimmer is on " +
                    "a notification gives you Less / More / Off buttons.",
                color = Color(0xFFBBBBBB)
            )
            Text("Dim level: ${store.dimLevel.value}%", Modifier.testTag("dim_text"))
            Slider(value = store.dimLevel.value.toFloat(), valueRange = 0f..90f, modifier = Modifier.testTag("dim_slider"),
                onValueChange = { store.dimLevel.value = it.toInt(); a.dimLevelChanged(it.toInt()) })
            SwitchRow("Include the status bar", store.dimStatus.value, "sw_dim_status") { store.dimStatus.value = it; a.dimStatusChanged() }
            Button(onClick = a.toggleDimmer, modifier = Modifier.testTag("dim_toggle")) {
                Text(if (ui.dimOn) "Turn dimmer off" else "Turn dimmer on")
            }

            // ---------- Auto clicker ----------
            Header("Auto clicker")
            Text(
                "Drag the numbered markers onto what you want tapped. Use + for more targets (multi-target taps them in order, one per interval), " +
                    "▶ to start, ✕ to close.",
                color = Color(0xFFBBBBBB)
            )
            NumField("Interval between taps (ms, minimum 50)", store.acInterval.value, "ac_interval") { store.acInterval.value = it }
            NumField("Stop after this many taps (0 = never)", store.acMax.value, "ac_max") { store.acMax.value = it }
            Button(onClick = a.toggleClicker, modifier = Modifier.testTag("clicker_toggle")) {
                Text(if (ui.clickerOn) "Close clicker controls" else "Show clicker controls")
            }

            // ---------- Updates ----------
            Header("Updates")
            Text("Installed: ${ui.currentVersion}", Modifier.testTag("version"))
            OutlinedButton(onClick = a.checkUpdate, modifier = Modifier.testTag("check_update")) { Text("Check for updates") }
            ui.update?.let {
                Button(onClick = a.installUpdate, modifier = Modifier.testTag("install_update")) { Text("Install ${it.version}") }
            }
            if (ui.updateStatus.isNotEmpty()) Text(ui.updateStatus, Modifier.testTag("update_status"))

            Spacer(Modifier.height(16.dp))
            Text(
                "Tiles: edit your Quick Settings panel and add Screen Locker, Screen dimmer and Auto clicker. Hold a tile to open this app.",
                color = Color(0xFFBBBBBB)
            )
        }
    }
}

@Composable
private fun Header(t: String) {
    Spacer(Modifier.height(20.dp))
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
