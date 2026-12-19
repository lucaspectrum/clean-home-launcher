package app.fp6launcher

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * App gallery: a dark layer over the home screen with the
 * category title, a grid of white one-colour icons with small names, search and menu at the right of the title,
 * category symbols at the bottom. It follows the finger when swiped up from the home screen and down again
 *; Back also closes it. Apps are sorted by the category each app declares to Android.
 */
class GalleryPanel(private val activity: Activity, private val home: View) : FrameLayout(activity) {

    enum class Category(val title: String, val icon: Int) {
        CONTACTS("Contacts", R.drawable.ic_cat_contacts),
        MOBILITY("Mobility", R.drawable.ic_cat_mobility),
        FINANCE("Finance", R.drawable.ic_cat_finance),
        TRAVEL("Travel", R.drawable.ic_cat_travel),
        GAMES("Games", R.drawable.ic_cat_games),
        MEDIA("Media", R.drawable.ic_cat_media),
        TOOLS("Tools", R.drawable.ic_cat_tools),
        SYSTEM("System", R.drawable.ic_cat_system);
    }

    private companion object {
        const val COLUMNS = 6
        const val MAX_ROWS = 3

        /**
         * Starting category for well-known apps plus a first guess
         * for all others, to be corrected by press and hold. Package names read from the phone.
         */
        val PRESETS: Map<String, Category> = buildMap {
            fun put(c: Category, vararg pkgs: String) = pkgs.forEach { put(it, c) }
            put(Category.CONTACTS, "com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.discord",
                "com.instagram.android", "com.instagram.barcelona", "com.reddit.frontpage", "com.zhiliaoapp.musically",
                "com.google.android.gm", "com.google.android.apps.messaging", "com.google.android.contacts",
                "com.google.android.dialer")
            put(Category.MOBILITY, "de.hafas.android.db", "de.flixbus.app", "com.limebike", "com.ubercab", "io.voiapp.voi",
                "com.google.android.apps.maps", "com.thetrainline")
            put(Category.FINANCE, "com.paypal.android.p2pmobile", "com.google.android.apps.walletnfcrel", "com.coinbase.android")
            put(Category.TRAVEL, "com.airbnb.android", "com.booking", "com.getyourguide.android", "com.tripadvisor.tripadvisor",
                "net.skyscanner.android.main", "com.alltrails.alltrails", "com.flightradar24free", "com.google.earth")
            put(Category.MEDIA, "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "com.google.android.youtube",
                "com.google.android.apps.youtube.music", "com.spotify.music", "com.google.android.apps.photos",
                "com.google.android.apps.magazines")
            put(Category.TOOLS, "com.android.chrome", "com.google.android.apps.docs", "com.google.android.apps.docs.editors.docs",
                "com.google.android.apps.docs.editors.sheets", "com.google.android.apps.docs.editors.slides",
                "com.google.android.keep", "com.google.android.apps.nbu.files", "com.google.android.calculator",
                "com.google.android.calendar", "com.google.android.deskclock", "com.google.android.apps.translate",
                "com.google.ar.lens", "com.google.android.apps.authenticator2")
            put(Category.SYSTEM, "com.android.settings", "com.android.vending", "com.google.android.googlequicksearchbox",
                "app.fp6launcher", "app.fp6launcher.debug", "org.fdroid.fdroid")
        }
        /** Apps whose package is not known for sure: matched by name. */
        val LABEL_PRESETS = listOf("DJI" to Category.MEDIA)
    }

    /**
     * Automatic category: social apps -> Contacts, map apps -> Mobility, other preinstalled apps -> System,
     * everything else -> Tools. Android has no finance or travel category: those the user sets by press and hold.
     */
    private fun autoCategory(app: AppEntry, ai: ApplicationInfo?): Category = when {
        app.component.packageName in PRESETS -> PRESETS.getValue(app.component.packageName)
        labelPreset(app.label) != null -> labelPreset(app.label)!!
        ai == null -> Category.TOOLS
        ai.category == ApplicationInfo.CATEGORY_SOCIAL -> Category.CONTACTS
        ai.category == ApplicationInfo.CATEGORY_MAPS -> Category.MOBILITY
        ai.category == ApplicationInfo.CATEGORY_GAME -> Category.GAMES
        ai.category in listOf(ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_IMAGE,
            ApplicationInfo.CATEGORY_NEWS) -> Category.MEDIA
        ai.flags and ApplicationInfo.FLAG_SYSTEM != 0 -> Category.SYSTEM
        else -> Category.TOOLS
    }

