package io.github.samolego.canta.ui.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.samolego.canta.data.community.BrowserVaultCloud
import io.github.samolego.canta.ui.fl.FlProgressBar
import io.github.samolego.canta.ui.theme.CantaTheme
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * 应用内浏览器（Android 系统 WebView，Chromium 内核，无第三方完整浏览器依赖）。
 *
 * 机场详情右上角的「应用内打开」走这里：不跳外部浏览器，也就不会被别人的拦截页挡掉。
 * Cookie 与 localStorage 落在应用自己的 WebView 数据目录里并在离开页面时 flush，
 * 登录一次之后下次打开还是登录态（机场面板普遍靠 Cookie 记住登录）。
 *
 * 功能：地址/搜索栏（输入关键词走 Bing）、书签、历史记录、刷新、用外部浏览器打开、分享链接。
 * 书签与历史只存在本地 SharedPreferences（`in_app_browser`），不上传。
 */
class InAppBrowserActivity : ComponentActivity() {
    private var webView: WebView? = null

    private fun applyEdgeToEdge() {
        // 系统栏透明，靠 Compose 的 safeDrawingPadding 留安全边距（状态栏/导航栏/挖孔/键盘）；
        // 否则 Android 15 会强制铺到状态栏底下，顶栏贴着系统图标。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyEdgeToEdge()
        super.onCreate(savedInstanceState)
        val startUrl = intent.getStringExtra(EXTRA_URL)?.takeIf { isWebUrl(it) }
        if (startUrl == null) {
            finish()
            return
        }
        setContent {
            CantaTheme {
                InAppBrowserScreen(
                    startUrl = startUrl,
                    restoredState = savedInstanceState,
                    onWebViewCreated = { webView = it },
                    onFinish = { finish() },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView?.saveState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 清单里声明了 uiMode 等 configChanges，系统深浅色切换不重建 Activity，
        // 这里重新按当前 uiMode 选状态栏/导航栏图标的明暗。
        applyEdgeToEdge()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        CookieManager.getInstance().flush()
        webView?.let { view ->
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        }
        webView = null
        super.onDestroy()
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

private enum class BrowserPanel { NONE, BOOKMARKS, HISTORY, CREDENTIALS }

/** 应用内浏览器主文档加载失败的记录（用于区分本机无网 / 需 VPN / 站点自身问题）。 */
private data class BrowserLoadFailure(
    val errorCode: Int = 0,
    val httpStatus: Int = 0,
    val description: String = "",
)

private const val HISTORY_LIMIT = 200
private const val SEARCH_URL = "https://www.bing.com/search?q="

internal data class BrowserLink(
    val title: String,
    val url: String,
)

/** 书签与历史：本地 SharedPreferences 里的 JSON 数组，不上传服务器。 */
internal object BrowserStore {
    private const val PREFS = "in_app_browser"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val KEY_HISTORY = "history"

    fun bookmarks(context: Context): List<BrowserLink> = read(context, KEY_BOOKMARKS)
    fun history(context: Context): List<BrowserLink> = read(context, KEY_HISTORY)
    fun saveBookmarks(context: Context, links: List<BrowserLink>) = write(context, KEY_BOOKMARKS, links)
    fun saveHistory(context: Context, links: List<BrowserLink>) = write(context, KEY_HISTORY, links)

    private fun read(context: Context, key: String): List<BrowserLink> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val url = item.optString("url")
                    if (!isWebUrl(url)) continue
                    add(BrowserLink(item.optString("title"), url))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun write(context: Context, key: String, links: List<BrowserLink>) {
        val array = JSONArray()
        links.forEach { link ->
            array.put(JSONObject().put("title", link.title).put("url", link.url))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(key, array.toString())
            .apply()
    }
}

/** 地址栏输入解析：完整网址直接开，像域名的补 https，其余当关键词搜索。 */
internal fun resolveBrowserInput(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (text.contains("://")) return text.takeIf { isWebUrl(it) }
    val looksLikeHost = !text.contains(' ') && (text.contains('.') || text == "localhost" || text.contains(':'))
    return if (looksLikeHost) "https://$text" else SEARCH_URL + Uri.encode(text)
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun InAppBrowserScreen(
    startUrl: String,
    restoredState: Bundle?,
    onWebViewCreated: (WebView) -> Unit,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var address by remember { mutableStateOf(startUrl) }
    var addressFocused by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(BrowserPanel.NONE) }
    var sheetOpen by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var loadFailure by remember { mutableStateOf<BrowserLoadFailure?>(null) }
    var bookmarks by remember { mutableStateOf(BrowserStore.bookmarks(context)) }
    var history by remember { mutableStateOf(BrowserStore.history(context)) }
    var pendingLogin by remember { mutableStateOf<BrowserCredential?>(null) }
    var savedHost by remember { mutableStateOf<String?>(null) }
    var credentials by remember { mutableStateOf(CredentialStore.all(context)) }
    var cloudBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isBookmarked = bookmarks.any { it.url == currentUrl }

    fun submitAddress() {
        val target = resolveBrowserInput(address)
        if (target == null) {
            toast(context, "请输入网址或搜索内容")
            return
        }
        focusManager.clearFocus()
        panel = BrowserPanel.NONE
        address = target
        webView?.loadUrl(target)
    }

    fun toggleBookmark() {
        val url = currentUrl
        if (!isWebUrl(url)) return
        bookmarks = if (isBookmarked) {
            bookmarks.filterNot { it.url == url }
        } else {
            listOf(BrowserLink(pageTitle.ifBlank { url }, url)) + bookmarks
        }
        BrowserStore.saveBookmarks(context, bookmarks)
    }

    fun removeBookmark(url: String) {
        bookmarks = bookmarks.filterNot { it.url == url }
        BrowserStore.saveBookmarks(context, bookmarks)
    }

    fun removeHistory(url: String) {
        history = history.filterNot { it.url == url }
        BrowserStore.saveHistory(context, history)
    }

    fun syncHistoryState() {
        canGoForward = webView?.canGoForward() == true
    }

    fun closePanelOrGoBack() {
        when {
            panel != BrowserPanel.NONE -> panel = BrowserPanel.NONE
            webView?.canGoBack() == true -> {
                webView?.goBack()
                syncHistoryState()
            }
            else -> onFinish()
        }
    }

    fun goHome() {
        panel = BrowserPanel.NONE
        webView?.loadUrl(startUrl)
    }

    fun reloadCurrentPage() {
        loadFailure = null
        loading = true
        progress = 0
        webView?.reload()
    }

    /** 把当前整份账号密码加密后写进云端（失败不抛，只给可选提示）。 */
    fun uploadVault(notify: Boolean = false) {
        if (cloudBusy) return
        val snapshot = credentials
        if (snapshot.isEmpty()) {
            if (notify) toast(context, "本机还没有保存账号密码")
            return
        }
        cloudBusy = true
        scope.launch {
            val token = BrowserVaultCloud.token()
            val blob = CloudVaultCrypto.encrypt(CredentialStore.toJson(snapshot), token)
            val ok = blob != null && BrowserVaultCloud.save(blob)
            cloudBusy = false
            if (notify) {
                toast(
                    context,
                    if (ok) "已加密备份到云端" else "云端备份失败：${BrowserVaultCloud.lastError ?: "请检查网络或身份"}",
                )
            }
        }
    }

    /** 从云端拉回备份，解密后合并进本机（同站点覆盖）。 */
    fun restoreVault() {
        if (cloudBusy) return
        cloudBusy = true
        scope.launch {
            val token = BrowserVaultCloud.token()
            val blob = BrowserVaultCloud.load()
            val plain = blob?.let { CloudVaultCrypto.decrypt(it, token) }
            val restored = plain?.let { CredentialStore.fromJson(it) }
            if (restored == null) {
                cloudBusy = false
                toast(context, if (blob == null) "云端还没有备份，或读取失败" else "云端备份无法解密")
                return@launch
            }
            val count = CredentialStore.merge(context, restored)
            credentials = CredentialStore.all(context)
            cloudBusy = false
            toast(context, "已从云端恢复 $count 条账号密码")
        }
    }

    BackHandler {
        closePanelOrGoBack()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                Lifecycle.Event.ON_PAUSE -> webView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        // 顶栏：状态栏下面留出安全区，地址/搜索胶囊 + 刷新，样式照 Via 的极简顶栏。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(22.dp),
                    ),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = address,
                        onValueChange = { address = it },
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp)
                            .onFocusChanged { addressFocused = it.isFocused },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitAddress() }),
                        decorationBox = { innerTextField ->
                            Box {
                                if (address.isEmpty()) {
                                    Text(
                                        text = "搜索或输入网址",
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
            }
            IconButton(onClick = { reloadCurrentPage() }, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        if (loading) {
            FlProgressBar(progress = progress / 100f)
        } else {
            Spacer(Modifier.height(3.dp))
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
                        val webSettings = settings
                        webSettings.javaScriptEnabled = true
                        webSettings.domStorageEnabled = true
                        webSettings.databaseEnabled = true
                        webSettings.loadWithOverviewMode = true
                        webSettings.useWideViewPort = true
                        webSettings.builtInZoomControls = true
                        webSettings.displayZoomControls = false
                        // target=_blank / window.open 在当前 WebView 里接着开，不另起窗口。
                        webSettings.setSupportMultipleWindows(false)
                        webSettings.javaScriptCanOpenWindowsAutomatically = true
                        webSettings.mediaPlaybackRequiresUserGesture = true
                        webSettings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        webSettings.cacheMode = WebSettings.LOAD_DEFAULT
                        webSettings.allowFileAccess = false
                        webSettings.allowContentAccess = false
                        webSettings.setSupportZoom(true)

                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        val browserView = this
                        // 登录表单提交时，网页钩子把账号密码交回来，由 app 弹窗询问是否保存。
                        // 取用已存密码走原生 evaluateJavascript，不通过这个桥，避免任意网页脚本读到密码库。
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onLoginSubmit(username: String?, password: String?) {
                                    if (password.isNullOrEmpty()) return
                                    Handler(Looper.getMainLooper()).post {
                                        val host = hostOf(browserView.url) ?: return@post
                                        val candidate = BrowserCredential(
                                            host = host,
                                            username = username.orEmpty().trim(),
                                            password = password,
                                        )
                                        if (CredentialStore.get(ctx, host) == candidate) return@post
                                        pendingLogin = candidate
                                    }
                                }
                            },
                            "UniCantaCredentials",
                        )

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val uri = request?.url ?: return false
                                if (isWebUrl(uri.toString())) return false
                                openExternally(ctx, uri)
                                return true
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (url != null && isWebUrl(url)) {
                                    currentUrl = url
                                    if (!addressFocused) address = url
                                }
                                loading = true
                                syncHistoryState()
                                loadFailure = null
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                val finished = view ?: return
                                loading = false
                                progress = 100
                                syncHistoryState()
                                val finalUrl = finished.url ?: url ?: currentUrl
                                if (!isWebUrl(finalUrl)) return
                                currentUrl = finalUrl
                                if (!addressFocused) address = finalUrl
                                val title = finished.title.orEmpty().ifBlank { finalUrl }
                                pageTitle = title
                                history = (listOf(BrowserLink(title, finalUrl)) +
                                    history.filterNot { it.url == finalUrl }).take(HISTORY_LIMIT)
                                BrowserStore.saveHistory(ctx, history)

                                finished.evaluateJavascript(LOGIN_HOOK_JS, null)
                                val credential = hostOf(finalUrl)?.let { CredentialStore.get(ctx, it) }
                                savedHost = credential?.host
                                if (credential != null) {
                                    val script = autofillScript(credential)
                                    finished.evaluateJavascript(script, null)
                                    // SPA 登录页晚一点才渲染出表单：再补填一次（已填过的字段不覆盖）。
                                    Handler(Looper.getMainLooper()).postDelayed({
                                        runCatching {
                                            if (hostOf(finished.url) == credential.host) {
                                                finished.evaluateJavascript(script, null)
                                            }
                                        }
                                    }, 1200)
                                }
                            }

                            override fun doUpdateVisitedHistory(
                                view: WebView?,
                                url: String?,
                                isReload: Boolean,
                            ) {
                                // SPA 的 pushState / replaceState / history.back() 只走这里，不触发整页回调。
                                syncHistoryState()
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame != true) return
                                loadFailure = BrowserLoadFailure(
                                    errorCode = error?.errorCode ?: WebViewClient.ERROR_UNKNOWN,
                                    description = error?.description?.toString().orEmpty(),
                                )
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?,
                            ) {
                                if (request?.isForMainFrame != true) return
                                val response = errorResponse ?: return
                                val code = response.statusCode
                                if (code >= 400) {
                                    loadFailure = BrowserLoadFailure(
                                        httpStatus = code,
                                        description = response.reasonPhrase.orEmpty(),
                                    )
                                }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = title
                            }
                        }
                        setDownloadListener { downloadUrl, _, _, _, _ ->
                            downloadUrl?.let { openExternally(ctx, Uri.parse(it)) }
                        }

                        webView = this
                        onWebViewCreated(this)
                        if (restoredState == null || restoreState(restoredState) == null) {
                            loadUrl(startUrl)
                        }
                        syncHistoryState()
                    }
                },
                update = {},
            )

