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
    /**
     * 这个资产是给哪个架构编的：`arm64-v8a` / `armeabi-v7a` / `x86_64` / `x86` / `universal`，
     * 认不出来是空串。
     *
     * 存的是**能直接展示的**字符串，界面要说的就是"为你选的 arm64-v8a 包"：手上这个包装不装得上，
     * 从资产名里就看得出来，不必等 `pm install` 回一句 `INSTALL_FAILED_NO_MATCHING_ABIS`
     * 才知道挑错了（见 [abiOf]）。
     */
    val abi: String = "",
)

/**
 * 一次查询的结论。
 *
 * 分成四种而不是一个 `null`：「没有这个通道的 release」「有 release 但没挂 APK」「回答认不出来」
 * 对用户是三件完全不同的事，只有把它们分开，页面上那句话才能告诉人下一步该点哪里。
 * 用一句「这个仓库没有可直接安装的 APK 附件」盖住全部，是上一版最容易被问「咋回事」的地方。
 */
sealed interface ReleasePick {
    /** 挑到了一个能直接装的包。 */
    data class Found(val apk: GithubApk) : ReleasePick

    /** 这个通道一条 release 都没有（稳定版常见于「只发预发布」的仓库，开发版反过来）。 */
    data object NoRelease : ReleasePick

    /** 有 release，但资产里没有 `.apk`：只发了源码包、符号表或校验和。 */
    data object NoApk : ReleasePick

    /**
     * 挂了 APK，但没有一个是这台设备装得上的：例如只有 `x86_64` 包，而手机是 arm。
     *
     * 与 [NoApk] 分开，是因为两件事对用户完全不同：一个说"这个项目没发安装包"，一个说
     * "发了，但没有给你的机器的" —— 后者值得去 Release 页面看一眼。
     */
    data object WrongAbi : ReleasePick

    /** 回答不是 JSON，或者结构不像 releases。 */
    data object BadAnswer : ReleasePick
}

/** 资产里那些看着像安装包、其实不是的东西：源码包、符号表、映射表、校验和、签名、清单。 */
private val NOT_AN_APK = listOf("sources", "symbols", "mapping", ".sha256", ".asc", ".json", ".txt")

/**
 * 一个架构在资产名里可能出现的几种写法。
 *
 * **顺序有用**：`x86_64` 必须排在 `x86` 前面，否则 `app-x86_64.apk` 会被当成 32 位的 x86，
 * 在一台只有 x86 的模拟器上被选中、在真机上却是另一回事。
 */
private val ABI_MARKERS: List<Pair<String, List<String>>> = listOf(
    "arm64-v8a" to listOf("arm64-v8a", "arm64"),
    "armeabi-v7a" to listOf("armeabi-v7a", "armv7", "armeabi"),
    "x86_64" to listOf("x86_64"),
    "x86" to listOf("x86"),
)

/** 名字里标着的是哪个架构；`""` 表示一个标记都没有（`universal` 也留给 [abiOf] 判）。 */
private fun abiMarkerOf(name: String): String =
    ABI_MARKERS.firstOrNull { (_, markers) -> markers.any { it in name } }?.first.orEmpty()

/**
 * 资产名标注的架构；`""` 表示认不出来（一个标记都没有）。
 *
 * 单独提出来是因为它有两个用处：挑包时判"这台机器装不装得上"，以及把结论写进 [GithubApk.abi]
 * 让界面能说"为你选的 arm64-v8a 包"。两处必须是同一个判断——页面上写着 arm64、挑的却是别的包，
 * 比什么都不说更糟。
 */
internal fun abiOf(assetName: String): String {
    val name = assetName.lowercase()
    val marker = abiMarkerOf(name)
    if (marker.isNotEmpty()) return marker
    // `universal` / `all`：一个包装所有架构，单独成一类；`all` 要单独分词（见 [UNIVERSAL_ALL]）。
    return if ("universal" in name || UNIVERSAL_ALL.containsMatchIn(name)) "universal" else ""
}