    /**
     * Web apps from Chrome (org.chromium.webapk...) are matched by name. Their names may carry invisible
     * marks, so only letters and digits are compared (nomadtable and DJI Mimo fell through in 0.46-0.57).
     */
    private fun labelPreset(label: String): Category? {
        val plain = label.filter { it.isLetterOrDigit() }.lowercase()
        return LABEL_PRESETS.firstOrNull { plain.startsWith(it.first.lowercase()) }?.second
    }

    /** The user's own choices, per app package, kept on the phone. */
    private val choices by lazy { context.getSharedPreferences("gallery_categories", android.content.Context.MODE_PRIVATE) }

    private fun chosen(pkg: String): Category? =
        choices.getString(pkg, null)?.let { n -> Category.entries.firstOrNull { it.name == n } }

    private class Item(val app: AppEntry, val auto: Category, var category: Category, var icon: Drawable?)

    private val dp by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * dp).toInt()

    private var items: List<Item> = emptyList()
    private var shown: List<Item> = emptyList()
    private var category = Category.CONTACTS
    private var query = ""

    private var title: TextView
    private var scroll: ScrollView
    private var grid: LinearLayout
    private var searchField: EditText
    private val tabs = mutableListOf<Pair<Category, View>>()

    /** Grows with its rows up to 62 % of the screen, then scrolls; so the gallery sits at the bottom (picture). */
    private inner class CappedScroll : ScrollView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            // at most 3 rows of apps; the rest is reached by scrolling
            super.onMeasure(widthSpec, heightSpec)
            val rows = (0 until minOf(MAX_ROWS, grid.childCount)).sumOf { grid.getChildAt(it).measuredHeight }
            val cap = grid.paddingTop + rows + if (grid.childCount <= MAX_ROWS) grid.paddingBottom else 0
            if (measuredHeight > cap) setMeasuredDimension(measuredWidth, cap)
        }
    }

    private var content: LinearLayout
    private val shade = android.graphics.drawable.ColorDrawable(context.getColor(R.color.gallery_bg))

    // weather widget in the free space at the top; declared above init, which uses it
    private val weather = WeatherWidget(activity).apply {
        setOnClickListener {
            activity.startActivity(android.content.Intent(activity, WeatherActivity::class.java),
                android.app.ActivityOptions.makeCustomAnimation(activity, R.anim.weather_in, R.anim.stay).toBundle())
        }
    }
    private var weatherLoading = false

    init {
        // everything sits at the bottom of the dark page; the space above stays empty
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
        }

        title = TextView(context).apply {
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.03f
            setPadding(px(22), 0, px(8), 0)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, 0, px(8), 0)
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(symbol(R.drawable.ic_search, 18) { toggleSearch() })
            addView(symbol(R.drawable.ic_more, 18) { v -> menu(v) })
        }
        root.addView(weather, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = px(12); rightMargin = px(12); topMargin = px(10)
        })
        root.addView(View(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(header)

        searchField = EditText(context).apply {
            hint = resources.getString(R.string.dock_search_hint)
            setSingleLine()
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = GradientDrawable().apply { setColor(0xFF232327.toInt()); cornerRadius = 22 * dp }
            setPadding(px(16), px(8), px(16), px(8))
            visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString()?.trim().orEmpty(); filter() }
            })
        }
        root.addView(searchField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = px(16); rightMargin = px(16); topMargin = px(6)
        })

        grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(10), px(10), px(10), px(6))
        }
        scroll = CappedScroll().apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(grid)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // small category symbols at the bottom, the chosen one with a short line below
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(14), px(8), px(14), px(6))
        }
        Category.entries.forEach { c ->
            val tab = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(ImageView(context).apply {
                    setImageResource(c.icon)
                    contentDescription = c.title
                }, LinearLayout.LayoutParams(px(20), px(20)))
                addView(View(context).apply {
                    background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = 2 * dp }
                }, LinearLayout.LayoutParams(px(14), px(2)).apply { topMargin = px(5) })
                val tv = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { select(c) }
            }
            tabs += c to tab
            bar.addView(tab, LinearLayout.LayoutParams(0, px(44), 1f))
        }
        root.addView(bar)

        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom) + px(4))
            insets
        }
        content = root
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        background = shade
        isClickable = true
        visibility = View.GONE
        select(Category.CONTACTS)
        load()
    }

    /** Rows of 6 cells: small white icon, tiny name below. */
    private fun render(keepScroll: Boolean = false) {
        val y = scroll.scrollY
        grid.removeAllViews()
        val iconSize = px(30)
        shown.chunked(COLUMNS).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(COLUMNS) { i ->
                val item = chunk.getOrNull(i)
                val cell = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, px(6), 0, px(8))
                    if (item != null) {
                        addView(ImageView(context).apply { setImageDrawable(item.icon) }, LinearLayout.LayoutParams(iconSize, iconSize))
                        addView(TextView(context).apply {
                            text = item.app.label
                            setTextColor(0xCCFFFFFF.toInt())
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            setPadding(px(1), px(5), px(1), 0)
                        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                        val tv = TypedValue()
                        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                        setBackgroundResource(tv.resourceId)
                        setOnClickListener { open(item.app) }
                        setOnLongClickListener { v ->
                            // in a category: the menu waits for the finger to lift (a drag may follow);
                            // in the search results there is no dragging, so it opens at once
                            if (query.isEmpty()) { pendingMenu = v to item; armDrag(item) } else {
                                val imm = context.getSystemService(InputMethodManager::class.java)
                                imm.hideSoftInputFromWindow(windowToken, 0)
                                postDelayed({ if (v.isAttachedToWindow) appMenu(v, item) }, 280)
                            }
                            true
                        }
                        if (item === dragItem) alpha = 0.25f
                    }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            grid.addView(row)
        }
        if (keepScroll) scroll.scrollTo(0, y) else scroll.scrollTo(0, 0)
    }

    private fun symbol(res: Int, sizeDp: Int, onClick: (View) -> Unit) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(0xFFFFFFFF.toInt())
        scaleType = ImageView.ScaleType.CENTER
        val tv = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        setBackgroundResource(tv.resourceId)
        setOnClickListener { onClick(it) }
        layoutParams = LinearLayout.LayoutParams(px(sizeDp + 22), px(sizeDp + 22))
    }

    private fun load() {
        Thread {
            val pm = context.packageManager
            val list = Apps.all(context).map { app ->
                val ai = try { pm.getApplicationInfo(app.component.packageName, 0) } catch (e: Exception) { null }
                val auto = autoCategory(app, ai)
                Item(app, auto, chosen(app.component.packageName) ?: auto, null)
            }
            // how many apps are in which category: for checking the sorting on the phone
            Log.d("CleanHomeGallery", list.groupingBy { it.category }.eachCount().toString())
            post { items = list; filter() }
            val size = px(30)
            list.forEach { it.icon = Apps.dockIcon(context, it.app, size) }
            post { render() }
        }.start()
    }

    private fun select(c: Category) {
        val changed = c != category
        category = c
        // the new category's apps and title rise from below into place
        if (changed && isShown && query.isEmpty()) {
            listOf<View>(scroll, title).forEach { v ->
                v.animate().cancel()
                v.translationY = 36 * dp
                v.alpha = 0f
                v.animate().translationY(0f).alpha(1f).setDuration(240)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
            }
        }
        title.text = c.title
        tabs.forEach { (cat, v) ->
            v.alpha = if (cat == c) 1f else 0.55f
            (v as LinearLayout).getChildAt(1).visibility = if (cat == c) View.VISIBLE else View.INVISIBLE
        }
        filter()
    }

    private fun filter() {
        val q = query.lowercase()
        shown = if (q.isNotEmpty()) {
            items.filter { it.app.label.lowercase().contains(q) }
                .sortedBy { if (it.app.label.lowercase().startsWith(q)) 0 else 1 }
        } else items.filter { it.category == category }.let { list ->
            // the user's own order in this category first, apps without a place after it in A-Z order
            val order = orderOf(category)
            list.sortedBy { order[it.app.component.packageName] ?: Int.MAX_VALUE }
        }
        // while searching, the title says so and no category is marked (the search covers all apps)
        title.text = if (q.isNotEmpty()) resources.getString(R.string.gallery_search) else category.title
        tabs.forEach { (cat, v) ->
            val on = q.isEmpty() && cat == category
            v.alpha = if (on) 1f else 0.55f
            (v as LinearLayout).getChildAt(1).visibility = if (on) View.VISIBLE else View.INVISIBLE
        }
        render()
    }

    private fun toggleSearch() {
        val imm = context.getSystemService(InputMethodManager::class.java)
        if (searchField.visibility == View.VISIBLE) {
            searchField.setText("")
            searchField.visibility = View.GONE
            weather.visibility = if (weatherOn()) View.VISIBLE else View.GONE
            imm.hideSoftInputFromWindow(searchField.windowToken, 0)
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(closeSearchOnBack)
        } else {
            searchField.visibility = View.VISIBLE
            weather.visibility = View.GONE // the keyboard needs the room
            searchField.requestFocus()
            imm.showSoftInput(searchField, 0)
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT + 1, closeSearchOnBack)
        }
    }

    // ---- own dark menus that match the gallery instead of Android's white popup ----

    /** A dark rounded card near [anchor] (above it if there is room, else below), fading and growing in. */
    private fun darkCard(anchor: View, fill: (LinearLayout, () -> Unit) -> Unit): android.widget.PopupWindow {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(8), px(6), px(6))
            background = GradientDrawable().apply {
                setColor(0xFF1C1C20.toInt())
                cornerRadius = 20 * dp
                setStroke(px(1), 0xFF2C2C32.toInt())
            }
            elevation = 12 * dp
            clipToOutline = true
        }
        val popup = android.widget.PopupWindow(card, px(272), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            animationStyle = 0
            elevation = 12 * dp
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        }
        fill(card) { popup.dismiss() }
        card.measure(View.MeasureSpec.makeMeasureSpec(px(272), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val spot = IntArray(2)
        anchor.getLocationOnScreen(spot)
        val screenW = rootView.width
        val x = (spot[0] + anchor.width / 2 - px(136)).coerceIn(px(8), (screenW - px(272) - px(8)).coerceAtLeast(px(8)))
        val above = spot[1] - card.measuredHeight - px(8)
        val y = if (above > px(40)) above else spot[1] + anchor.height + px(8)
        card.alpha = 0f
        card.scaleX = 0.92f; card.scaleY = 0.92f
        card.pivotX = (spot[0] + anchor.width / 2f - x)
        card.pivotY = if (above > px(40)) card.measuredHeight.toFloat() else 0f
        popup.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        return popup
    }

    /** One tappable text row of a dark card. */
    private fun cardRow(text: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(px(14), px(12), px(14), px(12))
        background = ripple()
        setOnClickListener { onClick() }
    }

    private fun ripple() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
        GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = 12 * dp })

    private fun menu(anchor: View) {
        darkCard(anchor) { card, dismiss ->
            card.addView(cardRow(resources.getString(R.string.menu_home_settings)) {
                dismiss()
                activity.startActivity(Intent(context, SettingsActivity::class.java))
            })
        }
    }

    /** Press and hold: move the app to another category (saved), or open its app info. */
    private var menuPopup: android.widget.PopupWindow? = null
    // the menu only opens when the finger is lifted without dragging, so a drag never flashes it
    private var pendingMenu: Pair<View, Item>? = null

    private fun appMenu(anchor: View, item: Item) {
        val pkg = item.app.component.packageName
        menuPopup = darkCard(anchor) { card, dismiss ->
            // the app itself
            card.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(10), px(4), px(10), px(8))
                addView(ImageView(context).apply { setImageDrawable(item.icon) }, LinearLayout.LayoutParams(px(26), px(26)))
                addView(TextView(context).apply {
                    text = item.app.label
                    setTextColor(0xFFFFFFFF.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(px(12), 0, 0, 0)
                })
            })
            // "Move to": the eight categories as symbols, the current one marked
            card.addView(TextView(context).apply {
                text = resources.getString(R.string.gallery_move_to)
                setTextColor(0x99FFFFFF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(px(10), px(4), px(10), px(4))
            })
            Category.entries.chunked(4).forEach { row ->
                card.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    row.forEach { c ->
                        val current = c == item.category
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            setPadding(0, px(8), 0, px(6))
                            if (current) background = GradientDrawable().apply { setColor(0xFF2E2E36.toInt()); cornerRadius = 12 * dp }
                            else background = ripple()
                            alpha = if (current) 1f else 0.7f
                            addView(ImageView(context).apply { setImageResource(c.icon) }, LinearLayout.LayoutParams(px(22), px(22)))
                            addView(TextView(context).apply {
                                text = c.title
                                setTextColor(0xFFFFFFFF.toInt())
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                                maxLines = 1
                                gravity = Gravity.CENTER
                                setPadding(0, px(4), 0, 0)
                            })
                            setOnClickListener { dismiss(); if (!current) moveTo(item, c) }
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            leftMargin = px(2); rightMargin = px(2); bottomMargin = px(2)
                        })
                    }
                })
            }
            card.addView(View(context).apply { setBackgroundColor(0xFF2C2C32.toInt()) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)).apply { topMargin = px(6); bottomMargin = px(2) })
            card.addView(cardRow(resources.getString(R.string.gallery_app_info)) {
                dismiss()
                try {
                    activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
                } catch (e: Exception) { }
            })
        }
    }

    private fun moveTo(item: Item, c: Category) {
        val pkg = item.app.component.packageName
        // the automatic category needs no entry; every other choice is kept for this package
        choices.edit().apply { if (c == item.auto) remove(pkg) else putString(pkg, c.name) }.apply()
        items.filter { it.app.component.packageName == pkg }.forEach { it.category = c }
        filter()
    }

    /** Back closes the search first, while it is open. */
    private val closeSearchOnBack = android.window.OnBackInvokedCallback { toggleSearch() }

    private fun open(app: AppEntry) {
        try { activity.startActivity(app.launchIntent()) } catch (e: Exception) { }
    }

    // ---- open/close animation that follows the finger ----

    /** 0 = closed (home screen fully visible), 1 = open. */
    private var progress = 0f
    private var settle: android.animation.ValueAnimator? = null
    /** Finger travel for the full open/close movement. */
    private val travel get() = (height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) * 0.42f
    private var backRegistered = false

    val isShowing get() = visibility == View.VISIBLE

    private fun applyProgress(p: Float) {
        progress = p.coerceIn(0f, 1f)
        val e = android.view.animation.DecelerateInterpolator(1.4f).getInterpolation(progress)
        visibility = if (progress > 0f) View.VISIBLE else View.GONE
        shade.alpha = (255 * e).toInt()
        content.alpha = e
        content.translationY = (1f - e) * travel * 0.55f
        home.alpha = 1f - e
        home.translationY = -e * 24 * dp
        // white status bar icons over the dark gallery, dark ones over the home screen
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        activity.window.insetsController?.setSystemBarsAppearance(if (e > 0.5f) 0 else light, light)
    }

    /** Home screen: a finger started moving up. */
    fun beginDrag() {
        settle?.cancel()
        if (progress == 0f) { scroll.scrollTo(0, 0); refreshWeather() }
    }

    /** The weather card can be switched off in Home settings. */
    private fun weatherOn() = HomeSettings.isOn(context, HomeSettings.GALLERY_WEATHER)

    /** Shows the cached forecast and fetches a new one in the background if it is older than 30 minutes. */
    fun refreshWeather() {
        val on = weatherOn() && searchField.visibility != View.VISIBLE
        weather.visibility = if (on) View.VISIBLE else View.GONE
        if (!weatherOn()) return
        weather.update()
        if (weatherLoading || !Forecast.isStale(context)) return
        weatherLoading = true
        Thread {
            val ok = Forecast.fetch(context.applicationContext)
            post { weatherLoading = false; if (ok) weather.update() }
        }.start()
    }

    /** Finger moved [dy] px up since the drag began (from closed) */
    fun dragOpen(dy: Float) = applyProgress(dy / travel)

    /** Finger lifted: open or close depending on distance and speed (px/s, positive = upwards). */
    fun release(velocityUp: Float) {
        val open = when {
            velocityUp > 500 * dp -> true
            velocityUp < -500 * dp -> false
            else -> progress > 0.35f
        }
        animateTo(if (open) 1f else 0f, kotlin.math.abs(velocityUp))
    }

    fun close(animate: Boolean = true) {
        if (!isShowing) return
        if (searchField.visibility == View.VISIBLE) toggleSearch()
        if (animate) animateTo(0f, 0f) else { settle?.cancel(); applyProgress(0f); onClosed() }
    }

    private fun animateTo(target: Float, speed: Float) {
        settle?.cancel()
        val distance = kotlin.math.abs(target - progress)
        // faster flicks settle faster; a full move takes at most 340 ms
        val ms = if (speed > 0f) (distance * travel / speed * 1000f * 1.6f).coerceIn(140f, 340f) else 300f * distance + 80f
        settle = android.animation.ValueAnimator.ofFloat(progress, target).apply {
            duration = ms.toLong()
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { applyProgress(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (cancelled) return
                    if (target == 1f) onOpened() else onClosed()
                }
            })
            start()
        }
    }

    private val closeOnBack = android.window.OnBackInvokedCallback { close() }

    private fun onOpened() {
        if (!backRegistered) {
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, closeOnBack)
            backRegistered = true
        }
    }

    private fun onClosed() {
        if (backRegistered) {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(closeOnBack)
            backRegistered = false
        }
        home.translationY = 0f
        if (query.isNotEmpty() || category != Category.CONTACTS) { searchField.setText(""); select(Category.CONTACTS) }
        load() // pick up apps installed or removed meanwhile, while the gallery is hidden
    }

    // ---- order inside a category: press, hold and drag ----

    // a function, not a property: it is first used while the panel is still being built (0.47 crash)
    private fun orders() = context.getSharedPreferences("gallery_order", android.content.Context.MODE_PRIVATE)

    private fun orderOf(c: Category): Map<String, Int> =
        orders().getString(c.name, null)?.split('|')?.withIndex()?.associate { (i, p) -> p to i } ?: emptyMap()

    private fun saveOrder(c: Category) {
        orders().edit().putString(c.name, shown.joinToString("|") { it.app.component.packageName }).apply()
    }

    private var armedItem: Item? = null
    private var dragItem: Item? = null
    private var floating: ImageView? = null

    /** After a long press the finger may move on: then the app is dragged instead of using the menu. */
    private fun armDrag(item: Item) {
        if (query.isEmpty()) armedItem = item
    }

    private fun startDrag(item: Item, ev: MotionEvent) {
        menuPopup?.dismiss()
        dragItem = item
        val size = px(42)
        floating = ImageView(context).apply {
            setImageDrawable(item.icon?.constantState?.newDrawable()?.mutate() ?: item.icon)
            alpha = 0.95f
            scaleX = 1.15f; scaleY = 1.15f
            elevation = 8 * dp
        }
        addView(floating, LayoutParams(size, size))
        moveFloating(ev)
        performHapticFeedback(android.view.HapticFeedbackConstants.DRAG_START)
        render(keepScroll = true)
    }

    private fun moveFloating(ev: MotionEvent) {
        val f = floating ?: return
        val loc = IntArray(2).also { getLocationOnScreen(it) }
        f.x = ev.rawX - loc[0] - px(21)
        f.y = ev.rawY - loc[1] - px(42)
    }

    private fun dragMove(ev: MotionEvent) {
        val item = dragItem ?: return
        moveFloating(ev)
        // scroll the grid when the finger is near its top or bottom edge
        val sl = IntArray(2).also { scroll.getLocationOnScreen(it) }
        val edge = 36 * dp
        when {
            ev.rawY < sl[1] + edge && scroll.canScrollVertically(-1) -> scroll.scrollBy(0, -px(10))
            ev.rawY > sl[1] + scroll.height - edge && scroll.canScrollVertically(1) -> scroll.scrollBy(0, px(10))
        }
        val row0 = grid.getChildAt(0) ?: return
        val gl = IntArray(2).also { grid.getLocationOnScreen(it) }
        val col = ((ev.rawX - gl[0] - grid.paddingLeft) / ((grid.width - grid.paddingLeft - grid.paddingRight) / COLUMNS.toFloat()))
            .toInt().coerceIn(0, COLUMNS - 1)
        val row = ((ev.rawY - gl[1] - grid.paddingTop) / row0.height.toFloat()).toInt().coerceAtLeast(0)
        val target = (row * COLUMNS + col).coerceIn(0, shown.size - 1)
        val from = shown.indexOf(item)
        if (from >= 0 && target != from) {
            shown = shown.toMutableList().apply { removeAt(from); add(target, item) }
            performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
            render(keepScroll = true)
        }
    }

    private fun endDrag() {
        floating?.let { removeView(it) }
        floating = null
        dragItem = null
        armedItem = null
        saveOrder(category)
        render(keepScroll = true)
    }

    // ---- touches inside the gallery: swipe down at the top of the grid closes it, following the finger;
    //      a sideways swipe changes the category ----
    private var downX = 0f
    private var downY = 0f
    private var closing = false
    private val meter = FlingMeter()
    private var scrubbing = false
    private val spot = IntArray(2)

    private fun onBar(ev: MotionEvent): Boolean {
        val bar = tabs.firstOrNull()?.second?.parent as? View ?: return false
        bar.getLocationOnScreen(spot)
        return ev.rawY >= spot[1] && ev.rawY <= spot[1] + bar.height
    }

    /** The category whose symbol column lies under the finger; past either end, the first or last one. */
    private fun tabAt(x: Float): Category? {
        if (tabs.isEmpty()) return null
        tabs.forEach { (c, v) ->
            v.getLocationOnScreen(spot)
            if (x >= spot[0] && x < spot[0] + v.width) return c
        }
        tabs.first().second.getLocationOnScreen(spot)
        return if (x < spot[0]) tabs.first().first else tabs.last().first
    }

    private fun startsClose(ev: MotionEvent): Boolean {
        val dy = ev.rawY - downY
        return dy > 14 * dp && dy > 1.5f * abs(ev.rawX - downX) && !scroll.canScrollVertically(-1) && settle?.isRunning != true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = ev.rawX; downY = ev.rawY; closing = false
            meter.reset()
        }
        meter.add(ev)
        // dragging an app: the gallery keeps every touch until the finger is lifted
        if (dragItem != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> dragMove(ev)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
            }
            return true
        }
        val armed = armedItem
        if (armed != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(ev.rawX - downX, ev.rawY - downY) > 12 * dp) {
                    super.dispatchTouchEvent(MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL })
                    pendingMenu = null
                    startDrag(armed, ev)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    armedItem = null
                    pendingMenu?.let { (v, item) -> appMenu(v, item) }
                    pendingMenu = null
                }
                MotionEvent.ACTION_CANCEL -> { armedItem = null; pendingMenu = null }
            }
            if (ev.actionMasked != MotionEvent.ACTION_DOWN) return super.dispatchTouchEvent(ev)
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            armedItem = null
            scrubbing = onBar(ev)
        }
        // finger on the category bar: the symbol under it is chosen while it slides along
        if (scrubbing) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> tabAt(ev.rawX)?.let { c ->
                    if (c != category) {
                        select(c)
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> scrubbing = false
            }
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP && !closing) {
            val dx = ev.rawX - downX
            val dy = ev.rawY - downY
            if (abs(dx) > 90 * dp && abs(dx) > 2 * abs(dy) && query.isEmpty()) {
                val i = Category.entries.indexOf(category) + if (dx < 0) 1 else -1
                if (i in Category.entries.indices) select(Category.entries[i])
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        ev.actionMasked == MotionEvent.ACTION_MOVE && startsClose(ev).also { if (it) { closing = true; settle?.cancel() } }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!closing && startsClose(ev)) { closing = true; settle?.cancel() }
                if (closing) applyProgress(1f - (ev.rawY - downY - 14 * dp).coerceAtLeast(0f) / travel)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (closing) {
                release(-meter.velocity())
                closing = false
            }
        }
        return true
    }
}
