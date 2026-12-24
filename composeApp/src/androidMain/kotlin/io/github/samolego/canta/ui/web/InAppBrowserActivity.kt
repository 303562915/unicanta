package io.github.samolego.canta.ui.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * 应用内浏览器（Android 系统 WebView，轻量、不引第三方完整浏览器）。
 *
 * 机场详情右上角的「应用内打开」走这里：不跳外部浏览器，也就不会被别人的拦截页挡掉。
 * Cookie 与 localStorage 落在应用自己的 WebView 数据目录里并在离开页面时 flush，
 * 登录一次之后下次打开还是登录态（机场面板普遍靠 Cookie 记住登录）。
 *
 * 顶栏右上角有「用浏览器打开」，当前页随时可以甩回外部浏览器。
 */
class InAppBrowserActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var titleView: TextView
    private lateinit var progressBar: ProgressBar
    private var initialUrl: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        if (url.isNullOrBlank() || !isWebUrl(url)) {
            finish()
            return
        }
        initialUrl = url

        val background = themeColor(android.R.attr.colorBackground, 0xFFFFFBFE.toInt())
        val accent = themeColor(android.R.attr.colorAccent, 0xFF6750A4.toInt())
        val textColor = themeColor(android.R.attr.textColorPrimary, 0xFF1C1B1F.toInt())
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(background)
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        val backButton = TextView(this).apply {
            text = "←"
            textSize = 23f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            contentDescription = "返回"
            setOnClickListener {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        }
        titleView = TextView(this).apply {
            textSize = 16f
            setTextColor(textColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val browserButton = TextView(this).apply {
            text = "用浏览器打开"
            textSize = 13f
            setTextColor(accent)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener {
                openExternally(Uri.parse(webView.url ?: initialUrl))
            }
        }
        bar.addView(backButton)
        bar.addView(
            titleView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        bar.addView(browserButton)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(
            progressBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)),
        )

        webView = WebView(this)
        root.addView(
            webView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setContentView(root)

        webView.setBackgroundColor(background)
        // 让系统的密码管理器/自动填充能往登录表单里填已存账号密码。
        webView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        // target=_blank / window.open 在当前 WebView 里接着开，不另起窗口。
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.mediaPlaybackRequiresUserGesture = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportZoom(true)

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                if (isWebUrl(uri.toString())) return false
                openExternally(uri)
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar.progress = 100
                progressBar.visibility = View.GONE
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) titleView.text = title
            }
        }
        webView.setDownloadListener { downloadUrl, _, _, _, _ ->
            downloadUrl?.let { openExternally(Uri.parse(it)) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(initialUrl)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.onResume()
    }

    override fun onPause() {
        if (::webView.isInitialized) webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        CookieManager.getInstance().flush()
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun openExternally(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "没有可用的应用打开这个链接", Toast.LENGTH_SHORT).show()
        }
    }

    private fun themeColor(attr: Int, fallback: Int): Int {
        val value = TypedValue()
        return if (theme.resolveAttribute(attr, value, true) && value.data != 0) {
            value.data
        } else {
            fallback
        }
    }

    companion object {
        private const val EXTRA_URL = "url"

        /**
         * 打开应用内浏览器；只接 http/https。返回 false 表示没打开（链接不是网页或启动失败），
         * 调用方可以回落到系统浏览器。
         */
        fun open(context: Context, url: String): Boolean {
            if (!isWebUrl(url)) return false
            val intent = Intent(context, InAppBrowserActivity::class.java).putExtra(EXTRA_URL, url)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}

private fun isWebUrl(url: String): Boolean {
    val scheme = runCatching { Uri.parse(url).scheme?.lowercase() }.getOrNull()
    return scheme == "http" || scheme == "https"
}
