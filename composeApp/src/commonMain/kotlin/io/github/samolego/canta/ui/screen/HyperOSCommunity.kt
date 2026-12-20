package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.CommunityPost
import io.github.samolego.canta.data.community.PostComment
import io.github.samolego.canta.data.community.PostStore
import io.github.samolego.canta.ui.component.PostAvatar
import io.github.samolego.canta.ui.component.relativeStampText

/** A real public comment paired with the public post it belongs to. */
private data class HyperOSCommentRow(
    val post: CommunityPost,
    val comment: PostComment,
)

/**
 * 澎湃 OS 社区内容。`discussion=true` 显示公开帖子，`false` 显示这些帖子的最新公开评论。
 * 点击任意帖子/评论都通过 [onOpenPost] 交给宿主打开原帖详情。
 *
 * 数据来自 UniCanta 社区公开帖子与评论（不是微信小程序评论数据）。`PlanRepository` 管卸载方案；
 * 社区帖子使用独立的 [PostStore]，故此处接收 PostStore。
 */
@Composable
internal fun HyperOSCommunity(
    store: PostStore,
    discussion: Boolean,
    onOpenPost: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
    heading: String = "UniCanta 社区",
    commentLabel: String = "公开评论 · 新评论",
) {
    var posts by remember(store) { mutableStateOf<List<CommunityPost>>(emptyList()) }
    var comments by remember(store) { mutableStateOf<List<HyperOSCommentRow>>(emptyList()) }
    var loading by remember(store) { mutableStateOf(true) }
    var error by remember(store) { mutableStateOf<String?>(null) }
    var refreshKey by remember(store) { mutableIntStateOf(0) }

    LaunchedEffect(store, discussion, refreshKey) {
        loading = true
        error = null
        val fetched = store.list(offset = 0, limit = 50)
        if (fetched == null) {
            posts = emptyList()
            comments = emptyList()
            error = store.reason ?: "公开社区内容暂时未能加载"
        } else {
            val topical = fetched.filter(::isHyperOSCommunityPost)
            posts = topical
            comments = if (discussion) {
                emptyList()
            } else {
                val rows = mutableListOf<HyperOSCommentRow>()
                // Each detail supplies the real public comments and the full post body. Keep
                // detail reads bounded so the newest-comments tab does not fan out over the feed.
                topical.take(20).forEach postLoop@{ listedPost ->
                    val thread = store.get(listedPost.id) ?: return@postLoop
                    if (!isHyperOSCommunityPost(thread.post)) return@postLoop
                    thread.comments.forEach { comment ->
                        rows += HyperOSCommentRow(thread.post, comment)
                    }
                }
                rows.sortedWith(
                    compareByDescending<HyperOSCommentRow> { it.comment.createdAt }
                        .thenByDescending { it.comment.id },
                ).take(50)
            }
        }
        loading = false
    }

    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surfaceVariant.copy(alpha = 0.32f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                }
            }
            Text(
                text = heading,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
            IconButton(onClick = { refreshKey++ }, enabled = !loading) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
        Text(
            text = if (discussion) "公开帖子 · 讨论" else commentLabel,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurfaceVariant,
        )

        when {
            loading -> Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator() }

            error != null -> EmptyHyperOSCommunity(message = error!!)

            discussion && posts.isEmpty() -> EmptyHyperOSCommunity("暂无小米、Redmi 或 HyperOS 主题帖子")

            !discussion && comments.isEmpty() -> EmptyHyperOSCommunity("暂无相关新评论")

            discussion -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(posts, key = { it.id }) { post ->
                    HyperOSPostCard(post = post, onClick = { onOpenPost(post.id) })
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(comments) { row ->
                    HyperOSCommentCard(row = row, onClick = { onOpenPost(row.post.id) })
                }
            }
        }
    }
}

@Composable
private fun HyperOSPostCard(post: CommunityPost, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            AuthorLine(name = post.author.ifBlank { "匿名用户" }, owner = post.authorId, createdAt = post.createdAt)
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
            Text(
                text = post.title.ifBlank { "帖子 #${post.id}" },
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = scheme.onSurface,
            )
            post.excerpt.takeIf(String::isNotBlank)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                    color = scheme.onSurfaceVariant,
                    maxLines = 5,
                )
            }
            RelatedInfoBar(post = post, prefix = "关联内容")
        }
    }
}

@Composable
private fun HyperOSCommentCard(row: HyperOSCommentRow, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            AuthorLine(
                name = row.comment.author.ifBlank { "匿名用户" },
                owner = row.comment.authorId,
                createdAt = row.comment.createdAt,
            )
            Text(
                text = row.comment.body,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = scheme.onSurface,
            )
            RelatedInfoBar(post = row.post, prefix = "关联帖子")
        }
    }
}

@Composable
private fun AuthorLine(name: String, owner: String, createdAt: String) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        PostAvatar(name = name, seed = owner.ifBlank { name }, size = 36.dp)
        Column(
            modifier = Modifier.weight(1f).padding(start = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp), color = scheme.onSurface)
            Text(
                relativeStampText(createdAt),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RelatedInfoBar(post: CommunityPost, prefix: String) {
    val scheme = MaterialTheme.colorScheme
    val modelTags = remember(post.id, post.tags) { post.tags.filter(::looksLikeXiaomiModelTag) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "$prefix · ${post.title.ifBlank { "帖子 #${post.id}" }}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = scheme.onSurfaceVariant,
                maxLines = 2,
            )
            if (modelTags.isNotEmpty()) {
                Text(
                    text = "关联机型 · ${modelTags.joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun EmptyHyperOSCommunity(message: String) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
    }
}

/** Only use model tags actually supplied with a post; never infer a device from prose. */
private fun looksLikeXiaomiModelTag(tag: String): Boolean {
    val value = tag.trim()
    if (value.isBlank()) return false
    val lower = value.lowercase()
    return listOf("redmi", "xiaomi", "poco", "小米", "红米").any { lower.contains(it) } ||
        Regex("^(?:k\\d{2,3}|note\\s?\\d+|mix|civi|pad|平板)(?:\\b|\\s|[-_]).*", RegexOption.IGNORE_CASE)
            .matches(value)
}

/** Search only real public post text and tags, keeping other community topics out of this feed. */
private fun isHyperOSCommunityPost(post: CommunityPost): Boolean {
    val searchable = buildString {
        append(post.title).append(' ')
        append(post.excerpt).append(' ')
        append(post.body).append(' ')
        append(post.tags.joinToString(" "))
    }.lowercase().replace(Regex("\\s+"), "")
    return listOf("hyperos", "澎湃", "xiaomi", "小米", "redmi", "红米", "miui")
        .any { searchable.contains(it) }
}
