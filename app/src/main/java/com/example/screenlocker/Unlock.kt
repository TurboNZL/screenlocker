package com.example.screenlocker

/** Ways to unlock. Any number can be enabled in the app. */
enum class Unlock(val label: String) {
    NONE("Off"),
    DOUBLE_VOLUME_DOWN("Double press volume down"),
    VOLUME_PATTERN("Recorded volume key pattern"),
    SIDE_HOLD("Hold the side key"),
    HOLD_BUTTON("On-screen button");

    companion object {
        const val DEFAULT_LIST = "DOUBLE_VOLUME_DOWN"
        val choices: List<Unlock> get() = values().filter { it != NONE }
        fun from(s: String?): Unlock = values().firstOrNull { it.name == s } ?: NONE
        fun parseList(s: String?): List<Unlock> =
            (s ?: DEFAULT_LIST).split(",").map { from(it.trim()) }.filter { it != NONE }.distinct()
        fun serialize(l: List<Unlock>): String = l.joinToString(",") { it.name }
    }
}
