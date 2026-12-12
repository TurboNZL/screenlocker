package com.example.screenlocker

import android.content.SharedPreferences
import java.util.Calendar
import kotlin.math.roundToInt

object Versions {
    /** True if [latest] (e.g. "v2026.12.9") is a higher version than [current] ("2026.12.8"). */
    fun isNewer(latest: String, current: String): Boolean {
        fun parts(s: String) = s.trim().removePrefix("v").split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(latest); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

/** One step of a volume-key pattern: a tap, or (holdMs > 0) a press held for that long. */
data class PatternStep(val key: Char, val holdMs: Long = 0L) {
    val isHold get() = holdMs > 0
}

object Patterns {
    const val HOLD_THRESHOLD_MS = 250L
    val DOUBLE_DOWN = listOf(PatternStep('D'), PatternStep('D'))

    /** Reads "D U D~300" (~ms = hold) and the old compact "UUDD" form. */
    fun parse(s: String?): List<PatternStep> {
        if (s.isNullOrBlank()) return emptyList()
        val tokens = if (s.any { it == ' ' || it == '~' }) s.trim().split(Regex("\\s+")) else s.map { it.toString() }
        return tokens.mapNotNull { t ->
            val k = t.firstOrNull()?.uppercaseChar()
            if (k != 'U' && k != 'D') null else PatternStep(k, t.substringAfter('~', "").toLongOrNull() ?: 0L)
        }
    }

    /** All recorded patterns, as stored ("D D|U U D D"). Migrates the older settings: the double-press method and the single recorded pattern. */
    fun load(p: SharedPreferences): List<String> =
        migrate(p.getString("patterns", null), p.getString("unlock_list", null), p.getString("pattern", null))

    fun migrate(stored: String?, legacyList: String?, legacyPattern: String?): List<String> {
        if (stored != null) return stored.split("|").filter { it.isNotBlank() }
        val raw = (legacyList ?: "DOUBLE_VOLUME_DOWN").split(",").map { it.trim() }
        return buildList {
            if ("DOUBLE_VOLUME_DOWN" in raw) add("D D")
            if ("VOLUME_PATTERN" in raw) add(serialize(parse(legacyPattern ?: "UUDD")))
        }
    }

    fun join(l: List<String>) = l.joinToString("|")

    /** What to tell someone who is locked out. */
    fun describe(steps: List<PatternStep>) =
        if (steps == DOUBLE_DOWN) "double-press Volume Down" else "enter your recorded volume pattern"

    fun serialize(l: List<PatternStep>) = l.joinToString(" ") { if (it.isHold) "${it.key}~${it.holdMs}" else "${it.key}" }

    fun symbols(l: List<PatternStep>) = l.joinToString(" ") {
        (if (it.key == 'U') "▲" else "▼") + if (it.isHold) "(hold ${(it.holdMs / 100) / 10.0}s)" else ""
    }
}

/**
 * Follows one unlock pattern. Taps complete on the key press; holds complete once the key has been
 * held long enough (call [tick] while a key is down). Steps further apart than [gapMs] start over.
 */
class SequenceMatcher(val steps: List<PatternStep>, private val gapMs: Long = 1000) {
    var done = 0; private set
    var isHolding = false; private set
    private var holdKey = ' '
    private var holdStart = 0L
    private var lastAt = 0L

    val active get() = done > 0 || isHolding

    fun reset() { done = 0; isHolding = false }

    private fun begin(key: Char, now: Long): Boolean {
        val step = steps.getOrNull(done) ?: return false
        if (step.key != key) return false
        lastAt = now
        if (step.isHold) { isHolding = true; holdKey = key; holdStart = now } else done++
        return true
    }

    /** A volume key went down. True if that completed the whole pattern. */
    fun down(key: Char, now: Long): Boolean {
        if (steps.isEmpty()) return false
        if (isHolding || expired(now)) reset() // a new press ends any hold in progress
        if (!begin(key, now) && done > 0) { reset(); begin(key, now) } // wrong key: start over, this press may be a new first step
        return done >= steps.size
    }

    /** A volume key came up: releasing early abandons a hold. */
    fun up(key: Char) { if (isHolding && key == holdKey) reset() }

    /** Advance a hold in progress. True if that completed the pattern. */
    fun tick(now: Long): Boolean {
        if (!isHolding) return false
        if (now - holdStart >= steps[done].holdMs) { isHolding = false; done++; lastAt = now }
        return done >= steps.size
    }

    /** 0..1, counting a hold in progress fractionally. */
    fun progress(now: Long): Float {
        if (steps.isEmpty()) return 0f
        var d = done.toFloat()
        if (isHolding) d += ((now - holdStart).toFloat() / steps[done].holdMs).coerceIn(0f, 1f)
        return d / steps.size
    }

    fun expired(now: Long) = active && !isHolding && now - lastAt > gapMs
}

/** Every way to start a lock. Each can be switched off and can require the extra floating-button step. */
enum class LockEntry(val key: String, val label: String, val defaultOn: Boolean) {
    TILE("tile", "Quick Settings tile", true),
    SIDE("side", "Side key", false),
    PANEL("panel", "Status panel button", false);

    val enabledKey get() = "entry_$key"
    val extraKey get() = "extra_step_$key"
}

object LockConfig {
    fun enabled(p: SharedPreferences, e: LockEntry): Boolean = p.getBoolean(e.enabledKey, e.defaultOn)
    fun extraStep(p: SharedPreferences, e: LockEntry): Boolean = p.getBoolean(e.extraKey, false)
}

/** How long a lock lasts: until unlocked, until a clock time, or for a number of minutes. */
object LockDuration {
    const val UNTIL = "UNTIL"
    const val AT = "AT"
    const val IN = "IN"

    /** Milliseconds from [nowMs]; 0 = no automatic unlock. */
    fun ms(mode: String, inMinutes: Int, atHour: Int, atMinute: Int, nowMs: Long): Long = when (mode) {
        IN -> inMinutes.coerceAtLeast(1) * 60_000L
        AT -> {
            val c = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, atHour.coerceIn(0, 23)); set(Calendar.MINUTE, atMinute.coerceIn(0, 59))
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            if (c.timeInMillis <= nowMs) c.add(Calendar.DAY_OF_MONTH, 1)
            c.timeInMillis - nowMs
        }
        else -> 0L
    }

    fun fromPrefs(p: SharedPreferences, nowMs: Long = System.currentTimeMillis()): Long =
        ms(p.getString("lock_mode", UNTIL) ?: UNTIL, p.getInt("in_minutes", 30), p.getInt("at_hour", 22), p.getInt("at_min", 0), nowMs)
}

object Dimming {
    /**
     * Dark overlay remapping: [brightness] is the system slider (0..255). Full brightness adds nothing; the lower
     * it goes the darker the overlay gets, up to [strength] percent at the bottom (squared, so the top stays gentle).
     */
    fun remap(brightness: Int, strength: Int): Int {
        val t = 1f - brightness.coerceIn(0, 255) / 255f
        return (strength.coerceIn(0, 90) * t * t).roundToInt()
    }
}
