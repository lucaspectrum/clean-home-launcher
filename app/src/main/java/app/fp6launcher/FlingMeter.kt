package app.fp6launcher

import android.view.MotionEvent

/**
 * Vertical finger speed over the last 120 ms of a gesture, in px/s (positive = downwards),
 * or with [horizontal] the sideways speed.
 * Own measure: Android's VelocityTracker gave 0 for quick flicks on the phone (0.40 test).
 */
class FlingMeter(private val horizontal: Boolean = false) {
    private val times = LongArray(32)
    private val ys = FloatArray(32)
    private var n = 0

    fun reset() { n = 0 }

    fun add(ev: MotionEvent) {
        if (horizontal) {
            for (h in 0 until ev.historySize) push(ev.getHistoricalEventTime(h), ev.getHistoricalX(h) + (ev.rawX - ev.x))
            push(ev.eventTime, ev.rawX)
        } else {
            for (h in 0 until ev.historySize) push(ev.getHistoricalEventTime(h), ev.getHistoricalY(h) + (ev.rawY - ev.y))
            push(ev.eventTime, ev.rawY)
        }
    }

    private fun push(t: Long, y: Float) {
        if (n == times.size) { System.arraycopy(times, 1, times, 0, n - 1); System.arraycopy(ys, 1, ys, 0, n - 1); n-- }
        times[n] = t; ys[n] = y; n++
    }

    fun velocity(): Float {
        if (n < 2) return 0f
        val end = times[n - 1]
        var i = n - 1
        while (i > 0 && end - times[i - 1] <= 120) i--
        val dt = end - times[i]
        return if (dt <= 0) 0f else (ys[n - 1] - ys[i]) * 1000f / dt
    }
}
