package app.fp6launcher

import android.content.Context

/** Settings of the home screen elements, stored in SharedPreferences. */
object HomeSettings {
    const val WEEKDAY = "show_weekday"
    const val WEATHER = "show_weather"
    const val STATION = "show_station"
    const val CLOCK = "show_clock"
    const val DATE = "show_date"
    const val CLOCK_STYLE = "clock_style"
    /** Dock (app row) shown; hidden by tapping the page dots. */
    const val DOCK = "show_dock"

    // More switches
    const val SECONDS = "show_seconds"
    const val WIND = "show_wind"
    const val RAIN = "show_rain"
    const val HUMIDITY = "show_humidity"
    const val SUN = "show_sun"
    const val BATTERY_DECIMALS = "show_battery_decimals"
    const val PAGE_BRIGHTNESS = "show_page_brightness"
    const val PAGE_WALLET = "show_page_wallet"
    const val PAGE_MUSIC = "show_page_music"
    const val PAGE_AGENDA = "show_page_agenda"
    const val GALLERY_WEATHER = "show_gallery_weather"

    const val CLOCK_24 = "clock_24h"
    const val WATER_LEVEL = "show_water_level"

    /** Date format under the clock: day · month · year by default. */
    val DATE_FORMATS = listOf("dd · MM · yyyy", "MM · dd · yyyy", "yyyy · MM · dd", "d MMMM yyyy", "EEEE, d MMMM")
    fun dateFormat(context: Context): String =
        prefs(context).getString("date_format", null)?.takeIf { it in DATE_FORMATS } ?: DATE_FORMATS[0]
    fun setDateFormat(context: Context, f: String) { prefs(context).edit().putString("date_format", f).apply() }

    /** Apps of the money page halves; Google Wallet and Finanzguru by default. */
    fun pageApp(context: Context, left: Boolean): String = prefs(context).getString(if (left) "page_app_left" else "page_app_right", null)
        ?: if (left) BottomController.WALLET_PACKAGE else BottomController.FINANZGURU_PACKAGE
    fun setPageApp(context: Context, left: Boolean, pkg: String) {
        prefs(context).edit().putString(if (left) "page_app_left" else "page_app_right", pkg).apply()
    }

    /** Water level gauge (PEGELONLINE); the Eider barrage by default. */
    const val DEFAULT_GAUGE = "04acd7e5-3cbc-4cdd-b4a9-f452e868f4d6" // EIDER-SPERRWERK AP
    fun gauge(context: Context): String = prefs(context).getString("gauge", null) ?: DEFAULT_GAUGE
    fun gaugeName(context: Context): String = prefs(context).getString("gauge_name", null) ?: "Eider barrage (North Sea)"
    fun setGauge(context: Context, uuid: String, name: String) {
        prefs(context).edit().putString("gauge", uuid).putString("gauge_name", name).apply()
    }

    /** Which bottom pages are on; the home screen rebuilds itself when this changes. */
    fun pagesKey(context: Context) =
        listOf(PAGE_BRIGHTNESS, PAGE_WALLET, PAGE_MUSIC, PAGE_AGENDA).joinToString("") { if (isOn(context, it)) "1" else "0" }

    /** Apps of the row under the clock area, in order, as flattened component names. */
    fun rowApps(context: Context): List<AppEntry> {
        val raw = prefs(context).getString("row_apps", "") ?: ""
        val pm = context.packageManager
        return raw.split("|").filter { it.isNotBlank() }.mapNotNull { flat ->
            val cn = android.content.ComponentName.unflattenFromString(flat) ?: return@mapNotNull null
            val label = try { pm.getActivityInfo(cn, 0).loadLabel(pm).toString() } catch (e: Exception) { return@mapNotNull null }
            AppEntry(label, cn)
        }
    }

    fun setRowApps(context: Context, components: List<String>) {
        prefs(context).edit().putString("row_apps", components.joinToString("|")).apply()
    }

    /** Package of the chosen icon pack, null = own white icons. */
    fun iconPack(context: Context): String? = prefs(context).getString("icon_pack", null)

    fun setIconPack(context: Context, pack: String?) {
        prefs(context).edit().putString("icon_pack", pack).apply()
    }

    fun clockStyle(context: Context) = ClockStyle.from(prefs(context).getString(CLOCK_STYLE, null))

    fun setClockStyle(context: Context, style: ClockStyle) {
        prefs(context).edit().putString(CLOCK_STYLE, style.name).apply()
    }
    const val BATTERY_PERCENT = "show_battery_percent"
    const val BATTERY_BAR = "show_battery_bar"

    fun prefs(context: Context) = context.getSharedPreferences("home_settings", Context.MODE_PRIVATE)

    fun isOn(context: Context, key: String): Boolean = prefs(context).getBoolean(key, true)

    fun set(context: Context, key: String, value: Boolean) {
        prefs(context).edit().putBoolean(key, value).apply()
    }
}
