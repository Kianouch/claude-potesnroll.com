package com.potesnroll.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        const val ACTION_UPDATE = "com.potesnroll.app.UPDATE"
    }

    private var pendingInstall: Updates.Release? = null

    private lateinit var webView: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: LinearProgressIndicator
    private lateinit var offline: View
    private lateinit var fullscreen: FrameLayout
    private lateinit var toolbar: MaterialToolbar

    private var hadError = false
    private var smartDark = false

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraFile: File? = null
    private var cameraUri: Uri? = null

    private val fileChooser =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val cb = filePathCallback ?: return@registerForActivityResult
            filePathCallback = null
            var uris: Array<Uri>? = null
            if (res.resultCode == RESULT_OK) {
                val data = res.data
                val clip = data?.clipData
                val single = data?.data
                uris = when {
                    clip != null -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                    single != null -> arrayOf(single)
                    cameraUri != null && (cameraFile?.length() ?: 0L) > 0L -> arrayOf(cameraUri!!)
                    else -> null
                }
            }
            cameraUri = null
            cameraFile = null
            val picked = uris
            if (picked != null && picked.isNotEmpty() && Photos.enabled(this)) {
                // Réduction des photos hors du fil principal, puis remise au formulaire du forum
                Toast.makeText(this, "Préparation des photos…", Toast.LENGTH_SHORT).show()
                Thread {
                    val done = Photos.process(applicationContext, picked)
                    runOnUiThread { cb.onReceiveValue(done) }
                }.start()
            } else {
                cb.onReceiveValue(picked)
            }
        }

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val chrome = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.isVisible = newProgress < 100
            progress.setProgressCompat(newProgress, true)
        }

        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams
        ): Boolean = openFileChooser(callback, params)

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) {
                callback.onCustomViewHidden(); return
            }
            customView = view
            customViewCallback = callback
            fullscreen.addView(
                view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            fullscreen.isVisible = true
            toolbar.isVisible = false
            insetsController().hide(WindowInsetsCompat.Type.systemBars())
        }

        override fun onHideCustomView() {
            val v = customView ?: return
            fullscreen.removeView(v)
            fullscreen.isVisible = false
            toolbar.isVisible = true
            customView = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
            insetsController().show(WindowInsetsCompat.Type.systemBars())
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        insetsController().apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        webView = findViewById(R.id.webview)
        swipe = findViewById(R.id.swipe)
        progress = findViewById(R.id.progress)
        offline = findViewById(R.id.offline)
        fullscreen = findViewById(R.id.fullscreen)
        findViewById<View>(R.id.retry).setOnClickListener {
            offline.isVisible = false
            webView.reload()
        }

        setupWebView()

        swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.brand_accent))
        swipe.setOnRefreshListener { webView.reload() }
        swipe.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> chrome.onHideCustomView()
                    webView.canGoBack() -> webView.goBack()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })

        val restored = savedInstanceState != null && webView.restoreState(savedInstanceState) != null
        if (!restored) {
            webView.loadUrl(intentUrl(intent) ?: Forum.url(Prefs.startPage(this)))
        }

        askNotificationPermission()

        if (intent?.action == ACTION_UPDATE) checkUpdate(manual = true) else checkUpdate(manual = false)
    }

    private fun insetsController() = WindowCompat.getInsetsController(window, window.decorView)

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.setBackgroundColor(ContextCompat.getColor(this, R.color.page_bg))
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = "$userAgentString PotesnRollApp/${BuildConfig.VERSION_NAME}"
        }
        Prefs.setUserAgent(this, webView.settings.userAgentString)

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        // Mode nuit : assombrissement natif de la WebView si dispo, sinon CSS injecté
        smartDark = WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)
        if (smartDark) WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, true)

        webView.webChromeClient = chrome
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                return handleExternal(request.url)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                hadError = false
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                injectDarkFallback()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                swipe.isRefreshing = false
                progress.isVisible = false
                offline.isVisible = hadError
                injectDarkFallback()
                CookieManager.getInstance().flush()
                Push.refresh(this@MainActivity)
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) hadError = true
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            download(url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun injectDarkFallback() {
        if (smartDark || !isNight()) return
        val css = "html{filter:invert(1) hue-rotate(180deg);background:#fff}" +
            "img,video,iframe,picture,canvas,[style*=background-image]{filter:invert(1) hue-rotate(180deg)}"
        webView.evaluateJavascript(
            "(function(){if(document.getElementById('pnr-dark'))return;" +
                "var s=document.createElement('style');s.id='pnr-dark';s.textContent='$css';" +
                "document.documentElement.appendChild(s);})()", null
        )
    }

    /** Liens hors forum : navigateur / appli dédiée (YouTube, mail…). */
    private fun handleExternal(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase()
        if ((scheme == "http" || scheme == "https") && Forum.isForumHost(uri.host)) return false
        try {
            val intent = if (scheme == "intent") {
                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                    component = null
                    selector = null
                }
            } else {
                Intent(Intent.ACTION_VIEW, uri)
            }
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Impossible d'ouvrir ce lien", Toast.LENGTH_SHORT).show()
        }
        return true
    }

    private fun openFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams
    ): Boolean {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback

        val content = params.createIntent()
        if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            content.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        val extras = mutableListOf<Intent>()
        val types = params.acceptTypes.filter { it.isNotBlank() }
        if (types.isEmpty() || types.any { it.startsWith("image") || it == "*/*" }) {
            try {
                val dir = File(cacheDir, "images").apply { mkdirs() }
                val f = File.createTempFile("photo_", ".jpg", dir)
                val u = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
                cameraFile = f
                cameraUri = u
                extras += Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                    .putExtra(MediaStore.EXTRA_OUTPUT, u)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        val chooser = Intent.createChooser(content, "Joindre un fichier")
        if (extras.isNotEmpty()) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
        return try {
            fileChooser.launch(chooser)
            true
        } catch (e: ActivityNotFoundException) {
            filePathCallback = null
            false
        }
    }

    private fun download(url: String, userAgent: String, contentDisposition: String?, mimeType: String?) {
        try {
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                if (mimeType != null) setMimeType(mimeType)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                addRequestHeader("User-Agent", userAgent)
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(this, "Téléchargement : $name", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Téléchargement impossible", Toast.LENGTH_SHORT).show()
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33 || !Prefs.notifEnabled(this)) return
        if (Prefs.flag(this, "asked_notif")) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) return
        Prefs.setFlag(this, "asked_notif")
        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun intentUrl(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return if (Forum.isForumHost(data.host)) data.toString() else null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_UPDATE) {
            checkUpdate(manual = true); return
        }
        intentUrl(intent)?.let { webView.loadUrl(it) }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.settings.textZoom = Prefs.textZoom(this)
        swipe.isEnabled = Prefs.pullToRefresh(this)
        // Retour des réglages Android après avoir autorisé l'installation
        pendingInstall?.let { rel ->
            if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) {
                pendingInstall = null
                downloadAndInstall(rel)
            }
        }
    }

    override fun onPause() {
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_theme -> chooseTheme()
            R.id.action_home -> webView.loadUrl(Forum.INDEX)
            R.id.action_unread -> webView.loadUrl(Forum.INDEX + "?action=unread")
            R.id.action_replies -> webView.loadUrl(Forum.INDEX + "?action=unreadreplies")
            R.id.action_alerts -> webView.loadUrl(Forum.INDEX + "?action=profile;area=showalerts")
            R.id.action_pm -> webView.loadUrl(Forum.INDEX + "?action=pm")
            R.id.action_refresh -> webView.reload()
            R.id.action_share -> share()
            R.id.action_settings -> startActivity(Intent(this, SettingsActivity::class.java))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun chooseTheme() {
        val values = resources.getStringArray(R.array.theme_values)
        val labels = resources.getStringArray(R.array.theme_entries)
        val current = values.indexOf(Prefs.theme(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.menu_theme)
            .setSingleChoiceItems(labels, current) { d, which ->
                d.dismiss()
                Prefs.setTheme(this, values[which])
                ThemeHelper.apply(values[which])
            }
            .show()
    }

    // ---------- Mises à jour ----------

    /** Au démarrage (au plus toutes les 6 h) ou sur demande (notification, réglages). */
    private fun checkUpdate(manual: Boolean) {
        if (!manual) {
            if (!Updates.autoEnabled(this)) return
            if (System.currentTimeMillis() - Prefs.long(this, "update_checked") < 6 * 3600 * 1000L) return
        }
        Thread {
            val rel = try {
                Updates.check(applicationContext, notify = false)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                when {
                    rel != null && (manual || Prefs.string(this, "update_dismissed") != rel.version) ->
                        showUpdateDialog(rel)
                    manual -> Toast.makeText(
                        this, "Tu as la dernière version (${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun showUpdateDialog(rel: Updates.Release) {
        val notes = rel.notes.lines()
            .filterNot { it.startsWith("#") }
            .joinToString("\n") { it.replace("**", "").replace(Regex("^- "), "• ") }
            .trim().ifEmpty { "Nouvelle version disponible." }
        MaterialAlertDialogBuilder(this)
            .setTitle("Potes'n'Roll ${rel.version}")
            .setMessage("Tu as la ${BuildConfig.VERSION_NAME}.\n\n$notes")
            .setPositiveButton("Installer") { _, _ -> startInstall(rel) }
            .setNegativeButton("Plus tard") { _, _ -> Prefs.setString(this, "update_dismissed", rel.version) }
            .show()
    }

    private fun startInstall(rel: Updates.Release) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Autorisation nécessaire")
                .setMessage("Android doit autoriser Potes'n'Roll à installer ses mises à jour. Active « Autoriser cette source », puis reviens dans l'appli.")
                .setPositiveButton("Ouvrir le réglage") { _, _ ->
                    pendingInstall = rel
                    try {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                        )
                    } catch (_: Exception) {
                        pendingInstall = null
                        Toast.makeText(this, "Réglage introuvable sur ce téléphone", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Annuler", null)
                .show()
            return
        }
        downloadAndInstall(rel)
    }

    private fun downloadAndInstall(rel: Updates.Release) {
        val bar = LinearProgressIndicator(this).apply {
            isIndeterminate = false
            max = 100
            setPadding(48, 32, 48, 0)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Téléchargement de la ${rel.version}…")
            .setView(bar)
            .setCancelable(false)
            .show()
        Thread {
            try {
                val file = Updates.download(applicationContext, rel) { pct ->
                    runOnUiThread { bar.setProgressCompat(pct, true) }
                }
                runOnUiThread {
                    dialog.dismiss()
                    startActivity(Updates.installIntent(this, file))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dialog.dismiss()
                    Toast.makeText(this, "Téléchargement impossible : ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun share() {
        val url = webView.url ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, webView.title)
            .putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(send, getString(R.string.menu_share)))
    }
}
