package com.potesnroll.app

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.TextUtils
import android.view.View
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Visionneuse d'images plein écran : zoom à deux doigts, enregistrer, partager. */
class ImageActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_URL = "url"

        fun open(ctx: Context, url: String) {
            if (!url.startsWith("http://") && !url.startsWith("https://")) return
            ctx.startActivity(Intent(ctx, ImageActivity::class.java).putExtra(EXTRA_URL, url))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            finish(); return
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_image)

        val bar = findViewById<View>(R.id.image_bar)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            bar.setPadding(bars.left + 8, bars.top + 8, bars.right + 8, 8)
            insets
        }
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        val web = findViewById<WebView>(R.id.image_web)
        web.setBackgroundColor(Color.BLACK)
        with(web.settings) {
            javaScriptEnabled = false
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = Prefs.userAgent(this@ImageActivity)
        }
        val html = "<!DOCTYPE html><html><head>" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=8\">" +
            "<style>html,body{margin:0;height:100%;background:#000}" +
            "body{display:flex;align-items:center;justify-content:center}" +
            "img{max-width:100%;max-height:100vh;object-fit:contain}</style></head>" +
            "<body><img src=\"" + TextUtils.htmlEncode(url) + "\" alt=\"\"></body></html>"
        // Adresse de base du forum : les pièces jointes réservées aux membres se chargent avec la session
        web.loadDataWithBaseURL(Forum.BASE, html, "text/html", "UTF-8", null)

        findViewById<View>(R.id.image_close).setOnClickListener { finish() }
        findViewById<View>(R.id.image_share).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
            startActivity(Intent.createChooser(send, getString(R.string.share)))
        }
        findViewById<View>(R.id.image_save).setOnClickListener { save(url) }
    }

    private fun save(url: String) {
        try {
            val attach = Regex("attach=(\\d+)").find(url)?.groupValues?.get(1)
            var name = if (attach != null) "${BuildConfig.APK_NAME.lowercase()}-$attach.jpg" else URLUtil.guessFileName(url, null, null)
            if (name.endsWith(".bin")) name = name.removeSuffix(".bin") + ".jpg"
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                addRequestHeader("User-Agent", Prefs.userAgent(this@ImageActivity))
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(this, "Image enregistrée dans Téléchargements", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Enregistrement impossible", Toast.LENGTH_SHORT).show()
        }
    }
}
