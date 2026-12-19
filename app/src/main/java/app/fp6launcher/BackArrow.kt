package app.fp6launcher

import android.app.Activity
import android.util.TypedValue
import android.widget.ImageView
import android.widget.LinearLayout

/** Back arrow at the top left of the own settings pages; closes the page. */
fun backArrow(activity: Activity): ImageView {
    val dp = activity.resources.displayMetrics.density
    return ImageView(activity).apply {
        setImageResource(R.drawable.ic_arrow_back)
        contentDescription = activity.getString(R.string.back)
        val tv = TypedValue()
        activity.theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)
        setColorFilter(activity.getColorStateList(tv.resourceId).defaultColor)
        scaleType = ImageView.ScaleType.CENTER
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        setBackgroundResource(tv.resourceId)
        setOnClickListener { activity.finish() }
        layoutParams = LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt())
    }
}
