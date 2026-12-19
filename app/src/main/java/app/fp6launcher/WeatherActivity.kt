package app.fp6launcher

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The full weather page behind the gallery's widget: now and forecast
 * (now, six values, next days, next hours, sun, moon, wind, precipitation, water level), drawn in the launcher's
 * own black and white style. Only what the sources send, nothing guessed.
 */
class WeatherActivity : Activity() {
    private val dp by lazy { resources.displayMetrics.density }
    private fun px(v: Float) = (v * dp).roundToInt()

    private lateinit var column: LinearLayout
    private var json: JSONObject? = null
    private var dayIndex = 0
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.stay, R.anim.weather_out)
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16f), 0, px(16f), px(28f))
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column)
        }
        val back = backArrow(this).apply { setColorFilter(WHITE) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(4f), px(4f), px(16f), 0)
                addView(back)
                addView(text(20f, WHITE, "sans-serif-medium").apply { text = getString(R.string.weather_title) })
            })
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(root)
        render()
        if (Forecast.isStale(this)) load()
    }

    private fun load() {
        if (loading) return
        loading = true
        Thread {
            val ok = Forecast.fetch(applicationContext)
            runOnUiThread { loading = false; if (ok && !isDestroyed) render() }
        }.start()
    }

    private fun render() {
        json = Forecast.weather(this)
        column.removeAllViews()
        val cur = Forecast.current(json)
        val days = Forecast.days(json)
        if (cur == null || days == null) {
            column.addView(text(15f, GREY).apply { text = getString(R.string.weather_loading); setPadding(px(4f), px(16f), 0, 0) })
            return
        }
        dayIndex = dayIndex.coerceIn(0, days.length() - 1)
        val nowMin = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val upcoming = Forecast.upcoming(json, 8)

        // place and age
        val ago = ((System.currentTimeMillis() - Forecast.fetchedAt(this)) / 60_000).coerceAtLeast(0)
        val place = Weather.place(this).orEmpty()
        column.addView(text(13f, GREY).apply {
            text = listOf(place, if (ago < 1) "updated just now" else "updated $ago min ago").filter { it.isNotEmpty() }.joinToString(" · ")
            setPadding(px(4f), 0, 0, px(10f))
        })

        // now
        val today = days.optJSONObject(0)
        column.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(Forecast.iconOf(cur, Forecast.isNight(json, nowMin))), LinearLayout.LayoutParams(px(52f), px(52f)))
            addView(text(60f, WHITE, "sans-serif-thin").apply { text = "${cur.optString("temp_C")}°" },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(12f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(17f, WHITE).apply { text = Forecast.desc(cur); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                addView(text(14f, GREY).apply { text = getString(R.string.weather_feels, cur.optString("FeelsLikeC")) })
                addView(text(14f, GREY).apply { text = getString(R.string.weather_high_low, today?.optString("maxtempC") ?: "–", today?.optString("mintempC") ?: "–") })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(16f) })
        }))

        // six values
        val dew = upcoming.firstOrNull()?.data?.optString("DewPointC") ?: "–"
        val stats = listOf(
            "Humidity" to "${cur.optString("humidity")} %",
            "Clouds" to "${cur.optString("cloudcover")} %",
            "Pressure" to "${cur.optString("pressure")} hPa",
            "Visibility" to "${cur.optString("visibility")} km",
            "UV index" to cur.optString("uvIndex").ifEmpty { "–" },
            "Dew point" to "$dew°",
        )
        for (r in 0 until 2) {
            column.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                for (c in 0 until 3) {
                    val (label, value) = stats[r * 3 + c]
                    addView(card(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(12f, GREY).apply { text = label })
                        addView(text(17f, WHITE).apply { text = value; setPadding(0, px(2f), 0, 0) })
                    }, pad = 12f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (c > 0) marginStart = px(8f) })
                }
            }, below(8f))
        }

        // next days
        section("Next days")
        column.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (i in 0 until days.length()) {
                val d = days.optJSONObject(i) ?: continue
                val noon = d.optJSONArray("hourly")?.optJSONObject(4)
                addView(card(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(text(13f, WHITE, "sans-serif-medium").apply { text = Forecast.dayLabel(d.optString("date"), i) })
                    addView(icon(Forecast.iconOf(noon, false)), LinearLayout.LayoutParams(px(30f), px(30f)).apply { topMargin = px(6f); bottomMargin = px(4f) })
                    addView(text(12f, GREY).apply { text = Forecast.shortDesc(noon); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    addView(text(16f, WHITE).apply { text = "${d.optString("maxtempC")}° / ${d.optString("mintempC")}°"; setPadding(0, px(4f), 0, px(2f)) })
                    addView(text(12f, GREY).apply { text = "Rain ${noon?.optInt("chanceofrain", 0) ?: 0} %" })
                    addView(text(12f, GREY).apply { text = "Wind ${noon?.optInt("windspeedKmph", 0) ?: 0} km/h" })
                }.centred(), pad = 12f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = px(8f) })
            }
        }, below(6f))

        // next hours
        section("Next hours")
        val hours = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        upcoming.forEachIndexed { i, s ->
            val night = Forecast.isNight(json, s.hour * 60 + 90)
            hours.addView(card(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(text(12f, GREY).apply { text = if (i == 0) getString(R.string.weather_now) else Forecast.clock(s.hour * 60) })
                addView(icon(Forecast.iconOf(s.data, night)), LinearLayout.LayoutParams(px(26f), px(26f)).apply { topMargin = px(6f); bottomMargin = px(6f) })
                addView(text(16f, WHITE).apply { text = "${s.data.optString("tempC")}°" })
                addView(text(11f, GREY).apply { text = "${s.data.optInt("chanceofrain", 0)} %" })
            }.centred(), pad = 12f), LinearLayout.LayoutParams(px(66f), ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = px(8f) })
        }
        column.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(hours)
        }, below(6f))

        // sun and moon for the chosen day
        val astro = Forecast.astronomy(json, dayIndex)
        val dayName = Forecast.dayLabel(days.optJSONObject(dayIndex)?.optString("date").orEmpty(), dayIndex, full = true)
        val sun = SunArcView(this)
        sun.set(Forecast.minutes(astro?.optString("sunrise")), Forecast.minutes(astro?.optString("sunset")), if (dayIndex == 0) nowMin else -1)
        column.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(pager("Sunrise and sunset · $dayName", days.length()))
            addView(sun, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(176f)))
        }), below(14f))

        val moon = MoonView(this)
        val age = (Forecast.moonAge() + dayIndex) % 29.530588853
        moon.set(age)
        column.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(pager("Moon · $dayName", days.length()))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(moon, LinearLayout.LayoutParams(px(104f), px(104f)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(17f, WHITE).apply { text = astro?.optString("moon_phase").orEmpty().ifEmpty { "–" } })
                    addView(text(13f, GREY).apply { text = "Illumination ${astro?.optString("moon_illumination") ?: "–"} %"; setPadding(0, px(4f), 0, 0) })
                    addView(text(13f, GREY).apply { text = String.format(Locale.ENGLISH, "Age %.1f days", age) })
                    addView(text(13f, GREY).apply { text = "Rise ${shortClock(astro?.optString("moonrise"))} · Set ${shortClock(astro?.optString("moonset"))}" })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(18f) })
            }, below(6f))
        }), below(10f))

        // wind
        val wind = WindCompassView(this)
        wind.set(
            cur.optString("winddirDegree").toFloatOrNull() ?: 0f, cur.optInt("windspeedKmph", 0),
            upcoming.firstOrNull()?.data?.optInt("WindGustKmph", 0) ?: 0,
            upcoming.map { it.data.optInt("windspeedKmph", 0) },
            upcoming.mapIndexed { i, s -> if (i == 0) "Now" else String.format(Locale.ROOT, "%02d", s.hour) },
        )
        column.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(14f, WHITE, "sans-serif-medium").apply { text = "Wind" })
            addView(wind, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(226f)))
        }), below(10f))

        // precipitation per day
        section("Precipitation")
        column.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            for (i in 0 until days.length()) {
                val d = days.optJSONObject(i) ?: continue
                val hourly = d.optJSONArray("hourly")
                val n = hourly?.length() ?: 0
                val chance = (0 until n).maxOfOrNull { hourly?.optJSONObject(it)?.optInt("chanceofrain", 0) ?: 0 } ?: 0
                val mm = (0 until n).sumOf { hourly?.optJSONObject(it)?.optString("precipMM")?.toDoubleOrNull() ?: 0.0 }
                val level = when { mm >= 4.0 -> 3; mm >= 0.5 -> 2; chance >= 40 -> 1; else -> 0 }
                addView(precipRow(Forecast.dayLabel(d.optString("date"), i),
                    if (level > 0) String.format(Locale.ENGLISH, "Rain · %d %% · %.1f mm", chance, mm) else "Dry", level))
            }
        }, pad = 14f), below(6f))

        // water level
        // switchable, gauge from the settings
        if (HomeSettings.isOn(this, HomeSettings.WATER_LEVEL)) {
            section("Water level · ${HomeSettings.gaugeName(this)}")
            column.addView(card(tideCard(Forecast.tide(this)), pad = 16f), below(6f))
        }

        column.addView(text(11f, GREY).apply {
            text = getString(R.string.weather_source_note)
            setPadding(px(4f), px(18f), px(4f), 0)
        })
    }

    private fun shortClock(s: String?): String = Forecast.minutes(s).let { if (it < 0) "–" else Forecast.clock(it) }

    /** Card title with ‹ › to page the sun and moon through the days. */
    private fun pager(title: String, dayCount: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(arrow("‹", dayIndex > 0) { dayIndex--; render() })
        addView(text(14f, WHITE, "sans-serif-medium").apply { text = title; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(arrow("›", dayIndex < dayCount - 1) { dayIndex++; render() })
    }

    private fun arrow(symbol: String, enabled: Boolean, onClick: () -> Unit) = text(24f, if (enabled) WHITE else 0x33FFFFFF).apply {
        text = symbol
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(px(44f), px(36f))
        if (enabled) {
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
        }
    }

    private fun precipRow(day: String, label: String, level: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(7f), 0, px(7f))
        addView(text(14f, WHITE, "sans-serif-medium").apply { text = day }, LinearLayout.LayoutParams(px(70f), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(text(14f, GREY).apply { text = label }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for (d in 0 until 3) addView(View(context).apply {
            background = GradientDrawable().apply { setColor(if (d < level) WHITE else 0x33FFFFFF); cornerRadius = 4 * dp }
        }, LinearLayout.LayoutParams(px(8f), px(8f)).apply { if (d > 0) marginStart = px(4f) })
    }

    private fun tideCard(arr: JSONArray?): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val raw = ArrayList<Pair<Double, String>>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val v = o.optDouble("value")
            if (!v.isNaN()) raw += v to o.optString("timestamp")
        }
        if (raw.size < 2) {
            box.addView(text(14f, GREY).apply { text = "No water level data right now." })
            return box
        }
        val level = raw.last().first
        val before = raw[(raw.size - 11).coerceAtLeast(0)].first
        val rising = level >= before
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(text(26f, WHITE, "sans-serif-light").apply { text = String.format(Locale.ENGLISH, "%.2f m", level / 100.0) })
            addView(text(14f, GREY).apply { text = if (rising) "   ↑ rising" else "   ↓ falling"; setPadding(0, 0, 0, px(4f)) })
        })
        box.addView(text(12f, GREY).apply { text = "Gauge level, last 24 hours"; setPadding(0, px(2f), 0, 0) })
        var maxI = 0; var minI = 0
        raw.forEachIndexed { i, (v, _) -> if (v > raw[maxI].first) maxI = i; if (v < raw[minI].first) minI = i }
        fun label(i: Int) = String.format(Locale.ENGLISH, "%.2f m · %s", raw[i].first / 100.0, raw[i].second.drop(11).take(5))
        val curve = TideCurveView(this)
        curve.set(downsample(raw.map { it.first }, 48), maxI.toFloat() / (raw.size - 1), label(maxI), minI.toFloat() / (raw.size - 1), label(minI))
        box.addView(curve, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(150f)).apply { topMargin = px(8f) })
        return box
    }

    /** Mean of evenly sized buckets: the gauge's minute readings wobble by a few cm, the curve should not. */
    private fun downsample(values: List<Double>, target: Int): List<Double> {
        if (values.size <= target) return values
        val step = values.size.toDouble() / target
        return (0 until target).map { b ->
            val from = (b * step).toInt()
            val to = ((b + 1) * step).toInt().coerceIn(from + 1, values.size)
            values.subList(from, to).average()
        }
    }

    // ---- small helpers ----

    private fun section(title: String) {
        column.addView(text(13f, GREY, "sans-serif-medium").apply {
            text = title
            letterSpacing = 0.04f
            setPadding(px(4f), px(18f), 0, 0)
        })
    }

    private fun below(top: Float) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(top) }

    private fun card(content: View, pad: Float = 16f): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(CARD); cornerRadius = 20 * dp }
        setPadding(px(pad), px(pad), px(pad), px(pad))
        addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun LinearLayout.centred() = apply {
        for (i in 0 until childCount) (getChildAt(i) as? TextView)?.gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun icon(res: Int) = ImageView(this).apply { if (res != 0) setImageResource(res) }

    private fun text(sp: Float, color: Int, family: String = "sans-serif") = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = Typeface.create(family, Typeface.NORMAL)
    }

    companion object {
        const val BG = 0xFF101012.toInt()
        const val CARD = 0xFF1C1C20.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREY = 0xFF9A9AA2.toInt()
    }
}

