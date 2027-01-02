package io.github.samolego.canta.data.recommend

/**
 * GitHub 的**网页通道**解析：`releases.atom` 与 `releases/expanded_assets/{tag}`。
 *
 * 为什么需要这一条：`api.github.com` 的匿名额度是**按出口 IP** 算的每小时 60 次，走机场/代理的人
 * 几千个人共用一个出口，被人打满之后所有条目都会回 403/429。`github.com` 上的网页不走那本账，
 * 所以限流时改读这里：atom feed 给出"有哪些 tag"，`expanded_assets` 给出"这条挂哪些资产"。
 * 拿到的结果仍然交给 [releasePickFromAssets] 挑包，与 API 那条路同一把尺子。
 *
 * 代价是**正文与草稿/预发布标记拿不全**：atom 里没有 release notes 的原文结构，预发布只能靠
 * 正文与 tag 里那几个关键词猜（[looksLikePrerelease]）。所以这条路只做兜底，不替代 API。
 */

/** atom feed 里的一条 release 摘要。 */
internal data class AtomRelease(
    val tag: String,
    val title: String,
    /** `updated` 原样（ISO-8601），用来排新旧；空串排最后。 */
    val updatedAt: String,
    /** 猜出来的预发布标记（见 [looksLikePrerelease]）。 */
    val prerelease: Boolean,
)

