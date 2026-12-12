package com.example.screenlocker

/** App accent colours. Each has a matching launcher icon (an activity-alias named Icon<Alias>). */
enum class Accent(val label: String, val argb: Int, val alias: String) {
    BLUE("Blue", 0xFF7CC4FF.toInt(), "Blue"),
    PURPLE("Purple", 0xFFD0BCFF.toInt(), "Purple"),
    GREEN("Green", 0xFF81C995.toInt(), "Green"),
    ORANGE("Orange", 0xFFFFB74D.toInt(), "Orange"),
    PINK("Pink", 0xFFF48FB1.toInt(), "Pink"),
    RED("Red", 0xFFEF7B7B.toInt(), "Red"),
    TEAL("Teal", 0xFF4DD0E1.toInt(), "Teal"),
    YELLOW("Yellow", 0xFFFFF176.toInt(), "Yellow");

    companion object {
        fun from(s: String?): Accent = values().firstOrNull { it.name == s } ?: BLUE
    }
}
