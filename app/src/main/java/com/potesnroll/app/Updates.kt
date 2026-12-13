package com.potesnroll.app

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Mises à jour de l'appli depuis les releases GitHub du dépôt. */
object Updates {
    private const val API = "https://api.github.com/repos/" + BuildConfig.GITHUB_REPO + "/releases/latest"
    private const val UNIQUE = "update-check"

    data class Release(val version: String, val notes: String, val apkUrl: String)

    /** Faux si forum.properties ne donne pas de dépôt GitHub : pas de mises à jour intégrées. */
    val available: Boolean get() = BuildConfig.GITHUB_REPO.isNotBlank()

    fun autoEnabled(ctx: Context) = available && Prefs.bool(ctx, "update_auto", true)

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!autoEnabled(ctx)) {
            wm.cancelUniqueWork(UNIQUE); return
        }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "${BuildConfig.UA_TAG}/${BuildConfig.VERSION_NAME}")
        }

    fun fetchLatest(): Release? {
        if (!available) return null
        // Suit les redirections (ex. dépôt renommé sur GitHub)
        var url = API
        var c: HttpURLConnection
        var hops = 0
        while (true) {
            c = open(url)
            c.setRequestProperty("Accept", "application/vnd.github+json")
            val code = c.responseCode
            if (code in 300..399 && hops++ < 5) {
                val next = c.getHeaderField("Location")
                c.disconnect()
                if (next.isNullOrBlank()) return null
                url = URL(URL(url), next).toString()
                continue
            }
            break
        }
        try {
            if (c.responseCode != 200) return null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val version = j.optString("tag_name").removePrefix("v")
            val assets = j.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val url = assets.getJSONObject(i).optString("browser_download_url")
                if (url.endsWith(".apk")) return Release(version, j.optString("body").trim(), url)
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    fun isNewer(remote: String, local: String = BuildConfig.VERSION_NAME): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val r = parts(remote)
        val l = parts(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Interroge GitHub ; renvoie la release si elle est plus récente que l'appli installée. */
    fun check(ctx: Context, notify: Boolean): Release? {
        val rel = fetchLatest() ?: return null
        Prefs.setLong(ctx, "update_checked", System.currentTimeMillis())
        if (!isNewer(rel.version)) return null
        if (notify && Prefs.string(ctx, "update_notified") != rel.version) {
            Notifs.update(ctx, rel.version)
            Prefs.setString(ctx, "update_notified", rel.version)
        }
        return rel
    }

    /** Télécharge l'APK dans le cache de l'appli (suit les redirections GitHub). */
    fun download(ctx: Context, rel: Release, progress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "${BuildConfig.APK_NAME}-${rel.version}.apk")
        var url = rel.apkUrl
        var c: HttpURLConnection
        var hops = 0
        while (true) {
            c = open(url)
            val code = c.responseCode
            if (code in 300..399) {
                url = URL(URL(url), c.getHeaderField("Location")).toString()
                c.disconnect()
                if (++hops > 6) throw IOException("Trop de redirections")
                continue
            }
            if (code != 200) {
                c.disconnect(); throw IOException("HTTP $code")
            }
            break
        }
        val total = c.contentLengthLong
        c.inputStream.use { input ->
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var last = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != last) {
                            last = pct; progress(pct)
                        }
                    }
                }
            }
        }
        c.disconnect()
        return file
    }

    fun installIntent(ctx: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            Updates.check(applicationContext, notify = true)
        } catch (_: Exception) {
        }
        Result.success()
    }
}
