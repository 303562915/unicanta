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

/**
 * 一条 release 里的一个可下载 APK。
 *
 * [abi] 是能直接显示给用户看的架构标签：`arm64-v8a` / `armeabi-v7a` / `x86_64` / `x86` /
 * `universal` / 空串（认不出来）。[compatible] 是"这台设备的架构装得上它"——universal 与
 * 没有架构标记的包都算装得上。
 */
data class GithubAsset(
    val name: String,
    val size: Long,
    val downloadUrl: String,
    val abi: String,
    val compatible: Boolean,
)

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
    /**
     * 这条 release 里的全部可下载 APK，**按"这台设备优先"排好序**：本机能装的在前（顺序与
     * [pickApkAsset] 的档位一致），装不上的在后。空表表示调用方没要（老调用点）或这条 release
     * 一个 APK 都没有。
     */
    val assets: List<GithubAsset> = emptyList(),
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
 * 这个资产名是不是一个能装的 APK：`.apk` 结尾，且不是 [NOT_AN_APK] 里那一类。
 *
 * 提成函数是因为它有两个调用方：API 那条路解析 `assets[]`（[pickApkAsset] / [githubAssetsOf]），
 * 以及网页通道解析 `expanded_assets` 的 HTML（[parseExpandedAssets]，见 `GithubWeb.kt`）。
 * 两处必须是同一条判据，否则限流兜底时详情页会把 `app.apk.sha256`、`sources.zip` 也列成可下载项。
 */
internal fun installableApkName(name: String): Boolean {
    val lower = name.lowercase()
    return lower.endsWith(".apk") && NOT_AN_APK.none { lower.contains(it) }
}

/**
 * 一个架构在资产名里可能出现的几种写法。
 *
 * **顺序有用**：`x86_64` 必须排在 `x86` 前面，否则 `app-x86_64.apk` 会被当成 32 位的 x86，
 * 在一台只有 x86 的模拟器上被选中、在真机上却是另一回事。
 *
 * 组内是**子串匹配**（`it in name`，见 [abiMarkerOf]），所以每条都只能是"出现就一定指这个架构"的片段：
 *   - `aarch64` 是 arm64 的另一种写法（RustDesk 的 `rustdesk-1.5.3-aarch64-signed.apk`，以及一批项目的
 *     `ksud-aarch64-*` / `scrcpy-macos-aarch64-*`）。它含 `arch` 不含 `arm`，不会被 `armv7` 那一组抢走，
 *     也不会反过来命中别人；
 *   - `arm64v8a` 是 `arm64-v8a` 的另一种写法（`arm64_v8a` / `arm64v8` 这类也被同组的 `arm64`
 *     子串覆盖，不必单列：这里只留"用到就找得到"的那几条）；
 *   - `arm32v7` / `armv7l` / `armv7a` / `arm32` 都是 armeabi-v7a 的写法（LocalSend 的
 *     `LocalSend-1.19.0-android-arm32v7.apk`、一批 Linux 构建的 `armv7l`）。
 *     `arm32` 会顺带命中 `arm32v7`，两个在同一组，无所谓；`armv7` 同样覆盖 `armv7l` / `armv7a`；
 *   - **不加裸 `arm`**：`arm in name` 会把 `alarm` / `warm` / `warmup` 认成 32 位 ARM，比认不出来更糟。
 *     加了 `arm32` 之后 `app-warm32.apk` 这种仍会命中（同一组、同一档，代价只是排序而不是排除）。
 */
