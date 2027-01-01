package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.community.COMMUNITY_SNAPSHOT_BASE_URL
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json

/**
 * One open-source app worth installing, as shown on the recommendations page: a name, who makes
 * it, one sentence on why it is worth the space, and the page a tap opens in the browser.
 *
 * @param category one of [Recommendations.CATEGORIES]; an app filed under anything else is dropped
 *   rather than shown under a made-up heading.
 * @param mark the one or two characters drawn in the icon tile, since the catalog carries no
 *   images: `星`, `S`, `AM`. Falls back to the first character of [name].
 * @param accent `#RRGGBB` of the icon tile, so each card has a colour of its own.
 * @param featured whether it is pinned above the categories instead of sitting in one.
 */
@Serializable
data class RecommendedApp(
    val id: String,
    val name: String,
    val author: String = "",
    val category: String,
    val url: String,
    val summary: String = "",
    /**
     * 打包在应用里的图标：`files/recommend_icons/<x>.png`，空串 = 没有图。
     *
     * 没有图时界面退回 [mark] 画的占位格子——目录里绝大多数条目本来就只有这一种，所以这个字段
     * 是纯增益，缺了也不会塌。
     */
    val icon: String = "",
    val license: String = "",
    val mark: String = "",
    val accent: String = "",
    val featured: Boolean = false,
    val replacesPackages: List<String> = emptyList(),
    /**
     * 这个项目装上以后的包名（`applicationId`），界面拿它查"本机装没装、装的哪个版本"。
     *
     * 只能手工维护：GitHub 的 release 里没有这个字段，读 APK 又要先下载。空串表示不知道——
     * 那时界面不显示本机版本，等用户真正装过一次由本地记录补上（见 `CantaPlatform.rememberApkInstall`）。
     */
    val packageName: String = "",
    /**
     * 这个条目在中文社区里的**叫法**（例：Hail 口语里叫「雹」「冰雹」，Nightly 叫「夜版」）。
     *
     * 只参与搜索匹配（见 [matches]），不显示在卡片上：名字仍然是官方那个，搜「雹」能找到
     * 「Hail」——这是用户实际会输入的词，光靠英文名搜不到就等于这一条不存在。
     */
    val aliases: List<String> = emptyList(),
    /**
     * 这个条目是不是开源项目。
     *
     * 目录里绝大多数是 GitHub 上的开源项目；也有几款**闭源但好用**（Via 浏览器那种）——它们照样
     * 值得推荐，只是详情页不谈"从 GitHub 下载 / 更新"，只留右上角那条去浏览器的链接，图标上也不
     * 打「开源」标。默认 true：新条目几乎都是开源的，闭源的要显式写 `"openSource": false`。
     */
    val openSource: Boolean = true,
    /** 服务端同步的最新 GitHub release tag；非 GitHub 项目或尚未查询到时为空。 */
    val latestVersion: String? = null,
    /** 最新 tag 是否预发布版。 */
    val latestPrerelease: Boolean = false,
    /** 此应用的累计下载数；仅统计本应用完成的 APK 下载，未知时为空。 */
    val downloadCount: Long? = null,
    /**
     * README 原文（Markdown，图片地址已转成可直连的绝对地址，截断到几千字），README 那一格用
     * `MiniMarkdown` 渲染；空串 = 没有。由 `tools/enrich-recommend-readmes.py` 从 GitHub README
     * 生成，经 D1 目录下发。
     */
    val readmeMarkdown: String = "",
    /** 仓库主页（GitHub 仓库设置里的 homepage）；空串 = 没有。 */
    val homepage: String = "",
    /** 主要开发语言（GitHub 识别）；空串 = 未知。 */
    val language: String = "",
    /** GitHub Star 数；null = 未知。 */
    val stars: Int? = null,
    /** 仓库 topics / 标签；空表 = 没有。 */
    val topics: List<String> = emptyList(),
    /** 仓库最近一次 push 的日期（YYYY-MM-DD）；空串 = 未知。 */
    val repoUpdatedAt: String = "",
) {
    /** What to draw in the tile: the catalog's mark, or the first character of the name. */
    val tileMark: String
        get() = mark.ifBlank { name.trim().take(1) }.ifBlank { "?" }

    /**
     * Whether [needle] (already trimmed, not lower-cased) is found in anything this entry says
     * about itself. Package names are searched as well as prose: pasting a package from a debloat
     * list is a common way to arrive at this page.
     *
     * [aliases] 也算：中文社区里的叫法（「雹」= Hail）不是官方名，但用户就是按那个词来搜的。
     */
    fun matches(needle: String, categoryLabel: String = ""): Boolean {
        val lower = needle.lowercase()
        fun has(value: String) = value.lowercase().contains(lower)
        return has(name) || has(author) || has(summary) || has(license) ||
            replacesPackages.any(::has) || aliases.any(::has) || has(category) || has(categoryLabel)
    }

    /**
     * Which of [replacesPackages] this phone still has, in the order the entry lists them.
     *
     * "Install this and you can drop those" is only an instruction while those packages are still
     * installed: once they are gone there is no next step left to point at, and the page keeps the
     * entry quiet. The match is exact — package names are lower-case and case-sensitive — because a
     * near miss here would send the reader to the detail page of an app that is not there.
     */
    fun installedReplacements(installed: Set<String>): List<String> =
        replacesPackages.filter { it in installed }
}

