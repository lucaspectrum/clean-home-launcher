package app.fp6launcher

import android.content.Context
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Current weather for the home screen, from wttr.in since 2.4.
 * The last result and the last known coordinates are cached in SharedPreferences.
 */
data class WeatherNow(
    val temperature: Double,
    val icon: String,
    val station: String,
    val time: Long,
    /** Wind, humidity and rain as one line; null in caches from before 0.6. */
    val details: String?,
    /** Separate values for the home screen's own lines; null in caches from before 1.3. */
    val wind: String? = null,
    val rainMm: Double? = null,
    val humidity: Int? = null,
    val hasLines: Boolean = false,
)

object Weather {
    private const val PREFS = "weather"

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saveLocation(context: Context, lat: Double, lon: Double) {
        prefs(context).edit()
            .putString("lat", lat.toString())
            .putString("lon", lon.toString())
            .apply()
    }

    /** Name of the place the phone is at, from Android's Geocoder. */
    fun savePlace(context: Context, name: String) {
        prefs(context).edit().putString("place", name).apply()
    }

    fun place(context: Context): String? = prefs(context).getString("place", null)

    fun cached(context: Context): WeatherNow? {
        val p = prefs(context)
        val icon = p.getString("icon", null) ?: return null
        return WeatherNow(
            temperature = p.getString("temperature", "0")!!.toDouble(),
            icon = icon,
            station = p.getString("station", "")!!,
            time = p.getLong("time", 0L),
            details = p.getString("details", null),
            wind = p.getString("wind", null),
            rainMm = p.getString("rain_mm", null)?.toDoubleOrNull(),
            humidity = p.getInt("humidity", -1).takeIf { it >= 0 },
            hasLines = p.getBoolean("lines", false),
        )
    }

    /**
     * Blocking: call from a background thread. Returns null without a saved location or on errors.
     * All weather now comes from wttr.in: one request fills the home screen, the gallery
     * card and the weather page.
     */
    fun fetch(context: Context): WeatherNow? = if (Forecast.fetch(context)) cached(context) else null

    /** Home screen values from a wttr.in answer; called by Forecast.fetch. */
    fun saveFrom(context: Context, json: JSONObject) {
        val c = Forecast.current(json) ?: return
        val cal = java.util.Calendar.getInstance()
        val night = Forecast.isNight(json, cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE))
        val speed = c.optString("windspeedKmph").toDoubleOrNull()
        val dir = c.optString("winddirDegree").toDoubleOrNull()
        val wind = speed?.let { s -> "Wind ${s.roundToInt()} km/h" + (if (s >= 1 && dir != null) " " + compass(dir) else "") }
        val area = json.optJSONArray("nearest_area")?.optJSONObject(0)?.optJSONArray("areaName")?.optJSONObject(0)?.optString("value") ?: ""
        prefs(context).edit()
            .putString("temperature", (c.optString("temp_C").toDoubleOrNull() ?: 0.0).toString())
            .putString("icon", Forecast.icon(c.optString("weatherCode").toIntOrNull() ?: 0, night))
            .putString("station", area)
            .putLong("time", System.currentTimeMillis())
            .putString("details", wind ?: "")
            .putString("wind", wind)
            // wttr.in's "precipMM" of the current conditions, shown as mm/h like before
            .putString("rain_mm", c.optString("precipMM").toDoubleOrNull()?.toString())
            .putInt("humidity", c.optString("humidity").toIntOrNull() ?: -1)
            .putBoolean("lines", true)
            .apply()
    }

    /**
     * DWD station names come as "Name,Prefix -Suffix" (e.g. "Musterstadt,Bad -Nord"):
     * turn that into "Prefix Name-Suffix" ("Bad Musterstadt-Nord"). Other names stay as they are.
     */
    fun stationName(raw: String): String {
        val comma = raw.indexOf(',')
        if (comma < 0) return raw.trim()
        val name = raw.substring(0, comma).trim()
        val rest = raw.substring(comma + 1).trim()
        val space = rest.indexOf(' ')
        val prefix = if (space < 0) rest else rest.substring(0, space)
        val suffix = if (space < 0) "" else rest.substring(space).trim()
        return "$prefix $name$suffix".trim()
    }

    /** Wind direction in degrees to a compass point. */
    fun compass(deg: Double): String {
        val points = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return points[(((deg % 360) + 360 + 22.5) / 45).toInt() % 8]
    }

    /** English text for Bright Sky's icon codes. */
    fun conditionText(icon: String): String = when (icon) {
        "clear-day", "clear-night" -> "clear sky"
        "partly-cloudy-day", "partly-cloudy-night" -> "partly cloudy"
        "cloudy" -> "cloudy"
        "fog" -> "fog"
        "wind" -> "windy"
        "rain" -> "rain"
        "sleet" -> "sleet"
        "snow" -> "snow"
        "hail" -> "hail"
        "thunderstorm" -> "thunderstorm"
        else -> ""
    }

    /** Own icon for Bright Sky's icon codes, 0 if unknown. */
    fun iconRes(icon: String): Int = when (icon) {
        "clear-day" -> R.drawable.ic_weather_clear_day
        "clear-night" -> R.drawable.ic_weather_clear_night
        "partly-cloudy-day" -> R.drawable.ic_weather_partly_cloudy_day
        "partly-cloudy-night" -> R.drawable.ic_weather_partly_cloudy_night
        "cloudy" -> R.drawable.ic_weather_cloudy
        "fog" -> R.drawable.ic_weather_fog
        "wind" -> R.drawable.ic_weather_wind
        "rain" -> R.drawable.ic_weather_rain
        "sleet" -> R.drawable.ic_weather_sleet
        "snow" -> R.drawable.ic_weather_snow
        "hail" -> R.drawable.ic_weather_hail
        "thunderstorm" -> R.drawable.ic_weather_thunderstorm
        else -> 0
    }
}
