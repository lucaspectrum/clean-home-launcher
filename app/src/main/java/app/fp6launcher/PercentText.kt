package app.fp6launcher

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Battery percent with decimals that come and go smoothly.
 * The decimal part (",33") sits in a span whose width and opacity are animated. Because the text is
 * right-aligned, the whole number eases left or right as that width changes.
 * Unplugging: decimals fade out first, then the number eases into place. Plugging in: the reverse.
 */
class PercentText(private val view: TextView) {

    private var whole = ""
    private var decimals = ",00"
    private var shown = 0f // 0 = no decimals, 1 = decimals fully shown
    private var animator: ValueAnimator? = null
    private var wanted: Boolean? = null

    private var fraction = 0.0 // the decimals now on screen, 0.00..0.99
    private var counting: ValueAnimator? = null

    private var rolling = false // finishing the old percent up to ,99 before the new one starts
    private var target: Pair<String, Double>? = null

    /** [part] = the share of the next percent while charging (0.00..0.99), or null when not charging. */
    fun set(whole: Int, part: Double?, animate: Boolean) {
        val newWhole = whole.toString()
        val oldWhole = this.whole.toIntOrNull()
        if (part == null && rolling) {
            rolling = false
            counting?.cancel()
        }
        if (part != null) {
            if (rolling) {
                // the old percent is still running out: start the new one from here when it is done
                target = newWhole to part
                return
            }
            if (animate && wanted == true && oldWhole != null && whole == oldWhole + 1 && fraction < 0.99) {
                // the next percent came before the decimals reached it: run them out to ,99 quickly
                // instead of jumping, then start the new percent at ,00
                rolling = true
                target = newWhole to part
                countTo(0.99, 420) {
                    rolling = false
                    val (w, f) = target ?: return@countTo
                    this.whole = w
                    fraction = 0.0
                    decimals = format(0.0)
                    render()
                    if (f > 0.0) countTo(f, 950) {}
                }
                return
            }
            // count up to the new value over about a second, so the decimals run instead of jumping;
            // a new whole percent starts again at ,00 without counting back
            if (!animate || newWhole != this.whole || part < fraction) {
                counting?.cancel()
                fraction = part
            } else if (part > fraction) {
                countTo(part, 950) {}
            }
            decimals = format(fraction)
        }
        this.whole = newWhole
        val on = part != null
        if (on != wanted) {
            wanted = on
            animator?.cancel()
            val target = if (on) 1f else 0f
            if (!animate) {
                shown = target
            } else {
                animator = ValueAnimator.ofFloat(shown, target).apply {
                    duration = 700
                    interpolator = DecelerateInterpolator(1.5f)
                    addUpdateListener {
                        shown = it.animatedValue as Float
                        render()
                    }
                    start()
                }
            }
        }
        render()
    }

    private fun countTo(value: Double, ms: Long, done: () -> Unit) {
        counting?.cancel()
        counting = ValueAnimator.ofFloat(fraction.toFloat(), value.toFloat()).apply {
            duration = ms
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                fraction = (it.animatedValue as Float).toDouble()
                decimals = format(fraction)
                render()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) done() }
            })
            start()
        }
    }

    private fun format(f: Double) = "," + String.format(java.util.Locale.GERMANY, "%02d", (f * 100).toInt().coerceIn(0, 99))

    private fun render() {
        // first half of the way out: fade; second half: shrink (so the number eases after the fade)
        val alpha = ((shown - 0.5f) * 2f).coerceIn(0f, 1f)
        val width = (shown * 2f).coerceIn(0f, 1f)
        val text = SpannableStringBuilder(whole)
        if (width > 0f) {
            val start = text.length
            text.append(decimals)
            text.setSpan(FadeWidthSpan(width, alpha), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text.append("%")
        view.text = text
    }

    private class FadeWidthSpan(val width: Float, val alpha: Float) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            fm?.let { paint.getFontMetricsInt(it) }
            return (paint.measureText(text, start, end) * width).roundToInt()
        }

        override fun draw(
            canvas: Canvas, text: CharSequence, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
        ) {
            val old = paint.alpha
            paint.alpha = (old * alpha).roundToInt()
            canvas.save()
            canvas.clipRect(x, top.toFloat(), x + paint.measureText(text, start, end) * width, bottom.toFloat())
            canvas.drawText(text, start, end, x, y.toFloat(), paint)
            canvas.restore()
            paint.alpha = old
        }
    }
}
