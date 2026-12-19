package app.fp6launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import kotlin.math.abs

/** Pages laid out side by side, each as wide as this view; [SwipeBlock] scrolls them. */
class PageStrip(context: Context, attrs: AttributeSet?) : ViewGroup(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        var h = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            h = maxOf(h, c.measuredHeight)
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, i * w + w, getChildAt(i).measuredHeight)
    }
}

/** Small page marker under the app row: dots, the current page as a short dash. */
class PageDots(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var count = 0
        set(v) { field = v; invalidate() }
    var position = 0f
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9A9A9E.toInt() }
    private val dp = resources.displayMetrics.density

    /** 0 = dots, 1 = small grey bar. */
    var collapse = 0f
        set(v) { field = v; invalidate() }
    private var collapseAnim: android.animation.ValueAnimator? = null

    fun setCollapsed(on: Boolean, animate: Boolean) {
        collapseAnim?.cancel()
        val target = if (on) 1f else 0f
        if (!animate) { collapse = target; return }
        collapseAnim = android.animation.ValueAnimator.ofFloat(collapse, target).apply {
            duration = 260
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { collapse = it.animatedValue as Float }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (count <= 0) return
        if (collapse > 0f) {
            // dots melt into one grey bar in the middle
            val cy0 = height / 2f
            val barW = (28 + 8 * collapse) * dp
            val h = 4 * dp
            barPaint.alpha = (255 * collapse).toInt()
            canvas.drawRoundRect(RectF(width / 2f - barW / 2, cy0 - h / 2, width / 2f + barW / 2, cy0 + h / 2), h / 2, h / 2, barPaint)
            if (collapse >= 1f) return
            paint.alpha = 255
            canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * (1 - collapse)).toInt())
            drawDots(canvas)
            canvas.restore()
            return
        }
        drawDots(canvas)
    }

    private fun drawDots(canvas: Canvas) {
        val gap = 10 * dp
        val dot = 4 * dp
        val dash = 16 * dp
        val total = (count - 1) * gap + dash + (count - 1) * dot
        var x = (width - total) / 2f
        val cy = height / 2f
        for (i in 0 until count) {
            val near = (1f - abs(position - i)).coerceIn(0f, 1f)
            val w = dot + (dash - dot) * near
            paint.alpha = (120 + 135 * near).toInt()
            canvas.drawRoundRect(RectF(x, cy - dot / 2, x + w, cy + dot / 2), dot / 2, dot / 2, paint)
            x += w + gap
        }
    }
}

/**
 * The bottom block: app row, page dots and the swipeable pages. A horizontal drag anywhere in it
 * changes the page, except a drag that starts on a slider page's bar: that one moves the slider.
 */
class SwipeBlock(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    lateinit var strip: PageStrip
    var dots: PageDots? = null
    var onPageChanged: ((Int) -> Unit)? = null
    /** True if a touch at this screen point belongs to a page's own drag (slider handle), not to page swiping. */
    var ownsDrag: (page: Int, rawX: Float, rawY: Float) -> Boolean = { _, _, _ -> false }

    var page = 0
        private set
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startScroll = 0
    private var dragging = false
    private var blocked = false
    private var velocity: VelocityTracker? = null
    private var anim: ValueAnimator? = null

    private fun pageWidth() = strip.width.coerceAtLeast(1)

    fun showPage(index: Int, animate: Boolean) {
        val target = index.coerceIn(0, strip.childCount - 1)
        anim?.cancel()
        val changed = target != page
        page = target
        val to = target * pageWidth()
        if (!animate || strip.width == 0) {
            strip.scrollTo(to, 0)
            dots?.position = target.toFloat()
        } else {
            anim = ValueAnimator.ofInt(strip.scrollX, to).apply {
                duration = 280
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener {
                    strip.scrollTo(it.animatedValue as Int, 0)
                    dots?.position = strip.scrollX / pageWidth().toFloat()
                }
                start()
            }
        }
        if (changed) onPageChanged?.invoke(target)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { strip.scrollTo(page * pageWidth(), 0) }
    }

    private fun inStrip(x: Float, y: Float): Boolean =
        x >= strip.left && x <= strip.right && y >= strip.top && y <= strip.bottom

    /** While searching, the pages cannot be swiped. */
    var locked = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (locked) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                dragging = false
                blocked = inStrip(e.x, e.y) && ownsDrag(page, e.rawX, e.rawY)
                velocity?.recycle(); velocity = VelocityTracker.obtain()
                velocity?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                val dx = e.x - downX
                val dy = e.y - downY
                if (!blocked && abs(dx) > slop && abs(dx) > abs(dy)) {
                    dragging = true
                    startScroll = strip.scrollX
                    anim?.cancel()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (locked) return false
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                blocked = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                if (!dragging && abs(dx) > slop) {
                    dragging = true
                    startScroll = strip.scrollX
                    anim?.cancel()
                }
                if (dragging) {
                    val max = (strip.childCount - 1) * pageWidth()
                    strip.scrollTo((startScroll - dx).toInt().coerceIn(0, max), 0)
                    dots?.position = strip.scrollX / pageWidth().toFloat()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    val fling = 600 * resources.displayMetrics.density
                    val exact = strip.scrollX / pageWidth().toFloat()
                    val target = when {
                        vx < -fling -> page + 1
                        vx > fling -> page - 1
                        else -> Math.round(exact)
                    }
                    dragging = false
                    showPage(target, true)
                }
                velocity?.recycle(); velocity = null
                return true
            }
        }
        return true
    }
}