            when (panel) {
                BrowserPanel.BOOKMARKS -> BrowserLinkPanel(
                    title = "书签",
                    links = bookmarks,
                    emptyText = "还没有书签：在菜单里点「添加书签」",
                    onOpen = { link ->
                        panel = BrowserPanel.NONE
                        webView?.loadUrl(link.url)
                    },
                    onDelete = { link -> removeBookmark(link.url) },
                    onClose = { panel = BrowserPanel.NONE },
                )

                BrowserPanel.HISTORY -> BrowserLinkPanel(
                    title = "历史记录",
                    links = history,
                    emptyText = "还没有浏览记录",
                    onOpen = { link ->
                        panel = BrowserPanel.NONE
                        webView?.loadUrl(link.url)
                    },
                    onDelete = { link -> removeHistory(link.url) },
                    onClear = {
                        history = emptyList()
                        BrowserStore.saveHistory(context, history)
                    },
                    onClose = { panel = BrowserPanel.NONE },
                )

                BrowserPanel.CREDENTIALS -> BrowserCredentialsPanel(
                    credentials = credentials,
                    busy = cloudBusy,
                    onCopy = { credential ->
                        copyText(context, "账号密码", credentialText(credential))
                    },
                    onCopyAll = {
                        if (credentials.isNotEmpty()) {
                            copyText(context, "账号密码", credentials.joinToString("\n\n") { credentialText(it) })
                        }
                    },
                    onDelete = { credential ->
                        CredentialStore.remove(context, credential.host)
                        if (savedHost == credential.host) savedHost = null
                        credentials = CredentialStore.all(context)
                        uploadVault()
                    },
                    onBackup = { uploadVault(notify = true) },
                    onRestore = { restoreVault() },
                    onClose = { panel = BrowserPanel.NONE },
                )

                BrowserPanel.NONE -> Unit
            }

