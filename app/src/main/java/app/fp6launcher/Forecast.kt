package app.fp6launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale

/**
 * Weather for the home screen, the gallery's weather widget and the weather page:
 * wttr.in (`format=j1`, no key: now, 3 days in 3-hour steps, sun and moon) and PEGELONLINE,
 * the German federal waterways' public water level service (no key), for the gauge chosen in the
 * settings (by default the North Sea gauge "Eider-Sperrwerk AP").
 * The phone's saved coordinates are sent to wttr.in rounded to 2 decimals (about 1 km).
 * The raw answers are cached in SharedPreferences; the home screen's own weather line stays on Bright Sky.
 */
object Forecast {
    private const val PREFS = "forecast"
    const val MAX_AGE_MS = 30 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The cached wttr.in answer, or null. */
    fun weather(context: Context): JSONObject? =
        prefs(context).getString("wttr", null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** The cached gauge readings of the last 24 hours (value in cm, timestamp), or null. */
    fun tide(context: Context): JSONArray? =
        prefs(context).getString("tide", null)?.let { runCatching { JSONArray(it) }.getOrNull() }

    fun fetchedAt(context: Context): Long = prefs(context).getLong("time", 0L)

    fun isStale(context: Context) = System.currentTimeMillis() - fetchedAt(context) > MAX_AGE_MS

    /** Blocking: call from a background thread. True if the weather was updated. */
    fun fetch(context: Context): Boolean {
        val w = Weather.prefs(context)
        val lat = w.getString("lat", null)?.toDoubleOrNull() ?: return false
        val lon = w.getString("lon", null)?.toDoubleOrNull() ?: return false
        val place = String.format(Locale.ROOT, "%.2f,%.2f", lat, lon)
        val weather = get("https://wttr.in/$place?format=j1")?.takeIf { it.trimStart().startsWith("{") } ?: return false
        if (runCatching { JSONObject(weather).getJSONArray("current_condition") }.isFailure) return false
        val e = prefs(context).edit().putString("wttr", weather).putLong("time", System.currentTimeMillis())
        // gauge from the settings; none fetched while the water level is switched off
        if (HomeSettings.isOn(context, HomeSettings.WATER_LEVEL)) {
            get("https://www.pegelonline.wsv.de/webservices/rest-api/v2/stations/${HomeSettings.gauge(context)}/W/measurements.json?start=P1D")
                ?.takeIf { it.trimStart().startsWith("[") }?.let { e.putString("tide", it) }
        }
        e.apply()
        Weather.saveFrom(context, JSONObject(weather)) // home screen from the same answer
        return true
    }

    /** Forget the stored water level and forecast time, so the next look fetches anew (gauge changed). */
    fun forgetTide(context: Context) {
        prefs(context).edit().remove("tide").remove("time").apply()
    }

    /**
     * Blocking: PEGELONLINE gauges with a water level, nearest first if a location is saved.
     * Each: uuid, display name, distance in km or -1.
     */
    fun gauges(context: Context): List<Triple<String, String, Double>>? {
        val raw = get("https://www.pegelonline.wsv.de/webservices/rest-api/v2/stations.json?timeseries=W") ?: return null
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return null
        val w = Weather.prefs(context)
        val lat = w.getString("lat", null)?.toDoubleOrNull()
        val lon = w.getString("lon", null)?.toDoubleOrNull()
        fun title(s: String) = s.lowercase().split(" ", "-").joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = title(o.optString("longname")) + " · " + title(o.optJSONObject("water")?.optString("longname") ?: "")
            val km = if (lat != null && lon != null && o.has("latitude"))
                distanceKm(lat, lon, o.optDouble("latitude"), o.optDouble("longitude")) else -1.0
            Triple(o.optString("uuid"), name, km)
        }
        return if (lat != null) list.sortedBy { it.third } else list.sortedBy { it.second }
    }

    private fun distanceKm(a: Double, b: Double, c: Double, d: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(c - a); val dLon = Math.toRadians(d - b)
        val h = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(a)) * Math.cos(Math.toRadians(c)) * Math.sin(dLon / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }

