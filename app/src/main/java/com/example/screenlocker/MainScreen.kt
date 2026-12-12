package com.example.screenlocker

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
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
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Color.Black, contentColor = MaterialTheme.colorScheme.primary, edgePadding = 12.dp) {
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
                    else -> AboutTab(store, ui, a)
                }
            }
        }
    }
}

@Composable
private fun Note(t: String) = Text(t, color = Color(0xFFBBBBBB))

@Composable
private fun ModeRow(label: String, mode: String, tag: String, store: SettingsStore) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).selectable(store.lockMode.value == mode, role = Role.RadioButton) { store.lockMode.value = mode },
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = store.lockMode.value == mode, onClick = null)
        Text(label, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp))
    }
}

@Composable
private fun SideKeySetup(ui: UiState, a: Actions) {
    Note(if (ui.assistantSet) "✓ Screen Locker is set as your digital assistant." else "✗ Screen Locker isn't your digital assistant yet.")
    if (!ui.assistantSet) {
        OutlinedButton(onClick = a.openAssistantSettings, modifier = Modifier.testTag("open_assistant")) {
            Text("1. Choose Screen Locker as the Digital assistant app")
        }
    }
    OutlinedButton(onClick = a.openSideKeySettings, modifier = Modifier.testTag("open_sidekey")) {
        Text(if (ui.assistantSet) "Side key → Press and hold → Digital assistant" else "2. Side key → Press and hold → Digital assistant")
    }
    Note("Screen Locker isn't a real assistant; it only borrows that slot.")
}

@Composable
private fun PatternSettings(k: Int, store: SettingsStore, ui: UiState, a: Actions) {
    val steps = Patterns.parse(store.patterns.getOrNull(k) ?: "")
    Note("Tap or hold the volume keys. A press held for a quarter second or more is recorded as a hold. " +
        "The lock pill fills green with each step, and your volume is put back when it unlocks.")
    Text("Pattern: " + if (steps.isEmpty()) "(not recorded yet)" else Patterns.symbols(steps), Modifier.testTag("pattern_$k"))
    if (ui.recordingIndex == k) Text("Press your volume keys now: " + Patterns.symbols(Patterns.parse(ui.recorded)), Modifier.testTag("recording"))
    OutlinedButton(onClick = { a.toggleRecording(k) }, modifier = Modifier.testTag("record_$k")) {
        Text(if (ui.recordingIndex == k) "Save pattern" else if (steps.isEmpty()) "Record pattern (up to 10 steps)" else "Record again")
    }
}

@Composable
private fun MethodSettings(m: Unlock, store: SettingsStore, ui: UiState, a: Actions) {
    when (m) {
        Unlock.SIDE_HOLD -> {
            Note("Hold the side key while locked. This only works once Screen Locker is your digital assistant.")
            SideKeySetup(ui, a)
        }
        Unlock.HOLD_BUTTON -> {
            Note("Double-tap the screen to show the lock button, then hold it until it fills.")
            Text("Hold time: ${store.holdMs.value / 1000f} s", Modifier.testTag("hold_text"))
            Slider(value = store.holdMs.value.toFloat(), valueRange = 300f..5000f, modifier = Modifier.testTag("hold_slider"),
                onValueChange = { store.holdMs.value = (it / 100).roundToInt() * 100 })
        }
        Unlock.NONE -> {}
    }
}

