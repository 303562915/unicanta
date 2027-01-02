package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.data.community.BED_APP_MIRROR_URL
import io.github.samolego.canta.data.community.PAGES_APP_MIRROR_URL
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 一条推荐应用在国内图床上的最新版。
 *
 * 由 `tools/mirror-apps.py` 生成：`app-mirror.yml` 每 6 小时扫一遍「已上榜」的条目，把最新 APK
 * 传到 `unicanta/apps/<owner>__<repo>/latest.apk`，超过 100 MiB 的跳过并记在 `skipped` 里。
 *
 * **只用 tag 对得上的镜像**：`tag` 是生成清单时 GitHub 上的最新版；客户端选中的版本跟它对不上，
 * 说明镜像还没同步到那一版，此时必须走 GitHub，不能拿旧包冒充新版。
 */
@Serializable
data class MirrorApp(
    val repo: String = "",
    val name: String = "",
    /** 生成清单时 GitHub 上的最新 tag；与客户端选中的 tag 一致才可用。 */
    val tag: String = "",
    /** 资产原名（`app-release.apk`），只用于展示与文件名。 */
    val asset: String = "",
    /**
     * APK 的包名（CI 上用 `aapt2 dump badging` 读出来的，见 `tools/mirror-apps.py`）。
     *
     * 社区推荐条目本身没有包名字段，而"本机是否已安装"必须按包名查——以前只能靠"上次从这个
     * 页面装过"的记录，从商店/F-Droid 装的人就永远显示未安装。空串 = 那一轮没读到（没有 aapt
     * 或解析失败），客户端退回旧的三级回退。
     */
    @SerialName("package")
    val packageId: String = "",
    val size: Long = 0,
    val sha256: String = "",
    /** 图床直链：`https://…/file/unicanta/apps/<owner>__<repo>/latest.apk`。 */
    val url: String = "",
    /** GitHub 原始地址，镜像不可用时回到它。 */
    val source: String = "",
)

@Serializable
private data class MirrorPayload(
    val apps: List<MirrorApp> = emptyList(),
    val skipped: List<MirrorSkip> = emptyList(),
)

/** 清单里「跳过」的那一条（太大 / 没有 APK / 上传失败）。客户端只说「暂无国内源」，不展开原因。 */
@Serializable
data class MirrorSkip(
    val repo: String = "",
    val reason: String = "",
    val tag: String = "",
    val size: Long = 0,
)

/**
 * 推荐应用的国内镜像清单；读序与其它快照一致：**图床 → Pages**。
 *
 * 读不到就是空表（= 没有镜像可用），不算错误：这一层是加速，不是唯一来源，下载仍然走 GitHub。
 * 清单一天最多变几次，所以读成功一次缓存 5 分钟，与机场目录同一条规矩。
 */
object AppMirror {
    private const val TIMEOUT_MS = 8_000L
    private const val CACHE_TTL_MS = 5 * 60_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 只在读清单时用的客户端（纯静态文件，不需要鉴权与 RPC 那套配置）。 */
    private val client: HttpClient by lazy { HttpClient() }

    @Volatile
    private var cached: Map<String, MirrorApp>? = null

    @Volatile
    private var cachedAt: Long = 0L

    /** 上一次清单里被跳过的条目（`too_large` 等），给界面说「为什么没有国内源」用。 */
    @Volatile
    private var skipped: Map<String, MirrorSkip> = emptyMap()

    /** `owner/repo` → 镜像；读不到返回空表。 */
    suspend fun load(): Map<String, MirrorApp> {
        cached?.let { if (currentTimeMillis() - cachedAt < CACHE_TTL_MS) return it }
        for ((url, route) in listOf(BED_APP_MIRROR_URL to "图床", PAGES_APP_MIRROR_URL to "Pages")) {
            if (url.isBlank()) continue
            // runCatching 会吞掉 CancellationException：切页面取消的一趟会被误记成「源不通」。
            val raw = try {
                withTimeoutOrNull(TIMEOUT_MS) {
                    val response = client.get(url)
                    if (response.status.isSuccess()) response.bodyAsText() else null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val text = raw ?: continue
            val payload = runCatching {
                json.decodeFromString<MirrorPayload>(text)
            }.getOrNull() ?: continue
            if (payload.apps.isEmpty()) continue
            val map = payload.apps.associateBy { it.repo }
            LogUtils.i(LogUtils.ROUTE_TAG, "应用镜像清单 · $route（${map.size} 条）")
            cached = map
            cachedAt = currentTimeMillis()
            skipped = payload.skipped.associateBy { it.repo }
            return map
        }
        LogUtils.w(LogUtils.ROUTE_TAG, "应用镜像清单 · 图床/Pages 都不通 → 全部走 GitHub")
        return emptyMap()
    }

    /** 已在缓存里的那一条；调用 [load] 之前是 null。 */
    fun find(repo: String): MirrorApp? = cached?.get(repo)

    /** 清单里明确跳过了它（太大了 / 没有 APK）；界面据此说「暂无国内源」而不是「加载中」。 */
    fun skipReason(repo: String): String? = skipped[repo]?.reason
}

/** 字节数 → `12.3 MiB` / `834 KiB` 这种短标签；只用于展示镜像大小，不做精确排版。 */
fun mirrorSizeLabel(bytes: Long): String {
    if (bytes <= 0) return ""
    val mib = bytes / 1048576.0
    return if (mib >= 1.0) {
        val tenths = (mib * 10).toLong()
        "${tenths / 10}.${tenths % 10} MiB"
    } else {
        "${bytes / 1024} KiB"
    }
}
