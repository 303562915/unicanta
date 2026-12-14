package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray

/**
 * 评论的**离线快照**：`site/db/comments.json`（由 `db-backup` 导出，`pages.yml` 发到 GitHub Pages）。
 *
 * 为什么需要它：边缘（`CommentEdgeRead` → `*.workers.dev`）在国内很多线路被挡，实测手机连不上就
 * 一直转圈；而 Pages 那条路这个项目一直在用（方案快照、下载页都走它），国内能通。所以评论多一层
 * 「静态快照」的来源，代价是内容会旧，好处是**它几乎不可能连不上**。
 *
 * 三个来源的先后：边缘（最新，但有线路问题）→ 本快照（旧但稳）→ Supabase（权威，但要能连上）。
 * 任一层返回 null 就交给下一层，绝不返回空列表冒充「这里没有评论」。
 */
const val COMMENT_SNAPSHOT_URL: String = "https://303562915.github.io/unicanta/db/comments.json"

/** 快照是一次几百 KB 的整包，等久一点比半途放弃更划算。 */
private const val SNAPSHOT_TIMEOUT_MS = 20_000L

/**
 * 把整份 `comments.json` 读进内存后按「kind + target」分桶。
 *
 * 不做 TTL：这份文件的更新节奏本来就跟不上一边聊天一边刷评论，进程重启就重新拉一次；
 * 反复因为「过期」重下一份 393 KB 只会更糟。真要更细的刷新，等 Supabase 恢复后评论本来就走
 * 前面那两层了。
 */
class CommentSnapshotRead(
    private val client: HttpClient,
    private val url: String = COMMENT_SNAPSHOT_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** null = 还没成功拉过；空表示拉过但里面没有评论。 */
    private var buckets: Map<String, List<PlanComment>>? = null

    /** 上次失败的时间不用记：失败就返回 null，调用方每页最多再试一次。 */
    suspend fun comments(kind: String, target: String, limit: Int): List<PlanComment>? {
        if (kind.isEmpty() || target.isEmpty()) return null
        val index = buckets ?: fetch()?.also { buckets = it } ?: return null
        val rows = index[key(kind, target)] ?: return null
        // 快照里没有「这一页已经取全」的概念：它就是全量，所以直接按上限截断。
        return if (rows.size <= limit) rows else rows.take(limit)
    }

    private suspend fun fetch(): Map<String, List<PlanComment>>? {
        val text = try {
            withTimeoutOrNull(SNAPSHOT_TIMEOUT_MS) {
                val response = client.get(url)
                if (response.status.value != 200) null else response.bodyAsText()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null

        val array = runCatching { json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return null
        return buildMap(array)
    }

    private fun buildMap(array: JsonArray): Map<String, List<PlanComment>> {
        val grouped = HashMap<String, MutableList<PlanComment>>()
        for (element in array) {
            val o = element as? JsonObject ?: continue
            val kind = o.text("kind")
            val target = o.text("target")
            if (kind.isEmpty() || target.isEmpty()) continue
            val comment = PlanComment(
                author = o.text("author"),
                body = o.text("body"),
                createdAt = o.text("created_at"),
                id = o.number("id"),
                replyTo = o.number("parent_id"),
                // 快照里有 author_id；边缘那份没有。有就用，没有就空。
                authorId = o.text("author_id"),
                deviceModel = o.text("device_model"),
                systemName = o.text("system_name"),
            )
            grouped.getOrPut(key(kind, target)) { mutableListOf() }.add(comment)
        }
        // 后端是「最新在前」，这里按 id 倒序就是同一个顺序（id 单调递增）。
        return grouped.mapValues { (_, rows) -> rows.sortedByDescending { it.id } }
    }

    private fun key(kind: String, target: String): String = "$kind\u0000$target"
}

private fun JsonObject.text(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.number(key: String): Long =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull() ?: 0L