private val ATOM_ENTRY = Regex("""<entry>(.*?)</entry>""", RegexOption.DOT_MATCHES_ALL)
private val ATOM_TAG_HREF = Regex("""releases/tag/([^"<\s]+)""")
private val ATOM_TITLE = Regex("""<title>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
private val ATOM_UPDATED = Regex("""<updated>([^<]+)</updated>""")
private val ATOM_CONTENT = Regex("""<content[^>]*>(.*?)</content>""", RegexOption.DOT_MATCHES_ALL)

/** 正文里认预发布的关键词：GitHub 自己的页面在预发布上会写 "Pre-release"，tag 里常带这几种。 */
private val PRERELEASE_WORDS = listOf(
    "pre-release", "prerelease", "beta", "alpha", "rc", "nightly", "snapshot", "preview", "dev",
)

/**
 * 这个 tag / 标题 / 正文看起来是不是预发布。
 *
 * **是猜的**，所以只在网页通道用：API 那条路有真的 `prerelease` 字段，绝不能拿这个替它。
 * 判断故意宽松（宁可把 `dev` 认成预发布）：详情页把预发布标出来是提示，标错只是提示偏保守，
 * 而漏标会让一版测试包被当成正式版推荐。
 */
internal fun looksLikePrerelease(tag: String, title: String, body: String): Boolean {
    val haystack = "$tag $title ${body.take(600)}".lowercase()
    return PRERELEASE_WORDS.any { word ->
        // `rc` / `dev` 这种两三个字母必须按词边界判，否则 `source`、`device` 会被认成预发布。
        if (word.length <= 3) {
            Regex("""(^|[^a-z0-9])$word([^a-z0-9]|$)""").containsMatchIn(haystack)
        } else {
            word in haystack
        }
    }
}

/**
 * 把 `https://github.com/{owner}/{repo}/releases.atom` 的 XML 解析成 tag 列表，**新在前**。
 *
 * 只取四样：tag（从 `/releases/tag/{tag}` 链接里挖）、标题、更新时间、预发布猜测。
 * 正文（转义 HTML）只用来给 [looksLikePrerelease] 做判断，不留下来——详情页的版本说明本来就要
 * 点进 Release 页看，这里存一份残破的正文只会误导。
 */
internal fun parseReleaseAtom(xml: String): List<AtomRelease> {
    if (xml.isBlank()) return emptyList()
    return ATOM_ENTRY.findAll(xml).mapNotNull { entry ->
        val block = entry.groupValues[1]
        val tag = ATOM_TAG_HREF.find(block)?.groupValues?.get(1)
            ?.substringBefore('?')
            ?.let(::unescapeHtml)
            ?.trim()
            .orEmpty()
        if (tag.isEmpty()) return@mapNotNull null
        val title = ATOM_TITLE.find(block)?.groupValues?.get(1)?.let(::unescapeHtml)?.trim().orEmpty()
        val updatedAt = ATOM_UPDATED.find(block)?.groupValues?.get(1)?.trim().orEmpty()
        val body = ATOM_CONTENT.find(block)?.groupValues?.get(1)?.let(::unescapeHtml).orEmpty()
        AtomRelease(
            tag = tag,
            title = title.ifEmpty { tag },
            updatedAt = updatedAt,
            prerelease = looksLikePrerelease(tag, title, body),
        )
    }
        .distinctBy { it.tag }
        .sortedByDescending { it.updatedAt }
        .toList()
}

/** `expanded_assets` 片段里"名字 + 大小"的那种 span：`<span …>10.3 MB</span>`。 */
private val HTML_ASSET_SIZE = Regex(""">\s*([\d.]+)\s*(B|KB|MB|GB)\s*<""")

/** `expanded_assets` 里每个资产的那一行。 */
private val HTML_ASSET_LINK = Regex("""href="(/[^"]+/releases/download/[^"]+)"""")

/**
 * 把 `https://github.com/{owner}/{repo}/releases/expanded_assets/{tag}` 的 HTML 片段解析成资产表。
 *
 * 那一段是 GitHub 自己页面懒加载资产清单用的片段，**不需要 API 额度**，每个资产一行：
 * 下载链接（相对路径）、显示名、大小。表里**只留能装的 APK**（[installableApkName]）：
 * `GithubRelease.assets` 的约定就是"能直接装的那些"，把 `app.apk.sha256`、`sources.zip` 列进
 * 详情页只会让人点错。`abis` 与 API 那条路同义（本机 ABI），用来填
 * [GithubAsset.compatible]；挑包与排序仍交给 [releasePickFromAssets]。
 *
 * 解析不出来就返回空表（不抛）：兜底通道给出的坏回答不该让整个详情页报错。
 */
internal fun parseExpandedAssets(
    html: String,
    abis: List<String> = emptyList(),
): List<GithubAsset> {
    if (html.isBlank()) return emptyList()
    val supported = abis.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    val found = LinkedHashMap<String, GithubAsset>()
    // 每个资产是 `<li …>` 起的块；按 `<li ` 切开，块内同时有链接与大小，不会串到下一个资产。
    for (block in html.split("<li ").drop(1)) {
        val href = HTML_ASSET_LINK.find(block)?.groupValues?.get(1) ?: continue
        val name = percentDecode(href.substringAfterLast('/')).trim()
        if (name.isEmpty() || name in found) continue
        if (!installableApkName(name)) continue
        found[name] = GithubAsset(
            name = name,
            size = htmlSizeOf(block),
            downloadUrl = "https://github.com$href",
            abi = abiOf(name),
            compatible = supported.isEmpty() || runsOnAssetAbi(name.lowercase(), supported),
        )
    }
    return found.values.toList()
}

/** `10.3 MB` → 字节数；认不出来就是 0（只影响"同档取最大"的那一步，不影响能不能装）。 */
private fun htmlSizeOf(block: String): Long {
    val match = HTML_ASSET_SIZE.find(block) ?: return 0L
    val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
    val factor = when (match.groupValues[2].uppercase()) {
        "GB" -> 1024L * 1024L * 1024L
        "MB" -> 1024L * 1024L
        "KB" -> 1024L
        else -> 1L
    }
    return (value * factor).toLong()
}

/** 最小集 HTML 反转义：atom 的标题与正文都是转义过的。 */
private fun unescapeHtml(text: String): String = text
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&apos;", "'")
    .replace("&amp;", "&")

/**
 * 路径里的百分号编码还原成名字：`app%20arm64.apk` → `app arm64.apk`。
 *
 * 按字节拼再整体解码（不是逐字节 `toChar()`）：中文资产名是 UTF-8 多字节，逐字符拼会变成乱码。
 */
private fun percentDecode(text: String): String {
    if ('%' !in text) return text
    val bytes = ArrayList<Byte>(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '%' && i + 2 < text.length) {
            val value = text.substring(i + 1, i + 3).toIntOrNull(16)
            if (value != null) {
                bytes.add(value.toByte())
                i += 3
                continue
            }
        }
        text[i].toString().encodeToByteArray().forEach { bytes.add(it) }
        i++
    }
    return bytes.toByteArray().decodeToString()
}