/** [abiOf] 在 [abis] 那一边的写法：`arm64-v8a` 认成自己，`armeabi`（Android 的遗留条目）认成 `armeabi-v7a`。 */
private fun abiKeyOf(abi: String): String {
    val lower = abi.lowercase()
    return abiMarkerOf(lower).ifEmpty { lower }
}

/** 名字标着的架构，[abis]（已小写）里有没有能跑它的。没有标记的包谁都能装。 */
private fun runsOnAssetAbi(name: String, abis: List<String>): Boolean {
    val marker = abiMarkerOf(name)
    if (marker.isEmpty()) return true
    return abis.any { abi -> abiKeyOf(abi) == marker }
}

/**
 * 从 release 资产里挑一个**这台设备装得上**的 APK 的下标。
 *
 * [abis] 是本机支持的 ABI，最优先的在前（Android 的 `Build.SUPPORTED_ABIS`）。
 * 空表表示平台没有这个概念或在测试里，退回"按名称档位猜"。
 *
 * 规则按先后：
 *   1. 只留名字以 `.apk` 结尾的（忽略大小写），并排掉 [NOT_AN_APK] 里那些；
 *   2. 名字里标着**本机没有**的架构（abi 里没有 `x86_64`、资产名却带 `x86_64`）→ **排除**：
 *      选中它等于下载一个 `pm install` 必然拒绝的包，比"这儿没有包"更让人摸不着头脑；
 *   3. 按 [abis] 的顺序定档（含 `abis[0]` 的标记 → rank 0，含 `abis[1]` → rank 1…），
 *      **不写死** arm64 一定第一：32 位机和 x86 模拟器各有一份自己的顺序；
 *   4. `universal`/`all`（[UNIVERSAL_ALL] 分词判，免得 `installer`/`small` 误命中）或**完全没有
 *      架构标记** → 中间档：一个包装所有架构，但它比不过一个正好为这台机器编的包；
 *   5. 其余认不出的 → 最后，但仍然可选；
 *   6. 名字里带 `debug` 的**排在最后而不是排除**：有些仓库只发 debug 包，排除等于说它没有包；
 *   7. 同一档取**最大**的那个：一个 release 里几个 APK 同时存在时，最大的是完整包，
 *      其余多半是 split APK 的一支，单独装上去会缺 arm64 那一半。
 */
internal fun pickApkAsset(assets: List<Pair<String, Long>>, abis: List<String> = emptyList()): Int? {
    fun installable(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".apk") && NOT_AN_APK.none { lower.contains(it) }
    }
    val candidates = assets.indices.filter { installable(assets[it].first) }
    if (candidates.isEmpty()) return null
    val supported = abis.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    // 没有本机 ABI（桌面 / 网页 / 测试）→ 保持原来的纯名称档位，别在这里改变既有行为。
    if (supported.isEmpty()) {
        return candidates.minWithOrNull(
            compareBy<Int> { apkRank(assets[it].first) }.thenByDescending { assets[it].second },
        )
    }
    // 装不上的架构整个排掉；排完之后一个都不剩，就是"这个 release 没有这台机器能装的包"。
    val usable = candidates.filter { runsOnAssetAbi(assets[it].first.lowercase(), supported) }
    if (usable.isEmpty()) return null
    return usable.minWithOrNull(
        compareBy<Int> { abiRank(assets[it].first, supported) }.thenByDescending { assets[it].second },
    )
}

/**
 * 单独一段的 `all`：`app-universal.apk`、`app_all.apk`、`app-all-v2.apk` 都算，
 * 但 `installer.apk`、`small.apk`、`wall.apk` 里的那几个字母不算——子串匹配会把它们抬到
 * universal 那一档，于是一个只有单架构包的 release 会被 `app.apk` 抢在前面选中。
 */
private val UNIVERSAL_ALL = Regex("(^|[-_.])all([-_.]|$)")

