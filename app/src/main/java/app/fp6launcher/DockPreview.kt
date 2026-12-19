package app.fp6launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Preview of the dock in "Apps in the dock": the chosen apps in their real look and order,
 * on a dark strip like the lower part of the home screen. Press and hold an app, then drag it sideways to
 * another place; the others make room. [onOrderChanged] gets the new order when the finger is lifted.
 */
class DockPreview(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private var apps: MutableList<AppEntry> = mutableListOf()
    private var icons: MutableList<Drawable?> = mutableListOf()
    var onOrderChanged: ((List<AppEntry>) -> Unit)? = null

    /** Current x offset of each slot while things move, in slot widths (animated towards 0). */
    private var offsets = FloatArray(0)

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lift = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val emptyText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt(); textSize = 14 * resources.displayMetrics.scaledDensityCompat(); textAlign = Paint.Align.CENTER
    }

    private fun android.util.DisplayMetrics.scaledDensityCompat() =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, this)

    private val iconPx = (30 * dp).toInt()

    fun setApps(list: List<AppEntry>) {
        apps = list.toMutableList()
        icons = list.map { Apps.dockIcon(context, it, iconPx) }.toMutableList()
        offsets = FloatArray(list.size)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (96 * dp).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // dark like the lower part of the wallpaper behind the real dock
        bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF2A2C30.toInt(), 0xFF0E0F11.toInt(), Shader.TileMode.CLAMP)
    }

    private fun slotW() = (width - 32 * dp) / maxOf(1, apps.size)
    private fun slotCenter(i: Int) = 16 * dp + slotW() * (i + 0.5f)

    // ---- drag ----
    private var dragIndex = -1
    private var dragX = 0f
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val startDrag = Runnable {
        val i = indexAt(downX)
        if (i >= 0) {
            dragIndex = i
            dragX = downX
            parent?.requestDisallowInterceptTouchEvent(true)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            invalidate()
        }
    }

    private fun indexAt(x: Float): Int {
        if (apps.isEmpty()) return -1
        return ((x - 16 * dp) / slotW()).toInt().takeIf { it in apps.indices } ?: -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                if (indexAt(e.x) < 0) return false
                postDelayed(startDrag, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragIndex < 0) {
                    if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(startDrag)
                    return true
                }
                dragX = e.x.coerceIn(16 * dp, width - 16 * dp)
                val target = ((dragX - 16 * dp) / slotW()).toInt().coerceIn(0, apps.size - 1)
                if (target != dragIndex) move(dragIndex, target)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(startDrag)
                if (dragIndex >= 0) {
                    // let the lifted icon glide into its slot
                    val from = (dragX - slotCenter(dragIndex)) / slotW()
                    offsets[dragIndex] = from
                    dragIndex = -1
                    settle()
                    onOrderChanged?.invoke(apps.toList())
                }
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun move(from: Int, to: Int) {
        val app = apps.removeAt(from); apps.add(to, app)
        val icon = icons.removeAt(from); icons.add(to, icon)
        val off = offsets.toMutableList(); off.removeAt(from); off.add(to, 0f)
        // the apps that made room start from their old place and glide over
        val step = if (to > from) 1f else -1f
        for (i in minOf(from, to)..maxOf(from, to)) if (i != to) off[i] = off[i] + step
        offsets = off.toFloatArray()
        dragIndex = to
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        settle()
    }

    private var anim: ValueAnimator? = null

    private fun settle() {
        anim?.cancel()
        val start = offsets.copyOf()
        anim = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 200
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                for (i in offsets.indices) if (i != dragIndex && i < start.size) offsets[i] = start[i] * f
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val r = 24 * dp
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, bg)
        if (apps.isEmpty()) {
            canvas.drawText(context.getString(R.string.dock_preview_empty), width / 2f, height / 2f + 5 * dp, emptyText)
            return
        }
        val cy = height / 2f
        val half = iconPx / 2
        for (i in apps.indices) {
            if (i == dragIndex) continue
            drawIcon(canvas, i, slotCenter(i) + offsets.getOrElse(i) { 0f } * slotW(), cy, half, 1f)
        }
        if (dragIndex >= 0) {
            canvas.drawCircle(dragX, cy, 30 * dp, lift)
            drawIcon(canvas, dragIndex, dragX, cy, half, 1.25f)
        }
    }

    private fun drawIcon(canvas: Canvas, i: Int, cx: Float, cy: Float, half: Int, scale: Float) {
        val d = icons.getOrNull(i) ?: return
        val h = (half * scale).toInt()
        d.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
        d.draw(canvas)
    }
}
