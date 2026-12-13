package com.potesnroll.app

import android.app.Application

class PnrApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeHelper.apply(Prefs.theme(this))
        Notifs.createChannels(this)
        ForumWorker.schedule(this)
        Push.refresh(this)
        Updates.schedule(this)
        // Seuls les raccourcis du manifeste sont utilisés
        try {
            androidx.core.content.pm.ShortcutManagerCompat.removeAllDynamicShortcuts(this)
        } catch (_: Exception) {
        }
        Thread { Photos.cleanup(this) }.start()
    }
}
