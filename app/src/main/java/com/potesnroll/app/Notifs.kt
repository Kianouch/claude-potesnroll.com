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

/** Toutes les notifications de l'appli : alertes, MP, nouveaux messages, mises à jour. */
object Notifs {
    const val CH_ALERTS = "alerts"
    const val CH_PM = "pm"
    const val CH_POSTS = "posts"
    const val CH_INFO = "info"
    const val CH_UPDATES = "updates"

    private const val GROUP_ALERTS = "pnr.alerts"
    private const val GROUP_PM = "pnr.pm"
    private const val GROUP_POSTS = "pnr.posts"

    private const val ID_INFO = 1
    private const val ID_PM = 2
    private const val ID_ALERT_COUNT = 3
    private const val ID_POSTS_COUNT = 4
    private const val ID_PUSH_TEST = 5
    private const val ID_UPDATE = 6
    private const val ID_SUM_ALERTS = 10
    private const val ID_SUM_PM = 11
    private const val ID_SUM_POSTS = 12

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

    private fun name(ctx: Context): String = ctx.getString(R.string.app_name)

    fun cancel(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(id)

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
        return NotificationCompat.Action.Builder(R.drawable.ic_reply, "Répondre", pi)
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .build()
    }

    private fun readAction(ctx: Context, notifId: Int, alertId: String): NotificationCompat.Action {
        val intent = Intent(ctx, MarkReadReceiver::class.java)
            .putExtra(ReplyReceiver.EXTRA_NOTIF_ID, notifId)
            .putExtra(MarkReadReceiver.EXTRA_ALERT, alertId)
        val pi = PendingIntent.getBroadcast(
            ctx, notifId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_check, "Marquer comme lu", pi).build()
    }