private val ABI_MARKERS: List<Pair<String, List<String>>> = listOf(
    "arm64-v8a" to listOf("arm64-v8a", "arm64v8a", "arm64", "aarch64"),
    "armeabi-v7a" to listOf("armeabi-v7a", "armv7l", "armv7a", "armv7", "arm32v7", "arm32", "armeabi"),
    "x86_64" to listOf("x86_64", "amd64", "x64"),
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
internal fun runsOnAssetAbi(name: String, abis: List<String>): Boolean {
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
 *   7. **同一架构档里再按 [variantRank] 分「变体档」**（0 正式 / 1 中性 / 2 降权）：测试签名包、
 *      `nouserlib` 这类裁剪包不该因为大了几十字节就压过正式包；
 *   8. 同一档取**最大**的那个：一个 release 里几个 APK 同时存在时，最大的是完整包，
 *      其余多半是 split APK 的一支，单独装上去会缺 arm64 那一半。
 */
internal fun pickApkAsset(assets: List<Pair<String, Long>>, abis: List<String> = emptyList()): Int? {
    val candidates = assets.indices.filter { installableApkName(assets[it].first) }
    if (candidates.isEmpty()) return null
    val supported = abis.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    // 没有本机 ABI（桌面 / 网页 / 测试）→ 保持原来的纯名称档位，别在这里改变既有行为；
    // 变体档同样插在名称档之后、体积之前（与下面那条链、与 [githubAssetsOf] 的顺序一致）。
    if (supported.isEmpty()) {
        return candidates.minWithOrNull(
            compareBy<Int> { apkRank(assets[it].first) }
                .thenBy { variantRank(assets[it].first) }
                .thenByDescending { assets[it].second },
        )
    }
    // 装不上的架构整个排掉；排完之后一个都不剩，就是"这个 release 没有这台机器能装的包"。
    val usable = candidates.filter { runsOnAssetAbi(assets[it].first.lowercase(), supported) }
    if (usable.isEmpty()) return null
    return usable.minWithOrNull(
        compareBy<Int> { abiRank(assets[it].first, supported) }
            // 架构档之后、体积之前：只有架构同档的两个包才比变体（见 [variantRank]）。
            .thenBy { variantRank(assets[it].first) }
            .thenByDescending { assets[it].second },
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
 * 名字里那些"这不是正式包"的标记：测试签名、没签名、裁剪过、快照、CI 构建、测试/预览版。
 *
 * `drop-in` 也在里面：Shizuku+ 的 `Shizuku+-Drop-In-v13.6.0.r2551.apk` 与正式包
 * `Shizuku+-v13.6.0.r2551.apk` **体积一模一样**（8420046），体积分不出来，只能靠名字判它是换了包装的变体。
 */
private val NON_FORMAL_MARKERS = listOf(
    "testkey", "unsigned", "nouserlib", "snapshot", "nightly", "ci-", "-test",
    "alpha", "beta", "debug", "drop-in",
)

/** 名字里算「正式包」的标记；命中这些、又没命中 [NON_FORMAL_MARKERS] 的排最前。 */
private val FORMAL_MARKERS = listOf("release", "stable", "universal")

/**
 * `-rel` 这种缩写版的 `release`，但**必须按词边界判**：`app-1.2-rel.apk` 是正式包，
 * 而 `SCENE-N1-….10-Alpha14Lite-Relay.apk` 里那个 `-Rel` 是 `Relay`（中继变体）的前半截，
 * 不是正式包——纯子串匹配会把中继包抬到正式档。
 */
private val FORMAL_REL = Regex("""(^|[-_.])rel([-_.]|$)""")

/**
 * 资产名的「变体档」，越小越优先：**0 正式包 / 1 中性 / 2 降权**。比 [abiRank] 细一层，
 * 只在**同一个架构档之内**比较（位置见 [pickApkAsset] 与 [githubAssetsOf] 的排序链）。
 *
 * 存在的理由是一类真实事故：同一条 release 里两个包架构相同、体积只差几十字节，
 * 「同档取最大」于是把测试签名包 / 裁剪包挑走了：
 *   - `Dhizuku_v2.13.1-testkey.apk` 比 `Dhizuku_v2.13.1.apk` 大 119 字节 → 装的是测试签名包；
 *   - `HeliBoard_4.2-nouserlib.apk` 比 `HeliBoard_4.2-release.apk` 大 14 字节 → 选错变体。
 * 体积说明不了"哪个是正式包"，名字能。
 *
 * **这是降权，不是排除**：有些仓库只发 debug / nightly 包（Termux 的每一个资产都带
 * `github-debug`），排除等于说它没有包。`debug` 已经由 [apkRank] / [abiRank] 放到最后一档，
 * 这里再给 2 只是让它在"降权"这一档里也不至于靠体积翻到前面去；正式包（0）永远在它前面。
 */
private fun variantRank(name: String): Int {
    val lower = name.lowercase()
    // 降权先判：`app-release-unsigned.apk` 既像正式包又带 `unsigned`，结论必须是降权。
    if (NON_FORMAL_MARKERS.any { it in lower }) return 2
    if (FORMAL_MARKERS.any { it in lower }) return 0
    if (FORMAL_REL.containsMatchIn(lower)) return 0
    // 认不出的、纯版本号命名的（`NewPipe_v0.29.3.apk`、`aegis-v3.4.3.apk`）：中间。
    return 1
}

/** 认得出就是 release 对象表；`/releases?per_page=N` 给数组，`/releases/latest` 给一个对象。null = 认不出。 */
private fun releaseObjects(json: String): List<JsonObject>? {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return null
    return when (root) {
        is JsonArray -> root.mapNotNull { it as? JsonObject }
        is JsonObject -> listOf(root)
        else -> null
    }
}

/** `published_at` 原样取出来比字典序；没有这个字段的排最后（空串最小）。 */
private fun publishedOf(release: JsonObject): String =
    release["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty()

/** 这条 release 里的资产名与大小。 */
private fun assetNames(release: JsonObject): List<Pair<String, Long>> =
    (release["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty().map { asset ->
        asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty() to
            (asset["size"]?.jsonPrimitive?.longOrNull ?: 0L)
    }

/** 一条 release 里真的挑得出可安装 APK 吗——挑得出就把它变成 [GithubApk]。 */
private fun apkFrom(release: JsonObject, abis: List<String>): GithubApk? {
    val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    if (tag.isEmpty()) return null
    val assets = (release["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    // 名称与大小只解析一次：挑包与列清单用的是同一份，索引才对得上（见 [assetNames]）。
    val names = assetNames(release)
    val index = pickApkAsset(names, abis) ?: return null
    val asset = assets.getOrNull(index) ?: return null
    val assetName = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val downloadUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
    if (downloadUrl.isBlank()) return null
    return GithubApk(
        tag = tag,
        assetName = assetName,
        size = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
        downloadUrl = downloadUrl,
        publishedAt = publishedOf(release),
        prerelease = release["prerelease"]?.jsonPrimitive?.booleanOrNull == true,
        // 与挑包时同一个判断（见 [abiOf]）：界面说"为你选的 X 包"时不会和实际挑的包打架。
        abi = abiOf(assetName),
        // 同一条 release 的完整清单（本机能装的在前）：详情页据此逐条列出来让人自己选。
        assets = githubAssetsOf(assets, abis),
    )
}

/** 这条 release 里有没有"看起来能装"的 APK（不看架构）：用来把 [ReleasePick.WrongAbi] 与 NoApk 分开。 */
private fun hasAnyApk(release: JsonObject): Boolean =
    assetNames(release).any { (name, _) -> installableApkName(name) }

/**
 * 把这条 release 里的**全部**可下载 APK 列成 [GithubAsset]，次序就是界面该给人看的次序。
 *
 * 三个判断一律复用挑包那几个私有函数（[abiOf] / [runsOnAssetAbi] / [abiRank] / [apkRank] /
 * [variantRank]），不另写一套：界面"推荐"的包与实际挑中的包必须是同一个，两处各判一遍迟早打架。
 *
 * 次序：
 *   1. 本机能装的在前（[GithubAsset.compatible]）——装不上的排在后面仍然列出，让人看得见"这个
 *      release 到底发了哪些架构"，而不是只有一条"都不适配"；
 *   2. 本机能装的之内按 [abiRank] 升序（`abis` 为空时按 [apkRank]），档位定义见 [pickApkAsset]；
 *   3. 同一架构档里按 [variantRank] 升序：正式包在前，测试签名 / 裁剪 / debug 这类变体在后；
 *   4. 同档按大小降序：完整包在前，split APK 的分支在后。
 *
 * 于是第一条恒等于 [pickApkAsset] 在这个资产表上选中的那一个：`pickApkAsset` 是在"装得上的"
 * 那些里取（`abiRank`, `variantRank`, 大小降序）的最小值，而这里的可装分组用的正是同一个键、
 * 同一个顺序——两处的键必须逐项相同，否则"详情页第一条"与"默认下载的那个"会不是同一个包。
 */
private fun githubAssetsOf(assets: List<JsonObject>, abis: List<String>): List<GithubAsset> {
    val supported = abis.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    return assets.mapNotNull { asset ->
        val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (!installableApkName(name)) return@mapNotNull null
        // 没有下载地址的条目点了也没反应，与挑包时一样直接跳过。
        val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (url.isBlank()) return@mapNotNull null
        GithubAsset(
            name = name,
            size = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            downloadUrl = url,
            abi = abiOf(name),
            compatible = supported.isEmpty() || runsOnAssetAbi(name.lowercase(), supported),
        )
    }.let { sortGithubAssets(it, abis) }
}

/**
 * 把一份 [GithubAsset] 清单按界面该给人看的次序排好：本机能装的在前，然后架构档、变体档、体积。
 *
 * 键与 [pickApkAsset] 的排序链逐项一致（`abiRank`/`apkRank` → `variantRank` → 体积降序），
 * 所以排完之后第一条恒等于"默认该装的那个"。抽出来是因为**网页通道**
 * （`GithubWeb.kt` 解析 atom + expanded_assets）拿到的资产不是 JSON，但必须按同一把尺子排，
 * 否则限流兜底挑出来的包和正常通道挑出来的不是同一个。
 */
internal fun sortGithubAssets(assets: List<GithubAsset>, abis: List<String>): List<GithubAsset> {
    val supported = abis.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    fun rankOf(name: String): Int = if (supported.isEmpty()) apkRank(name) else abiRank(name, supported)
    return assets.sortedWith(
        // 0 = 本机能装，1 = 装不上：装得上的整体在前，档位只在各自组内比较。
        compareBy<GithubAsset> { if (it.compatible) 0 else 1 }
            .thenBy { rankOf(it.name) }
            // 与 [pickApkAsset] 的链逐项一致：架构档之后、体积之前（见 [variantRank]）。
            .thenBy { variantRank(it.name) }
            .thenByDescending { it.size },
    )
}

/**
 * 从一份**已经解析好**的资产表里挑一条 release 的结论；等价于 [apkFrom] 对 JSON 做的事。
 *
 * 供网页通道使用（见 `GithubWeb.kt`）：那条路拿到的是 `expanded_assets` 的 HTML，不是 GitHub 的
 * JSON，但"挑哪个包"必须与 API 那条路完全一样，所以这里复用 [pickApkAsset] 与 [sortGithubAssets]。
 */
internal fun releasePickFromAssets(
    tag: String,
    publishedAt: String,
    prerelease: Boolean,
    assets: List<GithubAsset>,
    abis: List<String> = emptyList(),
): ReleasePick {
    val sorted = sortGithubAssets(assets, abis)
    val index = pickApkAsset(sorted.map { it.name to it.size }, abis)
        ?: return if (sorted.any { it.name.lowercase().endsWith(".apk") }) {
            ReleasePick.WrongAbi
        } else {
            ReleasePick.NoApk
        }
    val asset = sorted[index]
    return ReleasePick.Found(
        GithubApk(
            tag = tag,
            assetName = asset.name,
            size = asset.size,
            downloadUrl = asset.downloadUrl,
            publishedAt = publishedAt,
            prerelease = prerelease,
            abi = asset.abi.ifEmpty { abiOf(asset.name) },
            assets = sorted,
        ),
    )
}

/**
 * 把 GitHub releases 的回答解析成一条 [GithubApk]，只认 [channel] 那一条通道。
 *
 * 手写 JsonElement 而不是 `@Serializable` 模型：这里只用得上七八个字段，GitHub 那份回答里
 * 其它键（`author`、`assets[].uploader`、`body`）每加一个都要改模型，不值得。
 *
 * 选条目的次序：
 *   1. `draft == true` 的跳过；
 *   2. [channel] 决定 `prerelease` 要真还是要假；
 *   3. 按 `published_at` 降序取第一条；
 *   4. 从这一条的 `assets[]` 里按 [pickApkAsset] 挑一个（[abis] 一起传下去）。
 */
internal fun parseReleases(
    json: String,
    channel: ApkChannel,
    abis: List<String> = emptyList(),
): ReleasePick {
    val all = releaseObjects(json) ?: return ReleasePick.BadAnswer
    val matching = all.filter { release ->
        if (release["draft"]?.jsonPrimitive?.booleanOrNull == true) return@filter false
        val prerelease = release["prerelease"]?.jsonPrimitive?.booleanOrNull == true
        when (channel) {
            ApkChannel.STABLE -> !prerelease
            ApkChannel.DEVELOPMENT -> prerelease
        }
    }
    if (matching.isEmpty()) return ReleasePick.NoRelease
    val newest = matching.sortedByDescending(::publishedOf).first()
    return apkFrom(newest, abis)?.let { ReleasePick.Found(it) }
        ?: if (hasAnyApk(newest)) ReleasePick.WrongAbi else ReleasePick.NoApk
}

/**
 * 「这个项目没有正式版」时的那条退路：从列表里挑**最新一条真的挂了可安装 APK** 的 release，
 * 不看它标没标预发布。
 *
 * 存在的理由是一个真实形状：有些项目从不在 GitHub 发正式版，只把 beta/dev 打成预发布（VLC 的
 * 每个 tag 都是 `3.7.2-beta03` 这种），而它们的预发布里确实挂着能装的 APK。对用户来说"有包就
 * 装"比"通道名字对不对"重要，所以稳定通道 404 后走这里，挑到的 [GithubApk.prerelease] 是真实值，
 * 界面照实说"这是预发布"。
 */
internal fun parseNewestWithApk(json: String, abis: List<String> = emptyList()): ReleasePick {
    val candidates = releaseObjects(json)
        ?.filter { it["draft"]?.jsonPrimitive?.booleanOrNull != true }
        ?.sortedByDescending(::publishedOf)
        ?: return ReleasePick.BadAnswer
    if (candidates.isEmpty()) return ReleasePick.NoRelease
    for (release in candidates) {
        apkFrom(release, abis)?.let { return ReleasePick.Found(it) }
    }
    return if (candidates.any(::hasAnyApk)) ReleasePick.WrongAbi else ReleasePick.NoApk
}

/**
 * 一条 release 的概要：详情页据此把"这个项目有哪些版本"列出来。
 *
 * [assets] 只放能直接装的那些（与 [GithubApk.assets] 同一套过滤与排序，本机能装的在前）；
 * [imageUrls] 是 release notes 里出现的图片直链，已去重、限制前 6 张——正文是 Markdown 或
 * HTML，它只为"看一眼这个版本改了什么"服务，不做完整渲染。
 */
data class GithubRelease(
    val tag: String,
    val title: String,
    val prerelease: Boolean,
    val publishedAt: String,
    val assets: List<GithubAsset>,
    val imageUrls: List<String>,
    /** 正文纯文本：去掉图片语法与 HTML 标签，供界面折叠显示一两行。 */
    val summary: String,
)

/** release notes 里最多列几张图：这里只为"看一眼这个版本改了什么"，不做相册。 */
private const val MAX_RELEASE_IMAGES = 6

/** [GithubRelease.summary] 最多留多少字（界面折成一两行，剩下的靠点进 Release 页看）。 */
private const val RELEASE_SUMMARY_MAX_CHARS = 300

/**
 * Markdown 图片：`![alt](url)`、`![](url)`、带标题的 `![alt](url "title")`。
 *
 * 只取圆括号里的**第一个词**（到空白或 `)` 或 `>` 为止）当 URL：GitHub 上这两种写法都常见，
 * 而 `title` 那部分与图片地址无关。`<url>` 这种尖括号包起来的写法也认（`[^)\s>]` 会把 `>` 排除掉）。
 */
private val MARKDOWN_IMAGE = Regex("""!\[[^\]]*]\(\s*<?([^)\s>]+)""")

/** HTML 图片：`<img ... src="url" ...>`，单双引号都认（GitHub 的 README 里两种都有）。 */
private val HTML_IMAGE = Regex("""<img\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

/**
 * **整段** Markdown 图片（含 `)` 与可选的 `"title"`）：摘要用它整段删掉。
 *
 * 不能直接拿 [MARKDOWN_IMAGE] 删：那个只为"取地址"而停在一半，剩下的 `)` / `"title")`
 * 会以零碎符号的形式留在摘要里（实测就是 `) ) > "t") />` 这种噪声）。
 */
private val MARKDOWN_IMAGE_FULL =
    Regex("""!\[[^\]]*]\(\s*<?[^)\s>]+>?(?:\s+["'][^"']*["'])?\s*\)""")

/** 普通 Markdown 链接：只留文字，摘要里不该出现一长串 `https://…`。 */
private val MARKDOWN_LINK = Regex("""\[([^\]]*)]\([^)]*\)""")

/** 全部 HTML 标签。整段删掉 `<img …>`、`<br>`、`</details>` 这类都靠它（摘要用）。 */
private val HTML_TAG = Regex("""<[^>]*>""")

/** 行首的 `#` / `###` 标题标记，连同它后面的空格一起去掉，正文就退化成普通句子。 */
private val HEADING_MARKER = Regex("""(?m)^[ \t]*#{1,6}[ \t]*""")

/** 行首的列表标记（`-` / `*` / `+`）。要求标记后面有空格，免得把行首的 `**加粗**` 当列表。 */
private val LIST_MARKER = Regex("""(?m)^[ \t]*[-*+][ \t]+""")

/** `**` / `__` 这种成对的强调标记；单字符的 `*` / `_` 不动，那是词里的东西。 */
private val EMPHASIS_MARKER = Regex("""\*\*|__""")

/** 连续空白（含换行、缩进）压成一个空格。 */
private val WHITESPACE = Regex("""\s+""")

/** 常见图片后缀；判断前会先切掉 `?查询串` 与 `#片段`（camo 的直链长成 `…png?jwt=…`）。 */
private val IMAGE_SUFFIXES = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif")

/**
 * GitHub 把正文里的图片挂在下面这三个域名上，它们**不带**图片后缀（`user-images.githubusercontent.com/123/abc`），
 * 所以除了后缀还要认域名。
 */
private val IMAGE_HOSTS = listOf(
    "user-images.githubusercontent.com",
    "private-user-images.githubusercontent.com",
    "camo.githubusercontent.com",
)

/**
 * 这一条算不算"可以给界面显示的图片直链"。
 *
 * 三条：http(s) 开头；要么路径以图片后缀结尾，要么落在 [IMAGE_HOSTS] 里。
 * 其余一律丢掉——`avatars.githubusercontent.com` 那种圆头像、相对路径、`data:` 内联图
 * 在折叠列表里没有意义。
 */
private fun isReleaseImageUrl(raw: String): Boolean {
    val url = raw.trim()
    val lower = url.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    // 后缀判断要在切掉查询串之后做：`…/a.png?raw=true` 用整串判会全部落空。
    val path = lower.substringBefore('#').substringBefore('?')
    if (IMAGE_SUFFIXES.any { path.endsWith(it) }) return true
    return IMAGE_HOSTS.any { lower.contains(it) }
}

/**
 * 正文里的图片直链，按**在正文里出现的顺序**去重、最多 [MAX_RELEASE_IMAGES] 张。
 *
 * 两套语法（Markdown / HTML）先各自找出位置再一起排序，而不是"先抽完 Markdown 再抽 HTML"：
 * 后者会把顺序变成"所有 Markdown 图在前、所有 HTML 图在后"，和正文对不上。
 */
private fun imageUrlsOf(body: String): List<String> {
    if (body.isBlank()) return emptyList()
    val hits = buildList {
        MARKDOWN_IMAGE.findAll(body).forEach { add(it.range.first to it.groupValues[1]) }
        HTML_IMAGE.findAll(body).forEach { add(it.range.first to it.groupValues[1]) }
    }.sortedBy { it.first }
    val urls = LinkedHashSet<String>()
    for ((_, raw) in hits) {
        // 尖括号包裹的写法（`![a](<https://…>)`）在这里脱掉。
        val url = raw.trim().trim('<', '>').trim()
        if (!isReleaseImageUrl(url)) continue
        urls += url
        if (urls.size >= MAX_RELEASE_IMAGES) break
    }
    return urls.toList()
}

/**
 * 正文压成一句话：去掉图片语法、链接地址、HTML 标签、标题/列表/强调标记与反引号，
 * 连续空白折叠成一个空格，最后截到 [RELEASE_SUMMARY_MAX_CHARS] 字。
 *
 * 不做完整渲染是刻意的：详情页只用它填折叠状态的那一两行，真正的正文留给点进去看。
 */
private fun summaryOf(body: String): String {
    if (body.isBlank()) return ""
    var text = body
    // 图片整段删掉（含地址、`title` 与收尾括号）；HTML 的 `<img …>` 交给下面的 [HTML_TAG]
    // 整段吃掉，不用 [HTML_IMAGE]——那个只匹配到 `src="…"` 为止，会留下一截 `/>`。
    text = MARKDOWN_IMAGE_FULL.replace(text, " ")
    text = MARKDOWN_LINK.replace(text, "$1")
    text = HTML_TAG.replace(text, " ")
    text = HEADING_MARKER.replace(text, "")
    text = LIST_MARKER.replace(text, "")
    text = EMPHASIS_MARKER.replace(text, "")
    text = text.replace("`", "")
    text = WHITESPACE.replace(text, " ").trim()
    return if (text.length <= RELEASE_SUMMARY_MAX_CHARS) text else text.take(RELEASE_SUMMARY_MAX_CHARS)
}

/**
 * 把 `/releases?per_page=N` 的回答解析成"这个项目有哪些版本"，新在前。
 *
 * 与 [parseReleases] 的分工：那个回答"某一条通道里最新的是哪一版、装不装得上"，这个回答
 * "一共有哪些版本、各能不能装"——详情页要把正式版 / 预发布 / 测试版一次列全，才能说清
 * 默认该选哪个。
 *
 * 几条规矩：
 *   1. 只认数组或单个对象（[releaseObjects]）；不是 JSON 就返回**空表**，不抛——详情页宁肯
 *      少一块内容，也不能因为一个仓库的坏回答把整页炸掉；
 *   2. `draft == true` 的跳过：草稿在 GitHub 上除了维护者谁都看不见；
 *   3. 按 `published_at` 降序；`tag_name` 为空的条目跳过（没有 tag 就没法标识，也没法下载）；
 *   4. `title` 取 `name`，为空退回 `tag_name`——很多仓库的 `name` 是空的；
 *   5. `assets` 复用 [githubAssetsOf]：与 [GithubApk.assets] 是同一份清单、同一个次序，
 *      详情页"这条 release 有哪些包"和"默认该装哪个"不会打架；
 *   6. `imageUrls` / `summary` 都只从 `body` 里取，取完就不再保留全文。
 *
 * [limit] 是条数上限（默认 20，与 `per_page=20` 对齐）；`<= 0` 返回空表。
 */
internal fun parseReleaseList(
    json: String,
    abis: List<String> = emptyList(),
    limit: Int = 20,
): List<GithubRelease> {
    if (limit <= 0) return emptyList()
    val all = releaseObjects(json) ?: return emptyList()
    return all
        .filter { it["draft"]?.jsonPrimitive?.booleanOrNull != true }
        .sortedByDescending(::publishedOf)
        .mapNotNull { release ->
            val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (tag.isEmpty()) return@mapNotNull null
            val name = release["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val body = release["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val assets = (release["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            GithubRelease(
                tag = tag,
                title = name.ifEmpty { tag },
                prerelease = release["prerelease"]?.jsonPrimitive?.booleanOrNull == true,
                publishedAt = publishedOf(release),
                assets = githubAssetsOf(assets, abis),
                imageUrls = imageUrlsOf(body),
                summary = summaryOf(body),
            )
        }
        .take(limit)
}
