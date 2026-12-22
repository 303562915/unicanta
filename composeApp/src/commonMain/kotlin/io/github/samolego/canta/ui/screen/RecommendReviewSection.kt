package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.CommentThread
import io.github.samolego.canta.data.recommend.GithubRelease
import io.github.samolego.canta.ui.component.CommentStarRow
import io.github.samolego.canta.ui.component.MiniMarkdown
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.recommend_apk_versions_history
import io.github.samolego.canta.generated.resources.rd_info_readme
import io.github.samolego.canta.generated.resources.rr_logs_empty
import io.github.samolego.canta.generated.resources.rr_logs_failed
import io.github.samolego.canta.generated.resources.rr_logs_loading
import io.github.samolego.canta.generated.resources.rr_logs_none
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
 * 推荐条目详情页下半部分：历史版本 / 更新日志 / 评论 / 应用信息。
 *
 * 为什么要分 tab：这一页本来就长（图标、介绍、版本、下载），几个系统的内容全摊在一条列表里，
 * 想看一眼评论要滚过整块下载区。这几个 tab 是同一页里的几段，**不跳路由**：切 tab 只换 `when` 的
 * 那个分支，下载 / 版本 / 收藏那些状态一个都不重建。
 *
 * 「历史版本」也做成一格：它摊开的是版本列表 + 安装包选择，与「更新日志」内容不同、却同样要
 * 翻页看，放在同一行 tab 上点一下展开、再点一下收起，比挂在下载区下面少一行。
 */
internal enum class DetailTab(val labelRes: StringResource) {
    VERSIONS(Res.string.recommend_apk_versions_history),
    LOGS(Res.string.rr_tab_logs),
    COMMENTS(Res.string.rr_tab_comments),
    /** README 摘要 + 仓库元信息（语言 / Star / 主页 / 标签 / 最近更新）。 */
    README(Res.string.rd_info_readme),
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
 * 三格 tab 本身：一行等分的标签，选中的那个用强调色 + 一条 2dp 的下划线。
 *
 * 不用 [io.github.samolego.canta.ui.fl.FlSegmentedControl]：那是"切换两份列表"的胶囊控件，
 * 这里是应用商店详情页那种"同一页的三段内容"，下划线比一颗会滑动的胶囊更轻。
 */
@Composable
internal fun DetailTabRow(
    selected: DetailTab,
    onSelect: (DetailTab) -> Unit,
    /** 这一页能画出来的格。闭源条目没有「历史版本」，那一格不画。 */
    available: List<DetailTab> = DetailTab.entries,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            available.forEach { tab ->
                val active = tab == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(tab) }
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
                        text = line.label,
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
 * README 那一格：标题 + README 原文（按 Markdown 渲染：标题 / 粗体 / 链接 / 列表 / 代码块 /
 * 表格 / 图片）。没有 README 的条目（社区条目 / 非 GitHub 条目 / 抓取失败）不画这张卡，见调用点。
 */
@Composable
internal fun AppInfoTextCard(title: String, body: String, onLinkClick: ((String) -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val defaultUriHandler = LocalUriHandler.current
    val readmeUriHandler = remember(defaultUriHandler, onLinkClick) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (onLinkClick != null) onLinkClick(uri) else defaultUriHandler.openUri(uri)
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )
            // README 里的链接由调用方决定去处（同仓库的 .md 在应用内切换，其余交给系统浏览器）。
            CompositionLocalProvider(LocalUriHandler provides readmeUriHandler) {
                MiniMarkdown(
                    text = body,
                    baseStyle = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
                    color = scheme.onSurface,
                    documentImages = true,
                )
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