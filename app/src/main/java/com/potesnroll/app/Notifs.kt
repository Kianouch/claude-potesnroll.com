package com.potesnroll.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat

object Notifs {
    const val CH_ALERTS = "alerts"
    const val CH_PM = "pm"
    const val CH_POSTS = "posts"
    const val CH_INFO = "info"
    const val CH_UPDATES = "updates"

    private const val ID_PM = 2
    private const val ID_INFO = 1
    private const val ID_UPDATE = 6

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        listOf(
            NotificationChannel(CH_ALERTS, "Alertes du forum", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Réponses, citations, mentions, j'aime…" },
            NotificationChannel(CH_PM, "Messages privés", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_POSTS, "Nouveaux messages", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Tous les nouveaux messages postés sur le forum" },
            NotificationChannel(CH_UPDATES, "Mises à jour de l'appli", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_INFO, "Infos de l'appli", NotificationManager.IMPORTANCE_LOW),
        ).forEach { nm.createNotificationChannel(it) }
    }

    fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    private fun open(ctx: Context, url: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            ctx, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Action « Répondre » avec saisie directe dans la notification. */
    private fun replyAction(ctx: Context, notifId: Int, formUrl: String, recipient: String?): NotificationCompat.Action {
        val input = RemoteInput.Builder(ReplyReceiver.KEY_TEXT).setLabel("Ta réponse…").build()
        val intent = Intent(ctx, ReplyReceiver::class.java)
            .putExtra(ReplyReceiver.EXTRA_NOTIF_ID, notifId)
            .putExtra(ReplyReceiver.EXTRA_FORM_URL, formUrl)
            .putExtra(ReplyReceiver.EXTRA_RECIPIENT, recipient)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pi = PendingIntent.getBroadcast(ctx, notifId, intent, flags)
        return NotificationCompat.Action.Builder(R.drawable.ic_stat_forum, "Répondre", pi)
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun post(
        ctx: Context, id: Int, channel: String, title: String, text: String, url: String,
        actions: List<NotificationCompat.Action> = emptyList(),
        pending: PendingIntent? = null,
        autoDismissMs: Long = 0,
        silent: Boolean = false,
    ) {
        if (!canNotify(ctx)) return
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_forum)
            .setColor(ContextCompat.getColor(ctx, R.color.brand_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(silent)
            .setSilent(silent)
            .setContentIntent(pending ?: open(ctx, url, id))
        // Pastille sur l'icône : nombre de non-lus connus (alertes + MP)
        val unread = Badge.count(ctx)
        if (unread > 0 && channel != CH_INFO && channel != CH_UPDATES) b.setNumber(unread)
        if (autoDismissMs > 0) b.setTimeoutAfter(autoDismissMs)
        actions.forEach { b.addAction(it) }
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (_: SecurityException) {
        }
    }

    fun alertId(id: String) = ("a" + id).hashCode()
    fun pmId(id: String) = ("m" + id).hashCode()

    /** Alerte ; si on connaît le sujet, bouton « Répondre » dans le sujet. */
    fun alert(ctx: Context, a: ForumChecker.Alert, topic: String? = null) {
        val nid = alertId(a.id)
        val actions = if (!topic.isNullOrBlank() && topic.all { it.isDigit() }) {
            listOf(replyAction(ctx, nid, Forum.INDEX + "?action=post;topic=$topic.0", null))
        } else emptyList()
        post(ctx, nid, CH_ALERTS, "Potes'n'Roll", a.text, a.url, actions)
    }

    fun alertCount(ctx: Context, count: Int) = post(
        ctx, 3, CH_ALERTS, "Potes'n'Roll",
        if (count > 1) "Tu as $count alertes non lues" else "Tu as une alerte non lue",
        Forum.INDEX + "?action=profile;area=showalerts"
    )

    fun pm(ctx: Context, count: Int) = post(
        ctx, ID_PM, CH_PM, "Potes'n'Roll",
        if (count > 1) "$count messages privés non lus" else "Nouveau message privé",
        Forum.INDEX + "?action=pm"
    )

    fun newPost(ctx: Context, p: ForumChecker.Post) = post(
        ctx, ("p" + p.id).hashCode(), CH_POSTS,
        p.author ?: "Nouveau message", p.title, p.url
    )

    fun newPostsSummary(ctx: Context, count: Int) = post(
        ctx, 4, CH_POSTS, "Potes'n'Roll", "$count nouveaux messages sur le forum",
        Forum.INDEX + "?action=unread"
    )

    /** MP reçu en push ; bouton « Répondre » si on connaît l'expéditeur. */
    fun pushPm(
        ctx: Context, id: String, title: String?, text: String, url: String,
        fromId: String? = null, fromName: String? = null,
    ) {
        val nid = pmId(id)
        val actions = if (!fromId.isNullOrBlank() && id.all { it.isDigit() }) {
            listOf(
                replyAction(
                    ctx, nid,
                    Forum.INDEX + "?action=pm;sa=send;f=inbox;pmsg=$id;u=$fromId", fromName
                )
            )
        } else emptyList()
        post(ctx, nid, CH_PM, title ?: "Nouveau message privé", text, url, actions)
    }

    /** Résultat d'une réponse envoyée depuis une notification. */
    fun replyResult(ctx: Context, notifId: Int, ok: Boolean, message: String, url: String) = post(
        ctx, notifId, if (ok) CH_INFO else CH_ALERTS,
        if (ok) "Réponse envoyée ✓" else "Réponse non envoyée",
        message, url, silent = ok, autoDismissMs = if (ok) 5000 else 0
    )

    fun replySending(ctx: Context, notifId: Int) = post(
        ctx, notifId, CH_INFO, "Potes'n'Roll", "Envoi de ta réponse…", Forum.INDEX, silent = true
    )

    fun update(ctx: Context, version: String) {
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(MainActivity.ACTION_UPDATE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            ctx, ID_UPDATE, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        post(
            ctx, ID_UPDATE, CH_UPDATES, "Potes'n'Roll $version disponible",
            "Touche pour voir les nouveautés et installer la mise à jour.", Forum.INDEX, pending = pi
        )
    }

    fun pushTest(ctx: Context, text: String?) = post(
        ctx, 5, CH_INFO, "Push Potes'n'Roll", text ?: "Le push instantané fonctionne !", Forum.INDEX
    )

    fun test(ctx: Context, r: ForumChecker.Report) {
        val text = if (!r.loggedIn) {
            "Tu n'es pas connecté au forum dans l'appli. Connecte-toi en cochant « Rester connecté », puis relance le test."
        } else {
            "Connecté en tant que ${r.user ?: "?"} : ${r.alerts} alerte(s), ${r.pms} MP non lu(s). " +
                "Push : ${Push.status(ctx)}. " +
                if (r.notified > 0) "${r.notified} nouvelle(s) notification(s)." else "Rien de neuf, tout fonctionne."
        }
        post(ctx, ID_INFO, CH_INFO, "Test des notifications", text, Forum.INDEX)
    }

    fun testError(ctx: Context, e: Exception) = post(
        ctx, ID_INFO, CH_INFO, "Test des notifications",
        "Échec de la vérification : ${e.javaClass.simpleName} ${e.message ?: ""}".trim(), Forum.INDEX
    )
}