/** Fresh server metadata for one app; values stay nullable when no trustworthy source exists. */
@Serializable
data class RecommendAppMetadata(
    val project: String,
    @SerialName("latest_version") val latestVersion: String? = null,
    val prerelease: Boolean = false,
    @SerialName("download_count") val downloadCount: Long = 0L,
)

@Serializable
data class RecommendedAppSet(
    val version: Int = 1,
    val updated: String = "",
    // 只接受明确给出的列表，避免把缺少 apps 的错误响应当成空目录写入缓存。
    @kotlinx.serialization.Required val apps: List<RecommendedApp> = emptyList(),
)

/**
 * The shipped recommendations, pinned entries first and then one group per category in
 * [CATEGORIES] order, so a reader looking for a file manager is not walked past six video players.
 */
class Recommendations(private val set: RecommendedAppSet) {

    sealed interface LoadResult {
        data class Available(val catalog: Recommendations) : LoadResult
        data object Unavailable : LoadResult
    }

    constructor(json: String) : this(
        Json { ignoreUnknownKeys = true }.decodeFromString(RecommendedAppSet.serializer(), json)
    )

    /** Every app of the catalog, in the order the file lists them. */
    val apps: List<RecommendedApp> get() = set.apps

    /** The pinned apps, in file order; they stay inside their own category on the page. */
    val featured: List<RecommendedApp> get() = set.apps.filter { it.featured }

    /**
     * The catalog's apps grouped by category, in [CATEGORIES] order; empty groups are left out.
     *
     * 推荐（`featured`）的条目**不单独成组**：它们照旧留在自己的分类里，页面只把介绍文字换成
     * 另一种颜色认出来（见 `RecommendationsScreen` 的卡片）。这样一屏只有一种层级——分类，
     * 不用先读"本站推荐"再读"系统与性能"两块标题。
     */
    fun grouped(): List<Pair<String, List<RecommendedApp>>> {
        val byCategory = set.apps.groupBy { it.category }
        return CATEGORIES.mapNotNull { category ->
            byCategory[category]?.let { category to it }
        }
    }

    /**
     * What a search box keeps: the entries whose name, author, summary or replaced package names
     * contain [query], case-insensitively.
     *
     * The package names are searched too, because that is what someone pasting "com.miui.analytics"
     * from a debloat list is actually looking for — the app that replaces it.
     */
    fun search(query: String): List<RecommendedApp> {
        val needle = query.trim()
        if (needle.isEmpty()) return set.apps
        return set.apps.filter { it.matches(needle) }
    }

