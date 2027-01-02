package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.INSTALL_PROGRESS_UNKNOWN
import io.github.samolego.canta.core.InstallStage
import io.github.samolego.canta.core.UpdateDownload
import io.github.samolego.canta.core.UpdateDownloadFailure
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import io.github.samolego.canta.BuildInfo
import io.github.samolego.canta.data.recommend.githubProxyUrl
import io.github.samolego.canta.util.LogUtils
import kotlin.time.TimeSource

/*
 * Everything the app needs to know about releases: where they are, whether one is newer than
 * this build, and how to fetch it. The about page shows it step by step; the start-up check
 * uses the same functions so both paths can never disagree about what "newer" means.
 */

/** Where the app is published. */
internal const val UPDATE_REPO_URL = "https://github.com/303562915/unicanta"

/** The download page published from `site/`; it always shows the newest published release. */
internal const val DOWNLOAD_PAGE_URL = "https://303562915.github.io/unicanta/"

/**
 * The two files the page itself reads: version, development build number and the APK link, written by
 * `pages.yml` on every release. This is the update check's first source — a static host has no API
 * quota, so it cannot be rate limited the way GitHub's anonymous API can.
 */
private const val SITE_LATEST_JSON = "${DOWNLOAD_PAGE_URL}latest.json"
private const val SITE_DEVELOPMENT_JSON = "${DOWNLOAD_PAGE_URL}development.json"

private const val LATEST_RELEASE_API = "https://api.github.com/repos/303562915/unicanta/releases/latest"
private const val DEVELOPMENT_RELEASE_API = "https://api.github.com/repos/303562915/unicanta/releases/tags/dev"
private const val DEVELOPMENT_TAG = "dev"

/**
 * The same two releases as plain pages. They carry no API quota, which matters on a phone behind a
 * shared proxy: GitHub counts anonymous API calls per exit IP, and a popular node burns the 60
 * requests an hour long before this app asks for anything.
 */
private const val LATEST_RELEASE_PAGE = "$UPDATE_REPO_URL/releases/latest"
private const val DEVELOPMENT_RELEASE_PAGE = "$UPDATE_REPO_URL/releases/tag/$DEVELOPMENT_TAG"

/** One try plus one retry: a flapping proxy often answers the second time. */
private const val CHECK_ATTEMPTS = 2
private const val RETRY_DELAY_MILLIS = 1_200L

/**
 * How many rounds a download gets on top of the platform's own resume-and-retry. Each round picks
 * up the bytes already on disk, so three rounds are three chances for a proxy to come back — not
 * three downloads of the whole APK.
 */
private const val DOWNLOAD_ROUNDS = 3

/** Between rounds: long enough for a proxy to reconnect, short enough not to look frozen. */
private const val DOWNLOAD_ROUND_DELAY_MILLIS = 5_000L

/** 测速的取样间隔：400 ms 一次，够稳也够跟手。 */
private const val SPEED_SAMPLE_MILLIS = 400L

/** A request that takes longer than this is treated as a broken proxy, not as a slow server. */
private const val CHECK_TIMEOUT_MILLIS = 12_000L

internal enum class UpdateChannel { STABLE, DEVELOPMENT }

/**
 * 这一份 APK 从哪条线路来。
 *
 * [MIRROR] 是图床（国内直连，快）；[GITHUB] 是 GitHub releases 的直链。下载途中前一条挂了会换到
 * 下一条，界面上的标记跟着换 —— 用户投诉过「不知道它到底在从哪儿下」。
 */
internal enum class DownloadSource { MIRROR, GITHUB }

/** 一条候选下载线路：[url] 与它属于哪条源。 */
internal data class DownloadRoute(val url: String, val source: DownloadSource)

internal data class UpdateRelease(
    val tag: String,
    val version: String,
    val buildNumber: Int = 0,
    /**
     * 这个包的直链，来自下载页的 `latest.json` / `development.json`。空表示那份答案没给（或者这是
     * 从 GitHub 兜底读到的），下载时按 tag 拼出来。
     */
    val fileUrl: String = "",
    /**
     * 图床（国内线路）上同一份 APK 的直链，来自下载页 JSON 的 `file_bed`。
     *
     * 空表示这一版没有镜像（稳定版以前一直是空的），下载直接走 GitHub。有值时**排在最前面**：
     * 图床在国内直连，比 GitHub 的 releases 快一个量级，而 GitHub 那条继续当兜底。
     */
    val mirrorUrl: String = "",
)

