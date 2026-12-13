package com.potesnroll.app

import android.content.Context
import android.webkit.WebSettings
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

/** Adresses du forum SMF (l'adresse de base vient de forum.properties). */
object Forum {
    const val BASE = BuildConfig.FORUM_URL
    const val INDEX = BASE + "index.php"
    const val UNREAD = "$INDEX?action=unread"
    const val REPLIES = "$INDEX?action=unreadreplies"
    const val ALERTS = "$INDEX?action=profile;area=showalerts"
    const val PM = "$INDEX?action=pm"
    const val PROFILE = "$INDEX?action=profile"
    const val LOGIN = "$INDEX?action=login"
    const val SEARCH = "$INDEX?action=search"
    const val CHANGELOG = "https://github.com/" + BuildConfig.GITHUB_REPO + "/blob/main/CHANGELOG.md"

    fun url(path: String): String = if (path.startsWith("http")) path else BASE + path.trimStart('/')

    /** Domaines du forum (forum.properties : forum_url et extra_hosts). */
    val HOSTS: Set<String> = BuildConfig.FORUM_HOSTS.split(',').map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }.toSet()

    fun isForumHost(host: String?): Boolean = host?.lowercase() in HOSTS
}

/** Réglages de l'appli (écran Réglages + état interne des notifications). */
object Prefs {
    private fun sp(c: Context) = PreferenceManager.getDefaultSharedPreferences(c)

    fun theme(c: Context): String = sp(c).getString("theme", "auto") ?: "auto"
    fun setTheme(c: Context, v: String) = sp(c).edit().putString("theme", v).apply()
    fun textZoom(c: Context): Int = sp(c).getString("text_zoom", "100")?.toIntOrNull() ?: 100
    fun pullToRefresh(c: Context): Boolean = sp(c).getBoolean("pull_to_refresh", true)
    fun startPage(c: Context): String = sp(c).getString("start_page", "index.php") ?: "index.php"

    fun notifEnabled(c: Context): Boolean = sp(c).getBoolean("notif_enabled", true)
    fun notifAlerts(c: Context): Boolean = sp(c).getBoolean("notif_alerts", true)
    fun notifPm(c: Context): Boolean = sp(c).getBoolean("notif_pm", true)
    fun notifPosts(c: Context): Boolean = sp(c).getBoolean("notif_posts", false)
    fun intervalMinutes(c: Context): Int = sp(c).getString("notif_interval", "15")?.toIntOrNull() ?: 15

    /** Même User-Agent que la WebView, pour ne pas casser la session SMF. */
    fun userAgent(c: Context): String =
        sp(c).getString("ua", null) ?: (WebSettings.getDefaultUserAgent(c) + " " + BuildConfig.UA_TAG)
    fun setUserAgent(c: Context, ua: String) = sp(c).edit().putString("ua", ua).apply()

    fun list(c: Context, key: String): List<String> =
        (sp(c).getString(key, "") ?: "").split('\n').filter { it.isNotEmpty() }
    fun putList(c: Context, key: String, values: List<String>) =
        sp(c).edit().putString(key, values.takeLast(300).joinToString("\n")).apply()

    fun string(c: Context, key: String): String? = sp(c).getString(key, null)
    fun setString(c: Context, key: String, v: String) = sp(c).edit().putString(key, v).apply()
    fun long(c: Context, key: String): Long = sp(c).getLong(key, 0L)
    fun setLong(c: Context, key: String, v: Long) = sp(c).edit().putLong(key, v).apply()

    fun bool(c: Context, key: String, def: Boolean): Boolean = sp(c).getBoolean(key, def)
    fun setBool(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean(key, v).apply()

    fun flag(c: Context, key: String): Boolean = sp(c).getBoolean(key, false)
    fun setFlag(c: Context, key: String) = sp(c).edit().putBoolean(key, true).apply()
    fun int(c: Context, key: String): Int = sp(c).getInt(key, 0)
    fun setInt(c: Context, key: String, v: Int) = sp(c).edit().putInt(key, v).apply()
}

object ThemeHelper {
    fun apply(value: String) {
        AppCompatDelegate.setDefaultNightMode(
            when (value) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