private fun Context.dpf(v: Float) = v * resources.displayMetrics.density

private fun textPaint(context: Context, sp: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
    this.color = color
    typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
}

/** Sunrise to sunset as an arc over a horizon line; the part of the day already gone drawn solid, a dot for now. */
private class SunArcView(context: Context) : View(context) {
    private var rise = -1
    private var set = -1
    private var now = -1
    private var reveal = 0f
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = context.dpf(1.5f); color = 0x55FFFFFF
        pathEffect = DashPathEffect(floatArrayOf(context.dpf(4f), context.dpf(5f)), 0f)
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = context.dpf(2.5f); color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = context.dpf(1f); color = 0x44FFFFFF }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val small = textPaint(context, 12f, 0xFF9A9AA2.toInt())
    private val value = textPaint(context, 15f, 0xFFFFFFFF.toInt())

    fun set(riseMin: Int, setMin: Int, nowMin: Int) {
        rise = riseMin; set = setMin; now = nowMin
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (rise < 0 || set <= rise) return
        val padX = context.dpf(28f)
        val base = height - context.dpf(46f)
        val top = context.dpf(18f)
        val w = width - 2 * padX
        val h = base - top
        fun x(t: Float) = padX + w * t
        fun y(t: Float) = base - sin(PI * t).toFloat() * h
        val arc = Path().apply { moveTo(x(0f), y(0f)); for (i in 1..60) { val t = i / 60f; lineTo(x(t), y(t)) } }
        c.drawPath(arc, dashed)
        c.drawLine(context.dpf(8f), base, width - context.dpf(8f), base, line)
        val t = if (now < 0) -1f else (now - rise).toFloat() / (set - rise)
        if (t > 0f) {
            val end = t.coerceAtMost(1f) * reveal
            val done = Path().apply { moveTo(x(0f), y(0f)); var i = 1; while (i / 60f <= end) { lineTo(x(i / 60f), y(i / 60f)); i++ }; lineTo(x(end), y(end)) }
            c.drawPath(done, solid)
            if (t < 1f) {
                c.drawCircle(x(end), y(end), context.dpf(12f), halo)
                c.drawCircle(x(end), y(end), context.dpf(6f), dot)
            }
        }
        val length = set - rise
        val mid = "Daylight ${length / 60}h ${length % 60}m"
        c.drawText(mid, (width - small.measureText(mid)) / 2f, base - h * 0.35f, small)
        c.drawText("Sunrise", context.dpf(8f), base + context.dpf(18f), small)
        c.drawText(Forecast.clock(rise), context.dpf(8f), base + context.dpf(38f), value)
        val sr = "Sunset"; val ss = Forecast.clock(set)
        c.drawText(sr, width - context.dpf(8f) - small.measureText(sr), base + context.dpf(18f), small)
        c.drawText(ss, width - context.dpf(8f) - value.measureText(ss), base + context.dpf(38f), value)
    }
}

