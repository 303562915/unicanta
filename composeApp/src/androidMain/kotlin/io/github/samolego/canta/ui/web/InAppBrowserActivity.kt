package io.github.samolego.canta.ui.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.samolego.canta.data.community.BrowserVaultCloud
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlProgressBar
import io.github.samolego.canta.ui.theme.CantaTheme
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

private enum class BrowserPanel { NONE, LIBRARY, CREDENTIALS }
private enum class BrowserLinkTab { BOOKMARKS, HISTORY }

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
    val time: Long = 0L,
)

/** 一个浏览器标签页（单 WebView 切换 URL，列表持久化到本机）。 */
internal data class BrowserTab(
    val id: Long,
    val url: String,
    val title: String = "",
    val faviconBase64: String = "",
)

/** 书签与历史：本地 SharedPreferences 里的 JSON 数组，不上传服务器。 */
internal object BrowserStore {
    private const val PREFS = "in_app_browser"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val KEY_HISTORY = "history"
    private const val KEY_TABS = "tabs"
    private const val KEY_ACTIVE_TAB = "active_tab_id"

    fun bookmarks(context: Context): List<BrowserLink> = read(context, KEY_BOOKMARKS)
    fun history(context: Context): List<BrowserLink> = read(context, KEY_HISTORY)
    fun saveBookmarks(context: Context, links: List<BrowserLink>) = write(context, KEY_BOOKMARKS, links)
    fun saveHistory(context: Context, links: List<BrowserLink>) = write(context, KEY_HISTORY, links)

    fun tabs(context: Context): List<BrowserTab> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TABS, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optLong("id")
                    val url = item.optString("url")
                    if (id == 0L || !isWebUrl(url)) continue
                    add(BrowserTab(id, url, item.optString("title"), item.optString("favicon")))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun activeTabId(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_ACTIVE_TAB, 0L)

