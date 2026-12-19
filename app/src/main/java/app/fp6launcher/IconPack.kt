package app.fp6launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Support for icon packs the user installs, e.g. Whicons.
 * Icon packs follow a common convention: they answer the intent "org.adw.launcher.THEMES" and ship an
 * "appfilter.xml" that maps app components to drawable names. Nothing is copied into this app; the icons
 * are read from the installed pack at runtime.
 */
object IconPack {
    private val themeIntents = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME")

    data class Pack(val packageName: String, val label: String)

    fun installed(context: Context): List<Pack> {
        val pm = context.packageManager
        return themeIntents.flatMap { pm.queryIntentActivities(Intent(it), 0) }
            .map { it.activityInfo.packageName }
            .distinct()
            .map { Pack(it, try { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() } catch (e: Exception) { it }) }
            .sortedBy { it.label.lowercase() }
    }

    private var loadedPack: String? = null
    private var map: Map<String, String> = emptyMap()
    private var res: Resources? = null

    private fun load(context: Context, pack: String) {
        if (loadedPack == pack) return
        loadedPack = pack
        map = emptyMap()
        res = null
        try {
            val r = context.packageManager.getResourcesForApplication(pack)
            res = r
            val parser: XmlPullParser = r.getIdentifier("appfilter", "xml", pack).takeIf { it != 0 }
                ?.let { r.getXml(it) }
                ?: XmlPullParserFactory.newInstance().newPullParser().apply {
                    setInput(r.assets.open("appfilter.xml"), "UTF-8")
                }
            val m = HashMap<String, String>()
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    // "ComponentInfo{package/class}"
                    if (comp != null && drawable != null && comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                        ComponentName.unflattenFromString(comp.substring(14, comp.length - 1))
                            ?.let { m[it.flattenToString()] = drawable }
                    }
                }
                parser.next()
            }
            map = m
        } catch (e: Exception) {
            map = emptyMap()
        }
    }

    /** The pack's icon for this app, or null if no pack is chosen or the pack has none for it. */
    fun icon(context: Context, component: ComponentName): Drawable? {
        val pack = HomeSettings.iconPack(context) ?: return null
        load(context, pack)
        val name = map[component.flattenToString()]
            ?: map.entries.firstOrNull { it.key.startsWith(component.packageName + "/") }?.value
            ?: return null
        val r = res ?: return null
        val id = r.getIdentifier(name, "drawable", pack)
        if (id == 0) return null
        return try { r.getDrawable(id, null) } catch (e: Exception) { null }
    }
}