@Composable
private fun LockTab(store: SettingsStore, ui: UiState, a: Actions) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableIntStateOf(-1) }
    var addMenu by remember { mutableStateOf(false) }

    Header("Touch lock", first = true)
    ModeRow("Until I unlock it", LockDuration.UNTIL, "mode_until", store)
    ModeRow("At a set time", LockDuration.AT, "mode_at", store)
    if (store.lockMode.value == LockDuration.AT) {
        OutlinedButton(modifier = Modifier.testTag("at_time"), onClick = {
            TimePickerDialog(ctx, { _, h, min -> store.atHour.value = h; store.atMinute.value = min },
                store.atHour.value, store.atMinute.value, DateFormat.is24HourFormat(ctx)).show()
        }) { Text("Unlock at %02d:%02d".format(store.atHour.value, store.atMinute.value)) }
    }
    ModeRow("In this amount of time", LockDuration.IN, "mode_in", store)
    if (store.lockMode.value == LockDuration.IN) NumField("Minutes", store.inMinutes.value, "in_minutes") { store.inMinutes.value = it }

    Spacer(Modifier.height(12.dp))
    Button(onClick = a.lock, modifier = Modifier.fillMaxWidth().testTag("lock")) { Text("LOCK NOW", fontSize = 20.sp) }
    if (ui.pending) OutlinedButton(onClick = a.removeFloating) { Text("Remove floating button") }

    // Default-on first, then default-off, each alphabetical.
    Header("Configuration")
    SwitchRow("Block swipes for nav bar and notification panel in fullscreen", store.blockNav.value, "sw_block_nav") { store.blockNav.value = it }
    SwitchRow("Lock indicator on screen pill", store.pill.value, "sw_pill") { store.pill.value = it }
    SwitchRow("Replace system volume slider with non-interactable on-screen slider", store.volOn.value, "sw_vol_on") { store.volOn.value = it }
    SwitchRow("Tapping while screen is locked shows a hint for the unlock pattern", store.hintTap.value, "sw_hint") { store.hintTap.value = it }
    SwitchRow("Temporarily enable Do Not Disturb", store.dnd.value, "sw_dnd") { store.dnd.value = it; if (it && !ui.dndGranted) a.askDnd() }
    if (store.dnd.value && !ui.dndGranted) {
        TextButton(onClick = a.askDnd, modifier = Modifier.testTag("grant_dnd")) { Text("Allow Do Not Disturb access") }
    }
    SwitchRow("Lock indicator notification", store.indNotif.value, "sw_indicator") { store.indNotif.value = it; if (it) a.askNotifications() }
    SwitchRow("Tapping while screen is locked shows a small blocked emoji at interaction point", store.emojiTap.value, "sw_emoji") { store.emojiTap.value = it }
    SwitchRow("Temporarily black out status and nav bars", store.blackout.value, "sw_blackout") { store.blackout.value = it }

    Header("Lock mode entry points")
    LockEntry.values().forEach { e ->
        val on = store.enabled.getValue(e)
        SwitchRow(e.label, on.value, "sw_entry_${e.key}") {
            on.value = it
            if (e == LockEntry.SIDE) a.sideKeyToggled(it)
            if (e == LockEntry.PANEL) a.panelsChanged()
        }
        if (on.value) {
            SwitchRow("Require extra step to lock", store.extra.getValue(e).value, "sw_extra_${e.key}", indent = true) { store.extra.getValue(e).value = it }
            if (e == LockEntry.SIDE) Column(Modifier.padding(start = 16.dp)) { SideKeySetup(ui, a) }
        }
    }
    Note("The extra step is a small movable button you tap to start the lock. Off = it locks instantly.")

    Header("Unlock methods")
    val nPat = store.patterns.size
    val total = nPat + store.methods.size
    store.patterns.forEachIndexed { k, pat ->
        val steps = Patterns.parse(pat)
        MethodRow(k, "Volume pattern: " + if (steps.isEmpty()) "(not recorded)" else Patterns.symbols(steps), total > 1, open == k,
            { open = if (open == k) -1 else k },
            { store.patterns = store.patterns.toMutableList().also { it.removeAt(k) }; open = -1 }) { PatternSettings(k, store, ui, a) }
    }
    store.methods.forEachIndexed { j, m ->
        val i = nPat + j
        MethodRow(i, m.label, total > 1, open == i, { open = if (open == i) -1 else i },
            { store.methods = store.methods.toMutableList().also { it.removeAt(j) }; open = -1 }) { MethodSettings(m, store, ui, a) }
    }
    val unused = Unlock.choices.filter { it !in store.methods }
    Box {
        Button(onClick = { addMenu = true }, modifier = Modifier.testTag("add_method")) { Text("Add unlock method") }
        DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
            DropdownMenuItem(text = { Text("Recorded volume pattern") }, modifier = Modifier.testTag("add_pattern"), onClick = {
                addMenu = false
                store.patterns = store.patterns + ""
                open = store.patterns.size - 1
                a.toggleRecording(store.patterns.size - 1) // start recording straight away
            })
            unused.forEach {
                DropdownMenuItem(text = { Text(it.label) }, onClick = {
                    addMenu = false; store.methods = store.methods + it; open = store.patterns.size + store.methods.size - 1
                })
            }
        }
    }
}

