package app.fp6launcher

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.SystemClock

/**
 * Battery state for the home screen.
 * Android gives whole percents only. For the two decimals while charging the charge counter (µAh) is compared
 * with where Android's whole percents begin. Those starting points are learned from earlier charges:
 * each time the launcher sees the percent go up live, it notes the counter at that moment for that percent.
 * The decimals are then the share of the way from this percent's start to the next one's, so they reach about
 * ,99 just when Android shows the next percent, instead of jumping on from ,50 or ,85.
 * Before a percent has been learned: the average learned span of one percent, then 1/100 of the full charge,
 * counted from where this percent was reached (or from plugging in).
 */
data class BatteryState(val level: Int, val charging: Boolean, val precise: Double)

object Battery {
    private fun prefs(context: Context) = context.getSharedPreferences("battery", Context.MODE_PRIVATE)

    /** A percent change counts as seen live only if the previous reading is at most this old. */
    private const val LIVE_MS = 5_000L

    fun read(context: Context, intent: Intent): BatteryState? {
        val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (raw < 0 || scale <= 0) return null
        val level = raw * 100 / scale
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = plugged != 0 &&
            (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)

        val counter = context.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val p = prefs(context)
        val now = SystemClock.elapsedRealtime()
        val lastRead = p.getLong("last_read", -1L)
        val live = lastRead in 1..now && now - lastRead <= LIVE_MS
        p.edit().putLong("last_read", now).apply()

        var full = p.getFloat("full_uah", 0f)
        val lastLevel = p.getInt("last_level", -1)
        if (counter > 0 && level in 1..100 && lastLevel != -1 && level != lastLevel) {
            val estimate = counter * 100f / level
            full = if (full > 0f) full * 0.7f + estimate * 0.3f else estimate
            p.edit().putFloat("full_uah", full).apply()
        }
        if (level != lastLevel) {
            // Learn where this percent starts: only a step of exactly one, seen live while charging; a jump seen
            // after a pause (screen off, launcher closed) would note a counter from somewhere inside the percent.
            if (charging && live && counter > 0 && lastLevel != -1 && level == lastLevel + 1) {
                learnStart(p, level, counter.toFloat())
            }
            p.edit().putInt("last_level", level).putFloat("reached", counter.toFloat())
                .putInt("reached_level", level).putFloat("shown", 0f).apply()
        } else if (charging && counter > 0 && p.getInt("reached_level", -1) != level) {
            p.edit().putFloat("reached", counter.toFloat()).putInt("reached_level", level).apply()
        }

        // The phone's fuel gauge updates the counter only every 25-30 s, in steps of about 0.4 % (measured
        // 2026-12-19). Between updates the charge is estimated from the rate of the last steps.
        val lastCounter = p.getInt("last_counter", -1)
        val changedAt = p.getLong("counter_time", -1L)
        var rate = p.getFloat("rate", 0f) // µAh per second
        var step = p.getInt("counter_step", 0)
        if (counter > 0 && counter != lastCounter) {
            if (charging && lastCounter > 0 && counter > lastCounter && changedAt in 1..now) {
                val seconds = (now - changedAt) / 1000f
                if (seconds in 3f..600f) {
                    val r = (counter - lastCounter) / seconds
                    rate = if (rate > 0f) rate * 0.5f + r * 0.5f else r
                    step = counter - lastCounter
                }
            }
            p.edit().putInt("last_counter", counter).putLong("counter_time", now)
                .putFloat("rate", rate).putInt("counter_step", step).apply()
        }
        val since = if (changedAt in 1..now && counter == lastCounter) (now - changedAt) / 1000f else 0f
        // never run further ahead than one real step of the gauge
        val ahead = if (charging && rate > 0f) minOf(rate * since, step.toFloat()) else 0f

        val precise = if (level >= 100) {
            100.0
        } else if (charging && counter > 0) {
            val fraction = fraction(p, level, counter + ahead, full)
            if (fraction == null) {
                level.toDouble()
            } else {
                // never going back while charging (no jumping)
                val shown = maxOf(fraction, p.getFloat("shown", 0f).toDouble())
                p.edit().putFloat("shown", shown.toFloat()).apply()
                level + shown
            }
        } else {
            level.toDouble()
        }
        return BatteryState(level, charging, precise)
    }

    /** The share of this percent already charged, 0.00..0.99, or null if nothing is known yet. */
    private fun fraction(p: SharedPreferences, level: Int, charge: Float, full: Float): Double? {
        val start = p.getFloat("start_$level", 0f)
        val next = p.getFloat("start_${level + 1}", 0f)
        val avgSpan = p.getFloat("avg_span", 0f)
        val span = when {
            start > 0f && next > start -> next - start
            avgSpan > 0f -> avgSpan
            full > 0f -> full / 100f
            else -> return null
        }
        val reached = if (p.getInt("reached_level", -1) == level) p.getFloat("reached", 0f) else 0f
        val from = when {
            start > 0f -> start
            reached > 0f -> reached
            else -> return null
        }
        return ((charge - from) / span).toDouble().coerceIn(0.0, 0.99)
    }

    private fun learnStart(p: SharedPreferences, level: Int, counter: Float) {
        val old = p.getFloat("start_$level", 0f)
        // the battery ages slowly: new charges count, but one odd reading cannot throw the start far off
        val start = if (old > 0f) old * 0.6f + counter * 0.4f else counter
        val e = p.edit().putFloat("start_$level", start)
        // average span of one percent, from neighbours that are both learned
        val below = p.getFloat("start_${level - 1}", 0f)
        if (below > 0f && start > below) {
            val span = start - below
            val avg = p.getFloat("avg_span", 0f)
            e.putFloat("avg_span", if (avg > 0f) avg * 0.8f + span * 0.2f else span)
        }
        e.apply()
    }
}
