package app.fp6launcher

import android.graphics.Typeface

/** Text styles for the big clock, all from the phone's own system fonts. */
enum class ClockStyle(val label: String, val family: String, val weight: Int) {
    THIN("Thin", "sans-serif", 100),
    LIGHT("Light", "sans-serif", 300),
    MEDIUM("Medium", "sans-serif", 500),
    BLACK("Black", "sans-serif", 900),
    CONDENSED("Condensed", "sans-serif-condensed", 300),
    SERIF("Serif", "serif", 400),
    MONO("Mono", "monospace", 400);

    fun typeface(): Typeface = Typeface.create(Typeface.create(family, Typeface.NORMAL), weight, false)

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: THIN
    }
}