    private fun builder(
        ctx: Context, id: Int, channel: String, title: String, text: String, url: String, big: String? = null,
    ): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_pnr)
            .setColor(ContextCompat.getColor(ctx, R.color.brand_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big ?: text))
            .setAutoCancel(true)
            .setShowWhen(true)
            .setContentIntent(open(ctx, url, id))

    @SuppressLint("MissingPermission")
    private fun show(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        if (!canNotify(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (_: SecurityException) {
        }
    }

    /** Notification d'un groupe (alertes, MP, messages) : Android range les autres dessous. */
    private fun grouped(
        ctx: Context, id: Int, b: NotificationCompat.Builder,
        group: String, summaryId: Int, channel: String, summaryTitle: String, summaryUrl: String,
    ) {
        val unread = Badge.count(ctx)
        if (unread > 0) b.setNumber(unread)
        show(ctx, id, b.setGroup(group).setCategory(NotificationCompat.CATEGORY_MESSAGE))
        val summary = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_pnr)
            .setColor(ContextCompat.getColor(ctx, R.color.brand_accent))
            .setContentTitle(summaryTitle)
            .setStyle(NotificationCompat.InboxStyle().setSummaryText(summaryTitle))
            .setGroup(group)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(open(ctx, summaryUrl, summaryId))
        show(ctx, summaryId, summary)
    }

    fun alertId(id: String) = ("a" + id).hashCode()
    fun pmId(id: String) = ("m" + id).hashCode()

    /**
     * Alerte du forum. Avec le push : extrait du message et bouton « Répondre » dans le sujet.
     * Si l'alerte a un numéro, bouton « Marquer comme lu ».
     */
    fun alert(ctx: Context, a: ForumChecker.Alert, topic: String? = null, excerpt: String? = null) {
        val nid = alertId(a.id)
        val hasExcerpt = !excerpt.isNullOrBlank()
        val b = builder(
            ctx, nid, CH_ALERTS,
            if (hasExcerpt) a.text else name(ctx),
            if (hasExcerpt) excerpt!! else a.text, a.url
        )
        if (!topic.isNullOrBlank() && topic.all { it.isDigit() }) {
            b.addAction(replyAction(ctx, nid, Forum.INDEX + "?action=post;topic=$topic.0", null))
        }
        if (a.id.isNotEmpty() && a.id.all { it.isDigit() }) b.addAction(readAction(ctx, nid, a.id))
        grouped(ctx, nid, b, GROUP_ALERTS, ID_SUM_ALERTS, CH_ALERTS, "Alertes du forum", Forum.ALERTS)
    }

    fun alertCount(ctx: Context, count: Int) = show(
        ctx, ID_ALERT_COUNT,
        builder(
            ctx, ID_ALERT_COUNT, CH_ALERTS, name(ctx),
            if (count > 1) "Tu as $count alertes non lues" else "Tu as une alerte non lue", Forum.ALERTS
        )
    )

    fun pm(ctx: Context, count: Int) = show(
        ctx, ID_PM,
        builder(
            ctx, ID_PM, CH_PM, name(ctx),
            if (count > 1) "$count messages privés non lus" else "Nouveau message privé", Forum.PM
        )
    )

    fun newPost(ctx: Context, p: ForumChecker.Post) {
        val nid = ("p" + p.id).hashCode()
        grouped(
            ctx, nid, builder(ctx, nid, CH_POSTS, p.author ?: "Nouveau message", p.title, p.url),
            GROUP_POSTS, ID_SUM_POSTS, CH_POSTS, "Nouveaux messages", Forum.UNREAD
        )
    }

    fun newPostsSummary(ctx: Context, count: Int) = show(
        ctx, ID_POSTS_COUNT,
        builder(ctx, ID_POSTS_COUNT, CH_POSTS, name(ctx), "$count nouveaux messages sur le forum", Forum.UNREAD)
    )

    /** MP reçu en push : expéditeur, sujet, extrait, et bouton « Répondre ». */
    fun pushPm(
        ctx: Context, id: String, title: String?, text: String, url: String,
        fromId: String? = null, fromName: String? = null, excerpt: String? = null,
    ) {
        val nid = pmId(id)
        val big = if (excerpt.isNullOrBlank()) text else "$text\n$excerpt"
        val b = builder(ctx, nid, CH_PM, title ?: "Nouveau message privé", text, url, big)
        if (!fromId.isNullOrBlank() && id.all { it.isDigit() }) {
            b.addAction(
                replyAction(ctx, nid, Forum.INDEX + "?action=pm;sa=send;f=inbox;pmsg=$id;u=$fromId", fromName)
            )
        }
        grouped(ctx, nid, b, GROUP_PM, ID_SUM_PM, CH_PM, "Messages privés", Forum.PM)
    }

    /** Résultat d'une réponse envoyée depuis une notification. */
    fun replyResult(ctx: Context, notifId: Int, ok: Boolean, message: String, url: String) {
        val b = builder(
            ctx, notifId, if (ok) CH_INFO else CH_ALERTS,
            if (ok) "Réponse envoyée" else "Réponse non envoyée", message, url
        )
        if (ok) b.setSilent(true).setTimeoutAfter(5000)
        show(ctx, notifId, b)
    }

    fun replySending(ctx: Context, notifId: Int) = show(
        ctx, notifId,
        builder(ctx, notifId, CH_INFO, name(ctx), "Envoi de ta réponse…", Forum.INDEX).setSilent(true)
    )

    fun update(ctx: Context, version: String) {
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(MainActivity.ACTION_UPDATE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            ctx, ID_UPDATE, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        show(
            ctx, ID_UPDATE,
            builder(
                ctx, ID_UPDATE, CH_UPDATES, "${name(ctx)} $version disponible",
                "Touche pour voir les nouveautés et installer la mise à jour.", Forum.INDEX
            ).setContentIntent(pi)
        )
    }

    fun pushTest(ctx: Context, text: String?) = show(
        ctx, ID_PUSH_TEST,
        builder(ctx, ID_PUSH_TEST, CH_INFO, "Push ${name(ctx)}", text ?: "Le push instantané fonctionne !", Forum.INDEX)
    )

    fun test(ctx: Context, r: ForumChecker.Report) {
        val text = if (!r.loggedIn) {
            "Tu n'es pas connecté au forum dans l'appli. Connecte-toi, puis relance le test."
        } else {
            "Connecté en tant que ${r.user ?: "?"} : ${r.alerts} alerte(s), ${r.pms} MP non lu(s). " +
                "Push : ${Push.status(ctx)}. " +
                if (r.notified > 0) "${r.notified} nouvelle(s) notification(s)." else "Rien de neuf, tout fonctionne."
        }
        show(ctx, ID_INFO, builder(ctx, ID_INFO, CH_INFO, "Test des notifications", text, Forum.INDEX))
    }

    fun testError(ctx: Context, e: Exception) = show(
        ctx, ID_INFO,
        builder(
            ctx, ID_INFO, CH_INFO, "Test des notifications",
            "Échec de la vérification : ${e.javaClass.simpleName} ${e.message ?: ""}".trim(), Forum.INDEX
        )
    )
}
