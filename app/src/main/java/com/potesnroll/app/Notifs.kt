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
import androidx.core.content.ContextCompat

object Notifs {
    const val CH_ALERTS = "alerts"
    const val CH_PM = "pm"
    const val CH_POSTS = "posts"
    const val CH_INFO = "info"

    private const val ID_PM = 2
    private const val ID_INFO = 1

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        listOf(
            NotificationChannel(CH_ALERTS, "Alertes du forum", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Réponses, citations, mentions, j'aime…" },
            NotificationChannel(CH_PM, "Messages privés", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_POSTS, "Nouveaux messages", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Tous les nouveaux messages postés sur le forum" },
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

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, channel: String, title: String, text: String, url: String) {
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_forum)
            .setColor(ContextCompat.getColor(ctx, R.color.brand_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open(ctx, url, id))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    fun alert(ctx: Context, a: ForumChecker.Alert) =
        post(ctx, ("a" + a.id).hashCode(), CH_ALERTS, "Potes'n'Roll", a.text, a.url)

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

    fun pushPm(ctx: Context, id: String, title: String?, text: String, url: String) = post(
        ctx, ("m" + id).hashCode(), CH_PM, title ?: "Nouveau message privé", text, url
    )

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
