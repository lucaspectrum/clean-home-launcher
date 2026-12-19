package app.fp6launcher

import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.PopupWindow

/**
 * The home screen's long-press menu with its own opening and closing animation. Opening: the card grows out of the finger's point and fades in,
 * its rows follow one after another. Closing (a row, a tap outside or Back): it shrinks back towards that point
 * and fades out, then the window goes.
 */
class MenuPopup(private val content: View) :
    PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true) {

    private var closing = false

    init {
        animationStyle = 0 // no system animation; the card animates itself
    }

    /** Shows the menu and plays the opening; [pivotX]/[pivotY]: the finger's point inside the card. */
    fun open(anchor: View, left: Int, top: Int, pivotX: Float, pivotY: Float) {
        content.pivotX = pivotX
        content.pivotY = pivotY
        content.alpha = 0f
        content.scaleX = 0.82f
        content.scaleY = 0.82f
        showAtLocation(anchor, android.view.Gravity.NO_GRAVITY, left, top)
        content.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        val rows = (content as? ViewGroup) ?: return
        val dy = 10 * content.resources.displayMetrics.density
        for (i in 0 until rows.childCount) {
            val row = rows.getChildAt(i)
            row.alpha = 0f
            row.translationY = -dy
            row.animate().alpha(1f).translationY(0f).setStartDelay(60L + 40L * i).setDuration(220)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    override fun dismiss() {
        if (closing || !isShowing) return
        closing = true
        content.animate().cancel()
        content.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setStartDelay(0).setDuration(150)
            .setInterpolator(AccelerateInterpolator(1.4f))
            .withEndAction { close() }
            .start()
    }

    private fun close() = super.dismiss()
}
