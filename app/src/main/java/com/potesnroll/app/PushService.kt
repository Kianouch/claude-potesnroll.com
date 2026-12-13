package com.potesnroll.app

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Reçoit les messages envoyés par le service pnr-push de SuperNAS. */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        Push.onNewToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val ctx = applicationContext
        val d = message.data
        if (d["type"] == "test") {
            Notifs.pushTest(ctx, d["text"]); return
        }
        if (!Prefs.notifEnabled(ctx)) return

        when (d["type"]) {
            "alert" -> {
                if (!Prefs.notifAlerts(ctx)) return
                val id = d["id"] ?: return
                // Même identifiant que la vérification périodique : pas de doublon
                val seen = Prefs.list(ctx, "seen_alerts")
                if (id in seen) return
                Prefs.putList(ctx, "seen_alerts", seen + id)
                Badge.bump(ctx, alerts = 1)
                Notifs.alert(
                    ctx, ForumChecker.Alert(id, d["text"] ?: "Nouvelle alerte", d["url"] ?: Forum.INDEX),
                    topic = d["topic"], excerpt = d["excerpt"]
                )
            }
            "pm" -> {
                if (!Prefs.notifPm(ctx)) return
                // La vérification périodique ne renotifiera pas ce MP
                Prefs.setInt(ctx, "last_pm_count", Prefs.int(ctx, "last_pm_count") + 1)
                Badge.bump(ctx, pms = 1)
                Notifs.pushPm(
                    ctx, d["id"] ?: "0", d["title"], d["text"] ?: "",
                    d["url"] ?: (Forum.INDEX + "?action=pm"),
                    fromId = d["from_id"], fromName = d["from_name"], excerpt = d["excerpt"]
                )
            }
        }
    }
}