/** The moon's phase: a dark disc, its lit half, and the terminator as an ellipse (lit when gibbous, dark when crescent). */
private class MoonView(context: Context) : View(context) {
    private var age = 0.0
    private val lit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2F2F2.toInt() }
    private val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E2E34.toInt() }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14FFFFFF }

    fun set(ageDays: Double) { age = ageDays; invalidate() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) / 2f - context.dpf(10f)
        c.drawCircle(cx, cy, r + context.dpf(8f), glow)
        c.drawCircle(cx, cy, r, dark)
        val k = (age / 29.530588853).toFloat() // 0 new, 0.5 full
        val waxing = k < 0.5f
        val half = RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(half, if (waxing) -90f else 90f, 180f, true, lit)
        val rx = abs(cos(2 * PI * k)).toFloat() * r
        val oval = RectF(cx - rx, cy - r, cx + rx, cy + r)
        val gibbous = k in 0.25f..0.75f
        c.drawOval(oval, if (gibbous) lit else dark)
    }
}

/** Wind: a compass with a needle from the direction the wind comes from, speed and gusts, bars for the next hours. */
private class WindCompassView(context: Context) : View(context) {
    private var dir = 0f
    private var speed = 0
    private var gust = 0
    private var bars: List<Int> = emptyList()
    private var labels: List<String> = emptyList()
    private var sweep = 0f
    private var grow = 0f
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dpf(1.5f); color = 0x66FFFFFF }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = context.dpf(1f); color = 0x55FFFFFF }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = context.dpf(3f); color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val hub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
    private val letter = textPaint(context, 12f, 0xFF9A9AA2.toInt())
    private val north = textPaint(context, 12f, 0xFFFFFFFF.toInt(), bold = true)
    private val big = textPaint(context, 30f, 0xFFFFFFFF.toInt()).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
    private val small = textPaint(context, 13f, 0xFF9A9AA2.toInt())
    private val tiny = textPaint(context, 11f, 0xFF9A9AA2.toInt())

    fun set(degrees: Float, speedKmh: Int, gustKmh: Int, next: List<Int>, nextLabels: List<String>) {
        dir = degrees; speed = speedKmh; gust = gustKmh; bars = next; labels = nextLabels
        // the needle swings in; it overshoots more when the gusts are far above the mean wind 
        val tension = (1f + (gust - speed).coerceAtLeast(0) / 10f).coerceAtMost(3f)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100; interpolator = OvershootInterpolator(tension)
            addUpdateListener { sweep = it.animatedValue as Float; invalidate() }
            start()
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; startDelay = 150; interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val r = context.dpf(62f)
        val cx = context.dpf(14f) + r + context.dpf(10f)
        val cy = context.dpf(16f) + r
        c.drawCircle(cx, cy, r, ring)
        for (a in 0 until 360 step 30) {
            val rad = Math.toRadians(a.toDouble() - 90)
            val inner = if (a % 90 == 0) r - context.dpf(9f) else r - context.dpf(5f)
            c.drawLine(cx + cos(rad).toFloat() * inner, cy + sin(rad).toFloat() * inner,
                cx + cos(rad).toFloat() * r, cy + sin(rad).toFloat() * r, tick)
        }
        val off = r + context.dpf(12f)
        fun put(s: String, a: Double, p: Paint) {
            val rad = Math.toRadians(a - 90)
            c.drawText(s, cx + cos(rad).toFloat() * off - p.measureText(s) / 2f, cy + sin(rad).toFloat() * off + p.textSize / 3f, p)
        }
        put("N", 0.0, north); put("E", 90.0, letter); put("S", 180.0, letter); put("W", 270.0, letter)
        val a = Math.toRadians((dir * sweep).toDouble() - 90)
        val len = r - context.dpf(14f)
        c.drawLine(cx - cos(a).toFloat() * len * 0.35f, cy - sin(a).toFloat() * len * 0.35f,
            cx + cos(a).toFloat() * len, cy + sin(a).toFloat() * len, needle)
        c.drawCircle(cx, cy, context.dpf(5f), hub)

        val tx = cx + r + context.dpf(34f)
        c.drawText("$speed km/h", tx, cy - context.dpf(10f), big)
        c.drawText("Gusts $gust km/h", tx, cy + context.dpf(14f), small)
        c.drawText("From ${Weather.compass(dir.toDouble())}", tx, cy + context.dpf(34f), small)

        if (bars.isEmpty()) return
        val bottom = height - context.dpf(16f)
        val barTop = cy + r + context.dpf(26f)
        val maxV = (bars.maxOrNull() ?: 1).coerceAtLeast(1)
        val slot = width.toFloat() / bars.size
        val bw = minOf(context.dpf(14f), slot * 0.5f)
        bars.forEachIndexed { i, v ->
            val delay = i * 0.08f
            val g = ((grow - delay) / (1f - delay)).coerceIn(0f, 1f)
            val hh = (bottom - context.dpf(14f) - barTop) * (v.toFloat() / maxV) * g
            val x = slot * i + slot / 2f
            val y0 = bottom - context.dpf(14f)
            c.drawRoundRect(RectF(x - bw / 2f, y0 - hh.coerceAtLeast(context.dpf(2f)), x + bw / 2f, y0), context.dpf(3f), context.dpf(3f), bar)
            val l = labels.getOrNull(i).orEmpty()
            c.drawText(l, x - tiny.measureText(l) / 2f, bottom, tiny)
        }
    }
}

