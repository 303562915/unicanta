package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.CommentThread
import io.github.samolego.canta.data.recommend.GithubRelease
import io.github.samolego.canta.ui.component.CommentStarRow
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.rr_filter_all
import io.github.samolego.canta.generated.resources.rr_filter_bad
import io.github.samolego.canta.generated.resources.rr_filter_good
import io.github.samolego.canta.generated.resources.rr_filter_issue
import io.github.samolego.canta.generated.resources.rr_logs_empty
import io.github.samolego.canta.generated.resources.rr_logs_failed
import io.github.samolego.canta.generated.resources.rr_logs_loading
import io.github.samolego.canta.generated.resources.rr_logs_none
import io.github.samolego.canta.generated.resources.rr_note_issue
import io.github.samolego.canta.generated.resources.rr_note_rating
import io.github.samolego.canta.generated.resources.rr_open_release
import io.github.samolego.canta.generated.resources.rr_prerelease
import io.github.samolego.canta.generated.resources.rr_rate_note
import io.github.samolego.canta.generated.resources.rr_rate_title
import io.github.samolego.canta.generated.resources.rr_sort_hottest
import io.github.samolego.canta.generated.resources.rr_sort_newest
import io.github.samolego.canta.generated.resources.rr_sort_replied
import io.github.samolego.canta.generated.resources.rr_stars_n
import io.github.samolego.canta.generated.resources.rr_tab_comments
import io.github.samolego.canta.generated.resources.rr_tab_info
import io.github.samolego.canta.generated.resources.rr_tab_logs
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 推荐条目详情页下半部分的三格：更新日志 / 评论 / 应用信息。
 *
 * 为什么要分 tab：这一页本来就长（图标、介绍、版本、下载），三个系统的内容全摊在一条列表里，
 * 想看一眼评论要滚过整块下载区。三个 tab 是同一页里的三段，**不跳路由**：切 tab 只换 `when` 的
 * 那个分支，下载 / 版本 / 收藏那些状态一个都不重建。
 */
internal enum class DetailTab(val labelRes: StringResource) {
    LOGS(Res.string.rr_tab_logs),
    COMMENTS(Res.string.rr_tab_comments),
    INFO(Res.string.rr_tab_info),
}

/**
 * 评论排序的三句话：最新发布 / 最新回复 / 最热评论。
 *
 * 不复用 [io.github.samolego.canta.data.community.CommentOrder]：那一套的「最新 / 最多赞 / 最有用」
 * 是方案页与机场页的说法，改它的文案会把那两页一起改掉。这里单独一份，只影响这一页。
 */
internal enum class RecommendCommentSort(val labelRes: StringResource) {
    NEWEST(Res.string.rr_sort_newest),
    REPLIED(Res.string.rr_sort_replied),
    HOTTEST(Res.string.rr_sort_hottest),
}

/** 一条线程"最后一次有人说话"的时间：有回复取回复里最新的那条，没有就是起始评论自己的时间。 */
private val CommentThread.lastActivityAt: String
    get() = (replies.map { it.createdAt } + comment.createdAt).maxOrNull().orEmpty()

/**
 * 按 [sort] 排线程。三条都只排**起始评论**，线程里的回复永远按时间正序（一段对话从上往下读）。
 *
 * 并列时退回 id 倒序：同样的赞数、同样的时间不该在两帧之间换位置。
 */
internal fun List<CommentThread>.sortedFor(sort: RecommendCommentSort): List<CommentThread> = when (sort) {
    RecommendCommentSort.NEWEST -> sortedByDescending { it.comment.id }
    // ISO 时间戳的字典序就是时间序（后端统一给 UTC），所以不必在这里解析一次。
    RecommendCommentSort.REPLIED -> sortedWith(
        compareByDescending<CommentThread> { it.lastActivityAt }.thenByDescending { it.comment.id }
    )
    RecommendCommentSort.HOTTEST -> sortedWith(
        compareByDescending<CommentThread> { it.comment.likes * 2 + it.replies.size }
            .thenByDescending { it.comment.id }
    )
}

/**
 * 评论筛选：全部 / 好评 / 差评 / 问题反馈。
 *
 * TODO(comment-filter)：这三栏现在**只有「全部」是真的在筛**。
 *  - 好评 / 差评要 `PlanComment.rating`（后端 `comments_for` 还没有这一列）；
 *  - 问题反馈要一个单独的分类标记（`comments_for` 需要 `issue` 或 `tag`），后端也还没有。
 * 缺字段时这一栏按「全部」显示，并在筛选条下面写明原因（[ReviewFilterNote]）——不拿正文猜，
 * 也不拿点赞数冒充评分。
 */
