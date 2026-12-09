package com.example.screenlocker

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

/** Matches a sequence of volume presses ('U'/'D'); presses further apart than [gapMs] start over. */
class PatternMatcher(private val pattern: String, private val gapMs: Long = 1000, private val max: Int = 16) {
    private val seq = StringBuilder()
    private var last = Long.MIN_VALUE / 2

    fun press(key: Char, nowMs: Long): Boolean {
        if (pattern.isEmpty()) return false
        if (nowMs - last > gapMs) seq.clear()
        last = nowMs
        seq.append(key)
        if (seq.length > max) seq.deleteCharAt(0)
        if (seq.endsWith(pattern)) { seq.clear(); return true }
        return false
    }

    fun reset() = seq.clear()
}
