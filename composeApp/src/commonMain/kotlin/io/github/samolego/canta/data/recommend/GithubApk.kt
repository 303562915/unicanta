package io.github.samolego.canta.data.recommend

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** 用户能选的发布通道。 */
enum class ApkChannel { STABLE, DEVELOPMENT }

/** 从某个 GitHub 仓库的 releases 里挑出来的一条可选安装包。 */
data class GithubApk(
    val tag: String,
    val assetName: String,
    val size: Long,
    val downloadUrl: String,
    val publishedAt: String,
    val prerelease: Boolean,
)

/** 资产里那些看着像安装包、其实不是的东西：源码包、符号表、映射表、校验和、签名、清单。 */
private val NOT_AN_APK = listOf("sources", "symbols", "mapping", ".sha256", ".asc", ".json", ".txt")

/**
 * 从 release 的资产里挑一个能直接装的下标；null 表示这个 release 里没有安装包。
 *
 * 规则按先后：
 *   1. 只留名字以 `.apk` 结尾的（忽略大小写），并排掉 [NOT_AN_APK] 里那些；
 *   2. 名字里带 `debug` 的**排在最后而不是排除**：有些仓库只发 debug 包，排除等于说它没有包；
 *   3. 档位：`arm64-v8a` → `universal`/`all` → `armeabi-v7a`/`arm` → 其它 → debug；
 *   4. 同一档取**最大**的那个：一个 release 里几个 APK 同时存在时，最大的是完整包，
 *      其余多半是 split APK 的一支，单独装上去会缺 arm64 那一半。
 */
internal fun pickApkAsset(assets: List<Pair<String, Long>>): Int? {
    fun installable(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".apk") && NOT_AN_APK.none { lower.contains(it) }
    }
    val candidates = assets.indices.filter { installable(assets[it].first) }
    if (candidates.isEmpty()) return null
    return candidates.minWithOrNull(
        compareBy<Int> { apkRank(assets[it].first) }.thenByDescending { assets[it].second },
    )
}

/**
 * 单独一段的 `all`：`app-universal.apk`、`app_all.apk`、`app-all-v2.apk` 都算，
 * 但 `installer.apk`、`small.apk`、`wall.apk` 里的那几个字母不算——子串匹配会把它们抬到
 * universal 那一档，于是一个只有单架构包的 release 会被 `app.apk` 抢在前面选中。
 */
private val UNIVERSAL_ALL = Regex("(^|[-_.])all([-_.]|$)")

/** 一个资产名的档位，越小越优先；档位定义见 [pickApkAsset]。 */
private fun apkRank(assetName: String): Int {
    val name = assetName.lowercase()
    return when {
        "debug" in name -> 4
        "arm64-v8a" in name -> 0
        "universal" in name || UNIVERSAL_ALL.containsMatchIn(name) -> 1
        "armeabi-v7a" in name || "arm" in name -> 2
        else -> 3
    }
}

/**
 * 把 `GET /repos/{owner}/{repo}/releases?per_page=N` 的原样回答解析成一条 [GithubApk]。
 *
 * 手写 JsonElement 而不是 `@Serializable` 模型：这里只用得上七八个字段，GitHub 那份回答里
 * 其它键（`author`、`assets[].uploader`、`body`）每加一个都要改模型，不值得。
 *
 * 选条目的次序：
 *   1. 顶层是数组，`draft == true` 的跳过；
 *   2. [channel] 决定 `prerelease` 要真还是要假；
 *   3. 按 `published_at` 降序取第一条（ISO 时间字符串可以直接比字典序；没有这个字段的排最后）；
 *   4. 从这一条的 `assets[]` 里按 [pickApkAsset] 挑一个，取它的 `browser_download_url`。
 *
 * null 表示「这个仓库没有可直接安装的 APK」：没有该通道的 release、资产里没有安装包、
 * 缺 `browser_download_url`、或者 `tag_name` 为空，都是这一句。
 */
internal fun parseReleases(json: String, channel: ApkChannel): GithubApk? = runCatching {
    // 两种回答形状：`/releases?per_page=N` 给数组，`/releases/latest` 直接给一个对象。
    val releases = when (val root = Json.parseToJsonElement(json)) {
        is JsonArray -> root.mapNotNull { it as? JsonObject }
        is JsonObject -> listOf(root)
        else -> emptyList()
    }.filter { release ->
        if (release["draft"]?.jsonPrimitive?.booleanOrNull == true) return@filter false
        val prerelease = release["prerelease"]?.jsonPrimitive?.booleanOrNull == true
        when (channel) {
            ApkChannel.STABLE -> !prerelease
            ApkChannel.DEVELOPMENT -> prerelease
        }
    }
    // 降序 + 空串排最后：没有 published_at 的条目字典序最小，正好落在末尾。
    val release = releases
        .sortedByDescending { it["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty() }
        .firstOrNull() ?: return null
    val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    if (tag.isEmpty()) return null

    val assets = (release["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    val names = assets.map { asset ->
        asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty() to
            (asset["size"]?.jsonPrimitive?.longOrNull ?: 0L)
    }
    val asset = assets.getOrNull(pickApkAsset(names) ?: return null) ?: return null
    val downloadUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
    if (downloadUrl.isBlank()) return null

    GithubApk(
        tag = tag,
        assetName = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        size = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
        downloadUrl = downloadUrl,
        publishedAt = release["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        prerelease = release["prerelease"]?.jsonPrimitive?.booleanOrNull == true,
    )
}.getOrNull()