internal enum class RecommendCommentFilter(val labelRes: StringResource) {
    ALL(Res.string.rr_filter_all),
    GOOD(Res.string.rr_filter_good),
    BAD(Res.string.rr_filter_bad),
    ISSUE(Res.string.rr_filter_issue),
}

/** 这一栏要靠星级才分得出来（问题反馈靠的是另一套标记，见 [RecommendCommentFilter]）。 */
internal val RecommendCommentFilter.needsRating: Boolean
    get() = this == RecommendCommentFilter.GOOD || this == RecommendCommentFilter.BAD

/**
 * 这一栏后端已经能回答。问题反馈还没有字段，先如实说"分不出来"。
 */
internal val RecommendCommentFilter.hasBackendField: Boolean
    get() = this != RecommendCommentFilter.ISSUE

/**
 * [threads] 按 [filter] 筛；[rated] 是"这批评论里至少有一条带星级"。
 *
 * 没有星级时好评 / 差评**不返回空表**——空表读起来像"这个应用一条好评都没有"，那是假话。
 * 返回全部，再由页面写一行"评分接口还没接"。
 */
internal fun List<CommentThread>.filteredFor(
    choice: RecommendCommentFilter,
    rated: Boolean,
): List<CommentThread> = when {
    choice == RecommendCommentFilter.ALL -> this
    !choice.hasBackendField -> this
    !choice.needsRating -> this
    !rated -> this
    choice == RecommendCommentFilter.GOOD -> filter { it.comment.rating >= 4 }
    else -> filter { it.comment.rating in 1..2 }
}

/** 手上这批评论里有没有任何一条带 1..5 星。 */
internal fun List<CommentThread>.anyRated(): Boolean = any { it.comment.rating in 1..5 }

/**
 * 三格 tab 本身：一行等分的标签，选中的那个用强调色 + 一条 2dp 的下划线。
 *
 * 不用 [io.github.samolego.canta.ui.fl.FlSegmentedControl]：那是"切换两份列表"的胶囊控件，
 * 这里是应用商店详情页那种"同一页的三段内容"，下划线比一颗会滑动的胶囊更轻。
 */
@Composable
internal fun DetailTabRow(selected: DetailTab, onSelect: (DetailTab) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DetailTab.entries.forEach { tab ->
                val active = tab == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { if (!active) onSelect(tab) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(tab.labelRes),
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) scheme.primary else scheme.onSurfaceVariant,
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .width(20.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(if (active) scheme.primary else Color.Transparent),
                    )
                }
            }
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
    }
}

/**
 * 一排小胶囊（排序 / 筛选用）：选中的那颗是主题色底。
 *
 * 抽成一个是因为这一页有两排同样形状的东西（排序三颗、筛选四颗），各写一遍迟早会长得不一样。
 */
