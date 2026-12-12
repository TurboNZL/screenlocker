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
        assertEquals(LockDuration.UNTIL, store.lockMode.value)
        assertEquals(listOf("D D"), store.patterns)                              // double press volume down, as a pattern
        assertTrue(store.methods.isEmpty())
        assertTrue(store.blockNav.value && store.pill.value && store.volOn.value && store.hintTap.value && store.dnd.value)
        assertTrue(!store.indNotif.value && !store.emojiTap.value && !store.blackout.value)
        assertTrue(store.enabled.getValue(LockEntry.TILE).value)                 // tile on; side key and panel off
        assertTrue(!store.enabled.getValue(LockEntry.SIDE).value)
        LockEntry.values().forEach { assertTrue(!store.extra.getValue(it).value) } // extra step off everywhere
        assertTrue(!store.dimPanel.value)                                        // dimmer notification goes away when it's off
        assertEquals(Accent.BLUE.name, store.accent.value)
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

    @Test fun methodsAndMultiplePatternsCanBeAddedAndRemoved() {
        var recording = -1
        show(Actions(toggleRecording = { recording = it }))
        rule.onNodeWithTag("remove_0").assertIsNotEnabled() // can't remove the last one
        rule.onNodeWithTag("add_method").performClick()
        rule.onNodeWithTag("add_pattern").performClick()
        assertEquals(2, store.patterns.size)
        assertEquals(1, recording) // recording starts straight away on the new one
        rule.onNodeWithTag("add_method").performClick()
        rule.onNodeWithText(Unlock.HOLD_BUTTON.label).performClick()
        assertEquals(listOf(Unlock.HOLD_BUTTON), store.methods)
        rule.onNodeWithTag("remove_0").performClick()
        assertEquals(1, store.patterns.size)
        rule.onNodeWithTag("remove_1").performClick()
        assertTrue(store.methods.isEmpty())
        rule.onNodeWithTag("remove_0").assertIsNotEnabled()
    }

    @Test fun onScreenButtonHasAHoldTimeSlider() {
        store.methods = listOf(Unlock.HOLD_BUTTON)
        show()
        rule.onNodeWithTag("method_1").performClick() // after the one recorded pattern
        rule.onNodeWithTag("hold_slider").assertExists()
    }

    @Test fun accentPickerStoresAndNotifies() {
        var changed = 0
        show(Actions(accentChanged = { changed++ }))
        rule.onNodeWithTag("tab_3").performClick()
        rule.onNodeWithTag("accent_GREEN").performClick()
        assertEquals(Accent.GREEN.name, store.accent.value)
        assertEquals(1, changed)
    }

    @Test fun dimmerNotificationPersistenceIsAnOption() {
        show()
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithTag("sw_dim_panel").performClick()
        assertTrue(store.dimPanel.value)
    }

    @Test fun updateButtonAppearsWhenNewerVersionFound() {
        var installed = false
        ui.update = UpdateInfo("v2026.12.10", "https://example.invalid/app.apk")
        ui.updateStatus = "Update available: v2026.12.10"
        show(Actions(installUpdate = { installed = true }))
        rule.onNodeWithTag("tab_3").performClick()
        rule.onNodeWithText("Install v2026.12.10").performClick()
        assertTrue(installed)
    }

    @Test fun recordingShowsSavePatternButton() {
        ui.recordingIndex = 0; ui.recorded = "D D~300"
        show()
        rule.onNodeWithTag("method_0").performClick()
        rule.onNodeWithText("Save pattern").assertExists()
    }

    @Test fun overlaysLiveOnTheirOwnTabs() {
        show()
        rule.onNodeWithTag("lock").assertExists()
        rule.onNodeWithTag("dim_toggle").assertDoesNotExist()
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithTag("dim_toggle").assertExists()
        rule.onNodeWithTag("lock").assertDoesNotExist()
        rule.onNodeWithTag("tab_2").performClick()
        rule.onNodeWithTag("clicker_toggle").assertExists()
    }

    @Test fun entrySubOptionsOnlyShowWhenEnabled() {
        show()
        rule.onNodeWithTag("sw_extra_tile").assertExists()        // tile is on by default
        rule.onNodeWithTag("sw_extra_side").assertDoesNotExist()  // side key is off
    }

    @Test fun sideKeyEntryShowsSetupAndNotifiesTheApp() {
        var toggled: Boolean? = null
        show(Actions(sideKeyToggled = { toggled = it }))
        rule.onNodeWithTag("sw_entry_side").performClick()
        assertEquals(true, toggled)
        assertTrue(store.enabled.getValue(LockEntry.SIDE).value)
        rule.onNodeWithTag("sw_extra_side").assertExists()
        rule.onNodeWithTag("open_assistant").assertExists()
        ui.assistantSet = true
        rule.waitForIdle()
        rule.onNodeWithTag("open_assistant").assertDoesNotExist()
    }

    @Test fun extraStepIsIndependentPerEntry() {
        show()
        rule.onNodeWithTag("sw_extra_tile").performClick()
        assertTrue(store.extra.getValue(LockEntry.TILE).value)
        assertTrue(!store.extra.getValue(LockEntry.SIDE).value)
    }

    @Test fun durationModes() {
        show()
        rule.onNodeWithTag("in_minutes").assertDoesNotExist()
        rule.onNodeWithTag("mode_in").performClick()
        assertEquals(LockDuration.IN, store.lockMode.value)
        rule.onNodeWithTag("in_minutes").assertExists()
        rule.onNodeWithTag("mode_at").performClick()
        rule.onNodeWithTag("at_time").assertExists()
    }

    @Test fun dimmerTabSwitchesBetweenRemapAndFixedLevel() {
        show()
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithTag("dim_strength").assertExists()
        rule.onNodeWithTag("sw_dim_remap").performClick()
        rule.onNodeWithTag("dim_slider").assertExists()
        rule.onNodeWithTag("dim_strength").assertDoesNotExist()
    }

    @Test fun grantButtonOnlyWhileDndNeedsAccess() {
        show()
        rule.onNodeWithTag("grant_dnd").assertExists() // on by default, not granted
        ui.dndGranted = true
        rule.waitForIdle()
        rule.onNodeWithTag("grant_dnd").assertDoesNotExist()
    }
}
