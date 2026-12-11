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

/** Every setting, backed by the same SharedPreferences the services read. */
class SettingsStore(private val prefs: SharedPreferences) {
    val minutes = IntPref(prefs, "minutes", 0) // 0 = until I unlock it
    val extra = LockEntry.values().associateWith { BoolPref(prefs, it.key, LockConfig.defaultExtra(prefs, it)) }
    val blockNav = BoolPref(prefs, "block_nav", true)
    val lockPanel = BoolPref(prefs, "lock_panel", false)
    val volOn = BoolPref(prefs, "vol_on", false)
    val volPanel = BoolPref(prefs, "vol_panel", false)
    val dimPanel = BoolPref(prefs, "dim_panel", false)
    val indicator = BoolPref(prefs, "indicator", true)
    val blackout = BoolPref(prefs, "blackout", false)
    val dnd = BoolPref(prefs, "dnd", false)
    val pattern = StrPref(prefs, "pattern", "UUDD")
    val holdMs = IntPref(prefs, "hold_ms", 2000)
    val dimLevel = IntPref(prefs, "dim_level", 40)
    val dimStatus = BoolPref(prefs, "dim_status", true)
    val acInterval = IntPref(prefs, "ac_interval", 500)
    val acMax = IntPref(prefs, "ac_max", 0)

    private val methodsState = mutableStateOf(Unlock.parseList(prefs.getString("unlock_list", Unlock.DEFAULT_LIST)))
    var methods: List<Unlock>
        get() = methodsState.value
        set(v) { methodsState.value = v; prefs.edit().putString("unlock_list", Unlock.serialize(v)).apply() }
}

class UiState {
    var serviceOn by mutableStateOf(false)
    var dndGranted by mutableStateOf(false)
    var dimOn by mutableStateOf(false)
    var clickerOn by mutableStateOf(false)
    var pending by mutableStateOf(false)
    var recording by mutableStateOf(false)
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
    val toggleRecording: () -> Unit = {},
    val toggleDimmer: () -> Unit = {},
    val showDimSlider: () -> Unit = {},
    val showVolumePanel: () -> Unit = {},
    val panelsChanged: () -> Unit = {},
    val dimLevelChanged: (Int) -> Unit = {},
    val dimStatusChanged: () -> Unit = {},
    val toggleClicker: () -> Unit = {},
    val checkUpdate: () -> Unit = {},
    val installUpdate: () -> Unit = {}
)
