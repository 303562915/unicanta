package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.bloat.BloatData
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.DeletionRecord
import io.github.samolego.canta.data.community.DeletionRecordResult
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.generated.resources.dr_from
import io.github.samolego.canta.generated.resources.dr_frozen
import io.github.samolego.canta.generated.resources.dr_no_sync
import io.github.samolego.canta.generated.resources.dr_synced
import io.github.samolego.canta.generated.resources.dr_title
import io.github.samolego.canta.generated.resources.dr_retry
import io.github.samolego.canta.generated.resources.dr_load_failed
import io.github.samolego.canta.generated.resources.dr_invalid_response
import io.github.samolego.canta.generated.resources.dr_uninstalled
import io.github.samolego.canta.generated.resources.dr_unlabelled
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res

@Serializable
private data class DeletionRecordSnapshot(
    val record: DeletionRecord? = null,
    val at: Long = 0L,
)

/**
 * 「卸载记录」详情：某人同步到云端的那份名单。样式照应用列表——每行图标 + 名称 + 包名，行尾只有
 * 一枚精简名单的级别徽标（推荐 / 进阶 / 专家 / 危险），点进去进那个包的应用详情页。
 */
@Composable
fun DeletionRecordScreen(
    repository: PlanRepository,
    owner: String,
    onNavigateBack: () -> Unit,
    /** 本机应用列表：按包名查图标和名称；本机没有的包就退成包名。 */
    apps: List<AppInfo> = emptyList(),
    /** 点一个包进它的应用详情页。 */
    onOpenApp: (String) -> Unit = {},
    /**
     * 包名 → 那一份精简名单数据（`BloatRepository.local()`）：行尾那枚级别徽标从它来。
     * 按**包名**查，所以本机没装的那些包（别人的记录）也有级别，不依赖本机安装。
     */
    loadBadges: suspend () -> Map<String, BloatData> = { emptyMap() },
    viewer: String = "",
) {
    val scheme = MaterialTheme.colorScheme
    val cacheKey = pageCacheOwner(viewer)?.takeIf { pageCacheOwner(owner) != null }
        ?.let { "screen:deletion_record:$owner:$it" }
    val cached = remember(cacheKey, owner) {
        cacheKey?.let { ScreenCache.get<DeletionRecordSnapshot>(it) }?.takeIf { pageSnapshotFresh(it.at) }
    }
    var result by remember(cacheKey, owner) {
        mutableStateOf<DeletionRecordResult>(
            cached?.record?.let { DeletionRecordResult.Found(it) } ?: DeletionRecordResult.Empty,
        )
    }
    var badges by remember { mutableStateOf<Map<String, BloatData>>(emptyMap()) }
    var loading by remember(cacheKey, owner) { mutableStateOf(cached == null) }
    var reloads by remember(cacheKey, owner) { mutableIntStateOf(0) }
    val networkFailure = stringResource(Res.string.dr_load_failed)
    val invalidResponse = stringResource(Res.string.dr_invalid_response)
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }

    LaunchedEffect(owner, viewer, reloads) {
        val useCache = reloads == 0 && cached != null
        loading = cached == null
        try {
            if (!useCache) {
                val fresh = try {
                    repository.deletionGetResult(owner)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    DeletionRecordResult.NetworkFailure
                }
                when (fresh) {
                    is DeletionRecordResult.Found -> {
                        result = fresh
                        cacheKey?.let {
                            if ((fresh.record.isPublic || viewer == owner) && fresh.record.owner == owner) {
                                ScreenCache.put(it, DeletionRecordSnapshot(fresh.record, currentTimeMillis()))
                            } else {
                                ScreenCache.removeWithPrefix("screen:deletion_record:$owner:")
                            }
                        }
                    }
                    DeletionRecordResult.Empty -> {
                        result = fresh
                        cacheKey?.let {
                            ScreenCache.put(it, DeletionRecordSnapshot(null, currentTimeMillis()))
                        }
                    }
                    else -> if (cached == null) result = fresh
                }
            }
            // 级别徽标放在名单后面读：名单决定这一页能不能画出来，徽标只是行尾那几个字。
            badges = try {
                loadBadges()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyMap()
            }
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = { ScreenTopBar(title = stringResource(Res.string.dr_title), onNavigateBack = onNavigateBack) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                result is DeletionRecordResult.Failed ||
                    result is DeletionRecordResult.NetworkFailure ||
                    result is DeletionRecordResult.InvalidResponse -> Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                    Text(
                        text = when (result) {
                            DeletionRecordResult.NetworkFailure -> networkFailure
                            DeletionRecordResult.InvalidResponse -> invalidResponse
                            is DeletionRecordResult.Failed -> invalidResponse
                            else -> ""
                        },
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = { reloads++ }) {
                        Text(stringResource(Res.string.dr_retry))
                    }
                }
                result is DeletionRecordResult.Empty -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(Res.string.dr_no_sync),
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                else -> {
                    val r = (result as DeletionRecordResult.Found).record
                    // 行尾那枚级别徽标：`BloatRepository.local()` 按包名给的（推荐 / 进阶 / 专家 /
                    // 危险），本机没装的包也查得到，所以别人的记录同样能标；本机列表里那份作为兜底。
                    val badgeOf = { pkg: String ->
                        badges[pkg]?.badgeInfo ?: byPackage[pkg]?.badgeInfo
                    }
                    val unlabelled = (r.uninstall + r.frozen).count { badgeOf(it) == null }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                    ) {
                        item {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Text(
                                    text = r.counts,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = stringResource(Res.string.dr_synced, r.updatedAt.take(10)),
                                    fontSize = 11.sp,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                                // 哪台手机同步上来的：写出来才知道这份名单是哪台机器的。
                                r.deviceLabel.takeIf { it.isNotBlank() }?.let { label ->
                                    Text(
                                        text = stringResource(Res.string.dr_from, label),
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                // 名单只覆盖常见的那批包：没进名单的包没有级别可标，这里说一句，
                                // 免得让人以为"没徽标 = 安全"。
                                if (unlabelled > 0) {
                                    Text(
                                        text = stringResource(Res.string.dr_unlabelled, unlabelled),
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                        if (r.uninstall.isNotEmpty()) {
                            item {
                                SectionHeader(stringResource(Res.string.dr_uninstalled, r.uninstall.size))
                            }
                            items(r.uninstall, key = { "u-$it" }) { pkg ->
                                DeletionPackageRow(
                                    app = byPackage[pkg],
                                    pkg = pkg,
                                    badge = badgeOf(pkg),
                                    onClick = { onOpenApp(pkg) },
                                )
                            }
                        }
                        if (r.frozen.isNotEmpty()) {
                            item {
                                SectionHeader(stringResource(Res.string.dr_frozen, r.frozen.size))
                            }
                            items(r.frozen, key = { "f-$it" }) { pkg ->
                                DeletionPackageRow(
                                    app = byPackage[pkg],
                                    pkg = pkg,
                                    badge = badgeOf(pkg),
                                    onClick = { onOpenApp(pkg) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun DeletionPackageRow(
    app: AppInfo?,
    pkg: String,
    /** 名单给这一档的徽标：`推荐 / 进阶 / 专家 / 危险`（见 [AppBadgeInfo]）。null = 没进名单。 */
    badge: AppBadgeInfo?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app != null) AppIconImage(app, size = 36.dp) else Spacer(Modifier.width(36.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app?.name ?: pkg,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurface,
            )
            Text(
                text = pkg,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant,
            )
        }
        // 行尾只有这一枚：精简名单的级别。系统 / 停用 / 安全规则那些不再画——这一页要的是
        // 「这个包该不该删」的一个答案，不是一排状态。
        badge?.let {
            Spacer(Modifier.width(8.dp))
            AppBadge(it)
        }
    }
}
