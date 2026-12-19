package app.fp6launcher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/**
 * "Home settings": a large title, then sections in the order the
 * elements appear on the home screen, each a rounded card of rows (title, summary, switch or value),
 * as in Android's own settings and common launchers. Then permissions and about.
 */
class SettingsActivity : Activity() {
    private val dp by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * dp).toInt()

    private val night by lazy {
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    private val pageColor by lazy { if (night) 0xFF111214.toInt() else 0xFFF2F2F5.toInt() }
    private val cardColor by lazy { if (night) 0xFF1F2024.toInt() else 0xFFFFFFFF.toInt() }
    private val primaryText by lazy { if (night) 0xFFECECEF.toInt() else 0xFF1C1C1E.toInt() }
    private val secondaryText by lazy { if (night) 0xFFA5A6AC.toInt() else 0xFF6B6C72.toInt() }
    /** The phone's own accent colour (Material You), lighter in dark mode. */
    private val accent by lazy {
        getColor(if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
    }

    /** Rows whose summary depends on state elsewhere, refreshed in onResume. */
    private val refreshers = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(pageColor))
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), px(32))
        }

        column.addView(backArrow(this).apply { setColorFilter(primaryText) })
        column.addView(TextView(this).apply {
            text = getString(R.string.settings_title)
            setTextColor(primaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setPadding(px(8), px(16), px(8), px(24))
        })

        // Sections in the order the elements appear, top to bottom.
        // 1. Clock
        section(column, R.string.settings_section_clock,
            switchRow(R.string.settings_clock, R.string.settings_clock_summary, HomeSettings.CLOCK),
            switchRow(R.string.settings_seconds, R.string.settings_seconds_summary, HomeSettings.SECONDS),
            switchRow(R.string.settings_clock_24, R.string.settings_clock_24_summary, HomeSettings.CLOCK_24),
            switchRow(R.string.settings_date, R.string.settings_date_summary, HomeSettings.DATE),
            valueRow(R.string.settings_date_format, { sampleDate(HomeSettings.dateFormat(this)) }) { chooseDateFormat() },
            valueRow(R.string.settings_clock_style, { HomeSettings.clockStyle(this).label }) { chooseClockStyle() },
        )

        // 2. Weather lines on the home screen, in their order there
        section(column, R.string.settings_section_weather,
            switchRow(R.string.settings_weekday, R.string.settings_weekday_summary, HomeSettings.WEEKDAY),
            switchRow(R.string.settings_station, R.string.settings_station_summary, HomeSettings.STATION),
            switchRow(R.string.settings_weather, R.string.settings_weather_summary, HomeSettings.WEATHER),
            switchRow(R.string.settings_wind, R.string.settings_wind_summary, HomeSettings.WIND),
            switchRow(R.string.settings_rain, R.string.settings_rain_summary, HomeSettings.RAIN),
            switchRow(R.string.settings_humidity, R.string.settings_humidity_summary, HomeSettings.HUMIDITY),
            switchRow(R.string.settings_sun, R.string.settings_sun_summary, HomeSettings.SUN),
        )

        // 3. Battery
        section(column, R.string.settings_section_battery,
            switchRow(R.string.settings_battery_percent, R.string.settings_battery_percent_summary, HomeSettings.BATTERY_PERCENT),
            switchRow(R.string.settings_battery_decimals, R.string.settings_battery_decimals_summary, HomeSettings.BATTERY_DECIMALS),
            switchRow(R.string.settings_battery_bar, R.string.settings_battery_bar_summary, HomeSettings.BATTERY_BAR),
        )

        // 4. Dock and bottom pages
        section(column, R.string.settings_section_row,
            switchRow(R.string.settings_dock, R.string.settings_dock_summary, HomeSettings.DOCK),
            valueRow(R.string.settings_row_apps, {
                getString(R.string.settings_row_apps_summary, HomeSettings.rowApps(this).size, 6)
            }) { startActivity(Intent(this, AppPickerActivity::class.java)) },
            valueRow(R.string.settings_icon_pack, {
                val pack = HomeSettings.iconPack(this)
                IconPack.installed(this).firstOrNull { it.packageName == pack }?.label ?: getString(R.string.icon_pack_none)
            }) { chooseIconPack() },
            switchRow(R.string.settings_page_brightness, R.string.settings_page_brightness_summary, HomeSettings.PAGE_BRIGHTNESS),
            switchRow(R.string.settings_page_wallet, R.string.settings_page_wallet_summary, HomeSettings.PAGE_WALLET),
            valueRow(R.string.settings_page_left, { appName(HomeSettings.pageApp(this, true)) }) { chooseApp(true) },
            valueRow(R.string.settings_page_right, { appName(HomeSettings.pageApp(this, false)) }) { chooseApp(false) },
            switchRow(R.string.settings_page_music, R.string.settings_page_music_summary, HomeSettings.PAGE_MUSIC),
            switchRow(R.string.settings_page_agenda, R.string.settings_page_agenda_summary, HomeSettings.PAGE_AGENDA),
        )
        column.addView(footnote(getString(R.string.settings_pages_note)))

        // 5. Search engines: only engines with a known search address, so every choice works
        section(column, R.string.settings_section_search,
            valueRow(R.string.settings_engine1, { SearchEngines.first(this).name }) { chooseEngine(1) },
            valueRow(R.string.settings_engine2, {
                SearchEngines.second(this)?.name ?: getString(R.string.settings_engine_none)
            }) { chooseEngine(2) },
        )
        column.addView(footnote(getString(R.string.settings_search_note)))

        // 6. App gallery and weather page
        section(column, R.string.settings_section_gallery,
            switchRow(R.string.settings_gallery_weather, R.string.settings_gallery_weather_summary, HomeSettings.GALLERY_WEATHER),
            switchRow(R.string.settings_water_level, R.string.settings_water_level_summary, HomeSettings.WATER_LEVEL),
            valueRow(R.string.settings_gauge, { HomeSettings.gaugeName(this) }) { chooseGauge() },
        )

        // 7. Permissions: what each one is for, its state, and a shortcut to grant or take it back
        section(column, R.string.settings_section_permissions,
            valueRow(R.string.perm_location, { allowed(hasLocation()) }) { openLocation() },
            valueRow(R.string.perm_brightness, { allowed(Settings.System.canWrite(this)) }) {
                open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            },
            valueRow(R.string.perm_music, { allowed(hasMusic()) }) {
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener().flattenToString()))
            },
            valueRow(R.string.perm_calendar, { allowed(hasCalendar()) }) { openCalendar() },
        )
        column.addView(footnote(getString(R.string.settings_permissions_note)))

        // 8. About
        section(column, R.string.settings_section_about,
            valueRow(R.string.settings_version, {
                try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
            }, null),
            textRow(getString(R.string.settings_weather_source), getString(R.string.settings_source_note)),
            textRow(getString(R.string.settings_forecast_source), getString(R.string.weather_source_note)),
            textRow(getString(R.string.settings_symbols), getString(R.string.settings_symbols_note)),
            textRow(getString(R.string.settings_credits), getString(R.string.settings_credits_note)),
            textRow(getString(R.string.settings_licence), getString(R.string.settings_licence_note)),
            valueRow(R.string.settings_source_code, { getString(R.string.settings_source_code_url) }) {
                open(Intent(Intent.ACTION_VIEW, Uri.parse("https://" + getString(R.string.settings_source_code_url))))
            },
        )

        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        scroll.clipToPadding = false
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshers.forEach { it() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshers.forEach { it() }
    }

    // ---- building blocks ----

    private fun section(column: LinearLayout, title: Int, vararg rows: View) {
        column.addView(TextView(this).apply {
            text = getString(title)
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(px(20), px(20), px(20), px(8))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(cardColor); cornerRadius = 24 * dp }
            clipToOutline = true
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) card.addView(View(this).apply {
                setBackgroundColor(if (night) 0x14FFFFFF else 0x10000000)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, px(1) / 2)).apply {
                marginStart = px(20); marginEnd = px(20)
            })
            card.addView(row)
        }
        column.addView(card)
    }

    private fun rowBase(onClick: (() -> Unit)?) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(72)
        setPadding(px(20), px(12), px(16), px(12))
        if (onClick != null) {
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            foreground = getDrawable(tv.resourceId)
            setOnClickListener { onClick() }
        }
    }

    private fun texts(title: String, summary: String?): Pair<LinearLayout, TextView> {
        val sum = TextView(this).apply {
            text = summary ?: ""
            setTextColor(secondaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            visibility = if (summary.isNullOrEmpty()) View.GONE else View.VISIBLE
            setPadding(0, px(2), 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = title
                setTextColor(primaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            })
            addView(sum)
        }
        return box to sum
    }

    private fun switchRow(title: Int, summary: Int, key: String): View {
        val sw = Switch(this).apply {
            isChecked = HomeSettings.isOn(this@SettingsActivity, key)
            setOnCheckedChangeListener { _, checked -> HomeSettings.set(this@SettingsActivity, key, checked) }
        }
        return rowBase { sw.toggle() }.apply {
            addView(texts(getString(title), getString(summary)).first, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(12) })
        }
    }

    /** Title with the current value as summary; a chevron when it opens something. */
    private fun valueRow(title: Int, value: () -> String, onClick: (() -> Unit)?): View {
        val (box, sum) = texts(getString(title), value())
        refreshers += { sum.text = value(); sum.visibility = if (sum.text.isNullOrEmpty()) View.GONE else View.VISIBLE }
        return rowBase(onClick).apply {
            addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (onClick != null) addView(ImageView(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(secondaryText)
            }, LinearLayout.LayoutParams(px(24), px(24)).apply { marginStart = px(12) })
        }
    }

    private fun textRow(title: String, summary: String) = rowBase(null).apply {
        addView(texts(title, summary).first, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun footnote(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(secondaryText)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(px(20), px(8), px(20), 0)
    }

    private fun allowed(on: Boolean) = getString(if (on) R.string.perm_allowed else R.string.perm_not_allowed)

    private fun open(intent: Intent) {
        try { startActivity(intent) } catch (e: Exception) { }
    }

    private fun appDetails() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    // ---- permissions ----

    private fun listener() = ComponentName(this, MediaListener::class.java)
    private fun hasMusic() = getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener())
    private fun hasCalendar() = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun openLocation() {
        if (hasLocation()) appDetails() else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 11)
    }

    private fun openCalendar() {
        if (hasCalendar()) appDetails() else requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 12)
    }

    // ---- choices ----

    private fun chooseClockStyle() {
        val styles = ClockStyle.entries
        val current = styles.indexOf(HomeSettings.clockStyle(this))
        // each style shown in its own font, as before
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.select_dialog_singlechoice,
            styles.map { "12:45   ${it.label}" }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as CheckedTextView
                v.typeface = styles[position].typeface()
                v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                v.ellipsize = TextUtils.TruncateAt.END
                return v
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_clock_style)
            .setSingleChoiceItems(adapter, current) { d, which ->
                HomeSettings.setClockStyle(this, styles[which])
                d.dismiss()
                refreshers.forEach { it() }
            }
            .show()
    }

    // ---- choices for other people ----

    private fun sampleDate(pattern: String) =
        java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.ENGLISH))

    private fun chooseDateFormat() {
        val formats = HomeSettings.DATE_FORMATS
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_date_format)
            .setSingleChoiceItems(formats.map { sampleDate(it) }.toTypedArray(), formats.indexOf(HomeSettings.dateFormat(this))) { d, which ->
                HomeSettings.setDateFormat(this, formats[which])
                d.dismiss()
                refreshers.forEach { it() }
            }
            .show()
    }

    private fun appName(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { getString(R.string.pay_missing) }

    /** Any installed app with a launcher entry, for a half of the money page. */
    private fun chooseApp(left: Boolean) {
        val apps = Apps.all(this).sortedBy { it.label.lowercase() }
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.select_dialog_item, apps.map { it.label }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                val icon = Apps.icon(this@SettingsActivity, apps[position])?.mutate()
                icon?.setBounds(0, 0, px(32), px(32))
                v.setCompoundDrawablesRelative(icon, null, null, null)
                v.compoundDrawablePadding = px(16)
                return v
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_choose_app)
            .setAdapter(adapter) { _, which ->
                HomeSettings.setPageApp(this, left, apps[which].component.packageName)
                refreshers.forEach { it() }
            }
            .show()
    }

    /** Search engines from the fixed list; the second may be "None" (no swiping then). */
    private fun chooseEngine(slot: Int) {
        val engines = SearchEngines.all.filter { slot == 1 || it.id != SearchEngines.first(this).id }
        val labels = engines.map {
            if (SearchEngines.hasApp(this, it)) "${it.name}  ·  ${getString(R.string.settings_engine_app)}" else it.name
        }
        val names = if (slot == 2) listOf(getString(R.string.settings_engine_none)) + labels else labels
        val current = if (slot == 1) engines.indexOf(SearchEngines.first(this))
            else SearchEngines.second(this)?.let { engines.indexOf(it) + 1 } ?: 0
        AlertDialog.Builder(this)
            .setTitle(if (slot == 1) R.string.settings_engine1 else R.string.settings_engine2)
            .setSingleChoiceItems(names.toTypedArray(), current) { d, which ->
                val id = if (slot == 2) (if (which == 0) null else engines[which - 1].id) else engines[which].id
                SearchEngines.set(this, slot, id)
                d.dismiss()
                refreshers.forEach { it() }
            }
            .show()
    }

    /** Water level gauges, nearest first; loaded from PEGELONLINE when the dialog opens. */
    private fun chooseGauge() {
        val wait = AlertDialog.Builder(this).setMessage(R.string.settings_gauge_loading).show()
        Thread {
            val list = Forecast.gauges(applicationContext)?.take(40)
            runOnUiThread {
                wait.dismiss()
                if (isFinishing) return@runOnUiThread
                if (list.isNullOrEmpty()) {
                    AlertDialog.Builder(this).setMessage(R.string.settings_gauge_failed).setPositiveButton(android.R.string.ok, null).show()
                    return@runOnUiThread
                }
                val labels = list.map { (_, name, km) -> if (km >= 0) "$name  ·  ${km.toInt()} km" else name }
                AlertDialog.Builder(this)
                    .setTitle(R.string.settings_gauge)
                    .setSingleChoiceItems(labels.toTypedArray(), list.indexOfFirst { it.first == HomeSettings.gauge(this) }) { d, which ->
                        HomeSettings.setGauge(this, list[which].first, list[which].second)
                        Forecast.forgetTide(this)
                        d.dismiss()
                        refreshers.forEach { it() }
                    }
                    .show()
            }
        }.start()
    }

    private fun chooseIconPack() {
        val packs = IconPack.installed(this)
        val names = (listOf(getString(R.string.icon_pack_none)) + packs.map { it.label }).toTypedArray()
        val current = packs.indexOfFirst { it.packageName == HomeSettings.iconPack(this) } + 1
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_icon_pack)
            .setSingleChoiceItems(names, current) { d, which ->
                HomeSettings.setIconPack(this, if (which == 0) null else packs[which - 1].packageName)
                d.dismiss()
                refreshers.forEach { it() }
            }
            .show()
    }
}
