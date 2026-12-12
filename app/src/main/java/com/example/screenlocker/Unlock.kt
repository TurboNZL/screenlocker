package com.example.screenlocker

/** Unlock methods other than recorded volume patterns (those are a list of their own). */
enum class Unlock(val label: String) {
    NONE("Off"),
    SIDE_HOLD("Hold the side key"),
    HOLD_BUTTON("On-screen button");

    companion object {
        const val DEFAULT_LIST = ""
        val choices: List<Unlock> get() = values().filter { it != NONE }
        fun from(s: String?): Unlock = values().firstOrNull { it.name == s } ?: NONE
        fun parseList(s: String?): List<Unlock> =
            (s ?: DEFAULT_LIST).split(",").map { from(it.trim()) }.filter { it != NONE }.distinct()
        fun serialize(l: List<Unlock>): String = l.joinToString(",") { it.name }
    }
}
