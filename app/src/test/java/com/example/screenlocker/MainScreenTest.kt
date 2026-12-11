package com.example.screenlocker

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h2600dp-xxhdpi")
class MainScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var store: SettingsStore
    private val ui = UiState()

    @Before fun setUp() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("test", 0)
        prefs.edit().clear().commit()
        store = SettingsStore(prefs)
        ui.currentVersion = "2026.12.9"
    }

    private fun show(actions: Actions = Actions()) =
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) { MainScreen(store, ui, actions) } }

    @Test fun defaultsMatchSpec() {
        show()
        assertEquals(0, store.minutes.value)                       // until I unlock it
        assertEquals(listOf(Unlock.DOUBLE_VOLUME_DOWN, Unlock.HOLD_BUTTON), store.methods)
        assertTrue(store.extra.getValue(LockEntry.APP).value)      // extra step: on for app, tile, panel...
        assertTrue(store.extra.getValue(LockEntry.TILE).value)
        assertTrue(store.extra.getValue(LockEntry.PANEL).value)
        assertTrue(!store.extra.getValue(LockEntry.SHORTCUT).value) // ...but the shortcut locks instantly
        assertTrue(!store.volOn.value)                              // system volume UI untouched until enabled
        assertTrue(!store.blackout.value)
    }

    @Test fun enableServiceButtonHidesOnceServiceDetected() {
        ui.serviceOn = false
        show()
        rule.onNodeWithTag("enable_service").assertExists()
        ui.serviceOn = true
        rule.waitForIdle()
        rule.onNodeWithTag("enable_service").assertDoesNotExist()
    }

    @Test fun lockButtonCallsBack() {
        var locked = false
        show(Actions(lock = { locked = true }))
        rule.onNodeWithTag("lock").performClick()
        assertTrue(locked)
    }

    @Test fun methodsCanBeAddedAndRemoved() {
        show()
        rule.onNodeWithTag("add_method").performClick()
        assertEquals(3, store.methods.size)
        rule.onNodeWithTag("remove_2").performClick()
        rule.onNodeWithTag("remove_1").performClick()
        assertEquals(1, store.methods.size)
        rule.onNodeWithTag("remove_0").assertIsNotEnabled() // can't remove the last one
    }

    @Test fun updateButtonAppearsWhenNewerVersionFound() {
        var installed = false
        ui.update = UpdateInfo("v2026.12.10", "https://example.invalid/app.apk")
        ui.updateStatus = "Update available: v2026.12.10"
        show(Actions(installUpdate = { installed = true }))
        rule.onNodeWithTag("tab_4").performClick()
        rule.onNodeWithText("Install v2026.12.10").performClick()
        assertTrue(installed)
    }

    @Test fun recordingShowsSavePatternButton() {
        ui.recording = true; ui.recorded = "DD"
        show()
        rule.onNodeWithText("Save pattern").assertExists()
    }

    @Test fun overlaysLiveOnTheirOwnTabs() {
        show()
        rule.onNodeWithTag("lock").assertExists()
        rule.onNodeWithTag("dim_slider").assertDoesNotExist()
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithTag("sw_vol_on").assertExists()
        rule.onNodeWithTag("lock").assertDoesNotExist()
        rule.onNodeWithTag("tab_2").performClick()
        rule.onNodeWithTag("dim_slider").assertExists()
        rule.onNodeWithTag("tab_3").performClick()
        rule.onNodeWithTag("clicker_toggle").assertExists()
    }

    @Test fun entryPointExtraStepIsIndependent() {
        show()
        rule.onNodeWithTag("sw_extra_shortcut").performClick()
        assertTrue(store.extra.getValue(LockEntry.SHORTCUT).value)
        assertTrue(store.extra.getValue(LockEntry.TILE).value)
        rule.onNodeWithTag("sw_extra_tile").performClick()
        assertTrue(!store.extra.getValue(LockEntry.TILE).value)
        assertTrue(store.extra.getValue(LockEntry.APP).value)
    }

    @Test fun statusPanelSwitchesNotifyTheService() {
        var changed = 0
        show(Actions(panelsChanged = { changed++ }))
        rule.onNodeWithTag("sw_lock_panel").performClick()
        assertTrue(store.lockPanel.value)
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithTag("sw_vol_panel").performClick()
        assertTrue(store.volPanel.value)
        assertEquals(2, changed)
    }

    @Test fun lockEntryDefaultsAndLegacyFloatingSetting() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("entry", 0)
        p.edit().clear().commit()
        assertTrue(LockConfig.extraStep(p, LockEntry.TILE))
        assertFalse(LockConfig.extraStep(p, LockEntry.SHORTCUT))
        p.edit().putBoolean("floating", false).commit() // old single setting carries over to app and tile only
        assertFalse(LockConfig.extraStep(p, LockEntry.TILE))
        assertFalse(LockConfig.extraStep(p, LockEntry.APP))
        assertTrue(LockConfig.extraStep(p, LockEntry.PANEL))
        p.edit().putBoolean(LockEntry.TILE.key, true).commit() // explicit per-entry choice wins
        assertTrue(LockConfig.extraStep(p, LockEntry.TILE))
    }
}
