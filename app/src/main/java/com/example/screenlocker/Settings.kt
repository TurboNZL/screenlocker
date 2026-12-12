package com.example.screenlocker

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class IntPref(private val prefs: SharedPreferences, private val key: String, private val def: Int) {
    private val st = mutableIntStateOf(prefs.getInt(key, def))
    var value: Int
        get() = st.intValue
        set(v) { st.intValue = v; prefs.edit().putInt(key, v).apply() }
    fun reload() { st.intValue = prefs.getInt(key, def) }
}

class BoolPref(private val prefs: SharedPreferences, private val key: String, private val def: Boolean) {
    private val st = mutableStateOf(prefs.getBoolean(key, def))
    var value: Boolean
        get() = st.value
        set(v) { st.value = v; prefs.edit().putBoolean(key, v).apply() }
}

class StrPref(private val prefs: SharedPreferences, private val key: String, private val def: String) {
    private val st = mutableStateOf(prefs.getString(key, def) ?: def)
    var value: String
        get() = st.value
        set(v) { st.value = v; prefs.edit().putString(key, v).apply() }
}

/** Every setting, backed by the same SharedPreferences the services read. Defaults must match the readers in the services. */
class SettingsStore(private val prefs: SharedPreferences) {
    // Touch lock
    val lockMode = StrPref(prefs, "lock_mode", LockDuration.UNTIL)
    val inMinutes = IntPref(prefs, "in_minutes", 30)
    val atHour = IntPref(prefs, "at_hour", 22)
    val atMinute = IntPref(prefs, "at_min", 0)

    // Configuration
    val blockNav = BoolPref(prefs, "block_nav", true)
    val pill = BoolPref(prefs, "ind_pill", true)
    val volOn = BoolPref(prefs, "vol_on", true)
    val hintTap = BoolPref(prefs, "hint_tap", true)
    val dnd = BoolPref(prefs, "dnd", true)
    val indNotif = BoolPref(prefs, "ind_notif", false)
    val emojiTap = BoolPref(prefs, "tap_emoji", false)
    val blackout = BoolPref(prefs, "blackout", false)

    // Entry points
    val enabled = LockEntry.values().associateWith { BoolPref(prefs, it.enabledKey, it.defaultOn) }
    val extra = LockEntry.values().associateWith { BoolPref(prefs, it.extraKey, false) }

    // Unlock methods: any number of recorded volume patterns, plus the other methods
    val holdMs = IntPref(prefs, "hold_ms", 2000)
    private val patternsState = mutableStateOf(Patterns.load(prefs).also {
        // Pin the migrated list so later edits to the older settings can't lose it.
        if (!prefs.contains("patterns")) prefs.edit().putString("patterns", Patterns.join(it)).apply()
    })
    var patterns: List<String>
        get() = patternsState.value
        set(v) { patternsState.value = v; prefs.edit().putString("patterns", Patterns.join(v)).apply() }
    private val methodsState = mutableStateOf(Unlock.parseList(prefs.getString("unlock_list", Unlock.DEFAULT_LIST)))
    var methods: List<Unlock>
        get() = methodsState.value
        set(v) { methodsState.value = v; prefs.edit().putString("unlock_list", Unlock.serialize(v)).apply() }

    // Dimmer
    val dimRemap = BoolPref(prefs, "dim_remap", true)
    val dimStrength = IntPref(prefs, "dim_strength", 60)
    val dimLevel = IntPref(prefs, "dim_level", 40)
    val dimStatus = BoolPref(prefs, "dim_status", true)
    val dimPanel = BoolPref(prefs, "dim_panel", false) // keep the dimmer notification while the dimmer is off

    // Look
    val accent = StrPref(prefs, "accent", Accent.BLUE.name)
    val iconFollows = BoolPref(prefs, "icon_follows", true)

    // Auto clicker
    val acInterval = IntPref(prefs, "ac_interval", 500)
    val acMax = IntPref(prefs, "ac_max", 0)
}

class UiState {
    var serviceOn by mutableStateOf(false)
    var dndGranted by mutableStateOf(false)
    var assistantSet by mutableStateOf(false)
    var dimOn by mutableStateOf(false)
    var clickerOn by mutableStateOf(false)
    var pending by mutableStateOf(false)
    /** Which recorded pattern is being recorded, or -1. */
    var recordingIndex by mutableIntStateOf(-1)
    val recording get() = recordingIndex >= 0
    var recorded by mutableStateOf("")
    var update by mutableStateOf<UpdateInfo?>(null)
    var updateStatus by mutableStateOf("")
    var currentVersion by mutableStateOf("")
}

class Actions(
    val openAccessibility: () -> Unit = {},
    val lock: () -> Unit = {},
    val removeFloating: () -> Unit = {},
    val askDnd: () -> Unit = {},
    val askNotifications: () -> Unit = {},
    val toggleRecording: (Int) -> Unit = {},
    val accentChanged: () -> Unit = {},
    val toggleDimmer: () -> Unit = {},
    val panelsChanged: () -> Unit = {},
    val sideKeyToggled: (Boolean) -> Unit = {},
    val openAssistantSettings: () -> Unit = {},
    val openSideKeySettings: () -> Unit = {},
    val dimLevelChanged: (Int) -> Unit = {},
    val dimStatusChanged: () -> Unit = {},
    val toggleClicker: () -> Unit = {},
    val checkUpdate: () -> Unit = {},
    val installUpdate: () -> Unit = {}
)
