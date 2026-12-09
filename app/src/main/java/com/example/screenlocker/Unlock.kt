package com.example.screenlocker

/** Ways to unlock. Any number can be enabled in the app. */
enum class Unlock(val label: String) {
    NONE("Off"),
    DOUBLE_VOLUME_DOWN("Double-press Volume Down"),
    HOLD_BUTTON("Double-tap screen to show the lock button, then hold it"),
    HOLD_VOLUMES("Hold both volume keys (lock button fills up)"),
    TAP_THEN_VOLUME("Double-tap screen, double-tap lock button, then a volume key"),
    VOLUME_PATTERN("My recorded volume key pattern");

    companion object {
        const val DEFAULT_LIST = "DOUBLE_VOLUME_DOWN,HOLD_BUTTON"
        val choices: List<Unlock> get() = values().filter { it != NONE }
        fun from(s: String?): Unlock = values().firstOrNull { it.name == s } ?: NONE
        fun parseList(s: String?): List<Unlock> =
            (s ?: DEFAULT_LIST).split(",").map { from(it.trim()) }.filter { it != NONE }.distinct()
        fun serialize(l: List<Unlock>): String = l.joinToString(",") { it.name }
    }
}
