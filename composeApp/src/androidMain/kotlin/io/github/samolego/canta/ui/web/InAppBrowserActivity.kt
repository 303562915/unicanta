package io.github.samolego.canta.ui.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.samolego.canta.ui.fl.FlProgressBar
import io.github.samolego.canta.ui.theme.CantaTheme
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

    override fun onCreate(savedInstanceState: Bundle?) {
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

private enum class BrowserPanel { NONE, BOOKMARKS, HISTORY }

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
    var menuOpen by remember { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf(BrowserStore.bookmarks(context)) }
    var history by remember { mutableStateOf(BrowserStore.history(context)) }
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

    BackHandler {
        when {
            panel != BrowserPanel.NONE -> panel = BrowserPanel.NONE
            webView?.canGoBack() == true -> webView?.goBack()
            else -> onFinish()
        }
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
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                if (webView?.canGoBack() == true) webView?.goBack() else onFinish()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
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
            IconButton(onClick = { webView?.reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新")
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "菜单")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isBookmarked) "取消书签" else "添加书签") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Filled.Star else Icons.Filled.StarBorder,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            toggleBookmark()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("书签") },
                        leadingIcon = { Icon(Icons.Filled.Star, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            panel = BrowserPanel.BOOKMARKS
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("历史记录") },
                        leadingIcon = { Icon(Icons.Filled.History, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            panel = BrowserPanel.HISTORY
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("用浏览器打开") },
                        leadingIcon = { Icon(Icons.Filled.OpenInBrowser, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            openExternally(context, Uri.parse(currentUrl))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("分享链接") },
                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            shareUrl(context, currentUrl)
                        },
                    )
                }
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
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                val finished = view ?: return
                                loading = false
                                progress = 100
                                val finalUrl = finished.url ?: url ?: currentUrl
                                if (!isWebUrl(finalUrl)) return
                                currentUrl = finalUrl
                                if (!addressFocused) address = finalUrl
                                val title = finished.title.orEmpty().ifBlank { finalUrl }
                                pageTitle = title
                                history = (listOf(BrowserLink(title, finalUrl)) +
                                    history.filterNot { it.url == finalUrl }).take(HISTORY_LIMIT)
                                BrowserStore.saveHistory(ctx, history)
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

                BrowserPanel.NONE -> Unit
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
