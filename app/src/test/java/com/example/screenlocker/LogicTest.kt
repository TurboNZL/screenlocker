package com.example.screenlocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun newerVersions() {
        assertTrue(Versions.isNewer("v2026.12.9", "2026.12.8"))
        assertTrue(Versions.isNewer("2027.1.1", "2026.12.31"))
        assertFalse(Versions.isNewer("v2026.12.8", "2026.12.8"))
        assertFalse(Versions.isNewer("v2026.12.7", "2026.12.8"))
    }

    @Test fun doubleVolumeDown() {
        val m = PatternMatcher("DD")
        assertFalse(m.press('D', 0))
        assertTrue(m.press('D', 400))
    }

    @Test fun slowPressesDoNotMatch() {
        val m = PatternMatcher("DD")
        assertFalse(m.press('D', 0))
        assertFalse(m.press('D', 5000))
    }

    @Test fun wrongKeyBreaksSequence() {
        val m = PatternMatcher("DD")
        m.press('D', 0); m.press('U', 100)
        assertFalse(m.press('D', 200))
        assertTrue(m.press('D', 300))
    }

    @Test fun singlePressPatternAllowed() {
        assertTrue(PatternMatcher("U").press('U', 0))
    }

    @Test fun unlockListParsing() {
        assertEquals(listOf(Unlock.DOUBLE_VOLUME_DOWN, Unlock.HOLD_BUTTON), Unlock.parseList(null))
        assertEquals(listOf(Unlock.HOLD_BUTTON), Unlock.parseList("HOLD_BUTTON,bogus,HOLD_BUTTON"))
        assertTrue(Unlock.parseList("").isEmpty())
        assertEquals("HOLD_VOLUMES,VOLUME_PATTERN", Unlock.serialize(listOf(Unlock.HOLD_VOLUMES, Unlock.VOLUME_PATTERN)))
    }
}
