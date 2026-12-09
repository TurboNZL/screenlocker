package com.example.screenlocker

/** Ways to unlock. Two of these can be assigned in the app. */
enum class Unlock(val label: String) {
    NONE("Off"),
    TAP_THEN_VOLUME("Double-tap screen, double-tap lock button, then a volume key"),
    HOLD_VOLUMES("Hold both volume keys (lock button fills up)"),
    HOLD_BUTTON("Double-tap screen, then press and hold the lock button"),
    VOLUME_PATTERN("My volume key pattern");

    companion object {
        fun from(s: String?): Unlock = values().firstOrNull { it.name == s } ?: NONE
    }
}
