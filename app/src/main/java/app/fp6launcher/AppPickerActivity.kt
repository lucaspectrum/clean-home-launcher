package app.fp6launcher

import android.app.Activity
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/**
 * "Apps in the dock": on top a preview of the dock in its real look, where an app is
 * moved by press-and-hold and drag; below all apps, tick up to 6. New apps are added at the end.
 */
class AppPickerActivity : Activity() {
    private val max = 6
    private lateinit var apps: List<AppEntry>
    /** apps matching the search field */
    private var shown: List<AppEntry> = emptyList()
    private val chosen = mutableListOf<String>()
    private lateinit var preview: DockPreview
    private lateinit var adapter: BaseAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        apps = Apps.all(this)
        shown = apps
        chosen += HomeSettings.rowApps(this).map { it.component.flattenToString() }
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        preview = DockPreview(this)
        preview.onOrderChanged = { order ->
            chosen.clear(); chosen += order.map { it.component.flattenToString() }
            save()
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), px(8))
            // back arrow and own large title as on the Home settings page, with the count
            addView(backArrow(this@AppPickerActivity))
            addView(titleView.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
                // fixed colour: the list draws its (not clickable) header in the dimmed text colour otherwise
                val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                setTextColor(if (night) 0xFFECECEF.toInt() else 0xFF1C1C1E.toInt())
                setPadding(px(8), px(16), px(8), px(24))
            })
            addView(label(getString(R.string.dock_preview_title), dp))
            addView(preview)
            addView(TextView(context).apply {
                text = getString(R.string.dock_preview_hint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                alpha = 0.7f
                setPadding(px(4), px(8), 0, px(16))
            })
            addView(label(getString(R.string.dock_all_apps), dp))
            // search to find apps faster
            addView(android.widget.EditText(context).apply {
                hint = getString(R.string.dock_search_hint)
                setSingleLine()
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
                compoundDrawablePadding = px(12)
                val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (night) 0xFFA5A6AC.toInt() else 0xFF6B6C72.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (night) 0xFF2C2D32.toInt() else 0xFFE9E9EE.toInt())
                    cornerRadius = 28 * dp
                }
                setPadding(px(18), px(14), px(18), px(14))
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val q = s?.toString()?.trim()?.lowercase().orEmpty()
                        shown = if (q.isEmpty()) apps else apps.filter { it.label.lowercase().contains(q) }
                            .sortedBy { if (it.label.lowercase().startsWith(q)) 0 else 1 }
                        adapter.notifyDataSetChanged()
                    }
                })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(8)
            })
        }

        val list = ListView(this)
        list.addHeaderView(header, null, false)
        adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row = (convertView as? LinearLayout) ?: LinearLayout(this@AppPickerActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(20), 0, px(12), 0)
                    minimumHeight = px(60)
                    addView(ImageView(context), LinearLayout.LayoutParams(px(36), px(36)))
                    addView(TextView(context).apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                        setPadding(px(16), 0, 0, 0)
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(CheckBox(context).apply { isClickable = false; isFocusable = false })
                }
                val app = shown[position]
                (row.getChildAt(0) as ImageView).setImageDrawable(Apps.icon(this@AppPickerActivity, app))
                val index = chosen.indexOf(app.component.flattenToString())
                (row.getChildAt(1) as TextView).text = if (index >= 0) "${index + 1}.  ${app.label}" else app.label
                (row.getChildAt(2) as CheckBox).isChecked = index >= 0
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val app = shown.getOrNull(position - list.headerViewsCount) ?: return@setOnItemClickListener
            val key = app.component.flattenToString()
            if (chosen.contains(key)) chosen.remove(key)
            else if (chosen.size >= max) Toast.makeText(this, getString(R.string.picker_max, max), Toast.LENGTH_SHORT).show()
            else chosen.add(key)
            save()
        }
        refreshPreview()
        updateTitle()
        list.clipToPadding = false
        list.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
            // results stay visible above the keyboard while searching
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        setContentView(list)
    }

    private fun label(text: String, dp: Float) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(getColor(android.R.color.system_accent1_400))
        setPadding((4 * dp).toInt(), 0, 0, (8 * dp).toInt())
    }

    private fun save() {
        HomeSettings.setRowApps(this, chosen)
        updateTitle()
        refreshPreview()
        adapter.notifyDataSetChanged()
    }

    private fun refreshPreview() {
        preview.setApps(HomeSettings.rowApps(this))
    }

    private val titleView by lazy { TextView(this) }

    private fun updateTitle() {
        title = getString(R.string.picker_title, chosen.size, max)
        titleView.text = title
    }
}
