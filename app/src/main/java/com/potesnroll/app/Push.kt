package com.potesnroll.app

import android.content.Context
import android.webkit.CookieManager
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

/**
 * Push instantané via Firebase Cloud Messaging.
 * L'appli envoie son jeton FCM à SuperNAS (pnr-push/register.php), qui le rattache
 * au membre SMF connecté. Le service pnr-push envoie ensuite alertes et MP en direct.
 */
object Push {
    private const val REGISTER_URL = Forum.BASE + "pnr-push/register.php"
    private const val DAY = 24 * 60 * 60 * 1000L

    /** Push opérationnel : enregistré avec succès il y a moins de 2 jours. */
    fun active(ctx: Context): Boolean =
        available(ctx) && Prefs.string(ctx, "push_last_result") == "ok" &&
            System.currentTimeMillis() - Prefs.long(ctx, "push_ok") < 2 * DAY

    fun available(ctx: Context): Boolean =
        BuildConfig.PUSH_ENABLED && try {
            FirebaseApp.getApps(ctx).isNotEmpty()
        } catch (_: Throwable) {
            false
        }

    /** Récupère le jeton et l'enregistre (au plus toutes les 10 min, sauf si forcé). */
    fun refresh(ctx: Context, force: Boolean = false) {
        if (!available(ctx)) return
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        if (!force && now - Prefs.long(app, "push_attempt") < 10 * 60 * 1000L) return
        Prefs.setLong(app, "push_attempt", now)
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                thread { register(app, token, force) }
            }
        } catch (_: Exception) {
        }
    }

    fun onNewToken(ctx: Context, token: String) {
        thread { register(ctx.applicationContext, token, true) }
    }

    private fun register(ctx: Context, token: String, force: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!force && token == Prefs.string(ctx, "push_token") && now - Prefs.long(ctx, "push_ok") < DAY) {
            return true
        }
        val cookie = CookieManager.getInstance().getCookie(Forum.INDEX)
        if (cookie.isNullOrBlank()) {
            Prefs.setString(ctx, "push_last_result", "pas connecté au forum")
            return false
        }
        return try {
            val c = (URL(REGISTER_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("Cookie", cookie)
                setRequestProperty("User-Agent", Prefs.userAgent(ctx))
                setRequestProperty("X-PnR-App", "1")
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            c.outputStream.use { it.write(("token=" + URLEncoder.encode(token, "UTF-8")).toByteArray()) }
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            c.disconnect()
            val ok = code == 200 && body.contains("\"ok\":true")
            val wasActive = active(ctx)
            if (ok) {
                Prefs.setString(ctx, "push_token", token)
                Prefs.setLong(ctx, "push_ok", now)
                Prefs.setString(ctx, "push_last_result", "ok")
                if (!wasActive) ForumWorker.schedule(ctx)
            } else {
                Prefs.setString(
                    ctx, "push_last_result",
                    when {
                        body.contains("guest") -> "pas connecté au forum"
                        code == 404 -> "serveur push pas encore installé"
                        else -> "erreur HTTP $code"
                    }
                )
            }
            if (!ok && wasActive) ForumWorker.schedule(ctx)
            ok
        } catch (e: Exception) {
            Prefs.setString(ctx, "push_last_result", "réseau : ${e.javaClass.simpleName}")
            false
        }
    }

    fun status(ctx: Context): String {
        if (!BuildConfig.PUSH_ENABLED) return "non configuré dans cette version (vérification périodique)"
        if (!available(ctx)) return "Firebase indisponible sur ce téléphone"
        val ok = Prefs.long(ctx, "push_ok")
        val last = Prefs.string(ctx, "push_last_result")
        return if (ok > 0 && last == "ok") {
            "actif ✓ (enregistré le " +
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ok)) + ")"
        } else {
            "en attente : ${last ?: "pas encore enregistré"} (appuie pour réessayer)"
        }
    }
}
