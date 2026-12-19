package app.fp6launcher

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Search row "with Google" / "with Perplexity": a swipe in either direction switches to the
 * other one. The shown row follows the finger; on release it slides out in the swipe direction and the
 * other slides in from the opposite side. Taps go to the row.
 */
class EngineSwitch(context: Context, private val rows: List<View>, start: Int, private val onChange: (Int) -> Unit) :
    FrameLayout(context) {
    private var current = start.coerceIn(0, rows.size - 1)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    init {
        rows.forEachIndexed { i, v ->
            addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            v.visibility = if (i == current) View.VISIBLE else View.INVISIBLE
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                if (abs(dx) > slop && abs(dx) > abs(e.y - downY)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val row = rows[current]
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; return true }
            MotionEvent.ACTION_MOVE -> {
                row.translationX = e.x - downX
                row.alpha = 1f - (abs(row.translationX) / width).coerceIn(0f, 0.7f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = e.x - downX
                if (abs(dx) > width * 0.15f) switchTo(if (dx < 0) -1 else 1)
                else row.animate().translationX(0f).alpha(1f).setDuration(160).start()
                dragging = false
            }
        }
        return true
    }

    /** direction: -1 = out to the left (next comes from the right), 1 = out to the right. */
    private fun switchTo(direction: Int) {
        val out = rows[current]
        current = (current + 1) % rows.size
        val inn = rows[current]
        val w = width.toFloat()
        out.animate().translationX(direction * w).alpha(0f).setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { out.visibility = View.INVISIBLE; out.translationX = 0f; out.alpha = 1f }.start()
        inn.translationX = -direction * w
        inn.alpha = 0f
        inn.visibility = View.VISIBLE
        inn.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        onChange(current)
    }
}
