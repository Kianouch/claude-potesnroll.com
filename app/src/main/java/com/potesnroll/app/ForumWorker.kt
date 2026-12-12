package com.potesnroll.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Vérification périodique du forum en arrière-plan (WorkManager, 15 min minimum). */
class ForumWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        if (!manual && !Prefs.notifEnabled(ctx)) return@withContext Result.success()
        Push.refresh(ctx)
        lock.withLock {
            try {
                val report = ForumChecker(ctx).check()
                if (manual) Notifs.test(ctx, report)
                if (PnrWidget.hasWidgets(ctx)) {
                    try {
                        PnrWidget.refreshPosts(ctx)
                    } catch (_: Exception) {
                    }
                }
            } catch (e: Exception) {
                if (manual) Notifs.testError(ctx, e)
            }
        }
        Result.success()
    }

    companion object {
        private const val KEY_MANUAL = "manual"
        private const val UNIQUE = "forum-check"
        private val lock = Mutex()

        private val network = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /**
         * Vérification de secours : quand le push marche (et que « tous les nouveaux messages »
         * est désactivé), une fois par heure suffit.
         */
        fun effectiveMinutes(ctx: Context): Int {
            val chosen = Prefs.intervalMinutes(ctx).coerceAtLeast(15)
            return if (Push.active(ctx) && !Prefs.notifPosts(ctx)) maxOf(chosen, 60) else chosen
        }

        fun schedule(ctx: Context) {
            val wm = WorkManager.getInstance(ctx)
            if (!Prefs.notifEnabled(ctx)) {
                wm.cancelUniqueWork(UNIQUE)
                return
            }
            val minutes = effectiveMinutes(ctx).toLong()
            val req = PeriodicWorkRequestBuilder<ForumWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(network)
                .build()
            wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun runNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<ForumWorker>()
                .setInputData(workDataOf(KEY_MANUAL to true))
                .setConstraints(network)
                .build()
            WorkManager.getInstance(ctx).enqueue(req)
        }
    }
}