/**
 * The label a release is shown and remembered by: `4.3.0`, or `4.3.0 (dev 239)` for the rolling
 * development build. One function so the label written to `skippedAutoInstallVersion` and the one
 * compared against it can never drift apart — a mismatch would silently re-enable the automatic
 * install of a build that already failed.
 */
internal fun updateLabel(release: UpdateRelease): String =
    if (release.buildNumber > 0) "${release.version} (dev ${release.buildNumber})" else release.version

/**
 * Why a check came back empty-handed. The about page turns this into one sentence that names the
 * actual problem, because "check failed" leaves a user on a VPN guessing at their node.
 */
internal enum class UpdateFailure {
    /** GitHub answered 403/429: the anonymous quota of this exit IP is gone. */
    RATE_LIMITED,

    /** Nothing came back in time — the usual shape of a proxy that is up but not carrying data. */
    TIMEOUT,

    /** The request never reached GitHub: DNS, refused connection, TLS, a node that is simply dead. */
    NETWORK,

    /** GitHub answered 5xx. */
    SERVER,

    /** This channel has no published release yet (404). */
    NO_RELEASE,

    /** The answer was not release data — a captive portal or a hijacked response. */
    MALFORMED,

    /** Anything else. */
    UNKNOWN,
}

/** Thrown when a check cannot answer; [failure] says which of the above happened. */
internal class UpdateCheckException(val failure: UpdateFailure) : Exception(failure.name)

/** Whether asking again can plausibly help. A missing release or a rewritten answer cannot change. */
private fun UpdateFailure.isTransient(): Boolean = when (this) {
    UpdateFailure.RATE_LIMITED, UpdateFailure.TIMEOUT, UpdateFailure.NETWORK, UpdateFailure.SERVER -> true
    UpdateFailure.NO_RELEASE, UpdateFailure.MALFORMED, UpdateFailure.UNKNOWN -> false
}

/** GitHub rejects anonymous API calls without one. */
private const val USER_AGENT = "Canta-Android (+$UPDATE_REPO_URL)"

/** What the last check said, and what happened to the package it found. */
internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val version: String, val release: UpdateRelease) : UpdateState

    /** The check answered with a reason instead of a release; [failure] says which one. */
    data class Failed(val failure: UpdateFailure) : UpdateState

    /**
     * F-Droid installed this build, so the store owns updates: its builds are signed with its own
     * key, and an APK from the GitHub release cannot replace one of them.
     */
    data object StoreManaged : UpdateState

    /**
     * The APK is being fetched; [progress] is 0-100, or [DOWNLOAD_PROGRESS_UNKNOWN] when the server
     * announced no size. A percentage against an unknown size is what leaves the page reading
     * "0%" while the transfer is in fact moving, so that case is shown without a number.
     *
     * [source] 是当前这条线路：图床还是 GitHub，页面上标出来。[bytesPerSecond] 是实测速度，
     * 0 表示还没量出来（刚起步），页面不显示。
     */
    data class Downloading(
        val version: String,
        val progress: Int,
        val source: DownloadSource = DownloadSource.GITHUB,
        val bytesPerSecond: Long = 0,
    ) : UpdateState

    /** Downloaded and waiting for the user to allow the install. */
    data class ReadyToInstall(val version: String, val path: String) : UpdateState

    /**
     * `pm install` is running for the package at [path].
     *
     * [stage] names the step the privileged runtime is on and [percent] is 0–100 only while the APK
     * is being pushed, [INSTALL_PROGRESS_UNKNOWN] everywhere else: `pm install` announces nothing.
     */
    data class Installing(
        val version: String,
        val path: String,
        val stage: InstallStage = InstallStage.PREPARING,
        val percent: Int = INSTALL_PROGRESS_UNKNOWN,
    ) : UpdateState

    /** The privileged install failed, so the APK was handed to the system installer instead. */
    data class HandedOff(val version: String) : UpdateState

    /**
     * The download or the install did not go through; [reason] is what to show.
     *
     * [download] is set when the download itself is what failed, which is the one case where the
     * page can offer a way out that is not a retry: the download page in the browser.
     */
    data class FailedWith(
        val reason: String,
        val download: UpdateDownloadFailure? = null,
    ) : UpdateState
}

