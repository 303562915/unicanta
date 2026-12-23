package io.github.samolego.canta.data.recommend

/**
 * 客户端侧的 README 清理：社区条目（不在打包目录里的那些）没有预抓好的 README，
 * 现场从 GitHub 拿到的原文里图片多是相对路径，这里把图片地址转成能直连的绝对地址
 * （相对 → raw.githubusercontent.com/HEAD/…，GitHub blob → raw；raw 再套 gh-proxy），
 * HTML `<img>` 转成 Markdown 图片，最后截断到 [limit] 个字符。
 */
private val HTML_IMG_TAG = Regex("""(?s)<img\b[^>]*>""", RegexOption.IGNORE_CASE)
private val HTML_IMG_SRC = Regex("""src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val HTML_IMG_ALT = Regex("""alt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
private val MD_IMAGE = Regex("""!\[([^\]]*)\]\(\s*(<[^>]+>|[^)\s]+)(?:\s+["'][^)]*["'])?\s*\)""")
private val GITHUB_BLOB = Regex("""^https?://github\.com/([^/]+)/([^/]+)/(?:blob|raw)/([^/]+)/(.+)$""", RegexOption.IGNORE_CASE)
private val LINKED_IMAGE = Regex("""\[!\[([^\]]*)\]\(\s*(<[^>]+>|[^)\s]+)\s*\)\]\(\s*([^)\s]+)\s*\)""")
private val SVG_URL = Regex("""\.svg(?:\?|#|$)""", RegexOption.IGNORE_CASE)
private val SVG_HOSTS = listOf(
    "api.star-history.com", "hosted.weblate.org", "trendshift.io", "badgen.net", "app.codacy.com",
    "opencollective.com", "localsend.org", "github-stats-extended.vercel.app", "shields.rbtlog.dev",
    "repology.org", "codecov.io", "coveralls.io", "ci.appveyor.com",
)
private val MD_LINK = Regex("""(?<!!)\[([^\]]*)\]\(\s*(<[^>]+>|[^)\s]+)(?:\s+["'][^)]*["'])?\s*\)""")
private val GITHUB_BLOB_LINK = Regex("""^https?://(?:www\.)?github\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$""", RegexOption.IGNORE_CASE)
private val GITHUB_RAW_LINK = Regex("""^https?://raw\.githubusercontent\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$""", RegexOption.IGNORE_CASE)
private val HTML_COMMENT = Regex("""(?s)<!--.*?-->""")
private val HTML_PICTURE_TAG = Regex("""</?picture\b[^>]*>""", RegexOption.IGNORE_CASE)
private val HTML_SOURCE_TAG = Regex("""<source\b[^>]*>""", RegexOption.IGNORE_CASE)
private val HTML_ANCHOR = Regex("""(?is)<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""")
private val HTML_BR = Regex("""</?br\s*/?>""", RegexOption.IGNORE_CASE)
private val HTML_AUTOLINK = Regex("""<((?:https?://|mailto:)[^>\s]+)>""", RegexOption.IGNORE_CASE)
private val HTML_EMAIL_AUTOLINK = Regex("""<([^<>\s]+@[^<>\s]+)>""")
private val HTML_TAG = Regex("""</?[a-zA-Z][^>]*>""")

/** 只对行内代码（反引号里）之外的部分做 HTML 清理，避免把 `<package.name>` 这类示例吞掉。 */
private fun transformOutsideInlineCode(line: String, transform: (String) -> String): String {
    if ('`' !in line) return transform(line)
    return line.split('`').mapIndexed { index, part ->
        if (index % 2 == 0) transform(part) else part
    }.joinToString("`")
}

/** 代码块（围栏）之外的 HTML 标签转成 Markdown 文本：`<br>` 换行、自动链接还原、其余标签剥掉。 */
private fun stripHtmlOutsideCodeFences(md: String): String {
    val lines = md.split('\n')
    val fenceIdx = lines.indices.filter { i ->
        val t = lines[i].trimStart()
        t.startsWith("```") || t.startsWith("~~~")
    }.toMutableList()
    // 未闭合的最后一个围栏（README 手误）不算围栏，否则后面整篇都会被当成代码。
    if (fenceIdx.size % 2 == 1) fenceIdx.removeAt(fenceIdx.lastIndex)
    val fenceSet = fenceIdx.toSet()
    var inFence = false
    val out = ArrayList<String>(lines.size)
    for (i in lines.indices) {
        val line = lines[i]
        if (i in fenceSet) {
            inFence = !inFence
            out.add(line)
            continue
        }
        if (inFence) {
            out.add(line)
            continue
        }
        out.add(
            transformOutsideInlineCode(line) { part ->
                var t = HTML_AUTOLINK.replace(part) { m ->
                    val url = m.groupValues[1]
                    if (url.startsWith("mailto:", ignoreCase = true)) url.substring(7) else url
                }
                t = HTML_EMAIL_AUTOLINK.replace(t) { m -> m.groupValues[1] }
                t = HTML_BR.replace(t, "\n")
                t = HTML_TAG.replace(t, "")
                t.replace("&nbsp;", " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
            },
        )
    }
    return out.joinToString("\n")
}

/** 完整 README 的字符上限：在线抓取时用，远高于目录里那份 8000 字截断稿。 */
const val README_FULL_LIMIT: Int = 200_000

/**
 * README 里的相对链接 → GitHub 绝对地址（按仓库根解析，`..` 规整掉）。
 * 已经带协议 / 锚点 / mailto / data 的返回 null（调用方保持原样）。
 */
private fun resolveRepoLink(dest: String, owner: String, repo: String, fileDir: String): String? {
    val d = dest.trim().trim('<', '>')
    if (d.isEmpty()) return null
    val lower = d.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:") ||
        lower.startsWith("#") || lower.startsWith("data:")
    ) return null
    val fragment = if ('#' in d) "#" + d.substringAfter('#') else ""
    val path = d.substringBefore('#').substringBefore('?').trimStart('/')
    val prefix = if (fileDir.isEmpty()) "" else "$fileDir/"
    val segments = mutableListOf<String>()
    for (seg in "/$owner/$repo/blob/HEAD/$prefix$path".split('/')) {
        when (seg) {
            "", "." -> Unit
            ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
            else -> segments.add(seg)
        }
    }
    if (segments.size < 3) return null
    return "https://github.com/" + segments.joinToString("/") + fragment
}

/**
 * 同仓库的 Markdown 文件链接（GitHub blob / raw 地址，或已被 [normalizeReadmeMarkdown] 转成
 * blob 的相对链接）→ 仓库内路径（不含 #anchor）；别的仓库、非 Markdown 文件返回 null。
 */
fun githubReadmeFileTarget(repoUrl: String, link: String): String? {
    val owner = githubOwnerOf(repoUrl)
    val repo = githubRepoOf(repoUrl)
    if (owner.isEmpty() || repo.isEmpty()) return null
    val clean = link.substringBefore('#').substringBefore('?')
    val blob = GITHUB_BLOB_LINK.find(clean)
    val raw = if (blob == null) GITHUB_RAW_LINK.find(clean) else null
    val o: String; val r: String; val path: String
    if (blob != null) {
        o = blob.groupValues[1]; r = blob.groupValues[2]; path = blob.groupValues[4]
    } else if (raw != null) {
        o = raw.groupValues[1]; r = raw.groupValues[2]; path = raw.groupValues[4]
    } else {
        return null
    }
    if (!o.equals(owner, ignoreCase = true) || !r.equals(repo, ignoreCase = true)) return null
    val lower = path.lowercase()
    if (!lower.endsWith(".md") && !lower.endsWith(".markdown")) return null
    return path
}

fun normalizeReadmeMarkdown(
    markdown: String,
    repoUrl: String,
    limit: Int = README_FULL_LIMIT,
    /** 当前 README 在仓库里的路径（`docs/README.md` 之类）：相对链接按它所在目录解析；空串 = 仓库根。 */
    filePath: String = "",
): String {
    if (markdown.isBlank()) return ""
    val owner = githubOwnerOf(repoUrl)
    val repo = githubRepoOf(repoUrl)
    if (owner.isEmpty() || repo.isEmpty()) return markdown

    fun absolute(src: String): String? {
        val s = src.trim().trim('<', '>').trim('"', '\'')
        if (s.isEmpty() || s.startsWith("data:")) return null
        val blob = GITHUB_BLOB.find(s)
        val abs = if (blob != null) {
            "https://raw.githubusercontent.com/${blob.groupValues[1]}/${blob.groupValues[2]}/${blob.groupValues[3]}/${blob.groupValues[4]}"
        } else {
            s
        }
        if (abs.startsWith("http://") || abs.startsWith("https://")) {
            val host = abs.substringAfter("://").substringBefore("/").substringBefore("?").lowercase()
            return if (host == "raw.githubusercontent.com") githubProxyUrl(abs) ?: abs else abs
        }
        val path = abs.substringBefore('#').substringBefore('?').trimStart('/')
        if (path.isEmpty()) return null
        return githubProxyUrl("https://raw.githubusercontent.com/$owner/$repo/HEAD/$path")
    }

    /** 客户端只能解码位图：shields.io 换 .png 变体，其余 SVG / 非位图地址丢掉。 */
    fun raster(src: String): String? {
        val url = absolute(src) ?: return null
        val host = url.substringAfter("://").substringBefore("/").substringBefore("?").lowercase()
        if (host == "www.codefactor.io" || host == "codefactor.io") {
            val match = Regex("""^https?://(?:www\.)?codefactor\.io/repository/github/([^/]+)/([^/?#]+)/badge(?:\?.*)?$""", RegexOption.IGNORE_CASE).find(url)
            if (match != null) return "https://img.shields.io/codefactor/grade/github/${match.groupValues[1]}/${match.groupValues[2]}.png"
        }
        if (host == "img.shields.io" || host.endsWith(".img.shields.io")) {
            val q = url.indexOf('?')
            val base = if (q >= 0) url.substring(0, q) else url
            val query = if (q >= 0) url.substring(q) else ""
            val lower = base.lowercase()
            val fixed = when {
                lower.endsWith(".svg") -> base.dropLast(4) + ".png"
                lower.endsWith(".json") -> return null
                lower.endsWith(".png") -> base
                else -> "$base.png"
            }
            return fixed + query
        }
        if (SVG_URL.containsMatchIn(url)) return null
        if (SVG_HOSTS.any { host == it || host.endsWith(".$it") }) return null
        return url
    }

    var md = markdown.replace("\r\n", "\n")
    md = HTML_COMMENT.replace(md, "")
    md = HTML_PICTURE_TAG.replace(md, "")
    md = HTML_SOURCE_TAG.replace(md, "")
    md = HTML_IMG_TAG.replace(md) { m ->
        val src = HTML_IMG_SRC.find(m.value)?.groupValues?.getOrNull(1) ?: return@replace ""
        val alt = HTML_IMG_ALT.find(m.value)?.groupValues?.getOrNull(1).orEmpty()
        raster(src)?.let { "![$alt]($it)" } ?: ""
    }
    // `<a href="...">文字</a>` → `[文字](...)`；里面包着图片的随后由 LINKED_IMAGE 拆成单图。
    md = HTML_ANCHOR.replace(md) { m ->
        val inner = HTML_TAG.replace(m.groupValues[2], "").trim()
        val href = m.groupValues[1].trim()
        when {
            inner.isEmpty() -> ""
            href.isEmpty() -> inner
            else -> "[$inner]($href)"
        }
    }
    // MiniMarkdown 不认 [![alt](img)](link) 这种嵌套：拆成单独一张图（位图）；SVG 徽章退化成文字链接。
    md = LINKED_IMAGE.replace(md) { m ->
        val alt = m.groupValues[1]
        val url = raster(m.groupValues[2])
        when {
            url != null -> "![$alt]($url)"
            alt.isNotBlank() -> "[$alt](${m.groupValues[3]})"
            else -> ""
        }
    }
    md = MD_IMAGE.replace(md) { m ->
        val url = raster(m.groupValues[2]) ?: return@replace ""
        "![${m.groupValues[1]}]($url)"
    }
    // 代码块之外的 HTML 标签 / 自动链接 / `<br>` 清理掉：MiniMarkdown 不渲染 HTML，留着就是原文。
    md = stripHtmlOutsideCodeFences(md)
    // 相对链接（README.zh_CN.md / docs/guide.md / LICENSE / ../../releases）转成 GitHub 绝对地址：
    // MiniMarkdown 只把 http(s) 地址做成可点链接；同仓库的 .md 链接会被 README 页接住在应用内打开。
    val fileDir = filePath.substringBeforeLast('/', "")
    md = MD_LINK.replace(md) { m ->
        val label = m.groupValues[1]
        val dest = resolveRepoLink(m.groupValues[2], owner, repo, fileDir)
        if (dest == null) m.value else "[$label]($dest)"
    }
    if (md.length > limit) md = md.take(limit).trimEnd() + "\n\n…"
    return md
}
