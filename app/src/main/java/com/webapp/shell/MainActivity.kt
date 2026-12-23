package com.webapp.shell

import android.annotation.SuppressLint
import android.Manifest
import android.app.DownloadManager
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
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
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

class MainActivity : AppCompatActivity() {

    private companion object {
        const val LOCAL_HOST = "appassets.androidplatform.net"
        val MIME = mapOf(
            "html" to "text/html", "htm" to "text/html", "css" to "text/css",
            "js" to "text/javascript", "mjs" to "text/javascript", "json" to "application/json",
            "wasm" to "application/wasm", "svg" to "image/svg+xml",
            "webmanifest" to "application/manifest+json",
            "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf"
        )
    }

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var actionBarView: TextView
    private lateinit var config: JSONObject
    var permissionManager: PermissionManager? = null
        private set

    private var keepRunningService = false
    private var pauseSoundInBg = false
    private var rendererGone = false
    private var startUrl = ""
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var captureUri: Uri? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var onPermissionResult: (() -> Unit)? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val next = onPermissionResult
        onPermissionResult = null
        next?.invoke()
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        var uris: Array<Uri>? = null
        if (result.resultCode == RESULT_OK) {
            val clip = result.data?.clipData
            val single = result.data?.data
            val shot = captureUri
            uris = when {
                clip != null -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                single != null -> arrayOf(single)
                shot != null -> arrayOf(shot)
                else -> null
            }
        }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
        captureUri = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        config = ShellConfig.load(this)
        applyTheme()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.loadingProgress)
        actionBarView = findViewById(R.id.actionBarView)

        applyDisplayAndColors()
        addWatermark()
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

    private fun addWatermark() {
        if (!ShellConfig.displayJson(config).optBoolean("show_watermark", false)) return
        val mark = TextView(this).apply {
            text = "Made with Android-APK Maker"
            textSize = 10f
            setTextColor(0x99FFFFFF.toInt())
            setBackgroundColor(0x66000000)
            setPadding(12, 4, 12, 4)
        }
        findViewById<FrameLayout>(R.id.contentFrame).addView(
            mark, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END)
        )
    }

    private fun setupPermissions() {
        permissionManager = PermissionManager(this, config, permissionLauncher)
        permissionManager?.askAtLaunchIfNeeded()
    }

    private fun declared(permission: String): Boolean =
        packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.contains(permission) == true

    private fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun withPermissions(vararg permissions: String, then: () -> Unit) {
        val missing = permissions.filter { declared(it) && !has(it) }
        if (missing.isEmpty() || onPermissionResult != null) {
            then()
        } else {
            onPermissionResult = then
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun isTrusted(origin: Uri): Boolean =
        origin.host == LOCAL_HOST || origin.host == Uri.parse(startUrl).host

    /* Serves assets/www over https so that workers, modules, fetch and storage behave as on a website. */
    private fun serveLocal(request: WebResourceRequest): WebResourceResponse? {
        if (request.url.host != LOCAL_HOST) return null
        var path = (request.url.path ?: "").trimStart('/')
        if (path.isEmpty() || path.endsWith("/")) path += "index.html"

        val candidates = mutableListOf(path)
        if (!path.substringAfterLast('/').contains('.')) {
            candidates.add("$path/index.html")
            if (request.isForMainFrame) candidates.add("index.html")
        }
        for (file in candidates) {
            val stream = try {
                assets.open("www/$file")
            } catch (_: IOException) {
                continue
            }
            val ext = file.substringAfterLast('.', "").lowercase()
            val mime = MIME[ext] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
            val isText = mime.startsWith("text/") || ext == "json" || ext == "svg"
            return WebResourceResponse(mime, if (isText) "utf-8" else null, stream)
        }
        return WebResourceResponse(
            "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val display = ShellConfig.displayJson(config)
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true

        if (display.optBoolean("desktop_mode", false)) {
            settings.userAgentString = settings.userAgentString
                .replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)")
                .replace("Version/4.0 ", "")
                .replace("Mobile ", "")
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.addJavascriptInterface(WebAppInterface(this, webView, config), "AndroidAPI")

        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                serveLocal(request)
        })

        val shim = assets.open("shell_bridge.js").bufferedReader().use { it.readText() }

        // Hidden until the first frame so the loading background color shows.
        webView.visibility = View.INVISIBLE

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                serveLocal(request)

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                webView.visibility = View.VISIBLE
                view?.evaluateJavascript(shim, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                webView.visibility = View.VISIBLE
                view?.evaluateJavascript(shim, null)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                if (uri.scheme in listOf("http", "https", "about", "data", "blob", "javascript")) return false
                try {
                    val intent = if (uri.scheme == "intent") {
                        Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            component = null
                            selector = null
                        }
                    } else {
                        Intent(Intent.ACTION_VIEW, uri)
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame || request.url.host == LOCAL_HOST) return
                val link = TextUtils.htmlEncode(request.url.toString())
                val page = "<meta name='viewport' content='width=device-width'>" +
                    "<body style='font-family:sans-serif;text-align:center;padding-top:40vh'>" +
                    "<p>Unable to load. Check your internet connection.</p><a href=\"$link\">Retry</a>"
                view.loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
            }

            // Heavy pages can run the renderer out of memory; reload instead of crashing.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                rendererGone = true
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                Toast.makeText(this@MainActivity, "Out of memory. Reloading.", Toast.LENGTH_LONG).show()
                recreate()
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
                if (params == null) return false
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                openPicker(params)
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (!isTrusted(request.origin)) {
                    request.deny()
                    return
                }
                val needed = mutableListOf<String>()
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources) needed.add(Manifest.permission.CAMERA)
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources) needed.add(Manifest.permission.RECORD_AUDIO)
                withPermissions(*needed.toTypedArray()) {
                    val granted = request.resources.filter {
                        when (it) {
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> has(Manifest.permission.CAMERA)
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> has(Manifest.permission.RECORD_AUDIO)
                            PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> true
                            else -> false
                        }
                    }
                    if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                if (origin == null || !isTrusted(Uri.parse(origin))) {
                    callback?.invoke(origin, false, false)
                    return
                }
                val fine = Manifest.permission.ACCESS_FINE_LOCATION
                val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
                withPermissions(fine, coarse) {
                    callback?.invoke(origin, has(fine) || has(coarse), false)
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                view.setBackgroundColor(Color.BLACK)
                (window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams(-1, -1))
                WindowCompat.getInsetsController(window, window.decorView)
                    .hide(WindowInsetsCompat.Type.systemBars())
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }
        }

        webView.setDownloadListener { url, userAgent, disposition, mime, _ ->
            if (url.startsWith("blob:") || url.startsWith("data:") || Uri.parse(url).host == LOCAL_HOST) {
                webView.evaluateJavascript(
                    "window.__shellSave&&window.__shellSave(${JSONObject.quote(url)},'')", null
                )
            } else {
                try {
                    val request = DownloadManager.Request(Uri.parse(url))
                        .setMimeType(mime)
                        .addRequestHeader("User-Agent", userAgent)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS, URLUtil.guessFileName(url, disposition, mime)
                        )
                    CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                    Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {}
                }
            }
        }
    }

    private fun openPicker(params: WebChromeClient.FileChooserParams) {
        captureUri = null
        val accept = params.acceptTypes.flatMap { it.split(",") }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val types = accept.mapNotNull {
            if (it.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.drop(1))
            else it.takeIf { type -> type.contains("/") }
        }
        val known = if (types.size == accept.size) types.distinct() else emptyList()
        val pick = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(known.singleOrNull() ?: "*/*")
        if (known.size > 1) pick.putExtra(Intent.EXTRA_MIME_TYPES, known.toTypedArray())
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)

        val video = known.any { it.startsWith("video/") }
        val camera = video || known.any { it.startsWith("image/") }
        if (!params.isCaptureEnabled || !camera) {
            launchPicker(pick)
            return
        }
        withPermissions(Manifest.permission.CAMERA) {
            val blocked = declared(Manifest.permission.CAMERA) && !has(Manifest.permission.CAMERA)
            launchPicker(if (blocked) pick else cameraIntent(video))
        }
    }

    private fun cameraIntent(video: Boolean): Intent {
        val suffix = if (video) ".mp4" else ".jpg"
        val file = File(cacheDir, "capture_${System.currentTimeMillis()}$suffix")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        captureUri = uri
        val intent = Intent(if (video) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE)
        intent.putExtra(MediaStore.EXTRA_OUTPUT, uri)
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("", uri)
        return intent
    }

    private fun launchPicker(intent: Intent) {
        try {
            fileChooserLauncher.launch(intent)
        } catch (_: Exception) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
        }
    }

    private fun exitFullscreen() {
        val view = customView ?: return
        (window.decorView as ViewGroup).removeView(view)
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
        hideStatusBarIfNeeded()
    }

    private fun hideStatusBarIfNeeded() {
        if (!ShellConfig.displayJson(config).optBoolean("show_status_bar", true)) {
            WindowCompat.getInsetsController(window, window.decorView)
                .hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && customView == null) hideStatusBarIfNeeded()
    }

    private fun setupBackNavigation() {
        val nav = ShellConfig.navigationJson(config)
        val backHistory = nav.optBoolean("back_history_navigation", true)
        val exitDialog = nav.optBoolean("exit_confirmation_dialog", true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    exitFullscreen()
                } else if (backHistory && webView.canGoBack()) {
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

        startUrl = if ((type == "url" || type == "web_url") && url.isNotBlank()) {
            url
        } else {
            "https://$LOCAL_HOST/${Uri.encode(startFile, "/")}"
        }
        webView.loadUrl(startUrl)
    }

    override fun onStart() {
        super.onStart()
        if (!rendererGone) {
            webView.onResume()
            webView.resumeTimers()
        }
    }

    // onStop, not onPause: permission dialogs must not freeze the page.
    override fun onStop() {
        if (pauseSoundInBg && !rendererGone) {
            webView.evaluateJavascript(
                "document.querySelectorAll('audio,video').forEach(function(m){m.pause()})", null
            )
            webView.onPause()
            if (!keepRunningService) webView.pauseTimers()
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing || !keepRunningService) {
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
