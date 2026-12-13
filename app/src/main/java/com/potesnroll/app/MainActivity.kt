package com.potesnroll.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File

/** Écran principal : le forum, une barre d'onglets en bas et la feuille « Plus ». */
class MainActivity : AppCompatActivity() {

    companion object {
        const val ACTION_UPDATE = "com.potesnroll.app.UPDATE"
        private const val IMAGE_SCHEME = "pnrapp"
        private const val RESUME_WINDOW = 2 * 3600 * 1000L
        private const val SHARE_WINDOW = 10 * 60 * 1000L
    }

    /** Contenu reçu d'une autre appli par « Partager ». */
    private class Shared(val text: String, val subject: String, val files: Array<Uri>) {
        val time = System.currentTimeMillis()
    }

    private lateinit var root: View
    private lateinit var webView: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: LinearProgressIndicator
    private lateinit var offline: View
    private lateinit var fullscreen: FrameLayout
    private lateinit var nav: BottomNavigationView

    private var hadError = false
    private var firstPaint = false
    private var syncingNav = false
    private var member = false
    private var state = PageState()
    private var skinScript = ""
    private var scriptHandler: ScriptHandler? = null

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraFile: File? = null
    private var cameraUri: Uri? = null
    private var pendingInstall: Updates.Release? = null

