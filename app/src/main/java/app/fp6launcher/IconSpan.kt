package app.fp6launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.style.ReplacementSpan

/**
 * A symbol inside a line of text, centred on the text, that does not make the line taller:
 * an ImageSpan raises the line to the symbol's height, which left a gap above the sunrise line.
 */
class IconSpan(private val icon: Drawable) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
        icon.bounds.width() // font metrics left alone: the line keeps the text's height

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val m = paint.fontMetrics
        val centre = y + (m.ascent + m.descent) / 2f // middle of the letters
        canvas.save()
        canvas.translate(x, centre - icon.bounds.height() / 2f)
        icon.draw(canvas)
        canvas.restore()
    }
}
