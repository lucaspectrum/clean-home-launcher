package app.fp6launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Clock text whose changing digits roll: the old digit moves up and fades out while the new one
 * rises from below and fades in, both inside the digit's own line like a counter. Pattern from android:tag ("HH:mm" or "ss"), size from
 * android:textSize. Digits use tabular figures so nothing shifts sideways.
 */
class RollingClock(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private var formatter: DateTimeFormatter
    private var shown = ""
    private var previous = ""
    private var progress = 1f
    private val roll = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 520
        interpolator = DecelerateInterpolator(1.6f)
        addUpdateListener { progress = it.animatedValue as Float; invalidate() }
    }
    private val tick = object : Runnable {
        override fun run() {
            update(true)
            postDelayed(this, 1000L - System.currentTimeMillis() % 1000L + 5)
        }
    }

    init {
        val a = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.textSize))
        paint.textSize = a.getDimension(0, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, resources.displayMetrics))
        a.recycle()
        formatter = DateTimeFormatter.ofPattern((tag as? String) ?: "HH:mm")
        update(false)
    }

    fun setTextColor(color: Int) { paint.color = color; invalidate() }

    /** Changes the pattern, e.g. "HH:mm" or "h:mm" for the 12-hour clock. */
    fun setPattern(pattern: String) {
        formatter = DateTimeFormatter.ofPattern(pattern)
        shown = ""
        update(false)
    }

    var typeface: Typeface?
        get() = paint.typeface
        set(value) { paint.typeface = value; requestLayout(); invalidate() }

    private fun update(animate: Boolean) {
        val now = LocalTime.now().format(formatter)
        if (now == shown) return
        val canRoll = animate && isShown && shown.length == now.length
        previous = shown
        shown = now
        contentDescription = now
        if (canRoll) { roll.cancel(); progress = 0f; roll.start() } else { roll.cancel(); progress = 1f }
        if (!canRoll) requestLayout()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        update(false)
        removeCallbacks(tick)
        postDelayed(tick, 1000L - System.currentTimeMillis() % 1000L + 5)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        roll.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fm = paint.fontMetrics
        setMeasuredDimension(
            resolveSize(kotlin.math.ceil(paint.measureText(shown)).toInt(), widthMeasureSpec),
            resolveSize(kotlin.math.ceil(fm.descent - fm.ascent).toInt(), heightMeasureSpec),
        )
    }

    override fun getBaseline(): Int = (-paint.fontMetrics.ascent).toInt()

    private val digitBox = android.graphics.Rect()

    override fun onDraw(canvas: Canvas) {
        val baseline = -paint.fontMetrics.ascent
        // the digits roll inside their own line, like a counter: clipped to the height of a digit
        paint.getTextBounds("0", 0, 1, digitBox)
        val pad = digitBox.height() * 0.08f
        val top = baseline + digitBox.top - pad
        val bottom = baseline + digitBox.bottom + pad
        val shift = bottom - top
        val full = paint.color
        val alpha = paint.alpha
        var x = 0f
        shown.forEachIndexed { i, c ->
            val s = c.toString()
            val w = paint.measureText(s)
            val old = previous.getOrNull(i)
            if (progress < 1f && old != null && old != c) {
                canvas.save()
                canvas.clipRect(x - pad, top, x + w + pad, bottom)
                paint.alpha = (alpha * (1f - progress)).toInt()
                canvas.drawText(old.toString(), x, baseline - shift * progress, paint)
                paint.alpha = (alpha * progress).toInt()
                canvas.drawText(s, x, baseline + shift * (1f - progress), paint)
                paint.color = full
                canvas.restore()
            } else {
                canvas.drawText(s, x, baseline, paint)
            }
            x += w
        }
    }
}