/** 一个资产名的档位，越小越优先；档位定义见 [pickApkAsset]。**只在 [abis] 为空时用**。 */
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
 * 一个资产名在「本机 ABI 优先」下的档位，越小越优先；档位定义见 [pickApkAsset]。
 *
 * 档位就是它在 [abis] 里的下标，所以调用方给的顺序（`Build.SUPPORTED_ABIS`）直接决定谁先被选：
 * 32 位机上 `armeabi-v7a` 是 0，x86 模拟器上 `x86` 是 0。`abis` 之外的三个值：
 * `size` = universal/无标记这一档，`size + 1` = 认不出的，`size + 2` = debug。
 */
private fun abiRank(assetName: String, abis: List<String>): Int {
    val name = assetName.lowercase()
    // `debug` 永远最末：有些仓库只发 debug 包，排除等于说它没有包；但它从来不是首选。
    if ("debug" in name) return abis.size + 2
    val marker = abiMarkerOf(name)
    // universal / all / 完全没有架构标记：中间档，在所有支持的 ABI 之后、在认不出的之前。
    if (marker.isEmpty()) return abis.size
    val index = abis.indexOfFirst { abi -> abiKeyOf(abi) == marker }
    // 认不出的（ABI 表里没有的那种）落在最后，但仍然可选：宁可装个说不清的，也别一个都不给。
    return if (index >= 0) index else abis.size + 1
}

/**
 * 把 GitHub releases 的回答解析成一条 [GithubApk]。
 *
 * 手写 JsonElement 而不是 `@Serializable` 模型：这里只用得上七八个字段，GitHub 那份回答里
 * 其它键（`author`、`assets[].uploader`、`body`）每加一个都要改模型，不值得。
 *
 * 两种回答形状都吃：`/releases?per_page=N` 给数组，`/releases/latest` 直接给一个对象。
 * 选条目的次序：
 *   1. 顶层是数组，`draft == true` 的跳过；
 *   2. [channel] 决定 `prerelease` 要真还是要假；
 *   3. 按 `published_at` 降序取第一条（ISO 时间字符串可以直接比字典序；没有这个字段的排最后）；
 *   4. 从这一条的 `assets[]` 里按 [pickApkAsset] 挑一个（[abis] 一起传下去），取它的
 *      `browser_download_url`；[abiOf] 认出来的架构写进 [GithubApk.abi]。
 */
internal fun parseReleases(
    json: String,
    channel: ApkChannel,
    abis: List<String> = emptyList(),
): ReleasePick {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull()
        ?: return ReleasePick.BadAnswer
    val releases = when (root) {
        is JsonArray -> root.mapNotNull { it as? JsonObject }
        is JsonObject -> listOf(root)
        else -> return ReleasePick.BadAnswer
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
        .firstOrNull() ?: return ReleasePick.NoRelease
    val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    if (tag.isEmpty()) return ReleasePick.NoApk

    val assets = (release["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    val names = assets.map { asset ->
        asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty() to
            (asset["size"]?.jsonPrimitive?.longOrNull ?: 0L)
    }
    // 「一个 .apk 都没有」与「有 .apk 但都不适配这台设备」是两件事，说法不同（见 ReleasePick）。
    val anyApk = names.any { (name, _) ->
        val lower = name.lowercase()
        lower.endsWith(".apk") && NOT_AN_APK.none { lower.contains(it) }
    }
    val asset = assets.getOrNull(
        pickApkAsset(names, abis) ?: return if (anyApk) ReleasePick.WrongAbi else ReleasePick.NoApk,
    ) ?: return if (anyApk) ReleasePick.WrongAbi else ReleasePick.NoApk
    val assetName = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val downloadUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
    if (downloadUrl.isBlank()) return ReleasePick.NoApk

    return ReleasePick.Found(
        GithubApk(
            tag = tag,
            assetName = assetName,
            size = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            downloadUrl = downloadUrl,
            publishedAt = release["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            prerelease = release["prerelease"]?.jsonPrimitive?.booleanOrNull == true,
            // 与挑包时同一个判断（见 [abiOf]）：界面说"为你选的 X 包"时不会和实际挑的包打架。
            abi = abiOf(assetName),
        ),
    )
}