    /** Texte partagé à glisser dans le prochain formulaire de message, et fichiers à y joindre. */
    private var pendingText: Shared? = null
    private var pendingFiles: Array<Uri>? = null
    private var restoreScroll = 0
    private lateinit var shareBar: View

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
            nav.isVisible = false
            insetsController().hide(WindowInsetsCompat.Type.systemBars())
        }

        override fun onHideCustomView() {
            val v = customView ?: return
            fullscreen.removeView(v)
            fullscreen.isVisible = false
            customView = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
            nav.isVisible = true
            insetsController().show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // ---------- Démarrage ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        // L'écran de démarrage reste jusqu'au premier affichage du forum (2,5 s au plus)
        val started = SystemClock.elapsedRealtime()
        splash.setKeepOnScreenCondition { !firstPaint && SystemClock.elapsedRealtime() - started < 2500 }

        val firstLaunch = Onboarding.needed(this)

        root = findViewById(R.id.root)
        webView = findViewById(R.id.webview)
        swipe = findViewById(R.id.swipe)
        progress = findViewById(R.id.progress)
        offline = findViewById(R.id.offline)
        fullscreen = findViewById(R.id.fullscreen)
        nav = findViewById(R.id.nav)
        shareBar = findViewById(R.id.share_bar)
        findViewById<View>(R.id.share_bar_cancel).setOnClickListener {
            pendingFiles = null
            pendingText = null
            updateShareBar()
        }

        setupInsets()
        setupNav()
        setupWebView()

        findViewById<View>(R.id.retry).setOnClickListener {
            offline.isVisible = false
            webView.reload()
        }
        swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.accent))
        swipe.setProgressBackgroundColorSchemeColor(ContextCompat.getColor(this, R.color.sheet_bg))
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
        val sharing = savedInstanceState == null && handleShare(intent)
        if (!restored) {
            webView.loadUrl(intentUrl(intent) ?: (if (sharing) null else resumeUrl()) ?: Forum.url(Prefs.startPage(this)))
        }

        if (firstLaunch) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        } else {
            askNotificationPermission()
        }
        checkUpdate(manual = intent?.action == ACTION_UPDATE)
    }

    private fun insetsController() = WindowCompat.getInsetsController(window, window.decorView)

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val typing = insets.isVisible(WindowInsetsCompat.Type.ime())
            // Clavier ouvert ou vidéo plein écran : la barre d'onglets laisse la place
            nav.isVisible = !typing && customView == null
            if (typing) shareBar.isVisible = false else updateShareBar()
            nav.setPadding(0, 0, 0, bars.bottom)
            v.setPadding(bars.left, bars.top, bars.right, if (typing) ime.bottom else 0)
            WindowInsetsCompat.CONSUMED
        }
        insetsController().apply {
            isAppearanceLightStatusBars = !isNight()
            isAppearanceLightNavigationBars = !isNight()
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---------- Barre d'onglets ----------

    private fun tabUrl(id: Int): String = when (id) {
        R.id.nav_unread -> Forum.UNREAD
        R.id.nav_alerts -> Forum.ALERTS
        R.id.nav_pm -> Forum.PM
        else -> Forum.INDEX
    }

    /** Onglet correspondant à une adresse du forum (null : on garde l'onglet courant). */
    private fun tabFor(url: String?): Int? {
        val u = url ?: return null
        if (!Forum.isForumHost(Uri.parse(u).host)) return null
        return when {
            u.contains("action=pm") -> R.id.nav_pm
            u.contains("area=showalerts") -> R.id.nav_alerts
            u.contains("action=unread") -> R.id.nav_unread
            u.contains("action=") || u.contains("topic=") || u.contains("board=") -> null
            else -> R.id.nav_home
        }
    }

    private fun setupNav() {
        nav.setOnItemSelectedListener { item ->
            when {
                syncingNav -> true
                item.itemId == R.id.nav_more -> {
                    showMore(); false
                }
                else -> {
                    webView.loadUrl(tabUrl(item.itemId)); true
                }
            }
        }
        nav.setOnItemReselectedListener { item ->
            if (item.itemId != R.id.nav_more) webView.loadUrl(tabUrl(item.itemId))
        }
        updateBadges(Prefs.int(this, "unread_alerts"), Prefs.int(this, "unread_pms"))
    }

    private fun selectTab(id: Int) {
        if (nav.selectedItemId == id) return
        syncingNav = true
        nav.selectedItemId = id
        syncingNav = false
    }

    private fun updateBadges(alerts: Int, pms: Int) {
        for ((id, n) in listOf(R.id.nav_alerts to alerts, R.id.nav_pm to pms)) {
            if (n > 0) {
                nav.getOrCreateBadge(id).apply {
                    number = n
                    backgroundColor = ContextCompat.getColor(this@MainActivity, R.color.accent)
                    badgeTextColor = ContextCompat.getColor(this@MainActivity, R.color.on_accent)
                }
            } else {
                nav.removeBadge(id)
            }
        }
    }

    // ---------- Feuille « Plus » ----------

    private fun showMore() {
        val dialog = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_more, null)
        val forum = v.findViewById<LinearLayout>(R.id.sheet_forum)
        val app = v.findViewById<LinearLayout>(R.id.sheet_app)

        fun row(parent: LinearLayout, icon: Int, label: String, count: Int = 0, action: () -> Unit) {
            val r = layoutInflater.inflate(R.layout.row_sheet, parent, false)
            r.findViewById<ImageView>(R.id.row_icon).setImageResource(icon)
            r.findViewById<TextView>(R.id.row_label).text = label
            if (count > 0) r.findViewById<TextView>(R.id.row_badge).apply {
                text = count.toString(); isVisible = true
            }
            r.setOnClickListener {
                dialog.dismiss(); action()
            }
            parent.addView(r)
        }

        fun go(url: String) = webView.loadUrl(url)

        v.findViewById<TextView>(R.id.sheet_user).text =
            if (state.loggedIn && state.user.isNotEmpty()) state.user else getString(R.string.app_name)
        v.findViewById<TextView>(R.id.sheet_sub).text =
            if (state.loggedIn) "Connecté au forum" else "Non connecté"

        if (state.loggedIn) {
            row(forum, R.drawable.ic_reply, "Réponses à mes messages") { go(Forum.REPLIES) }
            row(forum, R.drawable.ic_person, "Mon profil") { go(state.profile.ifEmpty { Forum.PROFILE }) }
        } else {
            row(forum, R.drawable.ic_person, "Se connecter") { go(Forum.LOGIN) }
        }
        // Le reste du menu du forum (Rechercher, Admin, Modérer, Membres…), lu dans la page
        val seen = mutableSetOf<String>()
        for (m in state.menu) {
            val u = m.url
            if (!u.startsWith("http") || !Forum.isForumHost(Uri.parse(u).host)) continue
            val isHome = u.trimEnd('/') == Forum.BASE.trimEnd('/') || u == Forum.INDEX
            if (isHome || u.contains("action=login") || u.contains("action=signup") ||
                u.contains("action=logout") || u.contains("action=pm") || u.contains("action=profile") ||
                !seen.add(u)
            ) continue
            val icon = when {
                u.contains("action=search") -> R.drawable.ic_search
                u.contains("action=admin") -> R.drawable.ic_settings
                u.contains("action=mlist") -> R.drawable.ic_person
                else -> R.drawable.ic_chevron
            }
            row(forum, icon, m.title, m.count) { go(u) }
        }
        if (seen.none { it.contains("action=search") }) {
            row(forum, R.drawable.ic_search, "Rechercher") { go(Forum.SEARCH) }
        }
        if (state.loggedIn) {
            // Le bouton « Notifier » de SMF, à portée de pouce : suivre ou non ce sujet / cette section
            if (state.notifyOptions.isNotEmpty()) {
                val what = if (state.notifyBoard) "cette section" else "ce sujet"
                row(forum, R.drawable.ic_bell, "Suivre $what : ${state.notifyLabel.ifEmpty { "choisir" }}") {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(if (state.notifyBoard) "Suivi de la section" else "Suivi du sujet")
                        .setItems(state.notifyOptions.map { it.title }.toTypedArray()) { _, i ->
                            go(state.notifyOptions[i].url)
                        }
                        .show()
                }
            }
            row(forum, R.drawable.ic_bell, "Mes sujets suivis et notifications") { go(Forum.NOTIFICATIONS) }
        }

        val group = v.findViewById<MaterialButtonToggleGroup>(R.id.sheet_theme)
        group.check(
            when (Prefs.theme(this)) {
                "light" -> R.id.theme_light
                "dark" -> R.id.theme_dark
                else -> R.id.theme_auto
            }
        )
        group.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val value = when (id) {
                R.id.theme_light -> "light"
                R.id.theme_dark -> "dark"
                else -> "auto"
            }
            if (value != Prefs.theme(this)) {
                dialog.dismiss()
                Prefs.setTheme(this, value)
                ThemeHelper.apply(value)
            }
        }

        row(app, R.drawable.ic_refresh, "Rafraîchir la page") { webView.reload() }
        row(app, R.drawable.ic_share, "Partager cette page") { share(webView.url, webView.title) }
        row(app, R.drawable.ic_settings, getString(R.string.settings)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        dialog.setContentView(v)
        dialog.show()
    }

    // ---------- Forum (WebView) ----------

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

        // Le mode nuit est notre propre feuille de style : pas d'assombrissement automatique
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
        }
        member = Prefs.bool(this, "member", false)
        installSkin()

        webView.webChromeClient = chrome
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.scheme == IMAGE_SCHEME) {
                    request.url.getQueryParameter("u")?.let { ImageActivity.open(this@MainActivity, it) }
                    return true
                }
                if (!request.isForMainFrame) return false
                return handleExternal(request.url)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                hadError = false
                tabFor(url)?.let { selectTab(it) }
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                applySkinFallback(url)
                firstPaint = true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                swipe.isRefreshing = false
                progress.isVisible = false
                offline.isVisible = hadError
                firstPaint = true
                applySkinFallback(url)
                tabFor(url)?.let { selectTab(it) }
                fillShared(url)
                if (restoreScroll > 0 && !hadError) {
                    val y = restoreScroll
                    restoreScroll = 0
                    view.postDelayed({ if (view.scrollY == 0) view.scrollTo(0, y) }, 350)
                }
                CookieManager.getInstance().flush()
                if (!hadError && Forum.isForumHost(Uri.parse(url ?: "").host)) readPageState()
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    hadError = true
                    firstPaint = true
                }
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            download(url, userAgent, contentDisposition, mimeType)
        }
        webView.setOnLongClickListener { onLongPress() }
    }

    /** Enregistre l'habillage pour qu'il s'applique avant le premier affichage de chaque page. */
    private fun installSkin() {
        skinScript = Skin.script(this, isNight(), member)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                scriptHandler?.remove()
                scriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, skinScript, Skin.ORIGINS)
            } catch (_: Exception) {
                scriptHandler = null
            }
        }
    }

    /** Anciens WebView (ou échec ci-dessus) : même script, juste après le chargement. */
    private fun applySkinFallback(url: String?) {
        if (Forum.isForumHost(Uri.parse(url ?: "").host)) webView.evaluateJavascript(skinScript, null)
    }

    private fun readPageState() {
        webView.evaluateJavascript(Skin.STATE_JS) { raw ->
            val s = Skin.parseState(raw) ?: return@evaluateJavascript
            if (!s.smf || isFinishing) return@evaluateJavascript
            state = s
            Boards.save(this, s.boards)
            if (s.topicId.isNotEmpty()) {
                Prefs.setString(this, "last_topic_id", s.topicId)
                Prefs.setString(this, "last_topic_title", s.topicTitle)
            }
            Badge.set(applicationContext, s.alerts, s.pms)
            updateBadges(s.alerts, s.pms)
            // Le compteur de la page fait foi : évite une notification en double au prochain contrôle
            Prefs.setInt(this, "last_pm_count", s.pms)
            if (s.loggedIn != member) {
                member = s.loggedIn
                Prefs.setBool(this, "member", member)
                installSkin()
                if (member) Push.refresh(this, force = true)
            } else if (member) {
                Push.refresh(this)
            }
        }
    }

    /** Liens hors forum : navigateur ou appli dédiée (YouTube, mail…). */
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

    /** Appui long sur une image ou un lien : petit menu d'actions. */
    private fun onLongPress(): Boolean {
        val hit = webView.hitTestResult
        val target = hit.extra ?: return false
        if (!target.startsWith("http")) return false
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        when (hit.type) {
            WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                actions += "Voir l'image" to { ImageActivity.open(this, target) }
                actions += "Partager le lien de l'image" to { share(target, null) }
            }
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                actions += "Copier le lien" to {
                    getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("lien", target))
                    Toast.makeText(this, "Lien copié", Toast.LENGTH_SHORT).show()
                }
                actions += "Partager le lien" to { share(target, null) }
                actions += "Ouvrir dans le navigateur" to {
                    try {
                        startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(target)).addCategory(Intent.CATEGORY_BROWSABLE)
                        )
                    } catch (_: Exception) {
                    }
                }
            }
            else -> return false
        }
        MaterialAlertDialogBuilder(this)
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
        return true
    }

    private fun openFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams
    ): Boolean {
        // Photos reçues par « Partager » : elles sont jointes directement, sans passer par la galerie
        pendingFiles?.takeIf { it.isNotEmpty() }?.let { files ->
            pendingFiles = null
            updateShareBar()
            callback.onReceiveValue(files)
            return true
        }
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
                val f = File.createTempFile("photo_", ".jpg", Photos.dir(this))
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

    private fun share(url: String?, title: String?) {
        if (url.isNullOrBlank()) return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(send, getString(R.string.share)))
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
        if (handleShare(intent)) return
        intentUrl(intent)?.let { webView.loadUrl(it) }
    }

    // ---------- Reprendre où on en était ----------

    /** Page à rouvrir si l'appli a été fermée il y a moins de 2 heures. */
    private fun resumeUrl(): String? {
        if (!Prefs.bool(this, "resume", true)) return null
        if (System.currentTimeMillis() - Prefs.long(this, "last_url_time") > RESUME_WINDOW) return null
        val url = Prefs.string(this, "last_url") ?: return null
        if (!Forum.isForumHost(Uri.parse(url).host)) return null
        restoreScroll = Prefs.int(this, "last_scroll")
        return url
    }

    private fun rememberPage() {
        val url = webView.url ?: return
        if (hadError || !Forum.isForumHost(Uri.parse(url).host)) return
        // Ni formulaire, ni action ponctuelle : seulement les pages qu'on lit
        if (listOf("action=post", "action=login", "action=logout", "action=notify", "sa=send", "do=").any { url.contains(it) }) {
            Prefs.setLong(this, "last_url_time", 0)
            return
        }
        Prefs.setString(this, "last_url", url)
        Prefs.setInt(this, "last_scroll", webView.scrollY)
        Prefs.setLong(this, "last_url_time", System.currentTimeMillis())
    }

    // ---------- Partager vers le forum ----------

    /** Vrai si l'intention est un « Partager » (texte, lien, photos) : on propose où le poster. */
    private fun handleShare(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
        val uris = mutableListOf<Uri>()
        if (action == Intent.ACTION_SEND) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris += it }
        } else {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris += it }
        }
        intent.action = Intent.ACTION_MAIN // ne pas rejouer le partage si l'écran est recréé
        if (text.isEmpty() && uris.isEmpty()) return false
        if (uris.isEmpty()) {
            showShareSheet(Shared(text, subject, emptyArray()))
        } else {
            Toast.makeText(this, "Préparation des photos…", Toast.LENGTH_SHORT).show()
            Thread {
                val files = Photos.importShared(applicationContext, uris.take(10))
                runOnUiThread { if (!isFinishing && !isDestroyed) showShareSheet(Shared(text, subject, files)) }
            }.start()
        }
        return true
    }

    private fun showShareSheet(shared: Shared) {
        val dialog = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_share, null)
        val reply = v.findViewById<LinearLayout>(R.id.share_reply)
        val boards = v.findViewById<LinearLayout>(R.id.share_boards)
        val label = v.findViewById<TextView>(R.id.share_boards_label)

        val photos = shared.files.size
        v.findViewById<TextView>(R.id.share_summary).text = listOfNotNull(
            if (photos > 0) "$photos ${if (photos > 1) "fichiers" else "fichier"}" else null,
            shared.text.ifEmpty { null },
        ).joinToString(" · ")

        fun row(parent: LinearLayout, icon: Int, text: String, action: (() -> Unit)?) {
            val r = layoutInflater.inflate(R.layout.row_sheet, parent, false)
            r.findViewById<ImageView>(R.id.row_icon).setImageResource(icon)
            r.findViewById<TextView>(R.id.row_label).text = text
            if (action != null) r.setOnClickListener {
                dialog.dismiss(); action()
            } else r.isEnabled = false
            parent.addView(r)
        }

        fun post(url: String) {
            pendingText = shared
            pendingFiles = shared.files.takeIf { it.isNotEmpty() }
            updateShareBar()
            webView.loadUrl(url)
        }

        fun showBoards(list: List<Pair<String, String>>) {
            boards.removeAllViews()
            label.isVisible = list.isNotEmpty()
            if (list.isEmpty()) {
                row(boards, R.drawable.ic_person, "Connecte-toi au forum pour partager") { webView.loadUrl(Forum.LOGIN) }
            } else {
                list.forEach { (id, name) ->
                    row(boards, R.drawable.ic_unread, name) { post(Forum.INDEX + "?action=post;board=$id.0") }
                }
            }
        }

        val topic = Prefs.string(this, "last_topic_id")
        if (member && !topic.isNullOrEmpty()) {
            val title = Prefs.string(this, "last_topic_title").orEmpty().ifEmpty { "le dernier sujet lu" }
            row(reply, R.drawable.ic_reply, "Répondre dans « $title »") {
                post(Forum.INDEX + "?action=post;topic=$topic.0")
            }
        }
        val known = Boards.cached(this)
        if (!member) {
            showBoards(emptyList())
        } else if (known.isNotEmpty()) {
            showBoards(known)
        } else {
            label.isVisible = false
            row(boards, R.drawable.ic_refresh, "Chargement des sections…", null)
            Thread {
                val list = try {
                    Boards.fetch(applicationContext)
                } catch (_: Exception) {
                    emptyList()
                }
                runOnUiThread { if (dialog.isShowing) showBoards(list) }
            }.start()
        }
        dialog.setContentView(v)
        dialog.show()
    }

    /** Glisse le texte partagé dans le formulaire de message dès qu'il est affiché. */
    private fun fillShared(url: String?) {
        val shared = pendingText ?: return
        if (System.currentTimeMillis() - shared.time > SHARE_WINDOW) {
            pendingText = null
            pendingFiles = null
            updateShareBar()
            return
        }
        if (url == null || !(url.contains("action=post") || url.contains("sa=send"))) return
        if (shared.text.isEmpty() && shared.subject.isEmpty()) {
            pendingText = null
            return
        }
        webView.evaluateJavascript(Skin.fillScript(shared.text, shared.subject)) { done ->
            if (done == "true") pendingText = null
        }
    }

    /** Bandeau « N fichiers prêts » : ils seront joints au premier appui sur le bouton des pièces jointes. */
    private fun updateShareBar() {
        val n = pendingFiles?.size ?: 0
        shareBar.isVisible = n > 0
        if (n > 0) {
            findViewById<TextView>(R.id.share_bar_text).text =
                (if (n > 1) "$n fichiers prêts" else "1 fichier prêt") +
                    " : touche le bouton des pièces jointes du message pour " + (if (n > 1) "les" else "le") + " joindre."
        }
    }

    override fun onStart() {
        super.onStart()
        // Une notification reçue pendant que l'appli est ouverte met à jour les pastilles
        Badge.listener = {
            runOnUiThread { updateBadges(Prefs.int(this, "unread_alerts"), Prefs.int(this, "unread_pms")) }
        }
    }

    override fun onStop() {
        Badge.listener = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.settings.textZoom = Prefs.textZoom(this)
        swipe.isEnabled = Prefs.pullToRefresh(this)
        updateBadges(Prefs.int(this, "unread_alerts"), Prefs.int(this, "unread_pms"))
        // Retour des réglages Android après avoir autorisé l'installation
        pendingInstall?.let { rel ->
            if (packageManager.canRequestPackageInstalls()) {
                pendingInstall = null
                downloadAndInstall(rel)
            }
        }
    }

    override fun onPause() {
        rememberPage()
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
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
                if (isFinishing || isDestroyed) return@runOnUiThread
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
            .joinToString("\n") { it.replace("*", "").replace(Regex("^- "), "• ") }
            .trim().ifEmpty { "Nouvelle version disponible." }
        MaterialAlertDialogBuilder(this)
            .setTitle("Potes'n'Roll ${rel.version}")
            .setMessage(notes)
            .setPositiveButton("Installer") { _, _ -> startInstall(rel) }
            .setNegativeButton("Plus tard") { _, _ -> Prefs.setString(this, "update_dismissed", rel.version) }
            .show()
    }

    private fun startInstall(rel: Updates.Release) {
        if (!packageManager.canRequestPackageInstalls()) {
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
            setPadding(64, 40, 64, 0)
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
}