    fun saveTabs(context: Context, tabs: List<BrowserTab>, activeId: Long) {
        val array = JSONArray()
        tabs.forEach { tab ->
            array.put(
                JSONObject()
                    .put("id", tab.id)
                    .put("url", tab.url)
                    .put("title", tab.title)
                    .put("favicon", tab.faviconBase64),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TABS, array.toString())
            .putLong(KEY_ACTIVE_TAB, activeId)
            .apply()
    }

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
                    add(BrowserLink(item.optString("title"), url, item.optLong("time")))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun write(context: Context, key: String, links: List<BrowserLink>) {
        val array = JSONArray()
        links.forEach { link ->
            array.put(
                JSONObject()
                    .put("title", link.title)
                    .put("url", link.url)
                    .put("time", link.time),
            )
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

/** 恢复上次的标签页；本次要打开的机场站点没有旧标签时新开一个，有就切过去。 */
private fun initialBrowserTabs(
    context: Context,
    startUrl: String,
    restoringActivity: Boolean,
): Pair<List<BrowserTab>, Long> {
    val saved = BrowserStore.tabs(context)
    if (saved.isEmpty()) {
        val fresh = BrowserTab(id = 1L, url = startUrl)
        return listOf(fresh) to fresh.id
    }
    if (restoringActivity) {
        val savedActiveId = BrowserStore.activeTabId(context)
        saved.firstOrNull { it.id == savedActiveId }?.let { return saved to it.id }
    }
    val existing = saved.firstOrNull { it.url == startUrl }
    if (existing != null) return saved to existing.id
    val fresh = BrowserTab(id = (saved.maxOfOrNull { it.id } ?: 0L) + 1L, url = startUrl)
    return (saved + fresh) to fresh.id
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
    val initialTabs = remember {
        initialBrowserTabs(context, startUrl, restoringActivity = restoredState != null)
    }
    val initialActiveTab = remember {
        initialTabs.first.firstOrNull { it.id == initialTabs.second } ?: initialTabs.first.first()
    }
    var tabs by remember { mutableStateOf(initialTabs.first) }
    var activeTabId by remember { mutableStateOf(initialTabs.second) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var address by remember { mutableStateOf(initialActiveTab.url) }
    var addressFocused by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(initialActiveTab.url) }
    var pageTitle by remember { mutableStateOf(initialActiveTab.title) }
    var progress by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(BrowserPanel.NONE) }
    var libraryTab by remember { mutableStateOf(BrowserLinkTab.BOOKMARKS) }
    var editingCredential by remember { mutableStateOf<BrowserCredential?>(null) }
    var sheetOpen by remember { mutableStateOf(false) }
    var tabsSheetOpen by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var loadFailure by remember { mutableStateOf<BrowserLoadFailure?>(null) }
    var bookmarks by remember { mutableStateOf(BrowserStore.bookmarks(context)) }
    var history by remember { mutableStateOf(BrowserStore.history(context)) }
    var pendingLogin by remember { mutableStateOf<BrowserCredential?>(null) }
    val loginAttempt = remember { java.util.concurrent.atomic.AtomicReference<BrowserCredential?>(null) }
    var savedHost by remember { mutableStateOf<String?>(null) }
    var credentials by remember { mutableStateOf(CredentialStore.all(context)) }
    var cloudBusy by remember { mutableStateOf(false) }
    var vaultReady by remember { mutableStateOf(false) }
    var vaultRestoring by remember { mutableStateOf(false) }
    var pendingTokenRegistration by remember { mutableStateOf<Pair<String, String>?>(null) }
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
        savedHost = null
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
            tabsSheetOpen -> tabsSheetOpen = false
            sheetOpen -> sheetOpen = false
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
        savedHost = null
        webView?.loadUrl(startUrl)
    }

    fun reloadCurrentPage() {
        loadFailure = null
        loading = true
        progress = 0
        webView?.reload()
    }

    fun persistTabs(newTabs: List<BrowserTab>, newActiveId: Long) {
        tabs = newTabs
        activeTabId = newActiveId
        BrowserStore.saveTabs(context, newTabs, newActiveId)
    }

    fun switchTab(id: Long) {
        val target = tabs.firstOrNull { it.id == id } ?: return
        if (target.id == activeTabId) {
            panel = BrowserPanel.NONE
            return
        }
        persistTabs(tabs, target.id)
        panel = BrowserPanel.NONE
        savedHost = null
        loadFailure = null
        loading = true
        progress = 0
        currentUrl = target.url
        pageTitle = target.title
        address = target.url
        webView?.stopLoading()
        webView?.clearHistory()
        webView?.loadUrl(target.url)
    }

    fun openNewTab() {
        val fresh = BrowserTab((tabs.maxOfOrNull { it.id } ?: 0L) + 1L, startUrl)
        persistTabs(tabs + fresh, fresh.id)
        panel = BrowserPanel.NONE
        savedHost = null
        loadFailure = null
        loading = true
        progress = 0
        currentUrl = startUrl
        pageTitle = ""
        address = startUrl
        webView?.stopLoading()
        webView?.clearHistory()
        webView?.loadUrl(startUrl)
    }

    fun closeTab(id: Long) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val remaining = tabs.filterNot { it.id == id }
        if (remaining.isEmpty()) {
            val fresh = BrowserTab((tabs.maxOfOrNull { it.id } ?: 0L) + 1L, startUrl)
            persistTabs(listOf(fresh), fresh.id)
            if (id == activeTabId) {
                panel = BrowserPanel.NONE
                savedHost = null
                loadFailure = null
                loading = true
                progress = 0
                currentUrl = startUrl
                pageTitle = ""
                address = startUrl
                webView?.stopLoading()
                webView?.clearHistory()
                webView?.loadUrl(startUrl)
            }
            return
        }
        if (id == activeTabId) {
            val next = remaining[index.coerceAtMost(remaining.lastIndex)]
            persistTabs(remaining, next.id)
            panel = BrowserPanel.NONE
            savedHost = null
            loadFailure = null
            loading = true
            progress = 0
            currentUrl = next.url
            pageTitle = next.title
            address = next.url
            webView?.stopLoading()
            webView?.clearHistory()
            webView?.loadUrl(next.url)
        } else {
            persistTabs(remaining, activeTabId)
        }
    }

    var vaultDirty by remember { mutableStateOf(false) }
    var vaultUploading by remember { mutableStateOf(false) }
    var vaultPendingDeletes by remember { mutableStateOf<Set<String>>(emptySet()) }

    /** 把当前账号密码合并进云端；同步中再次修改会在当前请求结束后补传最新版本。 */
    fun uploadVault(notify: Boolean = false, deletedHosts: List<String> = emptyList()) {
        if (deletedHosts.isNotEmpty()) vaultPendingDeletes = vaultPendingDeletes + deletedHosts
        val snapshot = CredentialStore.all(context)
        if (snapshot.isEmpty() && vaultPendingDeletes.isEmpty()) {
            if (notify) toast(context, "本机还没有保存账号密码")
            return
        }
        vaultDirty = true
        if (vaultUploading) return
        vaultUploading = true
        cloudBusy = true
        scope.launch {
            var lastSuccess = false
            var lastError: String? = null
            do {
                vaultDirty = false
                val pending = CredentialStore.all(context)
                val deletes = vaultPendingDeletes
                vaultPendingDeletes = emptySet()
                val token = BrowserVaultCloud.token()
                val blob = CloudVaultCrypto.encrypt(CredentialStore.toJson(pending), token)
                lastSuccess = if (blob == null) {
                    vaultPendingDeletes = vaultPendingDeletes + deletes
                    false
                } else {
                    val ok = BrowserVaultCloud.save(blob, deletes.toList())
                    if (!ok) vaultPendingDeletes = vaultPendingDeletes + deletes
                    ok
                }
                lastError = BrowserVaultCloud.lastError
            } while (vaultDirty)
            vaultUploading = false
            cloudBusy = false
            if (notify) {
                toast(
                    context,
                    if (lastSuccess) "已加密备份到云端" else "云端备份失败：${lastError ?: "请检查网络或身份"}",
                )
            }
        }
    }

    /** 从云端拉回备份，解密后合并进本机；进入浏览器时静默执行。 */
    fun restoreVault(notify: Boolean = true) {
        if (vaultRestoring || cloudBusy) return
        vaultRestoring = true
        cloudBusy = true
        scope.launch {
            try {
                val loaded = loadCloudVault()
                val token = loaded.token
                val blob = loaded.blob
                val plain = loaded.plain
                val restored = plain?.let { CredentialStore.fromJson(it) }
                if (restored == null) {
                    if (notify) {
                        val message = when {
                            token.isEmpty() -> "当前身份还没有准备好，请稍后重试"
                            blob == null && BrowserVaultCloud.lastFailureWasNetwork -> "网络未连接，读取云端失败"
                            blob == null && !BrowserVaultCloud.lastError.isNullOrBlank() ->
                                "云端读取失败：${BrowserVaultCloud.lastError}"
                            blob == null -> "云端没有当前身份的备份"
                            else -> "云端备份无法解密"
                        }
                        toast(context, message)
                    }
                    return@launch
                }
                if (blob != null && !BrowserVaultCloud.rememberToken(token, blob)) {
                    pendingTokenRegistration = token to blob
                }
                val count = CredentialStore.merge(context, restored)
                credentials = CredentialStore.all(context)
                if (notify) toast(context, "已从云端恢复 $count 条账号密码")
            } catch (_: Throwable) {
                if (notify) toast(context, "云端备份读取失败")
            } finally {
                vaultRestoring = false
                cloudBusy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        // 进入浏览器先尝试拉取云端账号密码，合并后再创建 WebView，页面首帧即可自动填充。
        vaultRestoring = true
        cloudBusy = true
        try {
            val loaded = loadCloudVault()
            val restored = loaded.plain?.let { CredentialStore.fromJson(it) }
            if (restored != null && loaded.blob != null) {
                if (!BrowserVaultCloud.rememberToken(loaded.token, loaded.blob)) {
                    pendingTokenRegistration = loaded.token to loaded.blob
                }
                CredentialStore.merge(context, restored)
                credentials = CredentialStore.all(context)
            }
        } catch (_: Throwable) {
            // 离线或云端暂不可用时继续使用本机账号，不阻塞进入网页。
        } finally {
            vaultRestoring = false
            cloudBusy = false
            vaultReady = true
        }
    }

    /** 把刚恢复出来的账号重新填进当前登录页（SPA 页面也可能已经渲染完表单）。 */
    fun applySavedCredentialToCurrentPage() {
        val view = webView ?: return
        val host = hostOf(view.url) ?: return
        val credential = CredentialStore.get(context, host) ?: return
        view.evaluateJavascript(LOGIN_HOOK_JS, null)
        val script = autofillScript(credential)
        view.evaluateJavascript(script, null)
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching {
                if (hostOf(view.url) == credential.host) {
                    view.evaluateJavascript(script, null)
                }
            }
        }, 1200)
    }

    LaunchedEffect(pendingTokenRegistration) {
        val pending = pendingTokenRegistration ?: return@LaunchedEffect
        repeat(3) { attempt ->
            delay(if (attempt == 0) 1_000L else 3_000L)
            if (BrowserVaultCloud.rememberToken(pending.first, pending.second)) {
                pendingTokenRegistration = null
                return@LaunchedEffect
            }
        }
    }

    LaunchedEffect(Unit) {
        // 重装后 token 可能还在由设备键认回，第一次读取云端会落空；本机为空时稍后补拉几次。
        if (CredentialStore.all(context).isNotEmpty()) return@LaunchedEffect
        repeat(3) { attempt ->
            delay(if (attempt == 0) 2_000L else 4_000L)
            if (CredentialStore.all(context).isNotEmpty()) return@LaunchedEffect
            val loaded = try {
                loadCloudVault()
            } catch (_: Throwable) {
                CloudVaultLoad("", null, null)
            }
            val restored = loaded.plain?.let { CredentialStore.fromJson(it) }
            if (!restored.isNullOrEmpty()) {
                val tokenSaved = loaded.blob != null &&
                    BrowserVaultCloud.rememberToken(loaded.token, loaded.blob)
                if (!tokenSaved && loaded.blob != null) {
                    pendingTokenRegistration = loaded.token to loaded.blob
                }
                val count = CredentialStore.merge(context, restored)
                credentials = CredentialStore.all(context)
                if (count > 0) {
                    applySavedCredentialToCurrentPage()
                    return@LaunchedEffect
                }
            }
        }
    }

    val importPasswords = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (raw == null) {
                    toast(context, "读取文件失败")
                    return@launch
                }
                val parsed = parseGooglePasswordCsv(raw)
                if (parsed.credentials.isEmpty()) {
                    toast(context, if (parsed.skipped > 0) "没有找到可导入的网站账号密码" else "文件为空或格式不正确")
                    return@launch
                }
                var imported = 0
                parsed.credentials.forEach { credential ->
                    val existing = CredentialStore.get(context, credential.host)
                    val merged = credential.copy(siteTitle = credential.siteTitle.ifBlank { existing?.siteTitle ?: credential.host })
                    if (CredentialStore.save(context, merged)) imported++
                }
                if (imported > 0) {
                    credentials = CredentialStore.all(context)
                    uploadVault()
                }
                toast(context, "已导入 $imported 条账号密码" + if (parsed.skipped > 0) "，跳过 ${parsed.skipped} 条" else "")
            }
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
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FlBarButton(
                glyph = FlGlyphs.arrowBack,
                contentDescription = "返回",
                onClick = { onFinish() },
                iconSize = 22.dp,
                filled = false,
            )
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
                        imageVector = BrowserIcons.Search,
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
                    imageVector = BrowserIcons.Refresh,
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
            if (!vaultReady) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "正在读取云端账号…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else AndroidView(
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
                                fun onLoginSubmit(username: String?, password: String?, hostname: String?) {
                                    if (password.isNullOrEmpty()) return
                                    Handler(Looper.getMainLooper()).post {
                                        val host = hostname?.trim()?.lowercase()?.removePrefix("www.")
                                            ?.takeIf { it.isNotBlank() }
                                            ?: hostOf(browserView.url)
                                            ?: return@post
                                        val candidate = BrowserCredential(
                                            host = host,
                                            username = username.orEmpty().trim(),
                                            password = password,
                                             siteTitle = pageTitle.ifBlank { CredentialStore.get(ctx, host)?.siteTitle.orEmpty() },
                                             faviconBase64 = tabs.firstOrNull { it.id == activeTabId }
                                                ?.faviconBase64.orEmpty(),
                                        )
                                        val existing = CredentialStore.get(ctx, host)
                                        if (existing != null &&
                                            existing.username == candidate.username &&
                                            existing.password == candidate.password
                                        ) {
                                            loginAttempt.set(null)
                                            return@post
                                        }
                                        // 暂存本次提交；等页面确认登录成功后再询问是否保存或更新。
                                        loginAttempt.set(candidate)
                                    }
                                }