/** The gauge's last 24 hours as a smooth curve with highest and lowest point, drawn in from the left. */
private class TideCurveView(context: Context) : View(context) {
    private var values: List<Double> = emptyList()
    private var maxF = 0f; private var minF = 0f
    private var maxLabel = ""; private var minLabel = ""
    private var reveal = 0f
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dpf(2f); color = 0xFFFFFFFF.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val small = textPaint(context, 11f, 0xFF9A9AA2.toInt())

    fun set(v: List<Double>, maxFrac: Float, maxText: String, minFrac: Float, minText: String) {
        values = v; maxF = maxFrac; minF = minFrac; maxLabel = maxText; minLabel = minText
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200; interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (values.size < 2) return
        val padX = context.dpf(6f)
        val top = context.dpf(22f)
        val bottom = height - context.dpf(22f)
        val lo = values.min(); val hi = values.max()
        val span = (hi - lo).takeIf { it > 0.0 } ?: 1.0
        fun x(i: Int) = padX + (width - 2 * padX) * i / (values.size - 1f)
        fun y(v: Double) = bottom - (bottom - top) * ((v - lo) / span).toFloat()
        val path = Path().apply {
            moveTo(x(0), y(values[0]))
            for (i in 1 until values.size) {
                val mx = (x(i - 1) + x(i)) / 2f
                cubicTo(mx, y(values[i - 1]), mx, y(values[i]), x(i), y(values[i]))
            }
        }
        val area = Path(path).apply { lineTo(x(values.size - 1), bottom); lineTo(x(0), bottom); close() }
        fill.shader = LinearGradient(0f, top, 0f, bottom, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.save()
        c.clipRect(0f, 0f, width * reveal, height.toFloat())
        c.drawPath(area, fill)
        c.drawPath(path, stroke)
        c.restore()
        if (reveal < 0.99f) return
        fun marker(frac: Float, label: String, above: Boolean) {
            val px = padX + (width - 2 * padX) * frac
            val i = (frac * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1)
            val py = y(values[i])
            c.drawCircle(px, py, context.dpf(4f), dot)
            val tx = (px - small.measureText(label) / 2f).coerceIn(0f, width - small.measureText(label))
            c.drawText(label, tx, if (above) py - context.dpf(9f) else py + context.dpf(17f), small)
        }
        marker(maxF, maxLabel, true)
        marker(minF, minLabel, false)
    }
}
