package com.kindlechecker.android

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

class MainActivity : AppCompatActivity() {

    private lateinit var rootLayout: View
    private lateinit var backButton: ImageButton
    private lateinit var homeButton: ImageButton
    private lateinit var urlInput: EditText
    private lateinit var scanButton: Button
    private lateinit var reloadButton: ImageButton
    private lateinit var menuButton: ImageButton
    private lateinit var progressBar: ProgressBar
    private lateinit var scanStatusBar: TextView
    private lateinit var webView: WebView

    private val mainHandler = Handler(Looper.getMainLooper())
    private var hideStatusRunnable: Runnable? = null

    private var defaultUserAgent: String = ""
    private var bundleScript: String = ""
    private var isDesktopMode: Boolean = false

    private val prefs by lazy {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#131921")),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE)
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bundleScript = KindleCheckerScriptLoader.loadScript(this)
        isDesktopMode = prefs.getBoolean(KEY_DESKTOP_MODE, false)

        bindViews()
        applyWindowInsets()
        setupToolbarListeners()
        configureWebView()
        setupBackNavigation()

        val intentUrl = resolveUrlFromIntent(intent)
        if (intentUrl != null) {
            loadUrlSafely(intentUrl)
        } else if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            loadUrlSafely(getSavedHomeUrl())
        }
        updateBackButtonState()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveUrlFromIntent(intent)?.let { url ->
            loadUrlSafely(url)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        hideStatusRunnable?.let { mainHandler.removeCallbacks(it) }
        webView.removeJavascriptInterface(JS_BRIDGE_NAME)
        webView.destroy()
        super.onDestroy()
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        backButton = findViewById(R.id.backButton)
        homeButton = findViewById(R.id.homeButton)
        urlInput = findViewById(R.id.urlInput)
        scanButton = findViewById(R.id.scanButton)
        reloadButton = findViewById(R.id.reloadButton)
        menuButton = findViewById(R.id.menuButton)
        progressBar = findViewById(R.id.progressBar)
        scanStatusBar = findViewById(R.id.scanStatusBar)
        webView = findViewById(R.id.webView)
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.updatePadding(
                left = insets.left,
                top = insets.top,
                right = insets.right,
                bottom = insets.bottom
            )
            windowInsets
        }
    }

    private fun setupToolbarListeners() {
        backButton.setOnClickListener {
            if (webView.canGoBack()) {
                webView.goBack()
            }
        }

        homeButton.setOnClickListener {
            loadUrlSafely(getSavedHomeUrl())
        }

        urlInput.setOnEditorActionListener { _, actionId, event ->
            val isEnter = event != null &&
                event.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_UP
            if (isEnter || actionId == EditorInfo.IME_ACTION_GO) {
                navigateToInputUrl()
                true
            } else {
                false
            }
        }

        scanButton.setOnClickListener {
            val currentUrl = webView.url
            if (KindleCheckerScriptLoader.isWishlistUrl(currentUrl)) {
                injectChecker(force = true)
            } else {
                Toast.makeText(this, R.string.toast_open_wishlist_first, Toast.LENGTH_SHORT).show()
            }
        }

        reloadButton.setOnClickListener {
            webView.reload()
        }

        menuButton.setOnClickListener { anchor ->
            showOverflowMenu(anchor)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        val settings = webView.settings
        defaultUserAgent = settings.userAgentString
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false

        applyDisplayModeSettings(settings)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(KindleCheckerBridge(), JS_BRIDGE_NAME)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress >= 100) View.INVISIBLE else View.VISIBLE
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false

                if (url.startsWith("intent://", ignoreCase = true)) {
                    val fallback = KindleCheckerScriptLoader.extractFallbackUrlFromIntentUri(url)
                    if (fallback != null) {
                        view?.loadUrl(fallback)
                    }
                    return true
                }

                if (url.startsWith("amzn://", ignoreCase = true) ||
                    url.startsWith("market://", ignoreCase = true)
                ) {
                    return true
                }

                if (KindleCheckerScriptLoader.isInAppAllowedUrl(url)) {
                    return false
                }

                openInExternalBrowser(url)
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                updateUrlBarAndBackState(url)
                if (KindleCheckerScriptLoader.isWishlistUrl(url)) {
                    injectChecker(force = false)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                updateUrlBarAndBackState(url)
                if (KindleCheckerScriptLoader.isWishlistUrl(url)) {
                    injectChecker(force = false)
                }
            }
        }
    }

    private fun applyDisplayModeSettings(settings: WebSettings) {
        if (isDesktopMode) {
            settings.userAgentString = KindleCheckerScriptLoader.DESKTOP_USER_AGENT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
        } else {
            settings.userAgentString = defaultUserAgent
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )
    }

    private fun showOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.main_menu, popup.menu)

        val toggleItem = popup.menu.findItem(R.id.action_toggle_desktop_mode)
        toggleItem?.title = getString(
            if (isDesktopMode) R.string.menu_switch_to_mobile else R.string.menu_switch_to_desktop
        )

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_toggle_desktop_mode -> {
                    isDesktopMode = !isDesktopMode
                    prefs.edit().putBoolean(KEY_DESKTOP_MODE, isDesktopMode).apply()
                    applyDisplayModeSettings(webView.settings)
                    webView.reload()
                    Toast.makeText(
                        this,
                        if (isDesktopMode) R.string.toast_desktop_mode else R.string.toast_mobile_mode,
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
                R.id.action_set_home -> {
                    val currentUrl = webView.url
                    if (KindleCheckerScriptLoader.isInAppAllowedUrl(currentUrl) && currentUrl != null) {
                        prefs.edit().putString(KEY_HOME_URL, currentUrl).apply()
                        Toast.makeText(this, R.string.toast_home_saved, Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, R.string.toast_home_invalid, Toast.LENGTH_SHORT).show()
                    }
                    true
                }
                R.id.action_reset_home -> {
                    prefs.edit().remove(KEY_HOME_URL).apply()
                    Toast.makeText(this, R.string.toast_home_reset, Toast.LENGTH_SHORT).show()
                    true
                }
                R.id.action_sign_in -> {
                    loadUrlSafely(KindleCheckerScriptLoader.SIGN_IN_URL)
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun navigateToInputUrl() {
        val raw = urlInput.text?.toString().orEmpty()
        val normalized = KindleCheckerScriptLoader.normalizeInputUrl(raw)
        hideKeyboard()
        urlInput.clearFocus()

        if (normalized == null) {
            Toast.makeText(this, R.string.toast_invalid_url, Toast.LENGTH_SHORT).show()
            return
        }

        if (KindleCheckerScriptLoader.isInAppAllowedUrl(normalized)) {
            loadUrlSafely(normalized)
        } else {
            Toast.makeText(this, R.string.toast_amazon_only, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadUrlSafely(url: String) {
        if (!KindleCheckerScriptLoader.isInAppAllowedUrl(url)) {
            Toast.makeText(this, R.string.toast_amazon_only, Toast.LENGTH_SHORT).show()
            return
        }
        urlInput.setText(url)
        webView.loadUrl(url)
    }

    private fun injectChecker(force: Boolean) {
        if (bundleScript.isBlank()) return
        val script = KindleCheckerScriptLoader.buildBootstrapAndRunScript(bundleScript, force)
        webView.evaluateJavascript(script, null)
    }

    private fun updateUrlBarAndBackState(url: String?) {
        if (!url.isNullOrBlank() && !urlInput.hasFocus()) {
            urlInput.setText(url)
        }
        updateBackButtonState()
    }

    private fun updateBackButtonState() {
        val canGoBack = webView.canGoBack()
        backButton.isEnabled = canGoBack
        backButton.alpha = if (canGoBack) 1.0f else 0.4f
    }

    private fun getSavedHomeUrl(): String {
        return prefs.getString(KEY_HOME_URL, null)
            ?.takeIf { KindleCheckerScriptLoader.isInAppAllowedUrl(it) }
            ?: KindleCheckerScriptLoader.DEFAULT_WISHLIST_URL
    }

    private fun resolveUrlFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> {
                val dataString = intent.dataString
                dataString?.takeIf { KindleCheckerScriptLoader.isInAppAllowedUrl(it) }
            }
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                KindleCheckerScriptLoader.extractAmazonUrlFromSharedText(sharedText)
            }
            else -> null
        }
    }

    private fun openInExternalBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.toast_cannot_open_link, Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(urlInput.windowToken, 0)
    }

    private inner class KindleCheckerBridge {
        @JavascriptInterface
        fun onScanStateChanged(state: String, current: Int, total: Int, success: Int) {
            runOnUiThread {
                hideStatusRunnable?.let { mainHandler.removeCallbacks(it) }
                when (state) {
                    "scanning" -> {
                        scanStatusBar.text = getString(R.string.status_scanning, current, total)
                        scanStatusBar.visibility = View.VISIBLE
                    }
                    "complete" -> {
                        scanStatusBar.text = getString(R.string.status_complete, success, total)
                        scanStatusBar.visibility = View.VISIBLE
                        scheduleHideStatusBar(4000L)
                    }
                    "empty" -> {
                        scanStatusBar.text = getString(R.string.status_empty)
                        scanStatusBar.visibility = View.VISIBLE
                        scheduleHideStatusBar(3000L)
                    }
                    "error" -> {
                        scanStatusBar.text = getString(R.string.status_error)
                        scanStatusBar.visibility = View.VISIBLE
                        scheduleHideStatusBar(4000L)
                    }
                    else -> {
                        scanStatusBar.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun scheduleHideStatusBar(delayMs: Long) {
        val runnable = Runnable { scanStatusBar.visibility = View.GONE }
        hideStatusRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    companion object {
        private const val PREFS_NAME = "kindle_checker_prefs"
        private const val KEY_HOME_URL = "home_url"
        private const val KEY_DESKTOP_MODE = "desktop_mode"
        private const val JS_BRIDGE_NAME = "KindleCheckerAndroid"
    }
}
