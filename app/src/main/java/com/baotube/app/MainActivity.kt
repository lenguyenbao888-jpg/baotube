package com.baotube.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.math.hypot

class MainActivity : Activity(), SettingsPanel.Host {

    companion object {
        const val HOME = "https://m.youtube.com/?hl=vi&gl=VN"
        private const val BG = "#000000"
        private val ALLOWED_DOMAINS = listOf(
            "youtube.com", "youtube-nocookie.com", "google.com", "gstatic.com",
            "ytimg.com", "googlevideo.com", "googleapis.com", "ggpht.com", "googleusercontent.com"
        )
    }

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var fab: ImageView
    private lateinit var script: String
    private var panel: SettingsPanel? = null
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var hasDocStartScript = false

    override fun attachBaseContext(base: Context) {
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(VI)
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 28) {
            // Cho nội dung tràn cả vùng tai thỏ / camera ở mép màn hình
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        Prefs.init(this)
        SavedStore.init(this)
        script = buildScript()

        root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor(BG)) }
        web = BgWebView(this)
        root.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        applySystemBars()

        setupWebView(web)
        buildFab()
        requestNotificationPermission()

        SavedQueue.play = { id -> openVideo(id) }
        SavedQueue.onStop = { discardPre() }
        Media.handler = { cmd ->
            when (cmd) {
                "next" -> SavedQueue.skip(true)
                "prev" -> SavedQueue.skip(false)
                else -> runCommand(cmd)
            }
        }

        if (Gate.unlocked(this)) {
            if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
                loadFromIntent(intent)
            }
        } else {
            showLock()
        }
    }

    // ------------------------------------------------ Màn hình nhập mã (lần đầu mở app)

    private var lockView: View? = null

    private fun showLock() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
            setPadding(dp(28), dp(90), dp(28), dp(28))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_biem_icon)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(22).toFloat())
                }
            }
        }
        box.addView(logo, LinearLayout.LayoutParams(dp(96), dp(96)))

        val name = android.text.SpannableString("BiEmTube").apply {
            setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), 0, 4, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#0C9448")), 4, 8, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        box.addView(TextView(this).apply {
            text = name; textSize = 26f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(14) })

        box.addView(TextView(this).apply {
            text = "Nhập mã để sử dụng ứng dụng"
            setTextColor(Color.parseColor("#CCFFFFFF")); textSize = 15f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8); bottomMargin = dp(22) })

        val input = EditText(this).apply {
            hint = "Mã"
            setHintTextColor(Color.parseColor("#88FFFFFF"))
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#22FFFFFF"))
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        box.addView(input, LinearLayout.LayoutParams(MATCH, WRAP))

        val err = TextView(this).apply {
            setTextColor(Color.parseColor("#FF8A65")); textSize = 13f
            gravity = Gravity.CENTER
        }
        box.addView(err, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        val btn = TextView(this).apply {
            text = "Vào"
            setTextColor(Color.WHITE); textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#0C9448"))
            }
            setPadding(dp(16), dp(13), dp(16), dp(13))
        }
        box.addView(btn, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        fun submit() {
            val wait = Gate.lockedSeconds(this)
            if (wait > 0) {
                err.text = "Nhập sai nhiều lần. Thử lại sau ${(wait + 59) / 60} phút."
                return
            }
            if (Gate.tryCode(this, input.text.toString())) {
                imm().hideSoftInputFromWindow(input.windowToken, 0)
                root.removeView(box)
                lockView = null
                fab.visibility = View.VISIBLE
                loadFromIntent(intent)
            } else {
                input.text.clear()
                val w2 = Gate.lockedSeconds(this)
                err.text = if (w2 > 0) "Nhập sai nhiều lần. Thử lại sau ${(w2 + 59) / 60} phút." else "Mã không đúng, thử lại."
            }
        }
        btn.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) { submit(); true } else false
        }

        fab.visibility = View.GONE
        lockView = box
        root.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        input.post { input.requestFocus(); imm().showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.data != null && Gate.unlocked(this)) loadFromIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    // Hai vệt sáng chạy quanh nút nổi khi ngăn kéo đóng; khi ngăn kéo mở thì chuyển sang logo trong ngăn kéo
    private var fabGlow: OrbitDrawable? = null
    private val glowTicker = object : Runnable {
        override fun run() {
            val g = fabGlow ?: return
            val open = panel?.isOpen == true
            g.active = !open
            if (!open && fab.visibility == View.VISIBLE) fab.invalidate()
            else if (open) fab.invalidate()   // vẽ lần cuối để xóa vệt
            fab.postDelayed(this, 33)
        }
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        web.resumeTimers()
        fab.removeCallbacks(glowTicker)
        fab.post(glowTicker)
    }

    override fun onPause() {
        super.onPause()
        fab.removeCallbacks(glowTicker)
        // Phát nền bật: không tạm dừng WebView để âm thanh tiếp tục khi tắt màn hình / chuyển app.
        if (!Prefs.backgroundPlay) {
            runCommand("pause")
            web.onPause()
        }
    }

    override fun onDestroy() {
        Media.handler = null
        stopService(Intent(this, PlaybackService::class.java))
        discardPre()
        overlayWeb?.let { root.removeView(overlayBox); it.destroy() }
        root.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            lockView != null -> finish()
            searchBar?.visibility == View.VISIBLE -> hideSearchBar()
            overlayBox?.visibility == View.VISIBLE -> {
                if (overlayWeb?.canGoBack() == true) overlayWeb?.goBack() else closeOverlay()
            }
            customView != null -> exitFullscreen()
            panel?.isOpen == true -> panel?.hide()
            web.canGoBack() -> web.goBack()
            Media.playing && Prefs.backgroundPlay -> moveTaskToBack(true)
            else -> super.onBackPressed()
        }
    }

    // ------------------------------------------------------------------ WebView

    private fun buildScript(): String {
        val js = assets.open("bao.js").bufferedReader().use { it.readText() }
        val css = assets.open("bao.css").bufferedReader().use { it.readText() }
        return js.replace("\"%%CSS%%\"", JSONObject.quote(css))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(w: WebView) {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(w, true)
        }
        ensureVietnamese()

        w.setBackgroundColor(Color.parseColor(BG))
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Bỏ dấu hiệu "wv" để YouTube phục vụ giao diện di động đầy đủ
            userAgentString = WebSettings.getDefaultUserAgent(this@MainActivity)
                .replace("; wv", "")
                .replace(" Version/4.0", "")
        }

        w.addJavascriptInterface(Bridge(w), "BaoBridge")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                w, script,
                setOf("https://m.youtube.com", "https://www.youtube.com", "https://youtube.com")
            )
            hasDocStartScript = true
        }

        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                return handleNavigation(uri)
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (Prefs.blockAds && AdBlock.shouldBlock(uri)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // WebView cũ không hỗ trợ document-start: chèn muộn hơn (script tự chống chạy hai lần)
                if (!hasDocStartScript) view?.evaluateJavascript(script, null)
                pushConfig(w)
                pushSaved(w)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pushConfig(w)
                pushSaved(w)
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    if (w === web) showError() else if (w === pre) discardPre()
                }
            }
        }

        w.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
                if (view == null || customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                view.setBackgroundColor(Color.BLACK)
                root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
                fab.visibility = View.GONE
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                hideSystemBars()
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }

            // Tìm kiếm bằng giọng nói (nút micro của YouTube): xin quyền ghi âm rồi cho trang dùng micro
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                runOnUiThread { handleWebPermission(request) }
            }

            // Tránh poster xám mặc định lúc video đang tải
            override fun getDefaultVideoPoster(): Bitmap =
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
    }

    /** Đặt ngôn ngữ YouTube = tiếng Việt nếu người dùng chưa có tuỳ chọn riêng. */
    private fun ensureVietnamese() {
        val cm = CookieManager.getInstance()
        val existing = cm.getCookie("https://m.youtube.com") ?: ""
        if (!existing.contains("PREF=")) {
            cm.setCookie(
                "https://m.youtube.com",
                "PREF=hl=vi&gl=VN; Domain=.youtube.com; Path=/; Secure; Max-Age=31536000"
            )
            cm.flush()
        }
    }

    private fun handleNavigation(uri: Uri): Boolean {
        val scheme = uri.scheme ?: ""
        if (scheme != "http" && scheme != "https") {
            openExternal(uri)
            return true
        }
        val host = uri.host ?: return false
        if (host == "youtu.be") {
            web.loadUrl(toYoutubeUrl(uri))
            return true
        }
        if (ALLOWED_DOMAINS.any { host == it || host.endsWith(".$it") }) return false
        openExternal(uri)
        return true
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            // không có app nào mở được link này
        }
    }

    private fun loadFromIntent(i: Intent?) {
        val data = i?.data
        web.loadUrl(if (data != null) toYoutubeUrl(data) else HOME)
    }

    private fun toYoutubeUrl(d: Uri): String {
        val host = d.host ?: return HOME
        return when {
            host == "youtu.be" -> "https://m.youtube.com/watch?v=${d.lastPathSegment ?: ""}&hl=vi"
            host == "youtube.com" || host.endsWith(".youtube.com") ->
                d.buildUpon().scheme("https").authority("m.youtube.com").build().toString()
            else -> HOME
        }
    }

    private fun showError() {
        val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
            "<body style='background:#0F0F0F;color:#fff;font-family:sans-serif;text-align:center;padding:48px 24px'>" +
            "<h2>${getString(R.string.err_title)}</h2><p>${getString(R.string.err_msg)}</p>" +
            "<p><a style='color:#12B35A;font-size:18px' href='$HOME'>${getString(R.string.err_retry)}</a></p>" +
            "</body></html>"
        web.loadDataWithBaseURL(HOME, html, "text/html", "utf-8", HOME)
    }

    /** Gửi cấu hình hiện tại xuống trang (áp dụng ngay, không cần tải lại). */
    private fun pushConfig(target: WebView = web) {
        target.evaluateJavascript("window.__baoSetConfig&&window.__baoSetConfig(${Prefs.toJson()})", null)
    }

    private fun runCommand(cmd: String) {
        web.evaluateJavascript("window.__baoCmd&&window.__baoCmd(${JSONObject.quote(cmd)})", null)
    }

    // ------------------------------------------------------- Cầu nối JS <-> app

    /** Các hàm này được gọi từ trang web (luồng nền), nên chỉ đụng tới thứ an toàn đa luồng. */
    inner class Bridge(private val owner: WebView) {
        /** Chạm thật vào WebView tại toạ độ (px CSS của trang), giống ngón tay người dùng. */
        @JavascriptInterface
        fun tapAt(x: Float, y: Float) {
            runOnUiThread {
                val d = resources.displayMetrics.density
                val px = x * d
                val py = y * d
                val t = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, px, py, 0)
                web.dispatchTouchEvent(down)
                down.recycle()
                web.postDelayed({
                    val t2 = SystemClock.uptimeMillis()
                    val up = MotionEvent.obtain(t, t2, MotionEvent.ACTION_UP, px, py, 0)
                    web.dispatchTouchEvent(up)
                    up.recycle()
                }, 70)
            }
        }

        /** Nút "Thu nhỏ" của BiEmTube: ép về chiều dọc rồi trả lại quyền xoay tự do. */
        @JavascriptInterface
        fun backToPortrait() {
            runOnUiThread {
                if (customView != null) exitFullscreen()
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                web.postDelayed({ requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, 1500)
            }
        }

        /** Tìm bằng giọng nói: dùng bộ nhận dạng giọng nói của Android (WebView không có sẵn). */
        @JavascriptInterface
        fun voiceSearch() {
            runOnUiThread {
                try {
                    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói tên bài hát hoặc ca sĩ…")
                    }
                    startActivityForResult(i, 77)
                } catch (e: Exception) {
                    android.widget.Toast.makeText(this@MainActivity, "Máy chưa có tính năng nhận dạng giọng nói", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun openSearch() {
            runOnUiThread { showSearchBar() }
        }

        @JavascriptInterface
        fun getConfig(): String = Prefs.toJson()

        @JavascriptInterface
        fun getSavedIds(): String = JSONArray(SavedStore.ids()).toString()

        /** Bấm dấu trang trên một video: lưu hoặc bỏ lưu. Trả về true nếu giờ đã lưu. */
        @JavascriptInterface
        fun toggleSaved(json: String): Boolean {
            return try {
                val o = JSONObject(json)
                val id = o.optString("id")
                if (id.isEmpty()) return false
                val now = SavedStore.toggle(SavedStore.Item(id, o.optString("title"), o.optString("channel")))
                runOnUiThread { panel?.refreshSaved() }
                now
            } catch (e: Exception) {
                false
            }
        }

        /** Bài vừa phát hết: nếu đang phát danh sách Đã lưu thì chuyển bài. */
        @JavascriptInterface
        fun onEnded(id: String) {
            runOnUiThread { if (owner === web) SavedQueue.onEnded(id) }
        }

        /** Trang đang phát báo sắp hết bài: "pre" = tải sẵn bài kế, "cross" = bắt đầu nối chồng. */
        @JavascriptInterface
        fun nearEnd(id: String, kind: String) {
            runOnUiThread {
                if (owner !== web || !SavedQueue.active || id != SavedQueue.currentId) return@runOnUiThread
                if (kind == "pre") preloadNext() else if (kind == "cross") crossfadeNow()
            }
        }

        /** Trang tải sẵn đã có đủ dữ liệu, sẵn sàng phát. */
        @JavascriptInterface
        fun preReady(id: String) {
            runOnUiThread { if (owner === pre && id == preId) preIsReady = true }
        }

        @JavascriptInterface
        fun onMedia(json: String) {
            if (owner !== web) return
            try {
                val o = JSONObject(json)
                Media.videoId = o.optString("id")
                Media.title = o.optString("title")
                Media.artist = o.optString("artist")
                Media.artUrl = o.optString("art")
                Media.playing = o.optBoolean("playing")
                Media.posMs = (o.optDouble("pos", 0.0) * 1000).toLong()
                Media.durMs = (o.optDouble("dur", 0.0) * 1000).toLong()
            } catch (e: Exception) {
                return
            }
            if (Media.playing || Media.serviceRunning) pokeService()
        }
    }

    private fun pokeService() {
        try {
            startForegroundService(
                Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_UPDATE)
            )
        } catch (e: Exception) {
            // Hệ thống không cho khởi động service lúc này (app ở nền): bỏ qua, lần phát sau sẽ thử lại.
        }
    }

    private var pendingWebPermission: PermissionRequest? = null

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77 && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) openSearchResults(text)
        }
    }

    private fun handleWebPermission(request: PermissionRequest) {
        val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (!wantsAudio) {
            request.deny()
            return
        }
        if (Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
        } else {
            pendingWebPermission?.deny()
            pendingWebPermission = request
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 2) return
        val req = pendingWebPermission ?: return
        pendingWebPermission = null
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            req.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
        } else {
            req.deny()
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }



    // ---------------------------- Kết quả tìm kiếm ở lớp riêng: bài đang nghe không bị ngắt

    private var overlayBox: LinearLayout? = null
    private var overlayWeb: WebView? = null

    private fun mainOnWatch(): Boolean = (web.url ?: "").contains("/watch")

    private fun openSearchResults(q: String) {
        val url = "https://m.youtube.com/results?search_query=" + Uri.encode(q) + "&hl=vi"
        // Đang ở trang xem video: mở kết quả ở lớp riêng để video đang phát vẫn chạy tiếp phía dưới
        if (mainOnWatch()) showOverlay(url) else web.loadUrl(url)
    }

    private fun watchIdOf(url: String?): String? {
        if (url == null) return null
        val u = Uri.parse(url)
        if (u.path != "/watch") return null
        return u.getQueryParameter("v")
    }

    private fun showOverlay(url: String) {
        val box = overlayBox ?: buildOverlay()
        box.visibility = View.VISIBLE
        overlayWeb?.loadUrl(url)
        fab.bringToFront()
        searchBar?.bringToFront()
    }

    private fun closeOverlay() {
        val box = overlayBox ?: return
        box.visibility = View.GONE
        overlayWeb?.loadUrl("about:blank")
        web.requestFocus()
    }

    // Bấm một bài trong kết quả: đóng lớp và phát bài đó ở trình phát chính
    private fun playFromOverlay(id: String) {
        closeOverlay()
        openVideo(id)
    }

    private fun buildOverlay(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = true
        }
        // Không còn thanh "Về bài đang nghe": bấm nút Quay lại của điện thoại để đóng kết quả tìm kiếm

        val ow = WebView(this)
        ow.setBackgroundColor(Color.BLACK)
        CookieManager.getInstance().setAcceptThirdPartyCookies(ow, true)
        ow.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = web.settings.userAgentString
        }
        ow.addJavascriptInterface(Bridge(ow), "BaoBridge")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                ow, script,
                setOf("https://m.youtube.com", "https://www.youtube.com", "https://youtube.com")
            )
        }
        ow.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val id = watchIdOf(uri.toString())
                if (id != null) {
                    playFromOverlay(id)
                    return true
                }
                return handleNavigation(uri)
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (Prefs.blockAds && AdBlock.shouldBlock(uri)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            // YouTube chuyển trang bằng pushState: bắt được cả khi bấm một bài mà không tải lại trang
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                val id = watchIdOf(url)
                if (id != null) runOnUiThread { playFromOverlay(id) }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!hasDocStartScript) view?.evaluateJavascript(script, null)
            }
        }
        box.addView(ow, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        overlayBox = box
        overlayWeb = ow
        return box
    }

    // ------------------------------------------------ Thanh tìm kiếm riêng (bàn phím chắc chắn hiện)

    private var searchBar: LinearLayout? = null
    private var searchInput: EditText? = null

    private fun imm(): InputMethodManager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun showSearchBar() {
        if (searchBar == null) buildSearchBar()
        searchBar?.visibility = View.VISIBLE
        val et = searchInput ?: return
        et.requestFocus()
        et.post { imm().showSoftInput(et, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun hideSearchBar() {
        val bar = searchBar ?: return
        searchInput?.let { imm().hideSoftInputFromWindow(it.windowToken, 0) }
        bar.visibility = View.GONE
        web.requestFocus()
    }

    private fun submitSearch() {
        val q = searchInput?.text?.toString()?.trim().orEmpty()
        if (q.isEmpty()) return
        hideSearchBar()
        openSearchResults(q)
    }

    private fun roundBg(color: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(20).toFloat()
        setColor(color)
    }

    private fun buildSearchBar() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(8), dp(28), dp(8), dp(8))
            elevation = dp(12).toFloat()
            visibility = View.GONE
        }
        val et = EditText(this).apply {
            hint = "Tìm trên BiEmTube"
            setHintTextColor(Color.parseColor("#88FFFFFF"))
            setTextColor(Color.WHITE)
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            isSingleLine = true
            background = roundBg(Color.parseColor("#1A1A1A"))
            setPadding(dp(16), 0, dp(16), 0)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    submitSearch()
                    true
                } else {
                    false
                }
            }
        }
        val go = TextView(this).apply {
            text = "Tìm"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundBg(Color.parseColor("#0C9448"))
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { submitSearch() }
        }
        val close = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            background = roundBg(Color.parseColor("#262626"))
            setOnClickListener { hideSearchBar() }
        }
        bar.addView(et, LinearLayout.LayoutParams(0, dp(42), 1f))
        bar.addView(go, LinearLayout.LayoutParams(WRAP, dp(42)).apply { leftMargin = dp(8) })
        bar.addView(close, LinearLayout.LayoutParams(dp(42), dp(42)).apply { leftMargin = dp(8) })
        root.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        searchBar = bar
        searchInput = et
    }

    // ------------------------------------------------------------ Toàn màn hình

    /** Chế độ thường: ẩn thanh trạng thái (giờ, pin…) để nội dung sát mép trên; vuốt từ trên xuống để xem lại. */
    @Suppress("DEPRECATION")
    private fun hideStatusBarOnly() {
        root.setPadding(0, 0, 0, 0)
        window.statusBarColor = Color.TRANSPARENT
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    /** Mọi trang: hiện giờ + pin, đẩy nội dung xuống dưới thanh trạng thái để không bị che. */
    @Suppress("DEPRECATION")
    private fun showStatusBar() {
        window.statusBarColor = Color.BLACK
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        root.setPadding(0, statusBarHeight(), 0, 0)
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else (24 * resources.displayMetrics.density).toInt()
    }

    private fun applySystemBars() {
        when {
            customView != null -> hideSystemBars()
            else -> showStatusBar()
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        root.setPadding(0, 0, 0, 0)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    @Suppress("DEPRECATION")
    private fun exitFullscreen() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        fab.visibility = View.VISIBLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        applySystemBars()
    }

    // ------------------------------------------- Nút cài đặt nổi (kéo + dính cạnh)

    @SuppressLint("ClickableViewAccessibility")
    private fun buildFab() {
        val size = dp(44)
        fab = ImageView(this).apply {
            setImageResource(R.drawable.ic_bookmark)
            setColorFilter(Color.WHITE)
            val pad = dp(10)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E60C9448"))
            }
            elevation = dp(6).toFloat()
            alpha = 0.85f
            contentDescription = getString(R.string.settings_title)
        }
        fabGlow = OrbitDrawable(resources.displayMetrics.density, -1f, 3f)
        fab.foreground = fabGlow
        root.addView(fab, FrameLayout.LayoutParams(size, size))

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var offX = 0f
        var offY = 0f
        var dragging = false

        fab.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    offX = v.x - e.rawX
                    offY = v.y - e.rawY
                    dragging = false
                    v.animate().cancel()
                    v.alpha = 1f
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > slop) dragging = true
                    if (dragging) {
                        v.x = (e.rawX + offX).coerceIn(0f, (root.width - v.width).toFloat())
                        v.y = (e.rawY + offY).coerceIn(0f, (root.height - v.height).toFloat())
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.alpha = 0.85f
                    if (dragging) {
                        snapFab()
                    } else {
                        v.performClick()
                        openSettings()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 0.85f
                    if (dragging) snapFab()
                    true
                }
                else -> false
            }
        }

        root.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) placeFab()
        }
        root.post { placeFab() }
        applyFabColor()
    }

    private fun placeFab() {
        val w = root.width
        val h = root.height
        if (w == 0 || h == 0) return
        val size = if (fab.width > 0) fab.width else dp(44)
        val margin = dp(2)
        fab.x = if (Prefs.fabRight) (w - size - margin).toFloat() else margin.toFloat()
        fab.y = (Prefs.fabY * (h - size)).coerceIn(0f, (h - size).toFloat())
    }

    private fun snapFab() {
        val w = root.width
        val h = root.height
        if (w == 0 || h == 0) return
        val toRight = fab.x + fab.width / 2f > w / 2f
        val margin = dp(2)
        val targetX = if (toRight) (w - fab.width - margin).toFloat() else margin.toFloat()
        fab.animate().x(targetX).setDuration(180).start()
        Prefs.fabRight = toRight
        Prefs.fabY = (fab.y / (h - fab.height).coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    private fun openSettings() {
        val p = panel ?: SettingsPanel(this, this).also {
            panel = it
            root.addView(it, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        // Bấm nút tròn lần 1: hiện menu; bấm lần 2: đóng lại như bình thường
        if (p.isOpen) {
            p.hide()
        } else {
            p.show()
        }
        fab.bringToFront() // nút luôn nằm trên bảng để bấm lần 2 được
    }

    // ------------------------------------------------- SettingsPanel.Host

    override fun onSettingChanged(key: String) {
        pushConfig()
        // Bật lại chặn quảng cáo: tải lại để video đang mở được xử lý từ đầu
        if (key == "blockAds" && Prefs.blockAds) web.reload()
    }

    override fun goHome() {
        web.loadUrl(HOME)
    }

    override fun reloadPage() {
        web.reload()
    }

    // ------------------------------------------------ Nối bài kiểu liên khúc (danh sách Đã lưu)

    private val FADE_SEC = 3
    private var pre: WebView? = null          // trang tải sẵn bài kế tiếp (nằm dưới trang chính, không thấy)
    private var preId = ""
    private var preIsReady = false

    private fun preloadNext() {
        if (pre != null) return
        val nid = SavedQueue.peekNext() ?: return
        val w = BgWebView(this)
        setupWebView(w)
        pre = w
        preId = nid
        preIsReady = false
        root.addView(w, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        w.loadUrl("https://m.youtube.com/watch?v=$nid&hl=vi&bao_pre=1")
    }

    private fun discardPre() {
        val w = pre ?: return
        pre = null
        preId = ""
        preIsReady = false
        try {
            root.removeView(w)
            w.loadUrl("about:blank")
            w.destroy()
        } catch (e: Exception) {
        }
    }

    /** Còn ~3 giây: nếu bài kế đã tải sẵn thì chuyển bài (openVideo sẽ nối chồng). */
    private fun crossfadeNow() {
        if (pre != null && preIsReady && preId == SavedQueue.peekNext()) SavedQueue.next()
    }

    /** Đưa trang tải sẵn lên làm trang chính: bài mới nhỏ -> to dần, bài cũ to -> nhỏ dần rồi bỏ. */
    private fun promotePre() {
        val nw = pre ?: return
        val old = web
        pre = null
        preId = ""
        preIsReady = false
        root.removeView(nw)
        root.addView(nw, root.indexOfChild(old) + 1, FrameLayout.LayoutParams(MATCH, MATCH))
        web = nw
        nw.evaluateJavascript("window.__baoFadeIn&&window.__baoFadeIn($FADE_SEC)", null)
        old.evaluateJavascript("window.__baoFadeOut&&window.__baoFadeOut($FADE_SEC)", null)
        old.postDelayed({
            try {
                root.removeView(old)
                old.loadUrl("about:blank")
                old.destroy()
            } catch (e: Exception) {
            }
        }, FADE_SEC * 1000L + 600L)
        nw.requestFocus()
    }

    override fun openVideo(id: String) {
        if (pre != null && preIsReady && preId == id) {
            promotePre()
            return
        }
        discardPre()
        web.loadUrl("https://m.youtube.com/watch?v=$id&hl=vi")
    }

    override fun savedChanged() {
        pushSaved()
    }

    override fun profileChanged() {
        applyFabColor()
    }

    /** Nút nổi lấy màu theo màu nền trong Cá nhân. */
    private fun applyFabColor() {
        val c = (PROFILE_COLORS[Prefs.colorIdx] and 0x00FFFFFF) or (0xE6 shl 24)
        (fab.background as? GradientDrawable)?.setColor(c)
    }

    /** Báo cho trang biết video nào đã lưu để tô sáng nút dấu trang. */
    private fun pushSaved(target: WebView = web) {
        target.evaluateJavascript(
            "window.__baoSetSaved&&window.__baoSetSaved(${JSONArray(SavedStore.ids())})", null
        )
    }
}

/**
 * WebView không báo "cửa sổ bị ẩn" cho trang khi tắt màn hình hoặc chuyển app.
 * Nếu không, Chromium coi trang là nền và tự dừng video/âm thanh.
 */
class BgWebView(ctx: Context) : WebView(ctx) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        val hidden = visibility == View.GONE || visibility == View.INVISIBLE
        if (hidden && Prefs.backgroundPlay) return
        super.onWindowVisibilityChanged(visibility)
    }
}
