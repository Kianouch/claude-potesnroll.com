package com.potesnroll.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

class PnrApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeHelper.apply(Prefs.theme(this))
        Notifs.createChannels(this)
        ForumWorker.schedule(this)
        Push.refresh(this)
        Updates.schedule(this)
        shortcuts()
        Thread { Photos.cleanup(this) }.start()
    }

    /** Raccourcis de l'icône (appui long) : Non lus, Réponses, Messages privés, Alertes. */
    private fun shortcuts() {
        try {
            val items = listOf(
                Triple("unread", R.string.sc_unread, Forum.UNREAD),
                Triple("replies", R.string.sc_replies, Forum.REPLIES),
                Triple("pm", R.string.sc_pm, Forum.PM),
                Triple("alerts", R.string.sc_alerts, Forum.ALERTS),
            ).map { (id, label, url) ->
                ShortcutInfoCompat.Builder(this, id)
                    .setShortLabel(getString(label))
                    .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_pick))
                    .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url), this, MainActivity::class.java))
                    .build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(this, items)
        } catch (_: Exception) {
        }
    }
}
