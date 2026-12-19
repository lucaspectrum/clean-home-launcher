package app.fp6launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Shared look of the bottom pages: white pill, dark text. */
object PillStyle {
    const val BG = 0xFFF4F4F4.toInt()
    const val TEXT = 0xFF1C1C1C.toInt()
    const val HEIGHT_DP = 60

    fun pill(context: Context, color: Int = BG) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = HEIGHT_DP * context.resources.displayMetrics.density / 2f
    }

    fun circle(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    fun icon(context: Context, res: Int, tint: Int, sizeDp: Int, onClick: (() -> Unit)? = null) =
        ImageView(context).apply {
            val dp = context.resources.displayMetrics.density
            setImageResource(res)
            setColorFilter(tint)
            layoutParams = LinearLayout.LayoutParams((sizeDp * dp).toInt(), (sizeDp * dp).toInt())
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            if (onClick != null) {
                val tv = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { onClick() }
            }
        }

    fun text(context: Context, sizeSp: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(context).apply {
        setTextColor(TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        this.alpha = alpha
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
}

private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** Page "Search": pill with a text field and a round dark arrow button. */
class SearchPill(context: Context) : LinearLayout(context) {
    val field = EditText(context)
    val go: ImageView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = PillStyle.pill(context)
        minimumHeight = context.dp(PillStyle.HEIGHT_DP)
        setPadding(context.dp(22), context.dp(8), context.dp(8), context.dp(8))
        field.apply {
            hint = context.getString(R.string.search_hint)
            setHintTextColor(0x991C1C1C.toInt())
            setTextColor(PillStyle.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(0, 0, 0, 0)
        }
        addView(field, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        go = ImageView(context).apply {
            setImageResource(R.drawable.ic_arrow_forward)
            setColorFilter(Color.WHITE)
            background = PillStyle.circle(PillStyle.TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(context.dp(11), context.dp(11), context.dp(11), context.dp(11))
        }
        addView(go, LayoutParams(context.dp(44), context.dp(44)))
    }
}

/** Page "Brightness": a pill you drag left/right; the filled part and the percent show the level. */
class SliderPill(context: Context) : View(context) {
    var percent = 50
        set(v) { field = v.coerceIn(0, 100); invalidate() }
    /** Text instead of the percent, e.g. when the permission is missing. */
    var message: String? = null
        set(v) { field = v; invalidate() }
    var onChange: ((Int) -> Unit)? = null
    var onTapWhenMessage: (() -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8CF4F4F4.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PillStyle.BG }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PillStyle.TEXT
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val sun = context.getDrawable(R.drawable.ic_sun)!!.mutate().apply { setTint(PillStyle.TEXT) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (PillStyle.HEIGHT_DP * dp).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, track)
        if (message == null) {
            val end = fillEnd()
            canvas.drawRoundRect(RectF(0f, 0f, end, h), r, r, fill)
            // the end of the fill is the (invisible) drag area, see isOnHandle
        } else {
            canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, fill)
        }
        val text = message ?: "$percent%"
        val y = h / 2f - (label.descent() + label.ascent()) / 2f
        canvas.drawText(text, 22 * dp, y, label)
        if (message == null) {
            val s = (22 * dp).toInt()
            val x = (w - 18 * dp - s).toInt()
            val top = ((h - s) / 2).toInt()
            sun.setBounds(x, top, x + s, top + s)
            sun.draw(canvas)
        }
    }

    /** x (in this view) of the end of the filled part, where the handle is. */
    private fun fillEnd() = height + (width - height) * percent / 100f

    /** Only the handle at the end of the fill starts a slider drag; elsewhere you swipe pages. */
    fun isOnHandle(x: Float) = message == null && kotlin.math.abs(x - (fillEnd() - height / 2f)) <= 40 * dp

    private var dragging = false

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (message != null) {
            if (e.actionMasked == MotionEvent.ACTION_UP) onTapWhenMessage?.invoke()
            return true
        }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            dragging = isOnHandle(e.x)
            if (!dragging) return false
        }
        if (!dragging) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val h = height.toFloat()
                val p = ((e.x - h / 2f) / (width - h) * 100f).roundToInt().coerceIn(0, 100)
                // (the handle sits half a pill-height inside the fill end, so this keeps it under the finger)
                if (p != percent) {
                    percent = p
                    onChange?.invoke(p)
                }
            }
        }
        return true
    }
}

