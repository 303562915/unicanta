package io.github.samolego.canta.data.community

import kotlinx.serialization.Serializable
import kotlin.time.ExperimentalTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** How many agree votes close a report and ban the comment's author. */
const val COMMENT_REPORT_BAN_THRESHOLD: Int = 10

/** One judge's vote on a reported comment. */
@Serializable
data class CommentReportVote(
    val voterId: String = "",
    val voterName: String = "",
    /** 1 = agree (ban), -1 = disagree. */
    val vote: Int = 0,
    val createdAt: String = "",
)

/**
 * One entry in the comment-jury queue: a snapshot of the reported comment plus the current vote
 * tally. The snapshot is deliberate so the original comment can be deleted without losing what the
 * judges were looking at.
 */
@Serializable
data class CommentReportCase(
    val id: Long = 0L,
    val commentId: Long = 0L,
    val commentSource: String = "",
    val kind: String = "",
    val target: String = "",
    val targetTitle: String = "",
    val commentBody: String = "",
    val commentAuthor: String = "",
    val commentAuthorId: String = "",
    val reporterId: String = "",
    val reporterName: String = "",
    /** pending | banned */
    val status: String = "pending",
    val agree: Int = 0,
    val disagree: Int = 0,
    val createdAt: String = "",
    val resolvedAt: String = "",
    val resolvedUserId: String = "",
    val resolvedUserName: String = "",
    val votes: List<CommentReportVote> = emptyList(),
    /** 1 = agree, -1 = disagree, 0 = this install has not voted. */
    val myVote: Int = 0,
    val canVote: Boolean = false,
) {
    /** Reports disappear 24 hours after creation if they have not reached the ban threshold. */
    @OptIn(ExperimentalTime::class)
    val expiresAtMillis: Long?
        get() = io.github.samolego.canta.util.BeijingTime.instantOf(createdAt)
            ?.toEpochMilliseconds()
            ?.plus(24L * 60L * 60L * 1000L)
}

/** Current pending-review snapshot used for the unread dot on the comment-jury entry. */
data class PendingCommentReports(
    val count: Int = 0,
    val latestId: Long = 0L,
) {
    fun hasUnseen(seenId: Long): Boolean = count > 0 && latestId > seenId
}

/** Result of submitting a new report (the reporter's report counts as the first agree vote). */
data class CommentReportSubmit(
    val id: Long,
    val status: String,
    val agree: Int,
    val disagree: Int,
    val duplicate: Boolean = false,
)

/** Result of one jury vote; [status] becomes `banned` on the 10th agree vote. */
data class CommentReportVoteResult(
    val id: Long,
    val status: String,
    val agree: Int,
    val disagree: Int,
    val myVote: Int,
    val resolvedAt: String = "",
    val resolvedUserId: String = "",
)

internal fun parseCommentReportCase(o: JsonObject): CommentReportCase {
    val votes = o["votes"]?.let { element ->
        if (element is JsonArray) element.mapNotNull { item ->
            runCatching {
                val v = item.jsonObject
                CommentReportVote(
                    voterId = v["voterId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    voterName = v["voterName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    vote = v["vote"]?.jsonPrimitive?.intOrNull ?: 0,
                    createdAt = v["createdAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }.getOrNull()
        } else emptyList()
    }.orEmpty()

    return CommentReportCase(
        id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
        commentId = o["commentId"]?.jsonPrimitive?.longOrNull
            ?: o["commentId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
        commentSource = o["commentSource"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        target = o["target"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        targetTitle = o["targetTitle"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        commentBody = o["commentBody"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        commentAuthor = o["commentAuthor"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        commentAuthorId = o["commentAuthorId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        reporterId = o["reporterId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        reporterName = o["reporterName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty().ifEmpty { "pending" },
        agree = o["agree"]?.jsonPrimitive?.intOrNull ?: 0,
        disagree = o["disagree"]?.jsonPrimitive?.intOrNull ?: 0,
        createdAt = o["createdAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        resolvedAt = o["resolvedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        resolvedUserId = o["resolvedUserId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        resolvedUserName = o["resolvedUserName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        votes = votes,
        myVote = o["myVote"]?.jsonPrimitive?.intOrNull ?: 0,
        canVote = o["canVote"]?.jsonPrimitive?.booleanOrNull == true,
    )
}

internal fun parseCommentReportList(text: String): List<CommentReportCase>? = runCatching {
    val root = kotlinx.serialization.json.Json.parseToJsonElement(text)
    val array: JsonArray = when (root) {
        is JsonArray -> root
        is JsonObject -> root["items"]?.jsonArray ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }
    array.map { parseCommentReportCase(it.jsonObject) }
}.getOrNull()