            if (panel == BrowserPanel.NONE) {
                loadFailure?.let { failure ->
                    BrowserLoadErrorPanel(
                        failure = failure,
                        context = context,
                        onRetry = { reloadCurrentPage() },
                        onOpenExternal = { openExternally(context, Uri.parse(currentUrl)) },
                    )
                }
            }
        }

        // 底部工具条：照 Via 的五键布局（后退 / 前进 / 主页 / 书签 / 菜单）。
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = { closePanelOrGoBack() }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "后退",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = {
                        panel = BrowserPanel.NONE
                        webView?.goForward()
                        syncHistoryState()
                    },
                    enabled = canGoForward && panel == BrowserPanel.NONE,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "前进",
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = { goHome() }) {
                    Icon(
                        imageVector = Icons.Filled.Home,
                        contentDescription = "主页",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = {
                    panel = BrowserPanel.BOOKMARKS
                }) {
                    Icon(
                        imageVector = Icons.Filled.Bookmark,
                        contentDescription = "书签",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = { sheetOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.Menu,
                        contentDescription = "菜单",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }

    if (sheetOpen) {
        val actions = buildList {
            add(BrowserSheetAction("书签", Icons.Filled.Star, onClick = { panel = BrowserPanel.BOOKMARKS }))
            add(BrowserSheetAction("历史", Icons.Filled.History, onClick = { panel = BrowserPanel.HISTORY }))
            add(BrowserSheetAction("刷新", Icons.Filled.Refresh, onClick = { reloadCurrentPage() }))
            add(BrowserSheetAction("主页", Icons.Filled.Home, onClick = { goHome() }))
            add(BrowserSheetAction("账号密码", Icons.Filled.Lock, onClick = {
                credentials = CredentialStore.all(context)
                panel = BrowserPanel.CREDENTIALS
            }))
            add(BrowserSheetAction(
                label = if (isBookmarked) "取消书签" else "添加书签",
                icon = if (isBookmarked) Icons.Filled.Star else Icons.Filled.StarBorder,
                onClick = { toggleBookmark() },
            ))
            add(BrowserSheetAction("用浏览器打开", Icons.Filled.OpenInBrowser, onClick = {
                openExternally(context, Uri.parse(currentUrl))
            }))
            add(BrowserSheetAction("分享", Icons.Filled.Share, onClick = { shareUrl(context, currentUrl) }))
            val hostToClear = savedHost
            if (hostToClear != null) {
                add(BrowserSheetAction("清除登录", Icons.Filled.Delete, onClick = {
                    CredentialStore.remove(context, hostToClear)
                    savedHost = null
                    credentials = CredentialStore.all(context)
                    uploadVault()
                    toast(context, "已清除此站登录信息")
                }))
            }
        }
        BrowserActionSheet(
            onDismiss = { sheetOpen = false },
            actions = actions,
        )
    }

    pendingLogin?.let { candidate ->
        AlertDialog(
            onDismissRequest = { pendingLogin = null },
            title = { Text("保存登录信息？") },
            text = {
                Text(
                    "把账号和密码加密保存在本机，下次打开这个网站自动填入。\n\n" +
                        "网站：${candidate.host}\n账号：${candidate.username.ifBlank { "（未识别到）" }}",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val saved = CredentialStore.save(context, candidate)
                    pendingLogin = null
                    if (saved) {
                        savedHost = candidate.host
                        credentials = CredentialStore.all(context)
                        uploadVault()
                        toast(context, "已保存登录信息")
                    } else {
                        toast(context, "保存失败")
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLogin = null }) { Text("不保存") }
            },
        )
    }
}

private data class BrowserSheetAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** Via 风格的底部功能面板：一行四个图标文字按钮。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserActionSheet(
    onDismiss: () -> Unit,
    actions: List<BrowserSheetAction>,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 4.dp, bottom = 20.dp),
        ) {
            actions.chunked(4).forEach { rowActions ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowActions.forEach { action ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    onDismiss()
                                    action.onClick()
                                }
                                .padding(vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = action.label,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(4 - rowActions.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserLinkPanel(
    title: String,
    links: List<BrowserLink>,
    emptyText: String,
    onOpen: (BrowserLink) -> Unit,
    onDelete: (BrowserLink) -> Unit,
    onClose: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (onClear != null) {
                TextButton(onClick = onClear) { Text("清空") }
            }
        }
        if (links.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = emptyText,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(links, key = { it.url }) { link ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(link) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = link.title.ifBlank { link.url },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = link.url,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDelete(link) }) {
                            Icon(Icons.Filled.Close, contentDescription = "删除")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserCredentialsPanel(
    credentials: List<BrowserCredential>,
    busy: Boolean,
    onCopy: (BrowserCredential) -> Unit,
    onCopyAll: () -> Unit,
    onDelete: (BrowserCredential) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
) {
    var revealed by remember { mutableStateOf(setOf<String>()) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = "已保存的账号密码",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCopyAll, enabled = credentials.isNotEmpty()) { Text("复制全部") }
            TextButton(onClick = onBackup, enabled = !busy && credentials.isNotEmpty()) {
                Text(if (busy) "同步中…" else "云备份")
            }
            TextButton(onClick = onRestore, enabled = !busy) { Text("从云端恢复") }
        }
        if (credentials.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "还没有保存过账号密码：在登录页点登录按钮时会询问是否保存",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(credentials, key = { it.host }) { credential ->
                    val shown = credential.host in revealed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = credential.host,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = credential.username.ifBlank { "（无账号）" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (shown) credential.password else "••••••••",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable {
                                    revealed = if (shown) revealed - credential.host else revealed + credential.host
                                },
                            )
                        }
                        TextButton(onClick = { onCopy(credential) }) { Text("复制") }
                        IconButton(onClick = { onDelete(credential) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除")
                        }
                    }
                }
            }
        }
    }
}

private fun credentialText(credential: BrowserCredential): String =
    "网站：${credential.host}\n账号：${credential.username}\n密码：${credential.password}"

private fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    toast(context, "已复制")
}

private fun openExternally(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        toast(context, "没有可用的应用打开这个链接")
    }
}

