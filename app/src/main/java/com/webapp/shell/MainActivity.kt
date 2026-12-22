package com.webapp.shell

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.*
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var actionBarView: TextView
    private lateinit var config: JSONObject
    var permissionManager: PermissionManager? = null
        private set

    private var keepRunningService = false
    private var pauseSoundInBg = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        config = ShellConfig.load(this)
        applyTheme()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.loadingProgress)
        actionBarView = findViewById(R.id.actionBarView)

        applyDisplayAndColors()
        setupWebView()
        setupPermissions()
        setupBackNavigation()
        setupBackgroundBehavior()
        loadContent()
    }

    private fun applyTheme() {
        val theme = ShellConfig.colorsJson(config).optString("website_theme", "automatic")
        val mode = when (theme.lowercase()) {
            "night" -> AppCompatDelegate.MODE_NIGHT_YES
            "day" -> AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun applyDisplayAndColors() {
        val display = ShellConfig.displayJson(config)
        val colors = ShellConfig.colorsJson(config)

        when (display.optString("orientation", "portrait").lowercase()) {
            "landscape" -> requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "portrait" -> requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        if (display.optBoolean("keep_screen_on", false)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val showCutout = display.optBoolean("show_camera_cutout", false)
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (showCutout) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
            }
        }

        val barColor = parseColor(colors.optString("status_nav_bar_color", "#000000"))
        @Suppress("DEPRECATION")
        window.statusBarColor = barColor
        @Suppress("DEPRECATION")
        window.navigationBarColor = barColor

        actionBarView.visibility =
            if (display.optBoolean("show_action_bar", false)) View.VISIBLE else View.GONE
        actionBarView.text =
            ShellConfig.appJson(config).optString("app_name", getString(R.string.app_name))
        actionBarView.setBackgroundColor(barColor)

        val loadingBg = parseColor(colors.optString("loading_background", "#000000"))
        findViewById<View>(R.id.contentFrame).setBackgroundColor(loadingBg)

        applyWindowInsets(display, barColor)
    }

    /*
     * Android 15+ draws apps edge to edge and ignores the bar color APIs. Lay out edge to
     * edge on every version, pad the root by the insets and let its background color the bars.
     */
    private fun applyWindowInsets(display: JSONObject, barColor: Int) {
        val root = findViewById<View>(R.id.rootLayout)
        root.setBackgroundColor(barColor)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val lightBar = ColorUtils.calculateLuminance(barColor) > 0.5
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = lightBar
        controller.isAppearanceLightNavigationBars = lightBar

        if (!display.optBoolean("show_status_bar", true)) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }

        val showCutout = display.optBoolean("show_camera_cutout", false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            var types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            if (!showCutout) types = types or WindowInsetsCompat.Type.displayCutout()
            val bars = insets.getInsets(types)
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun setupPermissions() {
        permissionManager = PermissionManager(this, config, permissionLauncher)
        permissionManager?.askAtLaunchIfNeeded()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val display = ShellConfig.displayJson(config)
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true

        if (display.optBoolean("desktop_mode", false)) {
            settings.userAgentString =
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        }

        webView.addJavascriptInterface(WebAppInterface(this, webView, config), "AndroidAPI")

        // Hidden until the first frame so the loading background color shows.
        webView.visibility = View.INVISIBLE

        webView.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView?, url: String?) {
                webView.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                webView.visibility = View.VISIBLE
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file://")) {
                    return false
                }
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {}
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    val intent = params?.createIntent()
                    if (intent != null) {
                        fileChooserLauncher.launch(intent)
                        true
                    } else {
                        filePathCallback = null
                        false
                    }
                } catch (_: Exception) {
                    filePathCallback = null
                    false
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, true, false)
            }
        }

        webView.setDownloadListener { url, _, _, _, _ ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {}
        }
    }

    private fun setupBackNavigation() {
        val nav = ShellConfig.navigationJson(config)
        val backHistory = nav.optBoolean("back_history_navigation", true)
        val exitDialog = nav.optBoolean("exit_confirmation_dialog", true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (backHistory && webView.canGoBack()) {
                    webView.goBack()
                } else if (exitDialog) {
                    showExitDialog()
                } else {
                    finish()
                }
            }
        })
    }

    fun showExitDialog() {
        val nav = ShellConfig.navigationJson(config)
        val title = nav.optString("exit_title", "Do you want to exit?")
        val yes = nav.optString("exit_yes", "Yes")
        val no = nav.optString("exit_no", "No")

        AlertDialog.Builder(this)
            .setTitle(title)
            .setPositiveButton(yes) { _, _ -> finish() }
            .setNegativeButton(no, null)
            .show()
    }

    private fun setupBackgroundBehavior() {
        val bg = ShellConfig.backgroundJson(config)
        pauseSoundInBg = bg.optBoolean("pause_sound_in_background", false)
        keepRunningService = bg.optBoolean("keep_running_in_background", false)

        if (keepRunningService) {
            ContextCompat.startForegroundService(this, Intent(this, BackgroundService::class.java))
        }
    }

    private fun loadContent() {
        val content = ShellConfig.contentJson(config)
        val type = content.optString("source_type", "project_folder").lowercase()
        val url = content.optString("url", "")
        val startFile = content.optString("start_file", "index.html")

        if ((type == "url" || type == "web_url") && url.isNotBlank()) {
            webView.loadUrl(url)
        } else {
            webView.loadUrl("file:///android_asset/www/$startFile")
        }
    }

    override fun onPause() {
        super.onPause()
        if (pauseSoundInBg) {
            webView.evaluateJavascript(
                "document.querySelectorAll('audio,video').forEach(function(m){m.pause()})", null
            )
            webView.onPause()
            webView.pauseTimers()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
    }

    override fun onDestroy() {
        if (!keepRunningService) {
            stopService(Intent(this, BackgroundService::class.java))
        }
        super.onDestroy()
    }

    private fun parseColor(hex: String): Int {
        return try {
            Color.parseColor(hex)
        } catch (_: Exception) {
            Color.BLACK
        }
    }
}
