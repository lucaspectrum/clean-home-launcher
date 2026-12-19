package app.fp6launcher

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Web search engines for the search page. Only engines with a known search address are offered,
 * so every one works with a plain browser; no random app can be picked. If the engine's own app is
 * installed, its icon is shown. App packages are the apps' usual package names, only used for the icon.
 */
object SearchEngines {
    class Engine(val id: String, val name: String, val url: String, val pkg: String?)

    val all = listOf(
        Engine("google", "Google", "https://www.google.com/search?q=", "com.google.android.googlequicksearchbox"),
        Engine("perplexity", "Perplexity", "https://www.perplexity.ai/search?q=", "ai.perplexity.app.android"),
        Engine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=", "com.duckduckgo.mobile.android"),
        Engine("bing", "Bing", "https://www.bing.com/search?q=", "com.microsoft.bing"),
        Engine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=", "com.ecosia.android"),
        Engine("brave", "Brave Search", "https://search.brave.com/search?q=", "com.brave.browser"),
        Engine("startpage", "Startpage", "https://www.startpage.com/do/search?q=", null),
        Engine("chatgpt", "ChatGPT", "https://chatgpt.com/?q=", "com.openai.chatgpt"),
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id }

    /** The engine's app is installed (for the icon and the hint in the settings). */
    fun hasApp(context: Context, e: Engine) =
        e.pkg != null && context.packageManager.getLaunchIntentForPackage(e.pkg) != null

    fun intent(e: Engine, q: String) = Intent(Intent.ACTION_VIEW, Uri.parse(e.url + Uri.encode(q)))

    /** First engine, Google unless changed. */
    fun first(context: Context) = byId(HomeSettings.prefs(context).getString("engine1", null)) ?: all[0]

    /** Second engine for swiping; Perplexity unless changed; null = none, no swiping. */
    fun second(context: Context): Engine? {
        val id = HomeSettings.prefs(context).getString("engine2", "perplexity")
        return byId(id)?.takeIf { it.id != first(context).id }
    }

    fun set(context: Context, slot: Int, id: String?) {
        HomeSettings.prefs(context).edit().putString(if (slot == 1) "engine1" else "engine2", id ?: "none").apply()
    }
}
