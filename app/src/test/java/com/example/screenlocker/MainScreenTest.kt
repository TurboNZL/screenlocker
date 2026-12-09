package com.example.screenlocker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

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

    private fun shot(name: String) = runCatching {
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val f = File("build/screenshots/$name.png"); f.parentFile!!.mkdirs()
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.onFailure { println("SCREENSHOT FAILED: $it") }

    @Test fun defaultsMatchSpec() {
        show()
        assertEquals(0, store.minutes.value)                       // until I unlock it
        assertEquals(listOf(Unlock.DOUBLE_VOLUME_DOWN, Unlock.HOLD_BUTTON), store.methods)
        assertTrue(store.floating.value)
        assertTrue(!store.blackout.value)
        shot("main")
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
        rule.onNodeWithText("Install v2026.12.10").performClick()
        assertTrue(installed)
        shot("update")
    }

    @Test fun recordingShowsSavePatternButton() {
        ui.recording = true; ui.recorded = "DD"
        show()
        rule.onNodeWithText("Save pattern").assertExists()
    }
}
