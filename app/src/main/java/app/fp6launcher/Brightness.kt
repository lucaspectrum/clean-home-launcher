package app.fp6launcher

import android.content.Context
import android.content.res.Resources
import android.provider.Settings
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Brightness slider <-> system setting.
 * The setting's range is device-specific: on the FP6 it is not 0..255 (a value of 1456 was read from the
 * phone), so 255 meant only a small part of the range. The range comes from the system's config values.
 * The slider uses the same perceptual curve as Android's own brightness slider (HLG-style gamma).
 */
object Brightness {
    private const val R = 0.5
    private const val A = 0.17883277
    private const val B = 0.28466892
    private const val C = 0.55991073

    private fun config(name: String, fallback: Int): Int {
        val id = Resources.getSystem().getIdentifier(name, "integer", "android")
        return if (id != 0) try { Resources.getSystem().getInteger(id) } catch (e: Exception) { fallback } else fallback
    }

    /** min and max of Settings.System.SCREEN_BRIGHTNESS on this phone. */
    fun range(context: Context): Pair<Int, Int> {
        var max = config("config_screenBrightnessSettingMaximum", -1)
        val min = config("config_screenBrightnessSettingMinimum", 1).coerceAtLeast(1)
        if (max <= min) {
            // no config readable: a stored value above 255 means a wider range (FP6: up to 4095)
            val current = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 0)
            max = if (current > 255) 4095 else 255
        }
        return min to max
    }

    /** slider percent (0..100) -> setting value */
    fun toSetting(context: Context, percent: Int): Int {
        val (min, max) = range(context)
        val ratio = percent / 100.0
        val normalized = if (ratio <= R) (ratio / R) * (ratio / R) else exp((ratio - C) / A) + B
        return (min + (max - min) * (normalized / 12.0)).roundToInt().coerceIn(min, max)
    }

    /** setting value -> slider percent */
    fun toPercent(context: Context, value: Int): Int {
        val (min, max) = range(context)
        val normalized = ((value - min).toDouble() / (max - min)).coerceIn(0.0, 1.0) * 12.0
        val ratio = if (normalized <= 1.0) R * sqrt(normalized) else A * ln(normalized - B) + C
        return (ratio * 100).roundToInt().coerceIn(0, 100)
    }
}
