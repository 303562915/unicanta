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
            return if (abs.contains("raw.githubusercontent.com")) githubProxyUrl(abs) ?: abs else abs
        }
        val path = abs.substringBefore('#').substringBefore('?').trimStart('/')
        if (path.isEmpty()) return null
        return githubProxyUrl("https://raw.githubusercontent.com/$owner/$repo/HEAD/$path")
    }

    var md = markdown.replace("\r\n", "\n")
    md = HTML_IMG_TAG.replace(md) { m ->
        val src = HTML_IMG_SRC.find(m.value)?.groupValues?.getOrNull(1) ?: return@replace ""
        val alt = HTML_IMG_ALT.find(m.value)?.groupValues?.getOrNull(1).orEmpty()
        absolute(src)?.let { "![$alt]($it)" } ?: ""
    }
    md = MD_IMAGE.replace(md) { m ->
        val abs = absolute(m.groupValues[2]) ?: return@replace ""
        "![${m.groupValues[1]}]($abs)"
    }
    if (md.length > limit) md = md.take(limit).trimEnd() + "\n\n…"
    return md
}
