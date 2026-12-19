package app.fp6launcher

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/**
 * The weather widget at the top of the app gallery, a narrow card the full width of the screen:
 * now, feels like, rain ahead and the next hours.
 * Tapping it opens the full weather page.
 */
class WeatherWidget(context: Context) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    private val icon = ImageView(context)
    private val temp = text(40f, WHITE, "sans-serif-light")
    private val desc = text(15f, WHITE).apply { oneLine() }
    private val feels = text(13f, GREY).apply { oneLine() }
    private val highLow = text(13f, WHITE).apply { gravity = Gravity.END }
    private val rain = text(13f, GREY).apply { gravity = Gravity.END }
    private val hours = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val empty = text(14f, GREY).apply { text = context.getString(R.string.weather_loading) }

    init {
        orientation = VERTICAL
        setPadding(px(18), px(14), px(18), px(12))
        val shape = GradientDrawable().apply { setColor(CARD); cornerRadius = 22 * dp }
        background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), shape, shape)
        isClickable = true
        contentDescription = context.getString(R.string.weather_title)

        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon, LayoutParams(px(38), px(38)))
            addView(temp, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = px(10) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(desc)
                addView(feels)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(12) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.END
                addView(highLow)
                addView(rain)
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = px(8) })
        }
        addView(top)
        addView(hours, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(10) })
        addView(empty)
        update()
    }

    /** Shows the cached forecast; call after a fetch. */
    fun update() {
        val json = Forecast.weather(context)
        val cur = Forecast.current(json)
        val ok = cur != null
        (getChildAt(0)).visibility = if (ok) VISIBLE else GONE
        hours.visibility = if (ok) VISIBLE else GONE
        empty.visibility = if (ok) GONE else VISIBLE
        if (cur == null) return

        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        icon.setImageResource(Forecast.iconOf(cur, Forecast.isNight(json, now)))
        temp.text = "${cur.optString("temp_C")}°"
        desc.text = Forecast.desc(cur)
        feels.text = context.getString(R.string.weather_feels, cur.optString("FeelsLikeC"))
        val today = Forecast.days(json)?.optJSONObject(0)
        highLow.text = context.getString(R.string.weather_high_low, today?.optString("maxtempC") ?: "–", today?.optString("mintempC") ?: "–")
        val (chance, mm) = Forecast.rainAhead(json, 4)
        rain.text = if (chance >= 20 || mm >= 0.1) {
            context.getString(R.string.weather_rain_ahead, chance, mm)
        } else {
            context.getString(R.string.weather_dry_ahead)
        }

        hours.removeAllViews()
        Forecast.upcoming(json, 6).forEachIndexed { i, s ->
            val label = if (i == 0) context.getString(R.string.weather_now) else Forecast.clock(s.hour * 60)
            val night = Forecast.isNight(json, s.hour * 60 + 90)
            val chanceSlot = s.data.optInt("chanceofrain", 0)
            hours.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(text(11.5f, GREY).apply { text = label; gravity = Gravity.CENTER })
                addView(ImageView(context).apply { setImageResource(Forecast.iconOf(s.data, night)) },
                    LayoutParams(px(22), px(22)).apply { topMargin = px(3); bottomMargin = px(2) })
                addView(text(14f, WHITE).apply { text = "${s.data.optString("tempC")}°"; gravity = Gravity.CENTER })
                addView(text(11f, GREY).apply { text = if (chanceSlot >= 20) "$chanceSlot%" else " "; gravity = Gravity.CENTER })
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun text(sp: Float, color: Int, family: String = "sans-serif") = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = Typeface.create(family, Typeface.NORMAL)
        includeFontPadding = false
        if (sp < 20f) setPadding(0, px(1), 0, px(1))
    }

    private fun TextView.oneLine() { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREY = 0xFF9A9AA2.toInt()
        const val CARD = 0xFF1C1C20.toInt()
    }
}
