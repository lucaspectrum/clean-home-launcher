package app.fp6launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/** A launchable app on the phone. */
data class AppEntry(val label: String, val component: ComponentName) {
    fun launchIntent(): Intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
}

object Apps {
    /** All apps with a launcher icon, sorted by name, without the preview app itself. */
    fun all(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { AppEntry(it.loadLabel(pm).toString(), ComponentName(it.activityInfo.packageName, it.activityInfo.name)) }
            .sortedBy { it.label.lowercase() }
    }

    /** Icon as shown in the dock: from the chosen icon pack (e.g. Whicons), else the own white version. */
    fun dockIcon(context: Context, app: AppEntry, sizePx: Int): Drawable? =
        IconPack.icon(context, app.component) ?: whiteIcon(context, app, sizePx)

    fun icon(context: Context, app: AppEntry): Drawable? =
        try { context.packageManager.getActivityIcon(app.component) } catch (e: Exception) { null }

    /**
     * White one-colour version of an app icon:
     * 1. the themed-icon (monochrome) layer if the app has one, filled white;
     * 2. else the symbol is cut out of the coloured icon: the icon's background colour is measured on a ring
     *    near its edge, every pixel that differs clearly from it becomes white, the rest transparent
     *    (0.19: before, the whole icon was filled white and some apps became plain white circles);
     * 3. if that finds no symbol, the whole icon shape filled white, as before.
     */
    fun whiteIcon(context: Context, app: AppEntry, sizePx: Int, color: Int = Color.WHITE): Drawable? {
        val icon = icon(context, app) ?: return null
        val mono = (icon as? AdaptiveIconDrawable)?.monochrome
        if (mono != null) return BitmapDrawable(context.resources, filled(mono, true, sizePx, color))
        symbol(icon, sizePx, color)?.let { return BitmapDrawable(context.resources, it) }
        val layer = (icon as? AdaptiveIconDrawable)?.foreground ?: icon
        return BitmapDrawable(context.resources, filled(layer, icon is AdaptiveIconDrawable, sizePx, color))
    }

    private fun filled(layer: Drawable, adaptiveLayer: Boolean, sizePx: Int, color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val d = layer.constantState?.newDrawable()?.mutate() ?: layer.mutate()
        if (adaptiveLayer) {
            // adaptive layers are 108 units with the visible part in the middle 72: draw them 1.5x larger
            val pad = sizePx / 4
            d.setBounds(-pad, -pad, sizePx + pad, sizePx + pad)
        } else {
            d.setBounds(0, 0, sizePx, sizePx)
        }
        d.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        d.draw(Canvas(bitmap))
        return bitmap
    }

    private fun symbol(icon: Drawable, sizePx: Int, color: Int): Bitmap? {
        val n = sizePx
        val src = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val d = icon.constantState?.newDrawable()?.mutate() ?: icon.mutate()
        d.setBounds(0, 0, n, n)
        d.draw(Canvas(src))
        val px = IntArray(n * n)
        src.getPixels(px, 0, n, 0, 0, n, n)

        // background colour: median of opaque pixels on a ring at 40 % of the size from the centre
        val c = n / 2f
        val rs = ArrayList<Int>(); val gs = ArrayList<Int>(); val bs = ArrayList<Int>()
        for (k in 0 until 72) {
            val a = k * Math.PI * 2 / 72
            val x = (c + kotlin.math.cos(a) * n * 0.40).toInt().coerceIn(0, n - 1)
            val y = (c + kotlin.math.sin(a) * n * 0.40).toInt().coerceIn(0, n - 1)
            val p = px[y * n + x]
            if (Color.alpha(p) > 200) { rs += Color.red(p); gs += Color.green(p); bs += Color.blue(p) }
        }
        if (rs.size < 36) return null // icon with a transparent surrounding: the plain shape works
        val br = rs.sorted()[rs.size / 2]; val bg = gs.sorted()[gs.size / 2]; val bb = bs.sorted()[bs.size / 2]

        val out = IntArray(n * n)
        var covered = 0.0; var opaque = 0.0
        for (i in px.indices) {
            val p = px[i]
            val alpha = Color.alpha(p) / 255.0
            if (alpha == 0.0) continue
            opaque += alpha
            val dr = Color.red(p) - br; val dg = Color.green(p) - bg; val db = Color.blue(p) - bb
            val dist = kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
            val t = ((dist - 40) / 70).coerceIn(0.0, 1.0)   // soft edge between 40 and 110
            val a = t * t * (3 - 2 * t) * alpha
            covered += a
            out[i] = Color.argb((a * Color.alpha(color)).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        }
        if (opaque == 0.0 || covered / opaque < 0.03) return null // no symbol found
        val result = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, n, 0, 0, n, n)
        return result
    }
}
