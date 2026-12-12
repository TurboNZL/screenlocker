package com.example.screenlocker

import java.util.Calendar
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
        val m = SequenceMatcher(Patterns.DOUBLE_DOWN)
        assertFalse(m.down('D', 0))
        assertEquals(0.5f, m.progress(0), 0.001f)
        assertTrue(m.down('D', 400))
    }

    @Test fun slowPressesDoNotMatch() {
        val m = SequenceMatcher(Patterns.DOUBLE_DOWN)
        assertFalse(m.down('D', 0))
        assertTrue(m.expired(5000))
        assertFalse(m.down('D', 5000)) // starts over: this is only the first press again
    }

    @Test fun wrongKeyStartsOver() {
        val m = SequenceMatcher(Patterns.DOUBLE_DOWN)
        m.down('D', 0); m.down('U', 100)
        assertEquals(0f, m.progress(100), 0.001f)
        assertFalse(m.down('D', 200))
        assertTrue(m.down('D', 300))
    }

    @Test fun tripleTapFillsInThirds() {
        val m = SequenceMatcher(Patterns.parse("D D D"))
        m.down('D', 0); assertEquals(1f / 3, m.progress(0), 0.001f)
        m.down('D', 100); assertEquals(2f / 3, m.progress(100), 0.001f)
        assertTrue(m.down('D', 200))
    }

    @Test fun tapThenHoldFillsHalfThenTheRestOverTheHold() {
        val m = SequenceMatcher(Patterns.parse("D D~300"))
        assertFalse(m.down('D', 0))
        assertEquals(0.5f, m.progress(0), 0.001f)
        assertFalse(m.down('D', 200)) // starts the hold
        assertEquals(0.5f, m.progress(200), 0.001f)
        assertEquals(0.75f, m.progress(350), 0.001f) // half way through the 300 ms hold
        assertFalse(m.tick(400))
        assertTrue(m.tick(500))
    }

    @Test fun releasingAHoldEarlyAbandonsIt() {
        val m = SequenceMatcher(Patterns.parse("D~300"))
        m.down('D', 0); m.up('D')
        assertFalse(m.tick(1000))
        assertFalse(m.active)
    }

    @Test fun singlePressPatternAllowed() {
        assertTrue(SequenceMatcher(Patterns.parse("U")).down('U', 0))
    }

    @Test fun patternParsingAndLegacyFormat() {
        assertEquals(listOf(PatternStep('U'), PatternStep('U'), PatternStep('D'), PatternStep('D')), Patterns.parse("UUDD"))
        val p = Patterns.parse("D D~300")
        assertEquals(listOf(PatternStep('D'), PatternStep('D', 300)), p)
        assertEquals("D D~300", Patterns.serialize(p))
        assertEquals(listOf(PatternStep('D', 300)), Patterns.parse("D~300"))
        assertTrue(Patterns.parse("").isEmpty())
    }

    @Test fun unlockListParsing() {
        assertTrue(Unlock.parseList(null).isEmpty())
        assertEquals(listOf(Unlock.HOLD_BUTTON), Unlock.parseList("HOLD_BUTTON,bogus,DOUBLE_VOLUME_DOWN,HOLD_BUTTON"))
        assertEquals("SIDE_HOLD,HOLD_BUTTON", Unlock.serialize(listOf(Unlock.SIDE_HOLD, Unlock.HOLD_BUTTON)))
    }

    @Test fun olderSettingsMigrateToRecordedPatterns() {
        // Nothing stored yet (fresh install): the default double press, as a pattern.
        assertEquals(listOf("D D"), Patterns.migrate(null, null, null))
        // Older list with the double-press method, a recorded pattern and the button.
        assertEquals(listOf("D D", "U D"), Patterns.migrate(null, "DOUBLE_VOLUME_DOWN,VOLUME_PATTERN,HOLD_BUTTON", "UD"))
        // Older list that only had the button: no patterns.
        assertTrue(Patterns.migrate(null, "HOLD_BUTTON", null).isEmpty())
        // Once stored, the stored list wins (and empties are dropped).
        assertEquals(listOf("D~300 D", "U"), Patterns.migrate("D~300 D||U", "DOUBLE_VOLUME_DOWN", null))
    }

    @Test fun describesPatternsForTheLockHint() {
        assertEquals("double-press Volume Down", Patterns.describe(Patterns.DOUBLE_DOWN))
        assertEquals("enter your recorded volume pattern", Patterns.describe(Patterns.parse("U D")))
    }

    private fun at(h: Int, m: Int): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 12, h, m, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test fun lockDurations() {
        val now = at(21, 0)
        assertEquals(0L, LockDuration.ms(LockDuration.UNTIL, 30, 22, 0, now))
        assertEquals(45 * 60_000L, LockDuration.ms(LockDuration.IN, 45, 22, 0, now))
        assertEquals(60_000L, LockDuration.ms(LockDuration.IN, 0, 22, 0, now)) // never less than a minute
        assertEquals(90 * 60_000L, LockDuration.ms(LockDuration.AT, 30, 22, 30, now))
    }

    @Test fun setTimeThatAlreadyPassedMeansTomorrow() {
        val now = at(21, 0)
        val h = 60 * 60_000L
        assertEquals(24 * h - h, LockDuration.ms(LockDuration.AT, 30, 20, 0, now))
        assertEquals(24 * h, LockDuration.ms(LockDuration.AT, 30, 21, 0, now))
    }

    @Test fun dimmerRemapping() {
        assertEquals(0, Dimming.remap(255, 60))      // full brightness: nothing added
        assertEquals(60, Dimming.remap(0, 60))       // lowest: full strength
        assertEquals(15, Dimming.remap(128, 60))     // middle: gentle
        assertTrue(Dimming.remap(40, 60) > Dimming.remap(80, 60)) // lower slider, darker overlay
        assertEquals(90, Dimming.remap(0, 500))      // capped
    }
}
