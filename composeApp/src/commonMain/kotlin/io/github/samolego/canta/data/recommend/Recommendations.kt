package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.generated.resources.Res
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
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
    fun matches(needle: String): Boolean {
        val lower = needle.lowercase()
        fun has(value: String) = value.lowercase().contains(lower)
        return has(name) || has(author) || has(summary) || has(license) ||
            replacesPackages.any(::has) || aliases.any(::has) || has(category)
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

@Serializable
data class RecommendedAppSet(
    val version: Int = 1,
    val updated: String = "",
    val apps: List<RecommendedApp> = emptyList(),
)

/**
 * The shipped recommendations, pinned entries first and then one group per category in
 * [CATEGORIES] order, so a reader looking for a file manager is not walked past six video players.
 */
class Recommendations(private val set: RecommendedAppSet) {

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
        const val RESOURCE_PATH = "files/recommended_apps.json"

        /** The category groups, in display order. */
        val CATEGORIES = listOf(
            // 科学上网排第一：这是最常被找的一组，放在最前面进页面就能看到。
            "vpn",
            "ai", "root", "system", "store", "privacy", "files",
            "browser", "input", "office", "dev", "connect",
            "video", "audio", "reading",
        )

        /**
         * 解好的一份留在进程里。
         *
         * 这份目录是打包资源、编译时就固定，可它以前**每进一次页面**都要 `readBytes` + 解码一遍：
         * 解码落在首帧之后那条路径上（`RecommendationsScreen` 的 `LaunchedEffect`），主线程被占住的
         * 那一下正好是用户第一次滑动的时候——表现就是"第一下划不动，只动一点点"。
         */
        private var bundledCache: Recommendations? = null

        /** 后台预热用；同一份不重复解。 */
        private var warming = false
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** The bundled catalog; an unreadable file leaves the page empty rather than crashing. */
        suspend fun bundled(): Recommendations {
            bundledCache?.let { return it }
            // 读文件 + 解析离开主线程（原因见 [bundledCache]）。
            val loaded = withContext(Dispatchers.Default) {
                runCatching {
                    Recommendations(Res.readBytes(RESOURCE_PATH).decodeToString())
                }.getOrDefault(Recommendations(RecommendedAppSet()))
            }
            if (loaded.apps.isNotEmpty()) bundledCache = loaded
            return loaded
        }

        /**
         * 首帧用：已经在进程里解出来的那份，没有就 `null`（调用方再走 [bundled]）。
         *
         * 页面首帧读它，第二次进这一页就不用先空一屏——见 `RecommendationsScreen` 的 `catalog` 初值。
         */
        fun peek(): Recommendations? = bundledCache

        /** App 启动时调一次：目录在后台解好，玩家点进推荐页的那一刻首帧就有内容。 */
        fun warmUp() {
            if (bundledCache != null || warming) return
            warming = true
            scope.launch {
                try {
                    bundled()
                } finally {
                    warming = false
                }
            }
        }
    }
}