@Composable
private fun MethodRow(i: Int, title: String, canRemove: Boolean, open: Boolean, onToggle: () -> Unit, onRemove: () -> Unit,
                      content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).testTag("method_$i"), verticalAlignment = Alignment.CenterVertically) {
        Text((if (open) "▾ " else "▸ ") + title, Modifier.weight(1f).padding(vertical = 12.dp))
        TextButton(enabled = canRemove, onClick = onRemove, modifier = Modifier.testTag("remove_$i")) { Text("Remove") }
    }
    if (open) Column(Modifier.padding(start = 16.dp, bottom = 8.dp)) { content() }
}

@Composable
private fun DimmerTab(store: SettingsStore, ui: UiState, a: Actions) {
    Header("Screen dimmer", first = true)
    Note("A dark layer over everything, including the status bar and notification panel. Touches pass straight through.")
    SwitchRow("Dark overlay remapping: the lower the system brightness slider, the darker the overlay, so the slider goes below its minimum",
        store.dimRemap.value, "sw_dim_remap") { store.dimRemap.value = it; a.dimLevelChanged(0) }
    if (store.dimRemap.value) {
        Text("Extra darkness at the lowest brightness: ${store.dimStrength.value}%", Modifier.testTag("dim_text"))
        Slider(value = store.dimStrength.value.toFloat(), valueRange = 0f..90f, modifier = Modifier.testTag("dim_strength"),
            onValueChange = { store.dimStrength.value = it.toInt(); a.dimLevelChanged(it.toInt()) })
        Note("Full brightness adds nothing. Just use the normal brightness slider; turn the dimmer on with the tile or the button below.")
    } else {
        Text("Fixed dim level: ${store.dimLevel.value}%", Modifier.testTag("dim_text"))
        Slider(value = store.dimLevel.value.toFloat(), valueRange = 0f..90f, modifier = Modifier.testTag("dim_slider"),
            onValueChange = { store.dimLevel.value = it.toInt(); a.dimLevelChanged(it.toInt()) })
    }
    SwitchRow("Include the status bar", store.dimStatus.value, "sw_dim_status") { store.dimStatus.value = it; a.dimStatusChanged() }
    SwitchRow("Keep the dimmer notification while the dimmer is off", store.dimPanel.value, "sw_dim_panel") {
        store.dimPanel.value = it; a.panelsChanged()
    }
    Button(onClick = a.toggleDimmer, modifier = Modifier.testTag("dim_toggle")) {
        Text(if (ui.dimOn) "Turn dimmer off" else "Turn dimmer on")
    }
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
private fun AboutTab(store: SettingsStore, ui: UiState, a: Actions) {
    Header("Accent colour", first = true)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Accent.values().forEach { ac ->
            val selected = store.accent.value == ac.name
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(ac.argb))
                .border(if (selected) 3.dp else 0.dp, Color.White, CircleShape)
                .clickable { store.accent.value = ac.name; a.accentChanged() }
                .testTag("accent_${ac.name}"))
        }
    }
    SwitchRow("App icon follows the accent colour", store.iconFollows.value, "sw_icon_follows") {
        store.iconFollows.value = it; a.accentChanged()
    }

    Header("Updates")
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
    Text(t, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, tag: String, indent: Boolean = false, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = if (indent) 24.dp else 0.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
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