/** Page "Music": cover, title and artist, previous / play-pause / next. */
class MusicPill(context: Context) : LinearLayout(context) {
    val art = ImageView(context)
    val title = PillStyle.text(context, 15f, bold = true)
    val artist = PillStyle.text(context, 13f, alpha = 0.7f)
    var onPrev: (() -> Unit)? = null
    var onPlay: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onTap: (() -> Unit)? = null
    val play: ImageView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = PillStyle.pill(context)
        minimumHeight = context.dp(PillStyle.HEIGHT_DP)
        setPadding(context.dp(8), context.dp(8), context.dp(12), context.dp(8))
        art.apply {
            background = PillStyle.circle(PillStyle.TEXT)
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
            clipToOutline = true
        }
        addView(art, LayoutParams(context.dp(44), context.dp(44)))
        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(12), 0, context.dp(4), 0)
            addView(title)
            addView(artist)
        }
        addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        texts.setOnClickListener { onTap?.invoke() }
        addView(PillStyle.icon(context, R.drawable.ic_prev, PillStyle.TEXT, 40) { onPrev?.invoke() })
        play = PillStyle.icon(context, R.drawable.ic_play, PillStyle.TEXT, 44) { onPlay?.invoke() }
        addView(play)
        addView(PillStyle.icon(context, R.drawable.ic_next, PillStyle.TEXT, 40) { onNext?.invoke() })
    }
}

/** Page "Next alarm and event": two halves, each icon + small label + value. */
class AgendaPill(context: Context) : LinearLayout(context) {
    val alarm = PillStyle.text(context, 15f, bold = true)
    val event = PillStyle.text(context, 15f, bold = true)
    val eventTime = PillStyle.text(context, 12f, alpha = 0.7f)
    val alarmLabel = PillStyle.text(context, 12f, alpha = 0.7f)
    val alarmHalf: LinearLayout
    val eventHalf: LinearLayout

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = PillStyle.pill(context)
        minimumHeight = context.dp(PillStyle.HEIGHT_DP)
        setPadding(context.dp(18), context.dp(8), context.dp(18), context.dp(8))
        alarmHalf = half(R.drawable.ic_alarm, alarmLabel, alarm)
        eventHalf = half(R.drawable.ic_event, eventTime, event)
        // alarm only as wide as it needs, the event (often a longer title) gets the rest
        addView(alarmHalf, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(eventHalf, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(18) })
    }

    private fun half(icon: Int, small: TextView, big: TextView) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(PillStyle.icon(context, icon, PillStyle.TEXT, 24))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(10), 0, 0, 0)
            addView(big)
            addView(small)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
    }
}

/** A container that centres a pill horizontally with side margins, used for every page. */
class PageFrame(context: Context, child: View) : FrameLayout(context) {
    init {
        setPadding(context.dp(24), 0, context.dp(24), 0)
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}

/**
 * Money page: two halves like the alarm and calendar page, Google Wallet on the left and
 * Finanzguru on the right. Neither offers a widget for other apps, so each half shows the
 * app's own icon and name and opens the app. Nothing about payments is changed.
 */
class PaymentPill(context: Context) : LinearLayout(context) {
    class Half(context: Context) : LinearLayout(context) {
        val icon = android.widget.ImageView(context)
        val name = PillStyle.text(context, 15f, bold = true).apply {
            // a long name ("Mobiles Bezahlen") shrinks a little instead of being cut
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val hint = PillStyle.text(context, 12f, alpha = 0.7f).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon, LayoutParams(context.dp(36), context.dp(36)))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(context.dp(10), 0, 0, 0)
                addView(name, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(22)))
                addView(hint)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    val left = Half(context)
    val right = Half(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = PillStyle.pill(context)
        minimumHeight = context.dp(PillStyle.HEIGHT_DP)
        setPadding(context.dp(14), context.dp(8), context.dp(18), context.dp(8))
        addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(right, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(14) })
    }
}
