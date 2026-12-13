package com.potesnroll.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import androidx.core.app.RemoteInput
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Connection
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Reçoit le texte tapé dans la notification et lance l'envoi en arrière-plan. */
class ReplyReceiver : BroadcastReceiver() {
    companion object {
        const val KEY_TEXT = "reply_text"
        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_FORM_URL = "form_url"
        const val EXTRA_RECIPIENT = "recipient"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_TEXT)?.toString()?.trim()
        if (text.isNullOrEmpty()) return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 0)
        val formUrl = intent.getStringExtra(EXTRA_FORM_URL) ?: return
        // Android attend une mise à jour de la notification après une réponse
        Notifs.replySending(ctx, notifId)
        val req = OneTimeWorkRequestBuilder<ReplyWorker>()
            .setInputData(
                workDataOf(
                    "text" to text, "form" to formUrl, "notif" to notifId,
                    "to" to intent.getStringExtra(EXTRA_RECIPIENT)
                )
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueue(req)
    }
}

class ReplyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val text = inputData.getString("text") ?: return@withContext Result.success()
        val form = inputData.getString("form") ?: return@withContext Result.success()
        val notif = inputData.getInt("notif", 0)
        val res = try {
            ForumPoster(ctx).send(form, text, inputData.getString("to"))
        } catch (e: Exception) {
            ForumPoster.Outcome(false, "Erreur réseau (${e.javaClass.simpleName}). Touche pour répondre dans l'appli.", form)
        }
        Notifs.replyResult(ctx, notif, res.ok, res.message, res.url)
        Result.success()
    }
}

/**
 * Poste un message via le formulaire SMF normal (même chemin qu'un navigateur) :
 * on lit le formulaire #postmodify avec la session de l'appli, on y met le texte, on le soumet.
 */
class ForumPoster(private val ctx: Context) {
    data class Outcome(val ok: Boolean, val message: String, val url: String)

    private fun base(url: String): Connection {
        val c = Jsoup.connect(url).userAgent(Prefs.userAgent(ctx)).timeout(30_000)
        CookieManager.getInstance().getCookie(Forum.INDEX)?.let { c.header("Cookie", it) }
        return c
    }

    fun send(formUrl: String, text: String, recipientName: String?): Outcome {
        val page = base(formUrl).get()
        val form = page.getElementById("postmodify")
            ?: return Outcome(
                false,
                if (page.getElementById("alerts_menu_top") == null) "Tu n'es pas connecté dans l'appli."
                else "Impossible de répondre ici (sujet verrouillé ?). Touche pour ouvrir.",
                formUrl
            )
        val action = form.absUrl("action").ifEmpty { return Outcome(false, "Formulaire SMF illisible.", formUrl) }

        val data = collect(form)
        data.removeAll { it.first == "message" }
        data += "message" to text
        // MP : si les destinataires ne sont posés que par JavaScript, on donne le pseudo
        val isPm = action.contains("sa=send2")
        if (isPm && data.none { it.first.startsWith("recipient_to") } && !recipientName.isNullOrBlank()) {
            data.removeAll { it.first == "to" }
            data += "to" to "\"$recipientName\""
        }

        val conn = base(action)
            .method(Connection.Method.POST)
            .header("Referer", formUrl)
            .followRedirects(true)
            .ignoreHttpErrors(true)
        data.forEach { (k, v) -> conn.data(k, v) }
        val res = conn.execute()
        val doc = res.parse()
        val finalUrl = res.url().toString()

        val error = visibleError(doc)
        val stillOnForm = finalUrl.contains("action=post2") || finalUrl.contains("sa=send2")
        return if (error == null && !stillOnForm) {
            Outcome(true, if (isPm) "Message privé envoyé." else "Ta réponse est en ligne.", finalUrl)
        } else {
            Outcome(false, (error ?: "SMF a refusé le message.") + " Touche pour ouvrir.", formUrl)
        }
    }

    /** Marque une alerte comme lue (même lien que le bouton du forum, avec le jeton de session). */
    fun markAlertRead(alertId: String): Boolean {
        val html = base(Forum.INDEX).execute().body()
        val sid = Regex("smf_session_id\\s*=\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: return false
        val svar = Regex("smf_session_var\\s*=\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: return false
        val res = base(Forum.INDEX + "?action=profile;area=showalerts;do=read;aid=$alertId;$svar=$sid")
            .ignoreHttpErrors(true).execute()
        return res.statusCode() < 400
    }

    /** Champs du formulaire, comme un navigateur les enverrait (sans les boutons Aperçu/Brouillon). */
    private fun collect(form: Element): MutableList<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (el in form.select("input[name], textarea[name], select[name]")) {
            val name = el.attr("name")
            when (el.tagName()) {
                "input" -> {
                    val type = el.attr("type").lowercase()
                    if (type in setOf("submit", "button", "image", "reset", "file")) continue
                    if ((type == "checkbox" || type == "radio") && !el.hasAttr("checked")) continue
                    if (el.hasAttr("disabled")) continue
                    out += name to el.`val`()
                }
                "textarea" -> out += name to el.wholeText()
                "select" -> {
                    val opt = el.selectFirst("option[selected]") ?: el.selectFirst("option")
                    if (opt != null) out += name to opt.`val`()
                }
            }
        }
        return out
    }

    private fun visibleError(doc: Document): String? {
        for (el in doc.select("#errors, .errorbox, #post_error")) {
            val style = el.attr("style").replace(" ", "").lowercase()
            if (style.contains("display:none")) continue
            val t = el.text().trim()
            if (t.isNotEmpty()) return t.take(160)
        }
        return null
    }
}

/** Bouton « Marquer comme lu » d'une notification d'alerte. */
class MarkReadReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ALERT = "alert_id"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val alert = intent.getStringExtra(EXTRA_ALERT) ?: return
        Notifs.cancel(ctx, intent.getIntExtra(ReplyReceiver.EXTRA_NOTIF_ID, 0))
        Badge.bump(ctx, alerts = -1)
        val req = OneTimeWorkRequestBuilder<MarkReadWorker>()
            .setInputData(workDataOf("alert" to alert))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueue(req)
    }
}

class MarkReadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val alert = inputData.getString("alert") ?: return@withContext Result.success()
        try {
            ForumPoster(applicationContext).markAlertRead(alert)
        } catch (_: Exception) {
        }
        Result.success()
    }
}
