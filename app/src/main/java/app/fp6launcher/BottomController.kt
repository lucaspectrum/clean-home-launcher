package app.fp6launcher

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Element 4: app row, page dots and the swipeable bottom pages
 * Brightness | Search (start page) | Music | Next alarm and event.
 */
class BottomController(private val activity: Activity, root: View) {
    companion object {
        const val BRIGHTNESS = 0
        const val WALLET = 1
        const val SEARCH = 2
        const val MUSIC = 3
        const val AGENDA = 4

        /** Default apps of the money page; only opened, never changed. */
        const val WALLET_PACKAGE = "com.google.android.apps.walletnfcrel"
        const val FINANZGURU_PACKAGE = "de.dwins.financeguru"
        /** Perplexity app package; its icon is used for the search row. */
        const val PERPLEXITY_PACKAGE = "ai.perplexity.app.android"
        const val REQUEST_CALENDAR = 2
    }

    private val dp = activity.resources.displayMetrics.density
    private val bottomArea: LinearLayout = root.findViewById(R.id.bottom_area)
    private val results: ScrollView = root.findViewById(R.id.search_results)
    private val resultList: LinearLayout = root.findViewById(R.id.search_results_list)
    private val swipe: SwipeBlock = root.findViewById(R.id.swipe_block)
    private val appRow: LinearLayout = root.findViewById(R.id.app_row)
    private val dots: PageDots = root.findViewById(R.id.page_dots)
    private val strip: PageStrip = root.findViewById(R.id.page_strip)

    private val slider = SliderPill(activity)
    private val search = SearchPill(activity)
    private val music = MusicPill(activity)
    private val agenda = AgendaPill(activity)
    private val wallet = PaymentPill(activity)

    @Volatile private var apps: List<AppEntry>? = null

    /** The bottom pages switched on in Home settings, in their fixed order; the search is always there. */
    private val pages: List<View> = listOfNotNull(
        slider.takeIf { HomeSettings.isOn(activity, HomeSettings.PAGE_BRIGHTNESS) },
        wallet.takeIf { HomeSettings.isOn(activity, HomeSettings.PAGE_WALLET) },
        search,
        music.takeIf { HomeSettings.isOn(activity, HomeSettings.PAGE_MUSIC) },
        agenda.takeIf { HomeSettings.isOn(activity, HomeSettings.PAGE_AGENDA) },
    )