    companion object {
        /** The category groups, in display order. */
        val CATEGORIES = listOf(
            // 科学上网排第一：这是最常被找的一组，放在最前面进页面就能看到。
            "vpn",
            "ai", "root", "privilege", "system", "store", "privacy", "files", "tools",
            "browser", "input", "office", "dev", "connect",
            "video", "audio", "media", "reading",
        )

        /** 有网时从 D1 接口拿到的目录；进程内留一份，60 秒内复用，过期走 ETag 条件请求。 */
        private var cached: Recommendations? = null
        private var cachedAt: Long = 0L
        private var cachedEtag: String? = null
        private var failedAt: Long = 0L
        private val loadMutex = Mutex()

        /** 后台预热用；同一份不重复解 / 不重复拉。 */
        private var warming = false
        private var storage: AppBlobStorage? = null
        private const val REMOTE_URL = "$COMMUNITY_SNAPSHOT_BASE_URL/api/v1/recommended-apps"
        private const val ONLINE_TIMEOUT_MS = 5_000L
        private const val CACHE_TTL_MS = 60_000L
        private const val RETRY_BACKOFF_MS = 30_000L
        private val json = Json { ignoreUnknownKeys = true }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val onlineClient: HttpClient by lazy { HttpClient() }

        /**
         * 有网时读 D1 的推荐目录并落盘缓存，断网时用磁盘上最后一次成功的缓存。
         * 没有网络也没有缓存（首次安装）时返回空目录，不再读取随包的 JSON。
         */
        suspend fun load(force: Boolean = false): Recommendations =
            when (val result = loadResult(force)) {
                is LoadResult.Available -> result.catalog
                LoadResult.Unavailable -> Recommendations(RecommendedAppSet())
            }

        /** Keeps a successful empty catalog distinct from a failed request with no fallback. */
        suspend fun loadResult(force: Boolean = false): LoadResult =
            loadMutex.withLock {
                val now = currentTimeMillis()
                val fresh = cached != null && now - cachedAt < CACHE_TTL_MS
                val backingOff = failedAt != 0L && now - failedAt < RETRY_BACKOFF_MS
                if (force || (!fresh && !backingOff)) {
                    fetchOnline()?.let { return@withLock LoadResult.Available(it) }
                }
                // 内存里可能有比磁盘更新的目录（例如上一次写盘失败）。
                cached?.let { return@withLock LoadResult.Available(it) }
                val fallback = diskCached() ?: return@withLock LoadResult.Unavailable
                cached = fallback
                cachedEtag = null
                LoadResult.Available(fallback)
            }

        /** 网络优先读取；成功就写内存、落盘并返回，失败返回 null。 */
        private suspend fun fetchOnline(): Recommendations? {
            var notModified = false
            var responseEtag: String? = null
            val text = try {
                withTimeoutOrNull(ONLINE_TIMEOUT_MS) {
                    val response = onlineClient.get(REMOTE_URL) {
                        cachedEtag?.let { header(HttpHeaders.IfNoneMatch, it) }
                    }
                    when {
                        response.status == HttpStatusCode.NotModified -> {
                            notModified = true
                            null
                        }
                        response.status.isSuccess() -> {
                            responseEtag = response.headers[HttpHeaders.ETag]
                            response.bodyAsText()
                        }
                        else -> null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (notModified) {
                val existing = cached
                if (existing != null) {
                    cachedAt = currentTimeMillis()
                    failedAt = 0L
                    return existing
                }
                failedAt = currentTimeMillis()
                return null
            }
            val fresh = text?.let(::parse)
            if (fresh == null) {
                failedAt = currentTimeMillis()
                return null
            }
            cached = fresh
            cachedAt = currentTimeMillis()
            failedAt = 0L
            cachedEtag = responseEtag
            persist(fresh)
            return fresh
        }

        internal fun parse(text: String): Recommendations? =
            runCatching { Recommendations(json.decodeFromString(RecommendedAppSet.serializer(), text)) }
                .getOrNull()

        private fun diskCached(): Recommendations? {
            val bytes = runCatching { storage?.read() }.getOrNull() ?: return null
            if (bytes.isEmpty()) return null
            return runCatching { parse(bytes.decodeToString()) }.getOrNull()
        }

        private suspend fun persist(catalog: Recommendations) {
            val sink = storage ?: return
            val text = runCatching {
                json.encodeToString(RecommendedAppSet.serializer(), catalog.set)
            }.getOrNull() ?: return
            runCatching { sink.write(text.encodeToByteArray()) }
        }

        /**
         * 首帧用：内存里的或盘上的缓存，同步返回，不等网络。
         *
         * 页面首帧读它，随后 [load] 会优先用远端结果替换。
         */
        fun peek(): Recommendations? = cached ?: diskCached()

        /** 接上落盘；App 启动时调一次（见 `CantaAppDependencies`）。 */
        fun bind(storage: AppBlobStorage) {
            this.storage = storage
            if (cached == null) cached = diskCached()
        }

        /** App 启动时调一次：后台先拉远端 / 读缓存，进入推荐页时首帧就有内容。 */
        fun warmUp() {
            if (warming) return
            warming = true
            scope.launch {
                try {
                    load()
                } finally {
                    warming = false
                }
            }
        }
    }
}
