package app.fp6launcher

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator

/**
 * Bar under the battery percent: the filled part is as long as the battery level.
 * While charging the bar is blue and a light band runs along the filled part.
 * Plugging in: blue fills the bar from left to right; unplugging: blue fades into the normal colour.
 */
class BatteryBarView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    var level: Int = 0
        set(value) {
            field = value.coerceIn(0, 100)
            invalidate()
        }

    var charging: Boolean = false
        private set

    /** 0 = normal colour, 1 = fully blue. */
    private var blue = 0f
    /** true while blue fills in from the left, false while it fades out. */
    private var wipe = false
    private var transition: ValueAnimator? = null

    /** Switch the charging look; [animate] false on first show, so the screen opens in the right state. */
    fun setCharging(value: Boolean, animate: Boolean) {
        if (charging == value && transition == null) return
        charging = value
        transition?.cancel()
        transition = null
        val target = if (value) 1f else 0f
        if (!animate) {
            blue = target
        } else {
            wipe = value
            transition = ValueAnimator.ofFloat(blue, target).apply {
                duration = 900
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener {
                    blue = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (transition === animation) transition = null
                        updateAnimation()
                    }
                })
                start()
            }
        }
        updateAnimation()
        invalidate()
    }

    private var normalColor = Color.BLACK
    private val chargingColor = Color.parseColor("#2F7BFF")
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    fun setColor(color: Int) {
        normalColor = color
        invalidate()
    }

    private fun updateAnimation() {
        if ((charging || blue > 0f) && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val end = w * level / 100f
        val evaluator = ArgbEvaluator()
        if (wipe && transition != null) {
            // filling in: normal bar, blue growing over it from the left
            track.color = evaluator.evaluate(blue, normalColor, chargingColor) as Int
            track.alpha = 60
            fill.color = normalColor
            canvas.drawRect(0f, 0f, w, h, track)
            canvas.drawRect(0f, 0f, end, h, fill)
            fill.color = chargingColor
            canvas.drawRect(0f, 0f, end * blue, h, fill)
        } else {
            // steady state or fading out: one colour between normal and blue
            val color = evaluator.evaluate(blue, normalColor, chargingColor) as Int
            track.color = color
            track.alpha = 60
            fill.color = color
            canvas.drawRect(0f, 0f, w, h, track)
            canvas.drawRect(0f, 0f, end, h, fill)
        }
        if (blue > 0f && end > 0f) {
            // light band, a third of the bar wide, sweeping from left to right over the blue part
            val blueEnd = if (wipe && transition != null) end * blue else end
            val band = w / 3f
            val x = -band + (end + band) * phase
            shine.shader = LinearGradient(
                x, 0f, x + band, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb((170 * blue).toInt(), 255, 255, 255), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, blueEnd, h, shine)
        }
    }
}