    init {
        pages.forEach { strip.addView(PageFrame(activity, it)) }
        swipe.strip = strip
        swipe.dots = dots
        dots.count = pages.size
        dots.setOnClickListener { if (!searchMode) toggleDock() }
        swipe.ownsDrag = { page, rawX, _ ->
            if (pages.getOrNull(page) !== slider) false
            else {
                val loc = IntArray(2)
                slider.getLocationOnScreen(loc)
                slider.isOnHandle(rawX - loc[0])
            }
        }
        swipe.onPageChanged = { page ->
            val p = pages.getOrNull(page)
            if (p !== search) hideKeyboard()
            if (p === agenda) refreshAgenda()
            if (p === slider) refreshBrightness()
        }
        results.background = GradientDrawable().apply {
            setColor(0xE61C1C1C.toInt())
            cornerRadius = 22 * dp
        }

        // keep the bottom block above the navigation bar and the keyboard
        root.setOnApplyWindowInsetsListener { _, insets ->
            // while the keyboard slides, the final insets arrive at once: ignore them, onProgress moves the block
            if (!imeAnimating) applyBottomInsets(insets)
            insets
        }
        // move the block frame by frame together with the keyboard
        root.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onPrepare(animation: WindowInsetsAnimation) {
                if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimating = true
            }

            override fun onProgress(insets: WindowInsets, running: MutableList<WindowInsetsAnimation>): WindowInsets {
                if (imeAnimating) applyBottomInsets(insets)
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimation) {
                if (animation.typeMask and WindowInsets.Type.ime() != 0) {
                    imeAnimating = false
                    root.rootWindowInsets?.let { applyBottomInsets(it) }
                    // keyboard closed with nothing typed: leave the search mode
                    val imeShown = root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
                    if (!imeShown && search.field.text.isNullOrBlank()) search.field.clearFocus()
                }
            }
        })

        setUpSearch()
        setUpBrightness()
        setUpMusic()
        setUpAgenda()
        setUpWallet()
    }

    // ---- payment apps ----

    private fun setUpWallet() {
        // apps chosen in the settings
        wallet.left.setOnClickListener { openApp(HomeSettings.pageApp(activity, true)) }
        wallet.right.setOnClickListener { openApp(HomeSettings.pageApp(activity, false)) }
    }

    private fun openApp(pkg: String) {
        activity.packageManager.getLaunchIntentForPackage(pkg)?.let { launch(it) }
    }

    private fun refreshWallet() {
        showPayApp(wallet.left, HomeSettings.pageApp(activity, true), R.string.wallet_title)
        showPayApp(wallet.right, HomeSettings.pageApp(activity, false), R.string.finanzguru_title)
    }

    /** The app's own icon and name as shown in any launcher; "not installed" if it is missing. */
    private fun showPayApp(half: PaymentPill.Half, pkg: String, fallbackName: Int) {
        val pm = activity.packageManager
        val info = try { pm.getApplicationInfo(pkg, 0) } catch (e: Exception) { null }
        // the app's own name; the fixed names only for the default apps when missing
        half.name.text = info?.let { pm.getApplicationLabel(it).toString() } ?: activity.getString(fallbackName)
        if (info == null || pm.getLaunchIntentForPackage(pkg) == null) {
            half.icon.setImageDrawable(null)
            half.hint.text = activity.getString(R.string.pay_missing)
            return
        }
        half.icon.setImageDrawable(pm.getApplicationIcon(info))
        half.hint.text = activity.getString(R.string.pay_open)
    }

    private var imeAnimating = false

    private fun applyBottomInsets(insets: WindowInsets) {
        val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
        val bottom = maxOf(nav, ime) + (16 * dp).toInt()
        if (bottomArea.paddingBottom != bottom) bottomArea.setPadding(0, 0, 0, bottom)
    }

    fun onResume() {
        swipe.showPage(pages.indexOf(search), animate = false) // the search is always the page you come back to
        search.field.setText("")
        search.field.clearFocus()
        setSearchMode(false)
        refreshAppRow()
        appRow.visibility = if (dockShown()) View.VISIBLE else View.GONE
        appRow.alpha = 1f
        dots.setCollapsed(!dockShown(), animate = false)
        refreshBrightness()
        startMusic()
        refreshAgenda()
        refreshWallet()
        Thread { apps = Apps.all(activity) }.start()
    }

    fun onPause() {
        hideKeyboard()
        stopMusic()
    }

    fun onPermissionResult(requestCode: Int) {
        if (requestCode == REQUEST_CALENDAR) refreshAgenda()
    }

    // ---- app row ----

    private fun refreshAppRow() {
        appRow.removeAllViews()
        val chosen = HomeSettings.rowApps(activity)
        if (chosen.isEmpty()) {
            appRow.addView(TextView(activity).apply {
                text = activity.getString(R.string.row_empty)
                setTextColor(Color.WHITE)
                alpha = 0.7f
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
            return
        }
        val size = (30 * dp).toInt()
        chosen.forEach { app ->
            // icon from the chosen icon pack (e.g. Whicons), else an own white version of the app icon
            val icon = Apps.dockIcon(activity, app, size) ?: return@forEach
            appRow.addView(ImageView(activity).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding((11 * dp).toInt(), (11 * dp).toInt(), (11 * dp).toInt(), (11 * dp).toInt())
                contentDescription = app.label
                val tv = TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { launch(app.launchIntent()) }
            }, LinearLayout.LayoutParams(0, (52 * dp).toInt(), 1f))
        }
    }

    private fun launch(intent: Intent) {
        try { activity.startActivity(intent) } catch (e: Exception) { }
    }

    // ---- search ----

    private fun setUpSearch() {
        search.field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = showResults(s?.toString()?.trim().orEmpty())
        })
        search.field.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { submit(); true } else false
        }
        search.go.setOnClickListener { submit() }
        search.field.setOnFocusChangeListener { _, focused -> setSearchMode(focused) }
    }

    private var searchMode = false

    fun isSearching() = searchMode || !search.field.text.isNullOrBlank()

    /** Touch at this screen point is outside the search bar and its results. */
    private fun outsideSearch(rawX: Float, rawY: Float): Boolean {
        fun inside(v: View): Boolean {
            if (v.visibility != View.VISIBLE) return false
            val loc = IntArray(2); v.getLocationOnScreen(loc)
            return rawX >= loc[0] && rawX <= loc[0] + v.width && rawY >= loc[1] && rawY <= loc[1] + v.height
        }
        return !inside(search) && !inside(results)
    }

    /**
     * A tap anywhere else on the home screen cancels the search (text, results and keyboard go away).
     * Returns true if the touch was used for that.
     */
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swipeDownWatch = false

    /**
     * Swiping down ends the search too, wherever it starts (on the results only when they are
     * scrolled to the top, so they can still be scrolled). Returns true once the search was ended.
     */
    fun cancelSearchOnSwipeDown(e: android.view.MotionEvent): Boolean {
        val active = searchMode || !search.field.text.isNullOrBlank()
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                swipeDownX = e.rawX; swipeDownY = e.rawY
                val onResults = results.visibility == View.VISIBLE && !outsideSearch(e.rawX, e.rawY) &&
                    run { val l = IntArray(2); results.getLocationOnScreen(l); e.rawY <= l[1] + results.height }
                swipeDownWatch = active && !(onResults && results.canScrollVertically(-1))
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (!swipeDownWatch) return false
                val dy = e.rawY - swipeDownY
                val dx = e.rawX - swipeDownX
                if (dy > 60 * dp && dy > 2 * kotlin.math.abs(dx)) {
                    swipeDownWatch = false
                    resetSearch()
                    setSearchMode(false)
                    return true
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> swipeDownWatch = false
        }
        return false
    }

    /** Back on the home screen while searching ends the search. */
    fun cancelSearch(): Boolean {
        if (!isSearching()) return false
        resetSearch()
        setSearchMode(false)
        return true
    }

    fun cancelSearchOnOutsideTouch(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked != android.view.MotionEvent.ACTION_DOWN) return false
        val active = searchMode || !search.field.text.isNullOrBlank()
        if (!active || !outsideSearch(e.rawX, e.rawY)) return false
        resetSearch()
        setSearchMode(false)
        return true
    }

    /**
     * Search mode: while searching only the search bar is shown, without the app row and the
     * page dots, and the pages cannot be swiped.
     */
    private fun dockShown() = HomeSettings.isOn(activity, HomeSettings.DOCK)

    /** Tap on the page dots: the dock disappears, the dots become a small grey bar. */
    private fun toggleDock() {
        val show = !dockShown()
        HomeSettings.set(activity, HomeSettings.DOCK, show)
        dots.setCollapsed(!show, animate = true)
        appRow.animate().cancel()
        if (show) {
            appRow.visibility = View.VISIBLE
            appRow.alpha = 0f
            appRow.animate().alpha(1f).setDuration(220).start()
        } else {
            appRow.animate().alpha(0f).setDuration(180).withEndAction { appRow.visibility = View.GONE }.start()
        }
    }

    private fun setSearchMode(on: Boolean) {
        if (on == searchMode) return
        searchMode = on
        swipe.locked = on
        listOf<View>(appRow, dots).filter { on || it !== appRow || dockShown() }.forEach { v ->
            v.animate().cancel()
            if (on) {
                v.animate().alpha(0f).setDuration(150).withEndAction { v.visibility = View.GONE }.start()
            } else {
                v.visibility = View.VISIBLE
                v.alpha = 0f
                v.animate().alpha(1f).setDuration(220).start()
            }
        }
    }

    private fun submit() {
        val q = search.field.text.toString().trim()
        if (q.isEmpty()) {
            search.field.requestFocus()
            (activity.getSystemService(InputMethodManager::class.java)).showSoftInput(search.field, 0)
            return
        }
        web(q)
    }

    /** 0 = first engine (shown first), 1 = second (swipe); the arrow and Enter use the one shown. */
    private var engine = 0

    private fun engines() = listOfNotNull(SearchEngines.first(activity), SearchEngines.second(activity))

    private fun web(q: String) {
        val list = engines()
        launch(SearchEngines.intent(list[engine.coerceIn(0, list.size - 1)], q))
        resetSearch()
    }

    /**
     * "Search “q” with <first engine>"; with a second engine set, a swipe either way switches to it and back
     *. The first row keeps the plain search symbol, as before.
     */
    private fun engineSwitch(q: String): View {
        val list = engines()
        val rows = list.mapIndexed { i, e ->
            val app = if (i > 0 && SearchEngines.hasApp(activity, e)) activity.packageManager.getLaunchIntentForPackage(e.pkg!!)?.component
                ?.let { Apps.dockIcon(activity, AppEntry(e.name, it), (30 * dp).toInt()) } else null
            resultRow(app ?: activity.getDrawable(R.drawable.ic_search), activity.getString(R.string.search_with, q, e.name), tint = app == null) {
                engine = i; web(q)
            }
        }
        if (engine >= rows.size) engine = 0
        return EngineSwitch(activity, rows, engine) { engine = it }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (52 * dp).toInt())
        }
    }

    private fun resetSearch() {
        search.field.setText("")
        search.field.clearFocus()
        hideKeyboard()
    }

    private fun showResults(q: String) {
        if (q.isEmpty()) {
            showResultsPanel(false)
            return
        }
        resultList.removeAllViews()
        val list = apps ?: Apps.all(activity).also { apps = it }
        val lower = q.lowercase()
        val matches = list.filter { it.label.lowercase().contains(lower) }
            .sortedBy { if (it.label.lowercase().startsWith(lower)) 0 else 1 }
            .take(8)
        matches.forEach { app ->
            resultList.addView(resultRow(Apps.icon(activity, app), app.label, tint = false) {
                launch(app.launchIntent())
                resetSearch()
            })
        }
        resultList.addView(engineSwitch(q))
        val rows = matches.size + 1
        val wanted = (rows * 52 * dp + 16 * dp).toInt()
        val max = (activity.resources.displayMetrics.heightPixels * 0.35f).toInt()
        results.layoutParams = results.layoutParams.apply { height = minOf(wanted, max) }
        showResultsPanel(true)
    }

    /** Results glide up and fade in, and back out. */
    private fun showResultsPanel(show: Boolean) {
        results.animate().cancel()
        if (show) {
            if (results.visibility != View.VISIBLE) {
                results.alpha = 0f
                results.translationY = 24 * dp
                results.scaleX = 0.97f
                results.scaleY = 0.97f
                results.visibility = View.VISIBLE
            }
            results.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
        } else if (results.visibility == View.VISIBLE) {
            results.animate().alpha(0f).translationY(16 * dp).scaleX(0.98f).scaleY(0.98f)
                .setDuration(180).setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction { results.visibility = View.GONE }.start()
        }
    }

    private fun resultRow(icon: android.graphics.drawable.Drawable?, label: String, tint: Boolean, onClick: () -> Unit) =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // fixed row height also inside the Google/Perplexity strip, which measures its pages freely
            minimumHeight = (52 * dp).toInt()
            setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0)
            val tv = TypedValue()
            activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
            addView(ImageView(activity).apply {
                setImageDrawable(icon)
                if (tint) setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams((30 * dp).toInt(), (30 * dp).toInt()))
            addView(TextView(activity).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding((14 * dp).toInt(), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (52 * dp).toInt())
        }

    private fun hideKeyboard() {
        activity.getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(search.field.windowToken, 0)
        if (search.field.text.isNullOrBlank()) showResultsPanel(false)
    }

    // ---- brightness ----

    private fun setUpBrightness() {
        slider.onTapWhenMessage = {
            launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + activity.packageName)))
        }
        slider.onChange = { p ->
            if (Settings.System.canWrite(activity)) {
                val cr = activity.contentResolver
                // a dragged value must not be overridden by adaptive brightness
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, Brightness.toSetting(activity, p))
            }
        }
    }

    private fun refreshBrightness() {
        if (!Settings.System.canWrite(activity)) {
            slider.message = activity.getString(R.string.brightness_allow)
            return
        }
        slider.message = null
        val v = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        slider.percent = Brightness.toPercent(activity, v)
    }

    // ---- music ----

    private val listener = ComponentName(activity, MediaListener::class.java)
    private var controller: MediaController? = null
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pickSession(it) }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = showMusic()
        override fun onPlaybackStateChanged(state: PlaybackState?) = showMusic()
        override fun onSessionDestroyed() { pickSession(null) }
    }

    private fun setUpMusic() {
        music.onPlay = {
            val c = controller
            if (c == null) openAccessIfNeeded()
            else if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            else c.transportControls.play()
        }
        music.onNext = { controller?.transportControls?.skipToNext() }
        music.onPrev = { controller?.transportControls?.skipToPrevious() }
        music.onTap = {
            val c = controller
            if (c == null) openAccessIfNeeded()
            else activity.packageManager.getLaunchIntentForPackage(c.packageName)?.let { launch(it) }
        }
        music.setOnClickListener { music.onTap?.invoke() }
    }

    private fun hasMusicAccess() =
        activity.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener)

    private fun openAccessIfNeeded() {
        if (!hasMusicAccess()) {
            launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString()))
        }
    }

    private fun startMusic() {
        if (!hasMusicAccess()) {
            controller = null
            showMusic()
            return
        }
        try {
            val msm = activity.getSystemService(MediaSessionManager::class.java)
            msm.addOnActiveSessionsChangedListener(sessionsListener, listener)
            pickSession(msm.getActiveSessions(listener))
        } catch (e: SecurityException) {
            controller = null
            showMusic()
        }
    }

    private fun stopMusic() {
        try {
            activity.getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) { }
        controller?.unregisterCallback(callback)
    }

    private fun pickSession(list: List<MediaController>?) {
        val sessions = list ?: try {
            activity.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener)
        } catch (e: SecurityException) { emptyList() }
        val chosen = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = chosen
            controller?.registerCallback(callback)
        }
        activity.runOnUiThread { showMusic() }
    }

    private fun showMusic() {
        val c = controller
        if (!hasMusicAccess()) {
            music.title.text = activity.getString(R.string.music_allow)
            music.artist.text = activity.getString(R.string.music_allow_detail)
            music.art.setImageResource(R.drawable.ic_music_note)
            music.art.setColorFilter(Color.WHITE)
            music.art.scaleType = ImageView.ScaleType.CENTER_INSIDE
            music.play.setImageResource(R.drawable.ic_play)
            return
        }
        if (c == null) {
            music.title.text = activity.getString(R.string.music_none)
            music.artist.text = ""
            music.art.setImageResource(R.drawable.ic_music_note)
            music.art.setColorFilter(Color.WHITE)
            music.art.scaleType = ImageView.ScaleType.CENTER_INSIDE
            music.play.setImageResource(R.drawable.ic_play)
            return
        }
        val m = c.metadata
        music.title.text = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: appLabel(c.packageName)
        music.artist.text = m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: appLabel(c.packageName)
        val art: Bitmap? = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        music.art.clearColorFilter()
        if (art != null) {
            music.art.scaleType = ImageView.ScaleType.CENTER_CROP
            music.art.setImageBitmap(art)
        } else {
            music.art.scaleType = ImageView.ScaleType.FIT_CENTER
            music.art.setImageDrawable(try { activity.packageManager.getApplicationIcon(c.packageName) } catch (e: Exception) { null })
        }
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        music.play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun appLabel(pkg: String) = try {
        activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    // ---- next alarm and event ----

    private var eventId = -1L

    private fun setUpAgenda() {
        agenda.alarmHalf.setOnClickListener { launch(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
        agenda.eventHalf.setOnClickListener {
            when {
                !hasCalendar() -> activity.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQUEST_CALENDAR)
                eventId >= 0 -> launch(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)))
                else -> launch(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
                    .appendPath(System.currentTimeMillis().toString()).build()))
            }
        }
    }

    private fun hasCalendar() = activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun whenText(millis: Long, allDay: Boolean): String {
        val zone = if (allDay) ZoneId.of("UTC") else ZoneId.systemDefault()
        val t = Instant.ofEpochMilli(millis).atZone(zone)
        val today = LocalDate.now()
        val day = when (t.toLocalDate()) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> t.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
        }
        return if (allDay) "$day · all day" else "$day " + t.format(DateTimeFormatter.ofPattern("HH:mm"))
    }

    private fun refreshAgenda() {
        val next = activity.getSystemService(AlarmManager::class.java).nextAlarmClock
        agenda.alarmLabel.text = activity.getString(R.string.agenda_alarm)
        agenda.alarm.text = if (next == null) activity.getString(R.string.agenda_no_alarm)
        else Instant.ofEpochMilli(next.triggerTime).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH))

        eventId = -1
        if (!hasCalendar()) {
            agenda.event.text = activity.getString(R.string.agenda_calendar)
            agenda.eventTime.text = activity.getString(R.string.agenda_allow)
            return
        }
        val now = System.currentTimeMillis()
        try {
            CalendarContract.Instances.query(
                activity.contentResolver,
                arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_ID),
                now - 24 * 3600_000L, now + 14 * 24 * 3600_000L,
            )?.use { c ->
                var best: Triple<String, Long, Boolean>? = null
                var bestBegin = Long.MAX_VALUE
                while (c.moveToNext()) {
                    val end = c.getLong(2)
                    val begin = c.getLong(1)
                    if (end > now && begin < bestBegin) {
                        bestBegin = begin
                        best = Triple(c.getString(0) ?: "", begin, c.getInt(3) == 1)
                        eventId = c.getLong(4)
                    }
                }
                if (best != null) {
                    agenda.event.text = best.first.ifBlank { activity.getString(R.string.agenda_event) }
                    agenda.eventTime.text = whenText(best.second, best.third)
                } else {
                    agenda.event.text = activity.getString(R.string.agenda_no_event)
                    agenda.eventTime.text = activity.getString(R.string.agenda_next_days)
                }
            }
        } catch (e: Exception) {
            agenda.event.text = activity.getString(R.string.agenda_calendar)
            agenda.eventTime.text = ""
        }
    }
}
