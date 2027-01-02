package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.recommend.githubProjectUrl
import io.github.samolego.canta.util.payloadHash

/** Download and cache lookup share a project, release and asset identity. */
internal fun apkFileName(tag: String, assetName: String, downloadUrl: String): String {
    val project = githubProjectUrl(downloadUrl)?.lowercase().orEmpty()
    val name = assetName.ifBlank {
        downloadUrl.substringBefore('?').substringBefore('#').substringAfterLast('/').ifBlank { "app.apk" }
    }
    val identity = listOf(project, tag, name).joinToString(separator = "") { "${it.length}:$it" }
    return "recommend-${payloadHash(identity)}.apk"
}
