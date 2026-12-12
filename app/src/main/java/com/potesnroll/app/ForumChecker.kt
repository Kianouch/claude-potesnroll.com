package com.potesnroll.app

import android.content.Context
import android.webkit.CookieManager
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * Lit le forum SMF 2.1 avec les cookies de la WebView (donc la session de l'utilisateur)
 * et poste les notifications. Aucun serveur relais n'est nécessaire.
 *
 * - Compteurs : liens #alerts_menu_top et #pm_menu_top du menu utilisateur (thème Curve2).
 * - Détail des alertes : ?action=profile;area=alerts_popup (ne marque rien comme lu).
 * - Nouveaux messages (option) : flux Atom ?action=.xml;type=atom;sa=recent.
 */
class ForumChecker(private val ctx: Context) {

    data class Report(val loggedIn: Boolean, val user: String?, val alerts: Int, val pms: Int, val notified: Int)
    data class Alert(val id: String, val text: String, val url: String)
    data class Post(val id: String, val title: String, val author: String?, val url: String)

    private fun get(url: String, xml: Boolean = false): Document {
        val conn = Jsoup.connect(url)
            .userAgent(Prefs.userAgent(ctx))
            .timeout(20_000)
            .followRedirects(true)
            .ignoreContentType(xml)
        CookieManager.getInstance().getCookie(Forum.INDEX)?.let { conn.header("Cookie", it) }
        if (xml) conn.parser(Parser.xmlParser())
        return conn.get()
    }

    private fun link(doc: Document, id: String, hrefPart: String): Element? =
        doc.getElementById(id) ?: doc.select("a[href]").firstOrNull { it.attr("href").contains(hrefPart) }

    private fun amount(el: Element?): Int =
        el?.selectFirst(".amt")?.text()?.trim()?.toIntOrNull() ?: 0

    fun check(): Report {
        if (CookieManager.getInstance().getCookie(Forum.INDEX).isNullOrBlank()) {
            return Report(false, null, 0, 0, 0)
        }
        val doc = get(Forum.INDEX)
        val alertsLink = link(doc, "alerts_menu_top", "area=showalerts")
            ?: return Report(false, null, 0, 0, 0) // invité : pas connecté

        val user = doc.getElementById("profile_menu_top")?.text()?.trim()?.ifEmpty { null }
        val alerts = amount(alertsLink)
        val pms = amount(link(doc, "pm_menu_top", "action=pm"))
        val uid = Regex("""[;?&]u=(\d+)""").find(alertsLink.attr("href"))?.groupValues?.get(1)

        Badge.set(ctx, alerts, pms)

        var notified = 0
        if (Prefs.notifAlerts(ctx)) notified += checkAlerts(alerts, uid)
        if (Prefs.notifPm(ctx)) notified += checkPms(pms)
        if (Prefs.notifPosts(ctx)) notified += checkPosts(user)
        return Report(true, user, alerts, pms, notified)
    }

    // ---------- Alertes ----------

    private fun checkAlerts(count: Int, uid: String?): Int {
        val lastCount = Prefs.int(ctx, "last_alert_count")
        Prefs.setInt(ctx, "last_alert_count", count)
        if (count == 0) {
            Prefs.setFlag(ctx, "alerts_baseline")
            return 0
        }

        val items = try {
            parseAlerts(get(Forum.INDEX + "?action=profile;area=alerts_popup" + (uid?.let { ";u=$it" } ?: "")))
        } catch (e: Exception) {
            emptyList()
        }

        // Détail illisible (thème différent ?) : on se contente du compteur
        if (items.isEmpty()) {
            if (count > lastCount) {
                Notifs.alertCount(ctx, count); return 1
            }
            return 0
        }

        val seen = Prefs.list(ctx, "seen_alerts")
        val fresh = items.filter { it.id !in seen }
        Prefs.putList(ctx, "seen_alerts", seen + fresh.map { it.id })

        if (!Prefs.flag(ctx, "alerts_baseline")) {
            // Premier passage : un seul résumé plutôt qu'une avalanche
            Prefs.setFlag(ctx, "alerts_baseline")
            Notifs.alertCount(ctx, count)
            return 1
        }
        fresh.take(8).forEach { Notifs.alert(ctx, it) }
        return fresh.size
    }

    private fun parseAlerts(doc: Document): List<Alert> {
        val unread = doc.select(".unread_notify")
        val elements: List<Element> = if (unread.isNotEmpty()) unread
        else doc.select("a[href]").filter { it.attr("href").contains("alert=") }

        return elements.mapNotNull { el ->
            val href = if (el.tagName() == "a") el.absUrl("href")
            else el.selectFirst("a[href]")?.absUrl("href") ?: ""
            var text = (el.selectFirst(".details") ?: el).text().trim()
            if (text.isEmpty()) return@mapNotNull null
            // « X a répondu à Y - Aujourd'hui à 10:32 » -> on retire l'heure
            if (text.contains(" - ")) text = text.substringBeforeLast(" - ").trim()
            val id = Regex("""alert=(\d+)""").find(href)?.groupValues?.get(1) ?: ("h" + text.hashCode())
            Alert(id, text, href.ifEmpty { Forum.INDEX + "?action=profile;area=showalerts" })
        }
    }

    // ---------- Messages privés ----------

    private fun checkPms(count: Int): Int {
        val last = Prefs.int(ctx, "last_pm_count")
        Prefs.setInt(ctx, "last_pm_count", count)
        if (count > last) {
            Notifs.pm(ctx, count); return 1
        }
        return 0
    }

    // ---------- Nouveaux messages (flux Atom) ----------

    private fun checkPosts(me: String?): Int {
        val feed = try {
            get(Forum.INDEX + "?action=.xml;type=atom;sa=recent;limit=15", xml = true)
        } catch (e: Exception) {
            return 0
        }
        val posts = feed.select("entry").mapNotNull { e ->
            val link = e.select("link").firstOrNull { it.attr("rel").isEmpty() || it.attr("rel") == "alternate" }
                ?.attr("href").orEmpty()
            val id = e.selectFirst("id")?.text()?.ifEmpty { null } ?: link.ifEmpty { return@mapNotNull null }
            Post(
                id = id,
                title = e.selectFirst("title")?.text()?.trim().orEmpty(),
                author = e.selectFirst("author > name")?.text()?.trim(),
                url = link.ifEmpty { Forum.INDEX + "?action=unread" }
            )
        }
        if (posts.isEmpty()) return 0

        val seen = Prefs.list(ctx, "seen_posts")
        val fresh = posts.filter { it.id !in seen }
        Prefs.putList(ctx, "seen_posts", seen + fresh.map { it.id })

        if (!Prefs.flag(ctx, "posts_baseline")) {
            Prefs.setFlag(ctx, "posts_baseline"); return 0
        }
        val others = fresh.filter { me == null || !it.author.equals(me, ignoreCase = true) }
        if (others.size > 5) {
            Notifs.newPostsSummary(ctx, others.size)
        } else {
            others.forEach { Notifs.newPost(ctx, it) }
        }
        return others.size
    }
}
