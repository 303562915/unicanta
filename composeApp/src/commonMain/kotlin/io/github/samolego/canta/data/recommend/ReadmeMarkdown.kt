package io.github.samolego.canta.data.recommend

/**
 * 客户端侧的 README 清理：社区条目（不在打包目录里的那些）没有预抓好的 README，
 * 现场从 GitHub 拿到的原文里图片多是相对路径，这里把图片地址转成能直连的绝对地址
 * （相对 → raw.githubusercontent.com/HEAD/…，GitHub blob → raw；raw 再套 gh-proxy），
 * HTML `<img>` 转成 Markdown 图片，最后截断到 [limit] 个字符。
 */
private val HTML_IMG_TAG = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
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

fun normalizeReadmeMarkdown(markdown: String, repoUrl: String, limit: Int = 8000): String {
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
    md = HTML_IMG_TAG.replace(md) { m ->
        val src = HTML_IMG_SRC.find(m.value)?.groupValues?.getOrNull(1) ?: return@replace ""
        val alt = HTML_IMG_ALT.find(m.value)?.groupValues?.getOrNull(1).orEmpty()
        raster(src)?.let { "![$alt]($it)" } ?: ""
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
    if (md.length > limit) md = md.take(limit).trimEnd() + "\n\n…"
    return md
}