private fun shareUrl(context: Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching { context.startActivity(Intent.createChooser(send, "分享链接")) }
}

private fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

private fun isWebUrl(url: String): Boolean {
    val scheme = runCatching { Uri.parse(url).scheme?.lowercase() }.getOrNull()
    return scheme == "http" || scheme == "https"
}

/** 取当前网页的 host，去掉 `www.`，与 [CredentialStore] 的键一致。 */
private fun hostOf(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val host = runCatching { Uri.parse(url).host }.getOrNull() ?: return null
    return host.lowercase().removePrefix("www.").takeIf { it.isNotBlank() }
}

private fun autofillScript(credential: BrowserCredential): String =
    AUTOFILL_JS
        .replace("__UC_USERNAME__", JSONObject.quote(credential.username))
        .replace("__UC_PASSWORD__", JSONObject.quote(credential.password))

/** 注入到网页里：监听登录表单提交 / 点登录按钮，把账号密码经 JS 桥交回 app。 */
private const val LOGIN_HOOK_JS = """
(function () {
  if (window.__ucLoginHooked) return;
  window.__ucLoginHooked = true;
  function notify(scope) {
    try {
      if (!scope || !scope.querySelector) return;
      var pwd = scope.querySelector('input[type=password]');
      if (!pwd || !pwd.value) return;
      var username = '';
      var hinted = '';
      var inputs = scope.querySelectorAll('input');
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (el === pwd) break;
        var type = (el.type || 'text').toLowerCase();
        if (type !== 'text' && type !== 'email' && type !== 'tel' && type !== 'number') continue;
        if (el.disabled || !el.value) continue;
        username = el.value;
        var hint = ((el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '') + ' ' +
            (el.getAttribute('autocomplete') || '')).toLowerCase();
        if (/user|email|mail|account|login|phone|mobile|tel|账号|帐号|用户名|邮箱|手机/.test(hint)) {
          hinted = el.value;
        }
      }
      if (hinted) username = hinted;
      if (window.UniCantaCredentials && window.UniCantaCredentials.onLoginSubmit) {
        window.UniCantaCredentials.onLoginSubmit(username, pwd.value);
      }
    } catch (e) {}
  }
  function scopeFor(el) {
    var form = el && el.closest ? el.closest('form') : null;
    if (form) return form;
    var node = el ? el.parentElement : null;
    for (var depth = 0; node && depth < 6; depth++, node = node.parentElement) {
      if (node.querySelector && node.querySelector('input[type=password]')) return node;
    }
    return document;
  }
  document.addEventListener('submit', function (e) {
    if (e.target && e.target.querySelector) notify(e.target);
  }, true);
  document.addEventListener('click', function (e) {
    var target = e.target;
    if (!target || !target.closest) return;
    var button = target.closest('button, input[type=submit], input[type=button], a');
    if (!button) return;
    var form = button.form || (button.closest ? button.closest('form') : null);
    var scope = form || scopeFor(button);
    if (!scope || !scope.querySelector || !scope.querySelector('input[type=password]')) return;
    var label = (button.innerText || button.value || button.getAttribute('aria-label') || '').toLowerCase();
    var type = (button.type || '').toLowerCase();
    var submit = type === 'submit' || (button.tagName === 'BUTTON' && type !== 'button');
    if (submit || /登录|登陆|登入|login|log in|sign in|signin/.test(label)) notify(scope);
  }, true);
})();
"""