/** [UpdateState.Downloading.progress] when the answer carried no `Content-Length`. */
internal const val DOWNLOAD_PROGRESS_UNKNOWN = -1

/**
 * 一次下载进度回调：完成到百分之多少，以及当前实测速度。
 *
 * 速度是「感觉慢」这件事唯一能对齐的东西：没有它，用户只能说「比浏览器慢」，有了它就能说
 * 「app 里 0.4 MB/s、浏览器 5 MB/s」，问题立刻有方向（源、代理、还是单流限速）。
 */
internal data class DownloadProgress(
    /** 0-100，或 [DOWNLOAD_PROGRESS_UNKNOWN]（服务器没给长度）。 */
    val percent: Int,
    /** 最近一段时间的实测速度，字节每秒；刚起步或量不出来时是 0。 */
    val bytesPerSecond: Long = 0,
)

/**
 * 速度的人话写法：`2.4 MB/s` / `860 KB/s`；[bytesPerSecond] 不大于 0 时是空串（还没量出来，
 * 不写「0 KB/s」这种一会儿就被打脸的数字）。
 */
internal fun formatDownloadSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0) return ""
    val kb = bytesPerSecond / 1024.0
    if (kb < 1024) return "${kb.toInt()} KB/s"
    val tenths = ((kb / 1024) * 10).toInt()
    return "${tenths / 10}.${tenths % 10} MB/s"
}

/**
 * The single percentage the update row prints while an install runs.
 *
 * `pm install` announces nothing, so a number has to be built from the step the privileged runtime
 * is on, plus the push's own percentage where that step reports one ([InstallStage.PUSHING] moves
 * the most bytes, so it owns the widest band). Without this the row could only say "正在安装" and
 * the bar would sit still for the whole install — the complaint that started it.
 *
 * `null` only when the push is moving but nobody knows how far (no `Content-Length`), which is the
 * one case where a number would be a lie.
 */
internal fun UpdateState.Installing.shownPercent(): Int? = when (stage) {
    InstallStage.PREPARING -> 5
    // The root route installs in one step, so it starts further along than a staged push.
    InstallStage.ROOT -> 20
    InstallStage.STAGING -> 15
    InstallStage.PUSHING ->
        if (percent == INSTALL_PROGRESS_UNKNOWN) null else 15 + (percent.coerceIn(0, 100) * 70) / 100
    // `pm install` itself: the package manager is reading what was just written.
    InstallStage.INSTALLING -> 90
}

/**
 * How long "installed, restarting" stays up before the app closes.
 *
 * The install replaces the APK under a running process; closing at once is indistinguishable from
 * a crash, and "不知道到底装上了没有" is what people reported about exactly that.
 */
internal const val INSTALL_DONE_LINGER_MILLIS = 1_800L

/**
 * Reads the selected published release and its immutable build identity.
 *
 * A flaky proxy is the normal case, not the exception: each attempt is bounded by
 * [CHECK_TIMEOUT_MILLIS], a transient failure is tried once more, and a rate-limited API call is
 * answered from the release page instead of counting against the same exhausted quota.
 */