@Composable
private fun ReviewChips(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(if (active) scheme.primaryContainer else scheme.surfaceContainerHighest)
                    .clickable { if (!active) onSelect(index) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/** 排序那一排：最新发布 / 最新回复 / 最热评论。 */
@Composable
internal fun ReviewSortRow(
    sort: RecommendCommentSort,
    onSortChange: (RecommendCommentSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    ReviewChips(
        labels = RecommendCommentSort.entries.map { stringResource(it.labelRes) },
        selectedIndex = RecommendCommentSort.entries.indexOf(sort),
        onSelect = { onSortChange(RecommendCommentSort.entries[it]) },
        modifier = modifier,
    )
}

/** 筛选那一排。 */
@Composable
internal fun ReviewFilterRow(
    filter: RecommendCommentFilter,
    onFilterChange: (RecommendCommentFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    ReviewChips(
        labels = RecommendCommentFilter.entries.map { stringResource(it.labelRes) },
        selectedIndex = RecommendCommentFilter.entries.indexOf(filter),
        onSelect = { onFilterChange(RecommendCommentFilter.entries[it]) },
        modifier = modifier,
    )
}

/**
 * 筛选条下面那行小字：为什么这一栏现在筛不出来。
 *
 * 什么都不该说的时候（选了「全部」，或者评级字段已经有了）返回空，界面上不留一条多余的空行。
 */
@Composable
internal fun ReviewFilterNote(filter: RecommendCommentFilter, rated: Boolean) {
    val note = when {
        !filter.hasBackendField ->
            stringResource(Res.string.rr_note_issue)
        filter.needsRating && !rated ->
            stringResource(Res.string.rr_note_rating)
        else -> ""
    }
    if (note.isEmpty()) return
    Text(
        text = note,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * 「更新日志」那一格：这个项目最近的几版，一版一张卡片（版本号、日期、发布说明摘要）。
 *
 * 数据是 GitHub 的 release 列表（`PlanRepository.githubReleases`，有 64 秒缓存）。它**不常驻**：
 * 只有切到这一格时才拉一次，拉到了就留在页面状态里——来回切 tab 不会重复打 GitHub。
 *
 * [releases] 为 null 表示"还没读到"（[loading] 或 [error]），与"读到了但一版都没有"分得清楚。
 */
@Composable
internal fun ReleaseLogsSection(
    releases: List<GithubRelease>?,
    loading: Boolean,
    error: String?,
    onOpenRelease: (GithubRelease) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            loading -> Text(
                text = stringResource(Res.string.rr_logs_loading),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )

            releases == null -> {
                Text(
                    text = stringResource(Res.string.rr_logs_empty),
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                )
                error?.let {
                    Text(
                        text = stringResource(Res.string.rr_logs_failed, it ?: ""),
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = scheme.error,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            releases.isEmpty() -> Text(
                text = stringResource(Res.string.rr_logs_none),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )

            else -> releases.take(LOGS_MAX_RELEASES).forEach { release ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.surfaceContainerLow,
                    shadowElevation = 1.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenRelease(release) }
                            .padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = release.tag.ifBlank { release.title },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (release.prerelease) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(Res.string.rr_prerelease),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(percent = 50))
                                        .background(scheme.secondaryContainer)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = shortStamp(release.publishedAt),
                                fontSize = 10.sp,
                                color = scheme.outline,
                            )
                        }
                        if (release.summary.isNotBlank()) {
                            Text(
                                text = release.summary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        Text(
                            text = stringResource(Res.string.rr_open_release),
                            fontSize = 10.sp,
                            color = scheme.primary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 更新日志最多列几版：再往下就是"翻历史"，点进 Release 页看更合适。 */
private const val LOGS_MAX_RELEASES = 6

/** 应用信息里的一行：左边标签、右边值；[onClick] 非空时整行可点（比如项目地址）。 */
internal data class InfoLine(
    val label: String,
    val value: String,
    val onClick: (() -> Unit)? = null,
)

/**
 * 「应用信息」那一格：一张卡片里一行一个字段，标签列对齐、值靠右，长地址在值那一列截断。
 *
 * 这些值全部来自页面上已经有的事实（目录条目、GitHub 的版本、本机安装状态），这里不查新接口。
 */
@Composable
internal fun AppInfoSection(lines: List<InfoLine>) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerLow,
        shadowElevation = 1.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            lines.forEachIndexed { index, line ->
                if (index > 0) {
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (line.onClick == null) {
                                Modifier
                            } else {
                                Modifier.clickable(onClick = line.onClick)
                            },
                        )
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(line.labelRes),
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.width(76.dp),
                    )
                    Text(
                        text = line.value.ifBlank { "—" },
                        fontSize = 12.sp,
                        color = if (line.onClick == null) scheme.onSurface else scheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (line.onClick != null) {
                        Text(
                            text = "›",
                            fontSize = 14.sp,
                            color = scheme.primary,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 输入栏上面那一行星级：五颗可点的星 + 一句"已经选了几星"。
 *
 * TODO(comment-rating)：后端 `comment_add` 还没有 `p_rating`，所以这颗星**现在只留在本机**，
 * 点发送时页面会明说"这条只发了文字"。接口落地后，把 `rating` 交给 `repo.comment(..., rating = rating)`
 * 这一行就通了（见 `RecommendDetailScreen` 里 `send` 的 TODO）。
 */
@Composable
internal fun RatingInput(
    rating: Int,
    onRate: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.rr_rate_title),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            CommentStarRow(rating = rating, size = 18.dp, onRate = onRate)
            Spacer(Modifier.weight(1f))
            if (rating in 1..5) {
                Text(
                    text = stringResource(Res.string.rr_stars_n, rating),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.primary,
                )
            }
        }
        if (rating in 1..5) {
            Text(
                text = stringResource(Res.string.rr_rate_note),
                fontSize = 9.sp,
                lineHeight = 12.sp,
                color = scheme.outline,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
