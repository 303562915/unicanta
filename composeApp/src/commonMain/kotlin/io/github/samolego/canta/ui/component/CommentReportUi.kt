package io.github.samolego.canta.ui.component

import io.github.samolego.canta.util.BeijingTime
import kotlin.time.ExperimentalTime
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.COMMENT_REPORT_BAN_THRESHOLD
import io.github.samolego.canta.data.community.CommentReportCase
import io.github.samolego.canta.data.community.CommentReportSubmit
import io.github.samolego.canta.data.community.PlanComment
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ct_report_progress
import org.jetbrains.compose.resources.stringResource

/** UI-side latest report state for a comment; kept above the list so a vote on the jury page updates every row. */
data class CommentReportBadgeState(
    val status: String,
    val agree: Int,
    val disagree: Int,
    val createdAtMillis: Long = 0L,
)

object CommentReportUiState {
    var byComment by mutableStateOf<Map<Long, CommentReportBadgeState>>(emptyMap())
        private set

    @OptIn(ExperimentalTime::class)
    fun update(commentId: Long, status: String, agree: Int, disagree: Int, createdAt: String = "") {
        if (commentId <= 0L || status.isEmpty()) return
        val createdAtMillis = BeijingTime.instantOf(createdAt)?.toEpochMilliseconds() ?: 0L
        byComment = byComment + (commentId to CommentReportBadgeState(status, agree, disagree, createdAtMillis))
    }

    @OptIn(ExperimentalTime::class)
    fun sync(cases: List<CommentReportCase>, nowMillis: Long) {
        val next = byComment.toMutableMap()
        next.entries.removeAll { (_, state) ->
            state.status == "pending" && state.createdAtMillis > 0L &&
                nowMillis - state.createdAtMillis >= 48L * 60L * 60L * 1000L
        }
        val activePending = cases.filter { it.status == "pending" }.map { it.commentId }.toSet()
        next.keys.removeAll { commentId ->
            val state = next[commentId]
            state?.status == "pending" && state.createdAtMillis > 0L && commentId !in activePending
        }
        for (case in cases) {
            if (case.commentId > 0L) {
                val createdAtMillis = BeijingTime.instantOf(case.createdAt)?.toEpochMilliseconds() ?: 0L
                next[case.commentId] = CommentReportBadgeState(case.status, case.agree, case.disagree, createdAtMillis)
            }
        }
        byComment = next
    }
}

/** Root-provided action: submit a report for (kind, target, comment). Shows the toast itself. */
val LocalReportComment = staticCompositionLocalOf<suspend (String, String, PlanComment) -> CommentReportSubmit?> {
    { _, _, _ -> null }
}

/** Root-provided navigation: open the comment-jury page from a reported comment badge. */
val LocalOpenCommentJury = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The pulsing "report under review" chip shown on a reported comment. Tapping it opens the jury
 * page; the pulse is deliberately slow so it reads as an ongoing process rather than an error.
 */
@Composable
fun ReportInProgressPill(
    agree: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "comment-report-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "comment-report-dot",
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(scheme.error.copy(alpha = 0.10f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(scheme.error.copy(alpha = pulse)),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = stringResource(
                Res.string.ct_report_progress,
                agree.coerceIn(0, COMMENT_REPORT_BAN_THRESHOLD),
            ),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.error,
        )
        if (onClick != null) {
            Spacer(Modifier.width(2.dp))
            Text(
                text = "›",
                fontSize = 12.sp,
                lineHeight = 12.sp,
                color = scheme.error,
            )
        }
    }
}
