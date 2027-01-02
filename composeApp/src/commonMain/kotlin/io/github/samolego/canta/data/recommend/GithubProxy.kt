package io.github.samolego.canta.data.recommend

/**
 * GitHub 加速代理（gh-proxy）的前缀：原 GitHub 地址前面拼上它即可走代理转发。
 *
 * 它没有单独的 JSON API，接口就是「前缀 + 原地址」：api.github.com、raw.githubusercontent.com、
 * github.com 的 release / archive / git clone 都走这一条。这里用在 release 查询与 APK 下载上，
 * 任何走代理的请求都带回直连原地址的兜底。
 */
const val GITHUB_PROXY_PREFIX: String = "https://gh-proxy.com/"

/** 给一个 GitHub 地址套上加速前缀；不是 GitHub 域名返回 null（调用方按原地址走）。 */
fun githubProxyUrl(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return null
    val supported = listOf(
        "https://github.com/",
        "https://api.github.com/",
        "https://raw.githubusercontent.com/",
        "https://codeload.github.com/",
        "https://gist.github.com/",
        "https://gist.githubusercontent.com/",
    )
    if (supported.none { trimmed.startsWith(it) }) return null
    return GITHUB_PROXY_PREFIX + trimmed
}

/** 官网转换器的四条下载线路，优先使用其推荐的 IPv4 线路，保留主站兼容入口。 */
fun githubDownloadProxyUrls(url: String): List<String> {
    val comUrl = githubProxyUrl(url) ?: return emptyList()
    val original = url.trim()
    return listOf(
        "https://v4.gh-proxy.org/$original",
        "https://gh-proxy.org/$original",
        "https://v6.gh-proxy.org/$original",
        "https://cdn.gh-proxy.org/$original",
        comUrl,
    )
}

/** mirrorUrl 应由调用方核实与 GitHub 地址指向同一版本、同一 APK。 */
fun githubApkDownloadUrls(
    githubUrl: String,
    mirrorUrl: String?,
    proxyActive: Boolean,
): List<String> {
    val direct = githubUrl.trim().takeIf { it.isNotEmpty() }
    val mirror = mirrorUrl?.trim()?.takeIf { it.isNotEmpty() }
    return buildList {
        if (proxyActive) direct?.let(::add)
        mirror?.let(::add)
        addAll(githubDownloadProxyUrls(githubUrl))
        if (!proxyActive) direct?.let(::add)
    }.distinct()
}