/**
 * 打开已保存登录信息的页面时自动填入：只找密码框，用户名取同一表单里密码框之前的文本输入框；
 * 已有内容的字段不覆盖。
 */
private const val AUTOFILL_JS = """
(function () {
  var username = __UC_USERNAME__;
  var password = __UC_PASSWORD__;
  if (!password) return;
  function setValue(el, value) {
    try {
      var desc = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
      if (desc && desc.set) { desc.set.call(el, value); } else { el.value = value; }
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    } catch (e) {
      try { el.value = value; } catch (e2) {}
    }
  }
  var fields = document.querySelectorAll('input[type=password]');
  for (var i = 0; i < fields.length; i++) {
    var pwd = fields[i];
    if (!pwd || pwd.disabled || pwd.readOnly || pwd.value) continue;
    var scope = pwd.form || (pwd.closest ? pwd.closest('form') : null) || pwd.parentElement || document;
    var inputs = scope.querySelectorAll('input');
    var user = null;
    var hinted = null;
    for (var j = 0; j < inputs.length; j++) {
      var el = inputs[j];
      if (el === pwd) break;
      var type = (el.type || 'text').toLowerCase();
      if (type !== 'text' && type !== 'email' && type !== 'tel' && type !== 'number') continue;
      if (el.disabled || el.value || el.offsetParent === null) continue;
      user = el;
      var hint = ((el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '') + ' ' +
          (el.getAttribute('autocomplete') || '')).toLowerCase();
      if (/user|email|mail|account|login|phone|mobile|tel|账号|帐号|用户名|邮箱|手机/.test(hint)) {
        hinted = el;
      }
    }
    if (hinted) user = hinted;
    if (user && username) setValue(user, username);
    setValue(pwd, password);
    break;
  }
})();
"""