internal suspend fun latestRelease(client: HttpClient, channel: UpdateChannel): UpdateRelease {
    var failure = UpdateFailure.UNKNOWN
    for (attempt in 0 until CHECK_ATTEMPTS) {
        try {
            return fetchRelease(client, channel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateCheckException) {
            failure = e.failure
        } catch (e: Exception) {
            failure = classifyFailure(e)
        }
        if (!failure.isTransient()) throw UpdateCheckException(failure)
        if (attempt < CHECK_ATTEMPTS - 1) delay(RETRY_DELAY_MILLIS)
    }
    throw UpdateCheckException(failure)
}

/** The API first; when its anonymous quota is gone, the release page answers the same question. */
private suspend fun fetchRelease(client: HttpClient, channel: UpdateChannel): UpdateRelease {
    // 下载页优先：它是页面本身让人去点的那个地址，没有 API 配额，也不会因为别人把出口 IP 的匿名额度
    // 用完而 403。静态站还没部署、或者答的不是发布信息时，再退回 GitHub 那两条路。
    try {
        return fetchFromSite(client, channel)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // fall through to GitHub
    }
    try {
        return fetchFromApi(client, channel)
    } catch (e: UpdateCheckException) {
        if (e.failure != UpdateFailure.RATE_LIMITED) throw e
        return fetchFromPage(client, channel)
    }
}

/**
 * 下载页上的 `latest.json` / `development.json`：版本名、开发版 build 号、APK 直链都在里面。
 *
 * 这两个文件由 `pages.yml` 在每次发版后写进站点，格式和页面用的一致；读它比问 GitHub 快、
 * 也不吃匿名 API 配额。`tag` 为空等于「这个频道还没有已发布的版本」，按没有新版本处理。
 */
private suspend fun fetchFromSite(client: HttpClient, channel: UpdateChannel): UpdateRelease {
    val url = if (channel == UpdateChannel.DEVELOPMENT) SITE_DEVELOPMENT_JSON else SITE_LATEST_JSON
    val body = requestText(client, url, "application/json")
    val payload = try {
        Json.parseToJsonElement(body).jsonObject
    } catch (e: Exception) {
        throw UpdateCheckException(UpdateFailure.MALFORMED)
    }
    val tag = payload["tag"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw UpdateCheckException(UpdateFailure.NO_RELEASE)
    val version = payload["version_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: tag
    val file = payload["file"]?.jsonPrimitive?.contentOrNull.orEmpty()
    // 图床镜像（`file_bed`）：`pages.yml` 只在图床那份真的可读时才写它，所以非空就是可以直连的。
    val mirror = payload["file_bed"]?.jsonPrimitive?.contentOrNull.orEmpty()
    if (channel == UpdateChannel.STABLE) {
        return UpdateRelease(tag, version, fileUrl = file, mirrorUrl = mirror)
    }
    // 开发版必须带 build 号：没有它，同一个版本名的两个滚动构建就分不出新旧。
    val build = payload["build_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 }
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    return UpdateRelease(DEVELOPMENT_TAG, version, build, fileUrl = file, mirrorUrl = mirror)
}

private suspend fun fetchFromApi(client: HttpClient, channel: UpdateChannel): UpdateRelease {
    val url = if (channel == UpdateChannel.DEVELOPMENT) DEVELOPMENT_RELEASE_API else LATEST_RELEASE_API
    val body = requestText(client, url, "application/vnd.github+json")
    val payload = try {
        Json.parseToJsonElement(body).jsonObject
    } catch (e: Exception) {
        throw UpdateCheckException(UpdateFailure.MALFORMED)
    }
    val tag = payload["tag_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    if (channel == UpdateChannel.STABLE) return UpdateRelease(tag, tag)
    if (tag != DEVELOPMENT_TAG || payload["prerelease"]?.jsonPrimitive?.content != "true") {
        throw UpdateCheckException(UpdateFailure.MALFORMED)
    }
    val notes = payload["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
    fun field(name: String): String? = notes.lineSequence()
        .firstOrNull { it.startsWith("$name:") }
        ?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
    val version = field("version")?.takeIf { Regex("[vV]?\\d+(\\.\\d+)+([+-][0-9A-Za-z.-]+)?").matches(it) }
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    val buildNumber = field("development-build")?.toIntOrNull()?.takeIf { it > 0 }
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    return UpdateRelease(tag, version, buildNumber)
}

/**
 * The same release read off its web page. The page is not rate limited, so this is what keeps a
 * check working on an IP whose API quota someone else already spent.
 */
private suspend fun fetchFromPage(client: HttpClient, channel: UpdateChannel): UpdateRelease {
    val page = requestText(
        client,
        if (channel == UpdateChannel.DEVELOPMENT) DEVELOPMENT_RELEASE_PAGE else LATEST_RELEASE_PAGE,
        "text/html",
    )
    // `/releases/latest` redirects to the newest tag, and the page links to it. The page's own
    // navigation links to tags too, and one of them is the wildcard `*name`; only a tag that starts
    // like a version counts, or that link would parse as version `0` and read as "nothing new".
    val tag = Regex("/releases/tag/([0-9A-Za-z][0-9A-Za-z._-]*)")
        .findAll(page)
        .map { it.groupValues[1] }
        .firstOrNull { it != "latest" }
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    if (channel == UpdateChannel.STABLE) return UpdateRelease(tag, tag)
    // The development release body is the only place its version and build number live.
    val version = Regex("version:\\s*[vV]?(\\d+(?:\\.\\d+)+[0-9A-Za-z.+-]*)").find(page)
        ?.groupValues?.get(1)
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    val buildNumber = Regex("development-build:\\s*(\\d+)").find(page)
        ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        ?: throw UpdateCheckException(UpdateFailure.MALFORMED)
    return UpdateRelease(DEVELOPMENT_TAG, version, buildNumber)
}

/**
 * 一个已发布版本的更新要点，读自下载页的 `latest.json` / `development.json` 里那份 `history`。
 *
 * 为什么读下载页而不是 GitHub：那两个文件是 `pages.yml` 在每次发版后按同一份 release 说明生成的，
 * 静态站没有 API 配额，关于页因此可以毫无代价地画出「最近更新了几版、每版改了什么」。
 */
internal data class UpdateHistoryEntry(
    val version: String,
    /** 开发版构建号；稳定版为 0。 */
    val buildNumber: Int = 0,
    /** ISO 时间，原样保留；页面上只截 `MM-dd`。 */
    val publishedAt: String = "",
    /** 已经挑好的要点，最多 [HISTORY_NOTES_PER_VERSION] 条。 */
    val notes: List<String> = emptyList(),
)

/** 关于页显示几个版本。 */
private const val HISTORY_VERSIONS = 4

/** 每个版本显示几条要点：一条一条都是人话，多了只会变成一屏 commit 标题。 */
private const val HISTORY_NOTES_PER_VERSION = 6

/** 说明里不带信息量的行：发版提交、回滚、CI 修补，读了等于没读。 */
private val NOISE_NOTES = listOf("chore(db-backup)", "chore(release)", "chore: 发版", "Revert ", "fix(ci)", "docs(agents)", "docs: ")

/** 一条要点最多这么长，超出截断：commit 标题里的括号说明经常比正文还长。 */
private const val NOTE_MAX_CHARS = 88

/** 从发布说明里挑要点：只要 `- ` 开头的行，去掉噪音，截断过长的。 */
internal fun pickUpdateNotes(notes: String, max: Int = HISTORY_NOTES_PER_VERSION): List<String> =
    notes.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("- ") }
        .map { it.removePrefix("- ") }
        .filterNot { line -> NOISE_NOTES.any { line.startsWith(it) } }
        .map { if (it.length > NOTE_MAX_CHARS) it.take(NOTE_MAX_CHARS - 1) + "…" else it }
        .take(max)
        .toList()

/**
 * 最近几个版本的更新要点，新的在前。
 *
 * 开发版那份 `history` 里只有当前构建带说明（滚动 release 的正文只留最新一份），所以开发版读到
 * 空的时候退回稳定版那份：关于页总要有几行字，而不是一片空白。
 */
internal suspend fun releaseHistory(
    client: HttpClient,
    channel: UpdateChannel,
    versions: Int = HISTORY_VERSIONS,
): List<UpdateHistoryEntry> {
    if (channel == UpdateChannel.DEVELOPMENT) {
        val development = readHistory(client, SITE_DEVELOPMENT_JSON, versions)
        if (development.isNotEmpty()) return development
    }
    return readHistory(client, SITE_LATEST_JSON, versions)
}

private suspend fun readHistory(client: HttpClient, url: String, versions: Int): List<UpdateHistoryEntry> {
    val body = requestText(client, url, "application/json")
    val payload = try {
        Json.parseToJsonElement(body).jsonObject
    } catch (e: Exception) {
        throw UpdateCheckException(UpdateFailure.MALFORMED)
    }
    val history = payload["history"] as? JsonArray ?: return emptyList()
    return history.mapNotNull { element -> element.toHistoryEntry() }
        .filter { it.notes.isNotEmpty() }
        .take(versions)
}

private fun JsonElement.toHistoryEntry(): UpdateHistoryEntry? {
    val item = this as? JsonObject ?: return null
    val version = item["version_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    return UpdateHistoryEntry(
        version = version,
        buildNumber = item["build_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
        publishedAt = item["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        notes = pickUpdateNotes(item["notes"]?.jsonPrimitive?.contentOrNull.orEmpty()),
    )
}

/**
 * [latestRelease] as the automatic poll sees it: the release page, never the API.
 *
 * The about page answers a person who asked, and a clean answer there is worth the API; the poll
 * runs for the whole session, and GitHub counts anonymous API calls per exit IP at 60 an hour. A
 * poll every half minute would burn that budget before anyone opened the page, so it reads the
 * same release off its HTML, which carries no quota. A failure is not retried here: the next poll
 * is the retry.
 */
internal suspend fun latestReleaseFromPage(client: HttpClient, channel: UpdateChannel): UpdateRelease =
    try {
        fetchFromSite(client, channel)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // 站点还没更新/502 的时候，退回 GitHub 的发布页：轮询是后台跑的，失败的下一次就是重试。
        fetchFromPage(client, channel)
    }

/**
 * One bounded GET; the status decides which failure the caller reports. The body is read inside
 * the timeout too: a proxy that answers the headers and then stalls is exactly the case this covers.
 */
private suspend fun requestText(client: HttpClient, url: String, accept: String): String {
    val (status, body) = try {
        withTimeoutOrNull(CHECK_TIMEOUT_MILLIS) {
            val response = client.get(url) {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Accept, accept)
            }
            response.status.value to response.bodyAsText()
        } ?: throw UpdateCheckException(UpdateFailure.TIMEOUT)
    } catch (e: CancellationException) {
        throw e
    } catch (e: UpdateCheckException) {
        throw e
    } catch (e: Exception) {
        throw UpdateCheckException(classifyFailure(e))
    }
    when {
        status == 403 || status == 429 -> throw UpdateCheckException(UpdateFailure.RATE_LIMITED)
        status == 404 -> throw UpdateCheckException(UpdateFailure.NO_RELEASE)
        status >= 500 -> throw UpdateCheckException(UpdateFailure.SERVER)
        status !in 200..299 -> throw UpdateCheckException(UpdateFailure.UNKNOWN)
    }
    return body
}

/**
 * Sorts a thrown network error into the same words the page shows. The exception types differ per
 * platform (Android throws `UnknownHostException`, the desktop build throws `IOException`, the web
 * build a JavaScript one), so the rendered exception — which carries its own class name — is what
 * means the same thing everywhere.
 */
private fun classifyFailure(e: Throwable): UpdateFailure {
    val text = e.toString().lowercase()
    return when {
        "timeout" in text || "timed out" in text -> UpdateFailure.TIMEOUT
        "unresolvedaddress" in text || "unknownhost" in text || "connect" in text ||
            "ioexception" in text || "socket" in text || "ssl" in text || "handshake" in text ||
            "refused" in text || "offline" in text || "network" in text -> UpdateFailure.NETWORK
        else -> UpdateFailure.UNKNOWN
    }
}

internal fun UpdateRelease.isNewerThanInstalled(): Boolean {
    // 版本号说了算。稳定版与开发版共用同一个 version_name、同时发版，所以 4.3.9 的开发版装上之后，
    // 再给这台机器推一次 4.3.9 的稳定版没有意义，弹出来的只是同一版贴的另一张标签。
    if (isNewerVersion(version, BuildInfo.VERSION_NAME)) return true
    if (isNewerVersion(BuildInfo.VERSION_NAME, version)) return false

    // 版本号相同，到这里只比构建身份。
    if (tag == DEVELOPMENT_TAG) {
        // 手里这份是开发包（build 号 > 0）：开发版的滚动构建靠 build 号分新旧。
        return buildNumber > BuildInfo.DEVELOPMENT_BUILD_NUMBER
    }

    // 手里这份是**稳定包**（`DEVELOPMENT_BUILD_NUMBER == 0`）：同版本号的稳定版就是它自己。
    //
    // 这一行以前写的是 `BuildInfo.DEVELOPMENT_BUILD_NUMBER <= 0`，对**稳定包**恒为 true ——
    // 于是装着 4.3.10 的稳定版用户每次检查都被告知"有新版本"，下载 4.3.10、安装失败、
    // 再检查、再下载，无限循环（线上实测同一台机器 1 秒一轮 check→download→install 跑了 20+ 轮）。
    // 开发包选稳定通道时仍然要能换过去，所以那一种（build 号 > 0）才是 true。
    return BuildInfo.DEVELOPMENT_BUILD_NUMBER > 0
}

/**
 * Where the APK of [tag] lives. Published releases carry exactly one APK, named after the
 * module, so the URL is stable enough to build without asking the API for the asset list.
 */
internal fun apkUrl(tag: String, buildNumber: Int = 0): String {
    val asset = if (tag == DEVELOPMENT_TAG) "androidApp-release-$buildNumber.apk" else "androidApp-release.apk"
    return "$UPDATE_REPO_URL/releases/download/$tag/$asset"
}

/**
 * Whether [remote] (e.g. `v4.3.0`) is strictly newer than [local] (e.g. `4.2.0`).
 *
 * Compares the numeric parts only: a plain string compare would call `4.10.0` older than
 * `4.9.0`, and an equality check would offer an "update" to anyone running a local build
 * ahead of the last release.
 */
internal fun isNewerVersion(remote: String, local: String): Boolean {
    fun parts(version: String): List<Int> =
        version.trim()
            .trimStart('v', 'V')
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    val a = parts(remote)
    val b = parts(local)
    val length = maxOf(a.size, b.size)
    for (i in 0 until length) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

/**
 * 下载源，按「快 → 兜底」排好：图床镜像（国内直连）→ 下载页给的直链 → 按 [tag] 拼的 GitHub 地址。
 *
 * 「图床没有就走 GitHub」不是一句约定，而是这个列表本身：`file_bed` 为空（或者对象已经被图床清掉、
 * 回了 404）时，后面的源接着试，而 GitHub 那条永远在末尾。
 */
internal fun UpdateRelease.downloadRoutes(): List<DownloadRoute> = buildList {
    mirrorUrl.takeIf { it.isNotBlank() }?.let { add(DownloadRoute(it, DownloadSource.MIRROR)) }
    fileUrl.takeIf { it.isNotBlank() }?.let { url ->
        githubProxyUrl(url)?.let { add(DownloadRoute(it, DownloadSource.GITHUB)) }
        add(DownloadRoute(url, DownloadSource.GITHUB))
    }
    val github = apkUrl(tag, buildNumber)
    githubProxyUrl(github)?.let { add(DownloadRoute(it, DownloadSource.GITHUB)) }
    add(DownloadRoute(github, DownloadSource.GITHUB))
}.distinctBy { it.url }

/**
 * Downloads the release [tag] and answers with the file's path, or the reason it did not arrive.
 *
 * [routes] is tried in order: the image-bed mirror first (fast, reachable from mainland China), the
 * release link next, the URL built from [tag] last. A source that answers 404 or dies is simply
 * skipped — which is why the mirror going away is not an outage, only one more round.
 *
 * [onSource] fires before each source is tried, so the row can say whether the bytes are coming
 * from the domestic mirror or from GitHub.
 *
 * [onProgress] receives 0-100, or [DOWNLOAD_PROGRESS_UNKNOWN] while the server has announced no
 * size — the caller shows a spinner then, because a percentage of an unknown total is a lie.
 */
internal suspend fun downloadRelease(
    platform: CantaPlatform,
    tag: String,
    buildNumber: Int = 0,
    /** Candidate routes in the order they should be tried; empty means only the GitHub URL. */
    routes: List<DownloadRoute> = emptyList(),
    onSource: (DownloadSource) -> Unit = {},
    onProgress: (DownloadProgress) -> Unit,
): UpdateDownload {
    val candidates = routes.filter { it.url.isNotBlank() }.distinctBy { it.url }
        .ifEmpty { listOf(DownloadRoute(apkUrl(tag, buildNumber), DownloadSource.GITHUB)) }
    var result: UpdateDownload = UpdateDownload.Failed(UpdateDownloadFailure.UNKNOWN)
    val releaseKey = "canta-update:$tag:$buildNumber"
    val safeTag = tag.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }
    for ((index, route) in candidates.withIndex()) {
        val url = route.url
        // Stable and development builds share one cache file. The platform keeps a separate
        // partial per release and source, so switching mirrors never concatenates two responses.
        val name = "canta-update.apk"
        val partSuffix = "s$index-$safeTag-$buildNumber-${url.hashCode()}"
        onSource(route.source)
        LogUtils.i(LogUtils.UPDATE_TAG, "下载源 ${index + 1}/${candidates.size}（${route.source}）：$url")
        // 日志页的「路线」筛选看这一行：`更新包 · 国内图床` / `更新包 · GitHub`。
        // 换源时这里会连着出现两行，正好说明「图床没成功、掉回 GitHub」。
        LogUtils.i(
            LogUtils.ROUTE_TAG,
            "更新包 · " + if (route.source == DownloadSource.MIRROR) "国内图床" else "GitHub",
        )
        // 速度按源单独算：换了源，前一条线路的速率没有参考价值。
        var lastBytes = 0L
        var lastMark = TimeSource.Monotonic.markNow()
        var bytesPerSecond = 0L
        result = platform.downloadUpdate(url, name, onProgress = { received, total ->
            val now = TimeSource.Monotonic.markNow()
            val elapsedMs = lastMark.elapsedNow().inWholeMilliseconds
            // 每 400 ms 量一次：更密只是抖动，更疏就成了一眼看不出在动。
            if (elapsedMs >= SPEED_SAMPLE_MILLIS) {
                val delta = received - lastBytes
                if (delta > 0) bytesPerSecond = (delta * 1_000) / elapsedMs
                lastBytes = received
                lastMark = now
            }
            onProgress(
                DownloadProgress(
                    percent = if (total > 0) {
                        ((received * 100) / total).toInt().coerceIn(0, 100)
                    } else {
                        DOWNLOAD_PROGRESS_UNKNOWN
                    },
                    bytesPerSecond = bytesPerSecond,
                ),
            )
        }, partSuffix = partSuffix, cacheKey = releaseKey)
        if (result is UpdateDownload.Done) return result
        val failure = (result as? UpdateDownload.Failed)?.failure
        // 磁盘满、没有下载器：换源也一样。
        if (failure == UpdateDownloadFailure.STORAGE || failure == UpdateDownloadFailure.UNSUPPORTED) {
            return result
        }
        if (index < candidates.lastIndex) {
            LogUtils.w(LogUtils.UPDATE_TAG, "源 ${index + 1} 没下成（$failure），换下一个：$url")
        }
    }
    return result
}

/**
 * [downloadRelease], repeated until the APK is whole: a transfer that dies must not turn into a
 * person tapping the same button again.
 *
 * The platform downloader keeps the bytes it already has between failed attempts and resumes them
 * with a `Range` request, so a round is not a second download of the whole file. [onRound] is
 * called before every attempt, which is how the page goes back to "downloading" after a round that
 * failed instead of leaving the failure on screen while the next round is already running.
 */
internal suspend fun downloadReleaseWithRetries(
    platform: CantaPlatform,
    tag: String,
    buildNumber: Int = 0,
    routes: List<DownloadRoute> = emptyList(),
    onSource: (DownloadSource) -> Unit = {},
    onRound: (attempt: Int) -> Unit = {},
    onProgress: (DownloadProgress) -> Unit,
): UpdateDownload {
    var result: UpdateDownload = UpdateDownload.Failed(UpdateDownloadFailure.UNKNOWN)
    for (attempt in 1..DOWNLOAD_ROUNDS) {
        onRound(attempt)
        result = downloadRelease(platform, tag, buildNumber, routes, onSource, onProgress)
        if (result is UpdateDownload.Done) return result
        val failure = (result as? UpdateDownload.Failed)?.failure
        // Waiting will not free up disk space, and it will not give a build a downloader.
        if (failure == UpdateDownloadFailure.STORAGE || failure == UpdateDownloadFailure.UNSUPPORTED) {
            return result
        }
        if (attempt < DOWNLOAD_ROUNDS) delay(DOWNLOAD_ROUND_DELAY_MILLIS)
    }
    return result
}
