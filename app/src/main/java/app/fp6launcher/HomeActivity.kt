package app.fp6launcher

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * FP6 Launcher home screen, shown as the preview app "FP6 Vorschau".
 * Element 1: weather lines (Bright Sky) and battery percent with bar.
 */
class HomeActivity : Activity() {

    private val textColor = Color.parseColor("#1C1C1C") // dark text in the light sky area

    private lateinit var day: TextView
    private lateinit var condition: TextView
    private lateinit var place: TextView
    private lateinit var details: TextView
    private lateinit var clock: RollingClock
    private lateinit var date: TextView
    private lateinit var seconds: RollingClock
    private lateinit var percent: TextView
    private lateinit var bar: BatteryBarView
    private lateinit var bottom: BottomController
    private val pagesKey by lazy { HomeSettings.pagesKey(this) }

    private companion object {
        const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = showBattery(intent)
    }

    /** A tap outside the search while searching only cancels the search. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        // while the gallery is shown it gets every touch (it lies on top), unless home is dragging it open
        if (::gallery.isInitialized && gallery.isShowing && !opening) return super.dispatchTouchEvent(ev)
        if (::bottom.isInitialized && bottom.cancelSearchOnOutsideTouch(ev)) {
            swallowGesture = true
            return true
        }
        if (::bottom.isInitialized && !swallowGesture && bottom.cancelSearchOnSwipeDown(ev)) {
            // end the gesture for the views below, then ignore the rest of it
            super.dispatchTouchEvent(android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL })
            swallowGesture = true
            return true
        }
        if (::bottom.isInitialized && !swallowGesture && !opening && openFeedOnSwipeRight(ev)) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_MOVE && !cancelledBelow) {
                super.dispatchTouchEvent(android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL })
                cancelledBelow = true
            }
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) cancelledBelow = false
            return true
        }
        if (::gallery.isInitialized && !swallowGesture && !feeding && openGalleryOnSwipeUp(ev)) {
            // the views below lose the gesture once the gallery follows the finger
            if (ev.actionMasked == android.view.MotionEvent.ACTION_MOVE && !cancelledBelow) {
                super.dispatchTouchEvent(android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL })
                cancelledBelow = true
            }
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) cancelledBelow = false
            return true
        }
        if (swallowGesture) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
                swallowGesture = false
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private var swallowGesture = false
    private var cancelledBelow = false
    private var upX = 0f
    private var upY = 0f
    private var upWatch = false
    private var opening = false
    private val upMeter = FlingMeter()
    private lateinit var gallery: GalleryPanel

    /**
     * Swipe up anywhere on the home screen (not while searching) pulls the app gallery up with the finger;
     * on release it opens or falls back depending on distance and speed.
     */
    private fun openGalleryOnSwipeUp(ev: android.view.MotionEvent): Boolean {
        val dp = resources.displayMetrics.density
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                upX = ev.rawX; upY = ev.rawY; opening = false
                upWatch = !bottom.isSearching()
                upMeter.reset(); upMeter.add(ev)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                upMeter.add(ev)
                val dy = upY - ev.rawY
                if (upWatch && !opening && dy > 16 * dp && dy > 1.5f * kotlin.math.abs(ev.rawX - upX)) {
                    upWatch = false
                    opening = true
                    upY = ev.rawY
                    gallery.beginDrag()
                    return true
                }
                if (opening) { gallery.dragOpen(upY - ev.rawY); return true }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                upWatch = false
                if (opening) {
                    upMeter.add(ev)
                    opening = false
                    gallery.release(if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) -upMeter.velocity() else -1f)
                    return true
                }
            }
        }
        return false
    }

    // ---- swipe right opens the Google app with its feed ----
    private var feedX = 0f
    private var feedY = 0f
    private var feedWatch = false
    private var feeding = false
    private val feedMeter = FlingMeter(horizontal = true)

    /**
     * A swipe to the right that starts above the dark lower part (which has its own page swipes): the
     * home screen leans a little to the right with the finger; on release, if far or fast enough, the
     * Google app opens sliding in from the left, else the home screen eases back.
     */
    private fun openFeedOnSwipeRight(ev: android.view.MotionEvent): Boolean {
        val dp = resources.displayMetrics.density
        val home = findViewById<View>(R.id.root)
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                feedX = ev.rawX; feedY = ev.rawY; feeding = false
                val spot = IntArray(2)
                findViewById<View>(R.id.bottom_area).getLocationOnScreen(spot)
                feedWatch = !bottom.isSearching() && ev.rawY < spot[1] &&
                    packageManager.getLaunchIntentForPackage(GOOGLE_APP) != null
                feedMeter.reset(); feedMeter.add(ev)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                feedMeter.add(ev)
                val dx = ev.rawX - feedX
                if (feedWatch && !feeding && dx > 16 * dp && dx > 1.5f * kotlin.math.abs(ev.rawY - feedY)) {
                    feedWatch = false
                    feeding = true
                    upWatch = false
                    feedX = ev.rawX
                    home.animate().cancel()
                    return true
                }
                if (feeding) {
                    // follows the finger at a third of its way, at most 40 dp
                    home.translationX = ((ev.rawX - feedX) / 3f).coerceIn(0f, 40 * dp)
                    return true
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                feedWatch = false
                if (feeding) {
                    feedMeter.add(ev)
                    feeding = false
                    val dx = ev.rawX - feedX
                    val v = feedMeter.velocity() / dp // dp per second, to the right is positive
                    val go = ev.actionMasked == android.view.MotionEvent.ACTION_UP &&
                        (v > 500f || (v > -300f && dx > 90 * dp))
                    home.animate().translationX(0f).setDuration(if (go) 380 else 220)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
                    if (go) openGoogleApp()
                    return true
                }
            }
        }
        return false
    }

    private fun openGoogleApp() {
        val intent = packageManager.getLaunchIntentForPackage(GOOGLE_APP) ?: return
        try {
            startActivity(intent, android.app.ActivityOptions.makeCustomAnimation(
                this, android.R.anim.slide_in_left, android.R.anim.fade_out).toBundle())
        } catch (e: Exception) {
        }
    }

    /** Home button while the gallery is open: close it. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (::gallery.isInitialized) gallery.close()
    }

    override fun onStop() {
        super.onStop()
        // an app was opened from the gallery: show the home screen when coming back
        if (::gallery.isInitialized) gallery.close(animate = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        day = findViewById(R.id.weather_day)
        condition = findViewById(R.id.weather_condition)
        place = findViewById(R.id.weather_place)
        details = findViewById(R.id.weather_details)
        clock = findViewById(R.id.clock)
        clock.setTextColor(textColor)
        date = findViewById(R.id.date)
        seconds = findViewById(R.id.seconds)
        seconds.setTextColor(textColor)
        date.setTextColor(textColor)
        percent = findViewById(R.id.battery_percent)
        bar = findViewById(R.id.battery_bar)
        listOf(day, condition, place, details, percent).forEach { it.setTextColor(textColor) }
        bar.setColor(textColor)
        percentText = PercentText(percent)

        // Top row at about 22 % of the screen height, as in the video.
        val root = findViewById<View>(R.id.root)
        val row = findViewById<View>(R.id.top_row)
        root.post {
            row.translationY = root.height * 0.22f
            findViewById<View>(R.id.clock_block).translationY = root.height * 0.05f
        }

        // Long press anywhere: menu at the touch point.
        var touchX = 0f
        var touchY = 0f
        root.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                touchX = e.rawX
                touchY = e.rawY
            }
            false
        }
        bottom = BottomController(this, root)
        pagesKey // remember which pages this screen was built with
        gallery = GalleryPanel(this, root)

        // As the real home screen, Back never leaves it: it ends a search, otherwise does
        // nothing; the open gallery registers its own Back handling on top of this one.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            bottom.cancelSearch()
        }
        findViewById<android.widget.FrameLayout>(android.R.id.content).addView(gallery,
            android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        root.setOnLongClickListener {
            showMenu(root, touchX.toInt(), touchY.toInt())
            true
        }

        try {
            WeatherJob.schedule(this)
        } catch (e: Exception) {
            // the home screen must open even if the job cannot be scheduled
        }
    }

    private fun showMenu(anchor: View, x: Int, y: Int) {
        val view = LayoutInflater.from(this).inflate(R.layout.popup_menu, null)
        val popup = MenuPopup(view)
        popup.elevation = 8 * resources.displayMetrics.density
        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = view.measuredWidth
        val h = view.measuredHeight
        val screenW = anchor.rootView.width
        val screenH = anchor.rootView.height
        val left = (x - w / 2).coerceIn(0, (screenW - w).coerceAtLeast(0))
        val top = (if (y - h > 0) y - h else y).coerceIn(0, (screenH - h).coerceAtLeast(0))
        view.findViewById<View>(R.id.menu_wallpaper).setOnClickListener {
            popup.dismiss()
            try {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), getString(R.string.menu_wallpaper)))
            } catch (e: Exception) {
            }
        }
        view.findViewById<View>(R.id.menu_settings).setOnClickListener {
            popup.dismiss()
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        // grows out of the finger's point and shrinks back to it
        popup.open(anchor, left, top, (x - left).toFloat().coerceIn(0f, w.toFloat()), (y - top).toFloat().coerceIn(0f, h.toFloat()))
    }

    // Redraw when new weather is saved, also by the background job (0.6 showed old data until restart).
    private val weatherListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "time" || key == "place") runOnUiThread { showWeather(Weather.cached(this)) }
    }

    override fun onResume() {
        super.onResume()
        showBattery(registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        Weather.prefs(this).registerOnSharedPreferenceChangeListener(weatherListener)
        ticker.postDelayed(batteryTick, 1000)
        showWeather(Weather.cached(this))
        // bottom pages switched on or off in the settings: build the home screen anew
        if (HomeSettings.pagesKey(this) != pagesKey) { recreate(); return }
        applyVisibility()
        bottom.onResume()
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            updateLocationAndWeather()
        } else {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        }
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(batteryReceiver)
        Weather.prefs(this).unregisterOnSharedPreferenceChangeListener(weatherListener)
        ticker.removeCallbacks(batteryTick)
        bottom.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == BottomController.REQUEST_CALENDAR) { bottom.onPermissionResult(requestCode); return }
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) updateLocationAndWeather()
    }

    /** Lines on/off from Home settings. */
    private fun applyVisibility() {
        fun View.show(on: Boolean) { visibility = if (on) View.VISIBLE else View.GONE }
        val weather = HomeSettings.isOn(this, HomeSettings.WEATHER)
        val station = HomeSettings.isOn(this, HomeSettings.STATION)
        day.show(HomeSettings.isOn(this, HomeSettings.WEEKDAY))
        condition.show(weather)
        place.show(station)
        details.show(listOf(HomeSettings.WIND, HomeSettings.HUMIDITY, HomeSettings.SUN)
            .any { HomeSettings.isOn(this, it) })
        clock.show(HomeSettings.isOn(this, HomeSettings.CLOCK))
        seconds.show(HomeSettings.isOn(this, HomeSettings.CLOCK) && HomeSettings.isOn(this, HomeSettings.SECONDS))
        date.show(HomeSettings.isOn(this, HomeSettings.DATE))
        clock.typeface = HomeSettings.clockStyle(this).typeface()
        // 12/24-hour clock and date format from the settings
        clock.setPattern(if (HomeSettings.isOn(this, HomeSettings.CLOCK_24)) "HH:mm" else "h:mm")
        val df = HomeSettings.dateFormat(this)
        (date as? android.widget.TextClock)?.let { it.format12Hour = df; it.format24Hour = df }
        seconds.typeface = HomeSettings.clockStyle(this).typeface()
        percent.show(HomeSettings.isOn(this, HomeSettings.BATTERY_PERCENT))
        bar.show(HomeSettings.isOn(this, HomeSettings.BATTERY_BAR))
    }

    private var batteryShown = false
    private lateinit var percentText: PercentText

    private fun showBattery(intent: Intent?) {
        intent ?: return
        val b = Battery.read(this, intent) ?: return
        // While charging: two decimals, like "95,33%", blue animated bar.
        // Plugging in or out is animated; the first show after opening is not.
        // decimals count smoothly to the new value
        // at 100 % the decimals go away: "100%" instead of "100,00%"
        val decimals = b.charging && b.level < 100 && HomeSettings.isOn(this, HomeSettings.BATTERY_DECIMALS)
        percentText.set(b.level, if (decimals) b.precise - b.level else null, animate = batteryShown)
        bar.level = b.level
        bar.setCharging(b.charging, animate = batteryShown)
        batteryShown = true
    }

    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())


    // The decimals are estimated between the gauge's updates: refresh every second.
    private val batteryTick = object : Runnable {
        override fun run() {
            val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            showBattery(sticky)
            ticker.postDelayed(this, 1000)
        }
    }

    private fun showWeather(w: WeatherNow?) {
        val weekday = LocalDate.now().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        day.text = "Today is $weekday"
        if (w == null) {
            condition.text = ""
            condition.setCompoundDrawablesRelative(null, null, null, null)
            place.text = Weather.place(this) ?: ""
            details.text = ""
            return
        }
        // rain after the condition, separated by a middle dot
        val conditionText = listOf(Weather.conditionText(w.icon), "${w.temperature.roundToInt()} °C")
            .filter { it.isNotBlank() }.joinToString(" ")
        condition.text = listOfNotNull(conditionText, rainText(w)).joinToString(" · ")
        // Weather icon before the condition text, in the text colour.
        val res = Weather.iconRes(w.icon)
        val icon = if (res != 0) getDrawable(res)?.mutate() else null
        icon?.let {
            val size = (condition.textSize * 1.3f).toInt()
            it.setBounds(0, 0, size, size)
            it.setTint(textColor)
        }
        condition.setCompoundDrawablesRelative(icon, null, null, null)
        condition.compoundDrawablePadding = (6 * resources.displayMetrics.density).toInt()
        // Current place of the phone; the weather station only until the place is known.
        place.text = Weather.place(this) ?: Weather.stationName(w.station)
        details.text = detailLines(w)
    }

    /**
     * Lines under the weather: wind without gusts; rain in mm/h with the weather page's
     * dots out of three; humidity; the next sunset, or the next sunrise once the sun has set.
     */
    private fun detailLines(w: WeatherNow): CharSequence {
        if (!w.hasLines) return w.details ?: ""
        fun on(key: String) = HomeSettings.isOn(this, key)
        val out = android.text.SpannableStringBuilder()
        // wind and humidity on one line, separated by a middle dot
        val air = listOfNotNull(
            if (on(HomeSettings.WIND)) w.wind else null,
            if (on(HomeSettings.HUMIDITY)) w.humidity?.let { "Humidity $it %" } else null,
        ).joinToString(" · ")
        if (air.isNotEmpty()) out.append(air)
        if (on(HomeSettings.SUN)) sunLine()?.let { (rise, text) ->
            if (out.isNotEmpty()) out.append("\n")
            // symbol before the word, like the weather icon before the condition
            val icon = getDrawable(if (rise) R.drawable.ic_weather_sunrise else R.drawable.ic_weather_sunset)?.mutate()
            if (icon != null) {
                val size = (details.textSize * 1.3f).toInt()
                icon.setBounds(0, 0, size, size)
                icon.setTint(textColor)
                val start = out.length
                out.append("\u00A0")
                out.setSpan(IconSpan(icon),
                    start, start + 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.append("  ")
            }
            out.append(text)
        }
        return out
    }

    /** "Rain 0.2 mm/h ●○○" or "No rain ○○○", shown after the condition; null when off. */
    private fun rainText(w: WeatherNow): String? {
        if (!w.hasLines || !HomeSettings.isOn(this, HomeSettings.RAIN)) return null
        val mm = w.rainMm ?: return null
        // dots from the value as shown (0.49 reads "0.5" and gets two dots, not one)
        val shown = kotlin.math.round(mm * 10.0) / 10.0
        val level = when { shown >= 4.0 -> 3; shown >= 0.5 -> 2; shown > 0.0 -> 1; else -> 0 }
        // no rain now: "No rain" instead of "Rain 0.0 mm/h"
        val text = if (shown > 0.0) String.format(Locale.ENGLISH, "Rain %.1f mm/h", shown) else "No rain"
        return "$text " + "●".repeat(level) + "○".repeat(3 - level)
    }

    /**
     * "Sunset 15:56" while the sun is up, otherwise "Sunrise 08:32" (today's before dawn, tomorrow's after dusk);
     * the flag says whether it is a sunrise, for the symbol.
     */
    private fun sunLine(): Pair<Boolean, String>? {
        val json = Forecast.weather(this) ?: return null
        val now = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }
        val today = Forecast.astronomy(json, 0)
        val rise = Forecast.minutes(today?.optString("sunrise"))
        val set = Forecast.minutes(today?.optString("sunset"))
        if (rise < 0 || set < 0) return null
        return when {
            now < rise -> true to "Sunrise ${Forecast.clock(rise)}"
            now < set -> false to "Sunset ${Forecast.clock(set)}"
            else -> Forecast.minutes(Forecast.astronomy(json, 1)?.optString("sunrise")).takeIf { it >= 0 }
                ?.let { true to "Sunrise ${Forecast.clock(it)}" }
        }
    }

    /** Saves the current coarse location, then loads the weather if the cache is older than 30 min. */
    private fun updateLocationAndWeather() {
        // Stale cache and a saved location: fetch now, do not wait for a new location fix.
        if (isStale(Weather.cached(this)) && Weather.prefs(this).contains("lat")) fetchInBackground()
        val lm = getSystemService(LocationManager::class.java)
        val provider = when {
            lm.allProviders.contains(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            else -> LocationManager.NETWORK_PROVIDER
        }
        try {
            // Last known location first: a fresh fix took 30-40 s on the phone (0.7 test).
            lm.getLastKnownLocation(provider)?.let { last ->
                Weather.saveLocation(this, last.latitude, last.longitude)
                resolvePlace(last)
                if (isStale(Weather.cached(this))) fetchInBackground()
            }
            lm.getCurrentLocation(provider, null, mainExecutor) { loc ->
                val l = loc ?: lm.getLastKnownLocation(provider) ?: return@getCurrentLocation
                Weather.saveLocation(this, l.latitude, l.longitude)
                resolvePlace(l)
                if (isStale(Weather.cached(this))) fetchInBackground()
            }
        } catch (e: SecurityException) {
            // permission was revoked meanwhile
        }
    }

    private fun isStale(w: WeatherNow?) =
        w == null || !w.hasLines || System.currentTimeMillis() - w.time > 30 * 60 * 1000L

    private var fetching = false

    /** One fetch at a time; the prefs listener redraws the screen when it is saved. */
    private fun fetchInBackground() {
        if (fetching) return
        fetching = true
        Thread {
            Weather.fetch(applicationContext)
            runOnUiThread { fetching = false }
        }.start()
    }

    /** "Town, Country" for the location via Android's Geocoder. */
    private fun resolvePlace(l: Location) {
        if (!Geocoder.isPresent()) return
        try {
            Geocoder(this, Locale.ENGLISH).getFromLocation(l.latitude, l.longitude, 1, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) {
                    val a = addresses.firstOrNull() ?: return
                    val town = a.locality ?: a.subAdminArea ?: a.adminArea ?: return
                    // "Town, Country".
                    val name = listOfNotNull(town, a.countryName).joinToString(", ")
                    if (name != Weather.place(applicationContext)) Weather.savePlace(applicationContext, name)
                }

                override fun onError(errorMessage: String?) {
                    // keep the last known place
                }
            })
        } catch (e: Exception) {
            // no geocoder backend: keep the last known place
        }
    }
}
