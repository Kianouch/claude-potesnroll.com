package com.potesnroll.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

/** Compteur de non-lus (alertes + MP), utilisé pour la pastille et le widget. */
object Badge {
    /** Prévenu à chaque changement (l'écran principal met à jour ses pastilles). */
    @Volatile
    var listener: (() -> Unit)? = null

    fun count(ctx: Context) = Prefs.int(ctx, "unread_alerts") + Prefs.int(ctx, "unread_pms")

    fun set(ctx: Context, alerts: Int, pms: Int) {
        Prefs.setInt(ctx, "unread_alerts", alerts.coerceAtLeast(0))
        Prefs.setInt(ctx, "unread_pms", pms.coerceAtLeast(0))
        PnrWidget.render(ctx)
        listener?.invoke()
    }

    fun bump(ctx: Context, alerts: Int = 0, pms: Int = 0) =
        set(ctx, Prefs.int(ctx, "unread_alerts") + alerts, Prefs.int(ctx, "unread_pms") + pms)
}

/** Widget d'écran d'accueil : compteurs + derniers messages du forum. */
class PnrWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        render(ctx)
        val app = ctx.applicationContext
        val pending = goAsync()
        thread {
            try {
                refreshPosts(app)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val ITEMS = intArrayOf(R.id.w_item1, R.id.w_item2, R.id.w_item3, R.id.w_item4, R.id.w_item5)

        fun hasWidgets(ctx: Context): Boolean =
            AppWidgetManager.getInstance(ctx)
                .getAppWidgetIds(ComponentName(ctx, PnrWidget::class.java)).isNotEmpty()

        private fun open(ctx: Context, url: String, code: Int): PendingIntent =
            PendingIntent.getActivity(
                ctx, 1000 + code,
                Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        /** Récupère les derniers messages (flux Atom SMF, avec la session de l'appli). */
        fun refreshPosts(ctx: Context) {
            val conn = Jsoup.connect(Forum.INDEX + "?action=.xml;type=atom;sa=recent;limit=5")
                .userAgent(Prefs.userAgent(ctx)).timeout(20_000)
                .ignoreContentType(true).parser(Parser.xmlParser())
            CookieManager.getInstance().getCookie(Forum.INDEX)?.let { conn.header("Cookie", it) }
            val feed = conn.get()
            val arr = JSONArray()
            for (e in feed.select("entry").take(5)) {
                val link = e.select("link").firstOrNull { it.attr("rel").isEmpty() || it.attr("rel") == "alternate" }
                    ?.attr("href").orEmpty()
                arr.put(
                    JSONObject()
                        .put("t", e.selectFirst("title")?.text()?.trim().orEmpty())
                        .put("a", e.selectFirst("author > name")?.text()?.trim().orEmpty())
                        .put("u", link)
                )
            }
            Prefs.setString(ctx, "widget_posts", arr.toString())
            Prefs.setLong(ctx, "widget_time", System.currentTimeMillis())
            render(ctx)
        }

        fun render(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, PnrWidget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(ctx.packageName, R.layout.widget_pnr)

            val alerts = Prefs.int(ctx, "unread_alerts")
            val pms = Prefs.int(ctx, "unread_pms")
            v.setTextViewText(R.id.w_alerts, alerts.toString())
            v.setTextViewText(R.id.w_pms, pms.toString())
            v.setOnClickPendingIntent(R.id.w_title, open(ctx, Forum.INDEX + "?action=unread", 0))
            v.setOnClickPendingIntent(R.id.w_alerts_box, open(ctx, Forum.INDEX + "?action=profile;area=showalerts", 1))
            v.setOnClickPendingIntent(R.id.w_pms_box, open(ctx, Forum.INDEX + "?action=pm", 2))

            val posts = try {
                JSONArray(Prefs.string(ctx, "widget_posts") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            for ((i, id) in ITEMS.withIndex()) {
                if (i < posts.length()) {
                    val p = posts.getJSONObject(i)
                    val author = p.optString("a")
                    v.setTextViewText(id, (if (author.isNotEmpty()) "$author · " else "") + p.optString("t"))
                    v.setViewVisibility(id, View.VISIBLE)
                    v.setOnClickPendingIntent(id, open(ctx, p.optString("u").ifEmpty { Forum.INDEX }, 10 + i))
                } else if (i == 0) {
                    v.setTextViewText(id, "Ouvre l'appli et connecte-toi pour voir les derniers messages")
                    v.setViewVisibility(id, View.VISIBLE)
                    v.setOnClickPendingIntent(id, open(ctx, Forum.INDEX, 10))
                } else {
                    v.setViewVisibility(id, View.GONE)
                }
            }
            val t = Prefs.long(ctx, "widget_time")
            v.setTextViewText(
                R.id.w_time,
                if (t > 0) "maj " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t)) else ""
            )
            mgr.updateAppWidget(ids, v)
        }
    }
}