    private fun get(address: String): String? {
        val conn = URL(address).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("User-Agent", "CleanHomeLauncher")
            if (conn.responseCode != 200) null else conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    // ---- reading the answer ----

    fun current(json: JSONObject?): JSONObject? = json?.optJSONArray("current_condition")?.optJSONObject(0)
    /**
     * The forecast days from today on: an answer fetched before midnight still starts with yesterday,
     * which would otherwise count as "today" until the next fetch.
     */
    fun days(json: JSONObject?): JSONArray? {
        val all = json?.optJSONArray("weather") ?: return null
        val today = java.time.LocalDate.now().toString() // "2026-12-20", the same form wttr.in uses
        val out = JSONArray()
        for (i in 0 until all.length()) {
            val d = all.optJSONObject(i) ?: continue
            if (d.optString("date") >= today) out.put(d)
        }
        return if (out.length() > 0) out else null
    }

    fun desc(o: JSONObject?): String =
        o?.optJSONArray("weatherDesc")?.optJSONObject(0)?.optString("value").orEmpty().trim()

    /** One upcoming 3-hour step: its day, its hour of day and the data. */
    data class Slot(val day: Int, val hour: Int, val data: JSONObject)

    /** The next [count] 3-hour steps from now on, crossing into the next days (the first is the current step). */
    fun upcoming(json: JSONObject?, count: Int): List<Slot> {
        val days = days(json) ?: return emptyList()
        val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val out = ArrayList<Slot>()
        for (d in 0 until days.length()) {
            val hourly = days.optJSONObject(d)?.optJSONArray("hourly") ?: continue
            for (i in 0 until hourly.length()) {
                val h = hourly.optJSONObject(i) ?: continue
                val hour = (h.optString("time").toIntOrNull() ?: 0) / 100
                if (d == 0 && hour + 3 <= nowHour) continue
                out += Slot(d, hour, h)
                if (out.size == count) return out
            }
        }
        return out
    }

    /** "07:41 AM" to minutes since midnight, or -1. */
    fun minutes(clock: String?): Int {
        val m = Regex("""(\d{1,2}):(\d{2})\s*(AM|PM)?""", RegexOption.IGNORE_CASE).find(clock ?: return -1) ?: return -1
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        when (m.groupValues[3].uppercase()) {
            "AM" -> if (h == 12) h = 0
            "PM" -> if (h != 12) h += 12
        }
        return h * 60 + min
    }

    fun clock(minutes: Int) = String.format(Locale.ROOT, "%02d:%02d", minutes / 60 % 24, minutes % 60)

    fun astronomy(json: JSONObject?, day: Int): JSONObject? =
        days(json)?.optJSONObject(day)?.optJSONArray("astronomy")?.optJSONObject(0)

    fun isNight(json: JSONObject?, minutesOfDay: Int): Boolean {
        val a = astronomy(json, 0)
        val rise = minutes(a?.optString("sunrise"))
        val set = minutes(a?.optString("sunset"))
        if (rise < 0 || set < 0) return false
        return minutesOfDay < rise || minutesOfDay > set
    }

    /** wttr.in's weather code to the launcher's own icon names. */
    fun icon(code: Int, night: Boolean): String = when (code) {
        113 -> if (night) "clear-night" else "clear-day"
        116 -> if (night) "partly-cloudy-night" else "partly-cloudy-day"
        119, 122 -> "cloudy"
        143, 248, 260 -> "fog"
        200, 386, 389, 392, 395 -> if (code >= 392) "snow" else "thunderstorm"
        350, 374, 377 -> "hail"
        182, 185, 281, 284, 311, 314, 317, 320, 362, 365 -> "sleet"
        179, 227, 230, 323, 326, 329, 332, 335, 338, 368, 371 -> "snow"
        176, 263, 266, 293, 296, 299, 302, 305, 308, 353, 356, 359 -> "rain"
        else -> "cloudy"
    }

    fun iconOf(o: JSONObject?, night: Boolean): Int =
        Weather.iconRes(icon(o?.optString("weatherCode")?.toIntOrNull() ?: 119, night))

    /** Short words for a day tile. */
    fun shortDesc(o: JSONObject?): String = when (icon(o?.optString("weatherCode")?.toIntOrNull() ?: 119, false)) {
        "clear-day" -> "Sunny"
        "partly-cloudy-day" -> "Partly cloudy"
        "cloudy" -> "Cloudy"
        "fog" -> "Fog"
        "thunderstorm" -> "Thunder"
        "hail" -> "Hail"
        "sleet" -> "Sleet"
        "snow" -> "Snow"
        "rain" -> "Rain"
        else -> desc(o)
    }

    /** Highest chance of rain and the rain in mm over the next [slots] steps. */
    fun rainAhead(json: JSONObject?, slots: Int): Pair<Int, Double> {
        val up = upcoming(json, slots)
        val chance = up.maxOfOrNull { it.data.optInt("chanceofrain", 0) } ?: 0
        val mm = up.sumOf { it.data.optString("precipMM").toDoubleOrNull() ?: 0.0 }
        return chance to mm
    }

    /** "Today", "Sun", "Mon" from wttr.in's "2026-12-20". */
    fun dayLabel(date: String, index: Int, full: Boolean = false): String {
        if (index == 0) return "Today"
        val p = date.split("-").mapNotNull { it.toIntOrNull() }
        if (p.size != 3) return date
        val c = Calendar.getInstance().apply { set(p[0], p[1] - 1, p[2]) }
        return c.getDisplayName(Calendar.DAY_OF_WEEK, if (full) Calendar.LONG else Calendar.SHORT, Locale.ENGLISH) ?: date
    }

    /** Days since the last new moon, from a known new moon (2000-01-06 18:14 UTC) and the synodic month. */
    fun moonAge(): Double {
        val known = 947182440000L
        val days = (System.currentTimeMillis() - known) / 86_400_000.0
        val age = days % 29.530588853
        return if (age < 0) age + 29.530588853 else age
    }
}