/** 主文档加载失败时的诊断页：先分清本机无网 / 站点返回错误 / 直连需 VPN / 已开 VPN 仍不通。 */
@Composable
private fun BrowserLoadErrorPanel(
    failure: BrowserLoadFailure,
    context: Context,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val online = hasInternet(context)
    val vpnActive = isVpnActive(context)
    val title: String
    val body: String
    when {
        !online -> {
            title = "本机网络不可用"
            body = "没有检测到可用的 Wi-Fi / 移动数据，先恢复网络再重试。"
        }
        failure.httpStatus > 0 -> {
            title = "站点返回 HTTP ${failure.httpStatus}"
            body = "已经连到站点，但对方服务器返回错误。多半是机场站点自身或拦截的问题，稍后再试。"
        }
        failure.errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> {
            if (!vpnActive) {
                title = "直连不通，这个机场需要通过 VPN 打开"
                body = "直连 HTTPS 握手失败。该机场可能需要通过 VPN/代理访问，请先开启 VPN 再重试；若已开启仍打不开，可能是机场掉线。"
            } else {
                title = "已连接 VPN，但 HTTPS 握手失败"
                body = "检测到 VPN，HTTPS 仍失败。可能是站点证书过期、域名不匹配，或当前节点不通。"
            }
        }
        failure.errorCode == WebViewClient.ERROR_PROXY_AUTHENTICATION -> {
            title = "代理认证失败"
            body = "VPN/代理要求认证或配置异常，检查代理设置后重试。"
        }
        failure.errorCode == WebViewClient.ERROR_BAD_URL ||
            failure.errorCode == WebViewClient.ERROR_UNSUPPORTED_SCHEME -> {
            title = "网址无法打开"
            body = "站点地址格式不受支持，或链接不是 http/https。"
        }
        !vpnActive -> {
            title = "直连不通，这个机场需要通过 VPN 打开"
            body = "未检测到 VPN，客户端直连站点失败（${failureReasonText(failure)}）。请先开启 VPN/代理后重试；若已开启仍打不开，可能是机场掉线。"
        }
        else -> {
            title = "已连接 VPN，但站点仍打不开"
            body = "检测到 VPN，站点仍无法访问（${failureReasonText(failure)}）。更可能是机场掉线、当前节点不通或站点拦截，可以换节点或稍后重试。"
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onRetry) { Text("重试") }
            TextButton(onClick = onOpenExternal) { Text("用浏览器打开") }
        }
    }
}

private fun failureReasonText(failure: BrowserLoadFailure): String = when {
    failure.httpStatus > 0 -> "HTTP ${failure.httpStatus}"
    failure.errorCode == WebViewClient.ERROR_HOST_LOOKUP -> "域名无法解析（DNS）"
    failure.errorCode == WebViewClient.ERROR_TIMEOUT -> "连接超时"
    failure.errorCode == WebViewClient.ERROR_CONNECT -> "无法连接到站点"
    failure.errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "HTTPS 握手失败"
    failure.errorCode == WebViewClient.ERROR_PROXY_AUTHENTICATION -> "代理认证失败"
    failure.errorCode == WebViewClient.ERROR_UNSUPPORTED_SCHEME -> "不支持的地址协议"
    failure.errorCode == WebViewClient.ERROR_BAD_URL -> "网址格式错误"
    failure.description.isNotBlank() -> failure.description
    else -> "加载失败"
}

private fun isVpnActive(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}.getOrDefault(false)

private fun hasInternet(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return@runCatching true
    val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        ?: return@runCatching false
    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
        // VPN 网络有时不带上层的 VALIDATED 标记，只要求它有 INTERNET 能力。
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } else {
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}.getOrDefault(true)