                                @JavascriptInterface
                                fun hasPendingLogin(): Boolean = loginAttempt.get() != null

                                @JavascriptInterface
                                fun onLoginSuccess() {
                                    Handler(Looper.getMainLooper()).post {
                                        val candidate = loginAttempt.getAndSet(null) ?: return@post
                                        val existing = CredentialStore.get(ctx, candidate.host)
                                        if (existing?.username == candidate.username && existing.password == candidate.password) {
                                            return@post
                                        }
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
                                savedHost = null
                                if (url != null && isWebUrl(url) && hostOf(url) == hostOf(tabs.firstOrNull { it.id == activeTabId }?.url)) {
                                    currentUrl = url
                                    if (!addressFocused) address = url
                                    val urlHost = hostOf(url)
                                    val updated = tabs.map { tab ->
                                        if (tab.id == activeTabId) {
                                            val keepIcon = hostOf(tab.url) == urlHost
                                            tab.copy(
                                                url = url,
                                                faviconBase64 = if (keepIcon) tab.faviconBase64 else "",
                                            )
                                        } else {
                                            tab
                                        }
                                    }
                                    tabs = updated
                                    BrowserStore.saveTabs(ctx, updated, activeTabId)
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
                                val activeUrl = tabs.firstOrNull { it.id == activeTabId }?.url
                                if (activeUrl != finalUrl && hostOf(activeUrl) != hostOf(finalUrl)) return
                                currentUrl = finalUrl
                                if (!addressFocused) address = finalUrl
                                val title = finished.title.orEmpty().ifBlank { hostOf(finalUrl).orEmpty() }
                                pageTitle = title
                                hostOf(finalUrl)?.let { host ->
                                    val stored = CredentialStore.get(ctx, host)
                                    if (stored != null && stored.siteTitle.isBlank() && title.isNotBlank()) {
                                        if (CredentialStore.save(ctx, stored.copy(siteTitle = title))) {
                                            credentials = CredentialStore.all(ctx)
                                            uploadVault()
                                        }
                                    }
                                }
                                val updatedTabs = tabs.map { tab ->
                                    if (tab.id == activeTabId) tab.copy(url = finalUrl, title = title) else tab
                                }
                                tabs = updatedTabs
                                BrowserStore.saveTabs(ctx, updatedTabs, activeTabId)
                                val updatedBookmarks = bookmarks.map { bookmark ->
                                    if (bookmark.url == finalUrl && bookmark.title != title) bookmark.copy(title = title) else bookmark
                                }
                                if (updatedBookmarks != bookmarks) {
                                    bookmarks = updatedBookmarks
                                    BrowserStore.saveBookmarks(ctx, updatedBookmarks)
                                }
                                history = (listOf(BrowserLink(title, finalUrl, System.currentTimeMillis())) +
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
                                // 从历史/缓存恢复的页面可能没有重新走 onPageFinished，补一次登录表单钩子（脚本自身幂等）。
                                view?.evaluateJavascript(LOGIN_HOOK_JS, null)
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

                            override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                                val bitmap = icon ?: return
                                if (hostOf(view?.url) != hostOf(tabs.firstOrNull { it.id == activeTabId }?.url)) return
                                val encoded = encodeFavicon(bitmap)
                                if (encoded.isBlank()) return
                                val updatedTabs = tabs.map { tab ->
                                    if (tab.id == activeTabId) tab.copy(faviconBase64 = encoded) else tab
                                }
                                tabs = updatedTabs
                                BrowserStore.saveTabs(ctx, updatedTabs, activeTabId)
                                hostOf(view?.url)?.let { host ->
                                    CredentialStore.get(ctx, host)?.let { saved ->
                                        val updated = saved.copy(
                                            siteTitle = saved.siteTitle.ifBlank { pageTitle },
                                            faviconBase64 = encoded,
                                        )
                                        if (updated != saved && CredentialStore.save(ctx, updated)) {
                                            credentials = CredentialStore.all(ctx)
                                            uploadVault()
                                        }
                                    }
                                }
                            }
                        }
                        setDownloadListener { downloadUrl, _, _, _, _ ->
                            downloadUrl?.let { openExternally(ctx, Uri.parse(it)) }
                        }

                        webView = this
                        onWebViewCreated(this)
                        if (restoredState == null || restoreState(restoredState) == null) {
                            loadUrl(initialActiveTab.url)
                        }
                        syncHistoryState()
                    }
                },
                update = {},
            )

            when (panel) {
                BrowserPanel.LIBRARY -> BrowserLibraryPanel(
                    selectedTab = libraryTab,
                    bookmarks = bookmarks,
                    history = history,
                    onTabSelected = { libraryTab = it },
                    onOpen = { link ->
                        panel = BrowserPanel.NONE
                        webView?.loadUrl(link.url)
                    },
                    onDeleteBookmark = { link -> removeBookmark(link.url) },
                    onDeleteHistory = { link -> removeHistory(link.url) },
                    onClearHistory = {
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
                    onEdit = { editingCredential = it },
                    onImport = {
                        runCatching { importPasswords.launch(arrayOf("*/*")) }.onFailure {
                            toast(context, "没有可用的文件选择器")
                        }
                    },
                    onDeleteSelected = { selected ->
                        selected.forEach { credential ->
                            CredentialStore.remove(context, credential.host)
                            if (savedHost == credential.host) savedHost = null
                        }
                        credentials = CredentialStore.all(context)
                        uploadVault(deletedHosts = selected.map { it.host })
                    },
                    onBackup = { uploadVault(notify = true) },
                    onRestore = { restoreVault() },
                    onClose = { panel = BrowserPanel.NONE },
                )

                BrowserPanel.NONE -> Unit
            }

            if (panel == BrowserPanel.NONE && tabsSheetOpen) {
                BrowserTabsSheet(
                    tabs = tabs,
                    activeId = activeTabId,
                    onSelect = { id ->
                        tabsSheetOpen = false
                        switchTab(id)
                    },
                    onCloseTab = { id -> closeTab(id) },
                    onNewTab = {
                        tabsSheetOpen = false
                        openNewTab()
                    },
                    onDismiss = { tabsSheetOpen = false },
                )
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

        // 底部工具条：照 Via 的五键布局（后退 / 前进 / 主页 / 标签页数量 / 菜单）。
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
                        imageVector = BrowserIcons.ArrowLeft,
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
                        imageVector = BrowserIcons.ArrowRight,
                        contentDescription = "前进",
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = { goHome() }) {
                    Icon(
                        imageVector = BrowserIcons.Home,
                        contentDescription = "主页",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = {
                    panel = BrowserPanel.NONE
                    tabsSheetOpen = true
                }) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .border(
                                width = 1.6.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = RoundedCornerShape(5.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tabs.size.coerceAtMost(99).toString(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                IconButton(onClick = { sheetOpen = true }) {
                    Icon(
                        imageVector = BrowserIcons.Menu,
                        contentDescription = "菜单",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }

    if (sheetOpen) {
        val firstPage = listOf(
            BrowserSheetAction("书签与历史", BrowserIcons.BookMarked, onClick = {
                libraryTab = BrowserLinkTab.BOOKMARKS
                panel = BrowserPanel.LIBRARY
            }),
            BrowserSheetAction("刷新", BrowserIcons.Refresh, onClick = { reloadCurrentPage() }),
            BrowserSheetAction("主页", BrowserIcons.Home, onClick = { goHome() }),
            BrowserSheetAction("账号密码", BrowserIcons.Lock, onClick = {
                credentials = CredentialStore.all(context)
                panel = BrowserPanel.CREDENTIALS
                if (credentials.isEmpty()) restoreVault()
            }),
            BrowserSheetAction(
                label = if (isBookmarked) "取消书签" else "添加书签",
                icon = if (isBookmarked) BrowserIcons.BookmarkCheck else BrowserIcons.Bookmark,
                onClick = { toggleBookmark() },
            ),
            BrowserSheetAction("用浏览器打开", BrowserIcons.External, onClick = {
                openExternally(context, Uri.parse(currentUrl))
            }),
            BrowserSheetAction("分享", BrowserIcons.Share, onClick = { shareUrl(context, currentUrl) }),
        )
        val secondPage = buildList {
            val hostToClear = savedHost
            if (hostToClear != null) {
                add(BrowserSheetAction("清除登录", BrowserIcons.Trash, onClick = {
                    CredentialStore.remove(context, hostToClear)
                    savedHost = null
                    credentials = CredentialStore.all(context)
                    uploadVault(deletedHosts = listOf(hostToClear))
                    toast(context, "已清除此站登录信息")
                }))
            }
        }
        val pages = if (secondPage.isEmpty()) listOf(firstPage) else listOf(firstPage, secondPage)
        BrowserActionSheet(
            onDismiss = { sheetOpen = false },
            pages = pages,
        )
    }

    editingCredential?.let { credential ->
        CredentialEditDialog(
            credential = credential,
            onDismiss = { editingCredential = null },
            onSave = { updated ->
                if (CredentialStore.save(context, updated)) {
                    credentials = CredentialStore.all(context)
                    editingCredential = null
                    uploadVault()
                    toast(context, "已更新 ${updated.siteTitle.ifBlank { updated.host }} 的登录信息")
                } else {
                    toast(context, "更新失败，请检查密码内容")
                }
            },
        )
    }

    pendingLogin?.let { candidate ->
        val saved = CredentialStore.get(context, candidate.host)
        val passwordChanged = saved != null && saved.password != candidate.password
        AlertDialog(
            onDismissRequest = { pendingLogin = null },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = {
                Text(
                    when {
                        saved == null -> "保存登录信息？"
                        passwordChanged -> "密码已变化，是否更新？"
                        else -> "更新登录信息？"
                    },
                )
            },
            text = {
                Text(
                    (when {
                        saved == null -> "把账号和密码加密保存在本机，下次打开这个网站自动填入。"
                        passwordChanged -> "检测到该网站的登录密码已变化，是否更新本机保存的密码并同步到云端？"
                        else -> "检测到此网站已有登录信息，保存后会更新账号或密码。"
                    }) +
                        "\n\n网站：${candidate.siteTitle.ifBlank { candidate.host }}\n域名：${candidate.host}\n账号：${candidate.username.ifBlank { "（未识别到）" }}",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = CredentialStore.save(context, candidate)
                    pendingLogin = null
                    if (ok) {
                        savedHost = candidate.host
                        credentials = CredentialStore.all(context)
                        uploadVault()
                        toast(context, if (passwordChanged) "已更新密码" else "已保存登录信息")
                    } else {
                        toast(context, "保存失败")
                    }
                }) { Text(if (passwordChanged) "更新密码" else "保存") }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserTabsSheet(
    tabs: List<BrowserTab>,
    activeId: Long,
    onSelect: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val visibleTabs = tabs
    val listHeight = (visibleTabs.size * 60).coerceAtMost(360).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .padding(top = 2.dp, bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "标签页 · ${tabs.size}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onNewTab) { Text("＋") }
                TextButton(onClick = onDismiss) { Text("完成") }
            }
            if (visibleTabs.isEmpty()) {
                Text("还没有标签页", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = listHeight),
                ) {
                    items(visibleTabs, key = { it.id }) { tab ->
                        val active = tab.id == activeId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(tab.id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TabSiteIcon(tab)
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tab.title.ifBlank { tab.url },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = tab.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onCloseTab(tab.id) },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = BrowserIcons.Close,
                                    contentDescription = "关闭标签页",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabSiteIcon(tab: BrowserTab) {
    SiteLogo(
        host = hostOf(tab.url).orEmpty(),
        faviconBase64 = tab.faviconBase64,
        modifier = Modifier.size(34.dp),
    )
}

private fun encodeFavicon(bitmap: Bitmap): String = runCatching {
    val scaled = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
    val output = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.PNG, 100, output)
    Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
}.getOrDefault("")

private fun decodeFavicon(encoded: String): ImageBitmap? = runCatching {
    if (encoded.isBlank()) return@runCatching null
    val bytes = Base64.decode(encoded, Base64.NO_WRAP)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

/** Via 风格的底部功能面板：分页、每页两行四个图标文字按钮，左右滑动切换。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserActionSheet(
    onDismiss: () -> Unit,
    pages: List<List<BrowserSheetAction>>,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2.5f)
    val pagerHeight = (120.dp + 44.dp * fontScale)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 4.dp, bottom = 16.dp),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(pagerHeight),
            ) { pageIndex ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    pages.getOrNull(pageIndex).orEmpty().chunked(4).forEach { rowActions ->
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
            if (pages.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(pages.size) { index ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .size(if (pagerState.currentPage == index) 7.dp else 5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (pagerState.currentPage == index) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserLibraryPanel(
    selectedTab: BrowserLinkTab,
    bookmarks: List<BrowserLink>,
    history: List<BrowserLink>,
    onTabSelected: (BrowserLinkTab) -> Unit,
    onOpen: (BrowserLink) -> Unit,
    onDeleteBookmark: (BrowserLink) -> Unit,
    onDeleteHistory: (BrowserLink) -> Unit,
    onClearHistory: () -> Unit,
    onClose: () -> Unit,
) {
    val links = if (selectedTab == BrowserLinkTab.BOOKMARKS) bookmarks else history
    val emptyText = if (selectedTab == BrowserLinkTab.BOOKMARKS) "还没有书签：在菜单里点「添加书签」" else "还没有浏览记录"
    var selectionMode by remember(selectedTab) { mutableStateOf(false) }
    var selectedUrls by remember(selectedTab) { mutableStateOf<Set<String>>(emptySet()) }
    val selected = links.filter { it.url in selectedUrls }
    val allSelected = links.isNotEmpty() && selectedUrls.size == links.size

    LaunchedEffect(selectedTab, links) {
        val validUrls = links.mapTo(mutableSetOf()) { it.url }
        selectedUrls = selectedUrls.intersect(validUrls)
        if (links.isEmpty()) selectionMode = false
    }

    fun leaveSelection() {
        selectionMode = false
        selectedUrls = emptySet()
    }

    fun toggleSelection(url: String) {
        selectedUrls = if (url in selectedUrls) selectedUrls - url else selectedUrls + url
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { if (selectionMode) leaveSelection() else onClose() },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(BrowserIcons.ArrowLeft, contentDescription = if (selectionMode) "退出选择" else "返回", modifier = Modifier.size(20.dp))
            }
            Text(
                if (selectionMode) "已选择 ${selectedUrls.size} 项" else "书签与历史",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (!selectionMode && selectedTab == BrowserLinkTab.HISTORY) {
                TextButton(onClick = onClearHistory, enabled = history.isNotEmpty()) { Text("清空") }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(42.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BrowserLibraryTab(BrowserIcons.Bookmark, "书签", selectedTab == BrowserLinkTab.BOOKMARKS, { onTabSelected(BrowserLinkTab.BOOKMARKS) }, Modifier.weight(1f))
            BrowserLibraryTab(BrowserIcons.History, "历史", selectedTab == BrowserLinkTab.HISTORY, { onTabSelected(BrowserLinkTab.HISTORY) }, Modifier.weight(1f))
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (links.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(emptyText, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val groups = if (selectedTab == BrowserLinkTab.HISTORY) links.groupBy { historyDateLabel(it.time) }.toList() else listOf("" to links)
                LazyColumn(Modifier.fillMaxSize()) {
                    groups.forEach { (label, groupItems) ->
                        if (label.isNotEmpty()) item(key = "date-$label") {
                            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp))
                        }
                        items(groupItems, key = { "${selectedTab.name}-${it.url}" }) { link ->
                            val isSelected = link.url in selectedUrls
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                        else MaterialTheme.colorScheme.background,
                                    )
                                    .combinedClickable(
                                        onClick = { if (selectionMode) toggleSelection(link.url) else onOpen(link) },
                                        onLongClick = {
                                            if (!selectionMode) selectionMode = true
                                            toggleSelection(link.url)
                                        },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (selectionMode) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                            )
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                BrowserIcons.Check,
                                                contentDescription = "已选中",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                }
                                SiteLogo(hostOf(link.url).orEmpty(), modifier = Modifier.size(26.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(link.title.ifBlank { link.url }, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(link.url, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selectionMode) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 3.dp,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = {
                        selectedUrls = if (allSelected) emptySet() else links.mapTo(mutableSetOf()) { it.url }
                    }) { Text(if (allSelected) "取消全选" else "全选") }
                    Text("${selectedUrls.size} 项", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { leaveSelection() }) { Text("取消") }
                    TextButton(
                        onClick = {
                            selected.forEach { link ->
                                if (selectedTab == BrowserLinkTab.BOOKMARKS) onDeleteBookmark(link) else onDeleteHistory(link)
                            }
                            leaveSelection()
                        },
                        enabled = selected.isNotEmpty(),
                    ) {
                        Icon(
                            BrowserIcons.Trash,
                            contentDescription = null,
                            tint = if (selected.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("删除", color = if (selected.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserLibraryTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = contentColor)
        }
    }
}

private fun historyDateLabel(time: Long): String {
    if (time <= 0L) return "更早"
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = time }
    fun sameDay(a: java.util.Calendar, b: java.util.Calendar): Boolean =
        a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    if (sameDay(now, then)) return "今天"
    val yesterday = now.clone() as java.util.Calendar
    yesterday.add(java.util.Calendar.DAY_OF_YEAR, -1)
    if (sameDay(yesterday, then)) return "昨天"
    return java.text.SimpleDateFormat("M月d日 E", java.util.Locale.CHINA).format(java.util.Date(time))
}

@Composable
private fun BrowserTabsPanel(
    tabs: List<BrowserTab>,
    activeId: Long,
    onSelect: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onClosePanel: () -> Unit,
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
            IconButton(onClick = onClosePanel) {
                Icon(BrowserIcons.ArrowLeft, contentDescription = "返回")
            }
            Text(
                text = "标签页",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onNewTab) { Text("新建标签页") }
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(tabs, key = { it.id }) { tab ->
                val active = tab.id == activeId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(tab.id) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tab.title.ifBlank { tab.url.ifBlank { "新标签页" } },
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tab.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (active) {
                        Text(
                            text = "当前",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(onClick = { onCloseTab(tab.id) }) {
                        Icon(BrowserIcons.Close, contentDescription = "关闭标签页")
                    }
                }
            }
        }
    }
}

/** 账号密码列表里每一项前面的站点图标（favicon），取不到时退回首字母。 */
@Composable
private fun SiteLogo(host: String, faviconBase64: String = "", modifier: Modifier = Modifier) {
    var icon by remember(host, faviconBase64) {
        mutableStateOf(decodeFavicon(faviconBase64) ?: FaviconCache.get(host))
    }
    LaunchedEffect(host, faviconBase64) {
        if (icon == null) {
            icon = withContext(Dispatchers.IO) { loadSiteIcon(host) }
        }
    }
    val shape = RoundedCornerShape(8.dp)
    val bitmap = icon
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = modifier.clip(shape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = BrowserIcons.Globe,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private object FaviconCache {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    fun get(host: String): ImageBitmap? = cache[host]
    fun put(host: String, icon: ImageBitmap) {
        cache[host] = icon
    }
}

private fun loadSiteIcon(host: String): ImageBitmap? {
    FaviconCache.get(host)?.let { return it }
    val candidates = listOf(
        "https://$host/favicon.ico",
        "https://www.$host/favicon.ico",
        "https://icons.duckduckgo.com/ip3/$host.ico",
        "https://www.google.com/s2/favicons?sz=64&domain=$host",
    )
    for (url in candidates) {
        val bitmap = runCatching {
            val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 3500
            connection.readTimeout = 3500
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Mozilla/5.0")
            try {
                if (connection.responseCode !in 200..299) return@runCatching null
                connection.inputStream.use { BitmapFactory.decodeStream(it) }
            } finally {
                connection.disconnect()
            }
        }.getOrNull() ?: continue
        val icon = bitmap.asImageBitmap()
        FaviconCache.put(host, icon)
        return icon
    }
    return null
}

@Composable
private fun CredentialEditDialog(
    credential: BrowserCredential,
    onDismiss: () -> Unit,
    onSave: (BrowserCredential) -> Unit,
) {
    var siteTitle by remember(credential.host) { mutableStateOf(credential.siteTitle) }
    var username by remember(credential.host) { mutableStateOf(credential.username) }
    var password by remember(credential.host) { mutableStateOf(credential.password) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更新登录信息") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(credential.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = siteTitle, onValueChange = { siteTitle = it }, label = { Text("网站名称") }, singleLine = true)
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("账号") }, singleLine = true)
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(credential.copy(siteTitle = siteTitle.trim(), username = username.trim(), password = password)) }, enabled = password.isNotEmpty()) { Text("保存更新") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserCredentialsPanel(
    credentials: List<BrowserCredential>,
    busy: Boolean,
    onCopy: (BrowserCredential) -> Unit,
    onCopyAll: () -> Unit,
    onEdit: (BrowserCredential) -> Unit,
    onImport: () -> Unit,
    onDeleteSelected: (List<BrowserCredential>) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
) {
    var selectionMode by remember { mutableStateOf(false) }
    var selectedHosts by remember { mutableStateOf<Set<String>>(emptySet()) }
    val selected = credentials.filter { it.host in selectedHosts }
    val allSelected = credentials.isNotEmpty() && selectedHosts.size == credentials.size

    fun leaveSelection() {
        selectionMode = false
        selectedHosts = emptySet()
    }

    fun toggleSelection(host: String) {
        selectedHosts = if (host in selectedHosts) selectedHosts - host else selectedHosts + host
    }

    LaunchedEffect(credentials) {
        val validHosts = credentials.mapTo(mutableSetOf()) { it.host }
        selectedHosts = selectedHosts.intersect(validHosts)
        if (credentials.isEmpty()) selectionMode = false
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
            IconButton(
                onClick = { if (selectionMode) leaveSelection() else onClose() },
            ) {
                Icon(BrowserIcons.ArrowLeft, contentDescription = if (selectionMode) "退出选择" else "返回")
            }
            Text(
                text = if (selectionMode) "已选择 ${selectedHosts.size} 项" else "账号密码",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (!selectionMode) {
                IconButton(onClick = onImport, enabled = !busy) {
                    Icon(BrowserIcons.FileInput, contentDescription = "导入 Google 密码 CSV")
                }
                IconButton(onClick = onCopyAll, enabled = credentials.isNotEmpty()) {
                    Icon(BrowserIcons.Copy, contentDescription = "复制全部")
                }
            }
        }
        if (!selectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onBackup, enabled = !busy && credentials.isNotEmpty()) {
                    Icon(BrowserIcons.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("上传到云端")
                }
                TextButton(onClick = onRestore, enabled = !busy) {
                    Icon(BrowserIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("从云端下载")
                }
                if (busy) {
                    Text("同步中…", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (credentials.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "本机还没有保存过账号密码。若之前上传过云端，点上方“从云端下载”恢复；也可以在登录页保存，或点右上角导入 Google 密码 CSV。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(credentials, key = { it.host }) { credential ->
                        val isSelected = credential.host in selectedHosts
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                    else MaterialTheme.colorScheme.background,
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) toggleSelection(credential.host)
                                    },
                                    onLongClick = {
                                        if (!selectionMode) selectionMode = true
                                        toggleSelection(credential.host)
                                    },
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (selectionMode) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                        )
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            BrowserIcons.Check,
                                            contentDescription = "已选中",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                            }
                            SiteLogo(
                                host = credential.host,
                                faviconBase64 = credential.faviconBase64,
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = credential.siteTitle.ifBlank { credential.host },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = credential.host,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "${credential.username.ifBlank { "（无账号）" }}  ·  ${credential.password}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!selectionMode) {
                                IconButton(onClick = { onEdit(credential) }, modifier = Modifier.size(30.dp)) {
                                    Icon(BrowserIcons.Pencil, contentDescription = "编辑账号密码", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onCopy(credential) }, modifier = Modifier.size(34.dp)) {
                                    Icon(BrowserIcons.Copy, contentDescription = "复制", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selectionMode) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 3.dp,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = {
                        selectedHosts = if (allSelected) emptySet() else credentials.mapTo(mutableSetOf()) { it.host }
                    }) { Text(if (allSelected) "取消全选" else "全选") }
                    Text("${selectedHosts.size} 项", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { leaveSelection() }) { Text("取消") }
                    TextButton(
                        onClick = {
                            onDeleteSelected(selected)
                            leaveSelection()
                        },
                        enabled = selected.isNotEmpty(),
                    ) {
                        Icon(
                            BrowserIcons.Trash,
                            contentDescription = null,
                            tint = if (selected.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("删除", color = if (selected.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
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

private data class CloudVaultLoad(
    val token: String,
    val blob: String?,
    val plain: String?,
)

/** 读取云端密文；旧 token 加密的密文先用 rekey 换成当前 token 再解一次。 */
private suspend fun loadCloudVault(): CloudVaultLoad {
    val token = BrowserVaultCloud.token()
    var blob = BrowserVaultCloud.load()
    var plain = blob?.let { CloudVaultCrypto.decrypt(it, token) }
    if (blob != null && plain == null && BrowserVaultCloud.rekey()) {
        blob = BrowserVaultCloud.load()
        plain = blob?.let { CloudVaultCrypto.decrypt(it, token) }
    }
    return CloudVaultLoad(token, blob, plain)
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
        window.UniCantaCredentials.onLoginSubmit(username, pwd.value, window.location.hostname);
      }
    } catch (e) {}
  }
  function hasVisiblePassword() {
    var fields = document.querySelectorAll('input[type=password]');
    for (var i = 0; i < fields.length; i++) {
      var el = fields[i];
      if (!el || el.disabled || el.readOnly) continue;
      var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
      if (style && (style.display === 'none' || style.visibility === 'hidden')) continue;
      if (el.offsetParent !== null || (el.getClientRects && el.getClientRects().length)) return true;
    }
    return false;
  }
  function checkLoginSuccess() {
    try {
      var api = window.UniCantaCredentials;
      if (!api || !api.hasPendingLogin || !api.hasPendingLogin()) return;
      var host = window.location.hostname.toLowerCase().replace(/^www\./, '');
      if (!window.__ucLoginHost) {
        window.__ucLoginHost = host;
      } else if (host !== window.__ucLoginHost) {
        window.__ucLoginHost = host;
        api.onLoginSuccess();
      } else if (!hasVisiblePassword()) {
        api.onLoginSuccess();
      }
    } catch (e) {}
  }
  window.__ucLoginHost = window.location.hostname.toLowerCase().replace(/^www\./, '');
  setInterval(checkLoginSuccess, 800);
  setTimeout(checkLoginSuccess, 0);
  document.addEventListener('submit', function () {
    setTimeout(function () {
      try {
        var api = window.UniCantaCredentials;
        if (api && api.hasPendingLogin && api.hasPendingLogin() && !hasVisiblePassword()) api.onLoginSuccess();
      } catch (e) {}
    }, 1000);
  }, true);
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
    var button = target.closest('button, input[type=submit], input[type=button], a, [role=button]');
    if (!button) return;
    var form = button.form || (button.closest ? button.closest('form') : null);
    var scope = form || scopeFor(button);
    if (!scope || !scope.querySelector || !scope.querySelector('input[type=password]')) return;
    var label = (button.innerText || button.value || button.getAttribute('aria-label') || '').toLowerCase();
    var type = (button.type || '').toLowerCase();
    var submit = type === 'submit' || (button.tagName === 'BUTTON' && type !== 'button');
    if (submit || /登\s*录|登\s*陆|登\s*入|login|log\s*in|sign\s*in|signin/.test(label)) notify(scope);
  }, true);
  document.addEventListener('keydown', function (e) {
    if (e.key !== 'Enter') return;
    var el = document.activeElement;
    if (!el || (el.type || '').toLowerCase() !== 'password') return;
    var scope = scopeFor(el);
    if (scope && scope.querySelector && scope.querySelector('input[type=password]')) notify(scope);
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
