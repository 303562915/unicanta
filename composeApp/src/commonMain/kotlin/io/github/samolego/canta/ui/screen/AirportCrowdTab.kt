package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.recommend.AirportCatalog
import io.github.samolego.canta.data.recommend.AirportListCache
import io.github.samolego.canta.data.recommend.CatalogAirport
import io.github.samolego.canta.data.recommend.CrowdAirport
import io.github.samolego.canta.data.recommend.normalizeAirportName
import io.github.samolego.canta.ui.component.AppCardInset
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ac_already
import io.github.samolego.canta.generated.resources.ac_check_network
import io.github.samolego.canta.generated.resources.ac_details
import io.github.samolego.canta.generated.resources.ac_empty
import io.github.samolego.canta.generated.resources.ac_enter_group
import io.github.samolego.canta.generated.resources.ac_field_details
import io.github.samolego.canta.generated.resources.ac_field_name
import io.github.samolego.canta.generated.resources.ac_field_per
import io.github.samolego.canta.generated.resources.ac_field_seats
import io.github.samolego.canta.generated.resources.ac_field_total
import io.github.samolego.canta.generated.resources.ac_field_url
import io.github.samolego.canta.generated.resources.ac_group_after
import io.github.samolego.canta.generated.resources.ac_join
import io.github.samolego.canta.generated.resources.ac_joined
import io.github.samolego.canta.generated.resources.ac_joined_group
import io.github.samolego.canta.generated.resources.ac_list_failed
import io.github.samolego.canta.generated.resources.ac_mine
import io.github.samolego.canta.generated.resources.ac_no_group
import io.github.samolego.canta.generated.resources.ac_not_filled
import io.github.samolego.canta.generated.resources.ac_offline
import io.github.samolego.canta.generated.resources.ac_offline_pledge
import io.github.samolego.canta.generated.resources.ac_offline_publish
import io.github.samolego.canta.generated.resources.ac_per_person
import io.github.samolego.canta.generated.resources.ac_period
import io.github.samolego.canta.generated.resources.ac_period_half
import io.github.samolego.canta.generated.resources.ac_period_month
import io.github.samolego.canta.generated.resources.ac_period_once
import io.github.samolego.canta.generated.resources.ac_period_quarter
import io.github.samolego.canta.generated.resources.ac_period_year
import io.github.samolego.canta.generated.resources.ac_pledge
import io.github.samolego.canta.generated.resources.ac_pledge_failed
import io.github.samolego.canta.generated.resources.ac_pledged_of
import io.github.samolego.canta.generated.resources.ac_pledging
import io.github.samolego.canta.generated.resources.ac_publish_failed
import io.github.samolego.canta.generated.resources.ac_published
import io.github.samolego.canta.generated.resources.ac_seats
import io.github.samolego.canta.generated.resources.ac_select_airport
import io.github.samolego.canta.generated.resources.ac_seats_detail
import io.github.samolego.canta.generated.resources.ac_start
import io.github.samolego.canta.generated.resources.ac_start_sub
import io.github.samolego.canta.generated.resources.ac_starter
import io.github.samolego.canta.generated.resources.ac_submit
import io.github.samolego.canta.generated.resources.ac_submitting
import io.github.samolego.canta.generated.resources.ac_summary
import io.github.samolego.canta.generated.resources.ac_total
import io.github.samolego.canta.generated.resources.ac_untitled
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.ac_enter_failed
import kotlinx.coroutines.ensureActive
import org.jetbrains.compose.resources.stringResource

/**
 * 机场页第二格「众筹」：一群人合买同一家的订阅，凑够人数就开团。
 *
 * 三件事都在这边完成，不往任何外部站点导流：
 *
 *   * **发起**：名字、人均、周期、总价、目标人数、发车细节；发起时顺手建一个合买群；
 *   * **进群**：顶部一个「进群」直接进我们自己的群聊（`conversations`），以后认筹的人后端自动拉进来；
 *   * **认筹**：详情从底上弹出来（[ModalBottomSheet]），参数与细节都在那里，行里只留一行摘要。
 *
 * @param onOpenGroup 进群：交给调用方导航到群聊（`Screen.ChatGroup`）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AirportCrowdTab(
    repository: PlanRepository?,
    platform: CantaPlatform,
    author: String,
    authorId: String,
    /** 右下角那颗按钮：每加一次就把「发起众筹」的弹层打开（0 = 不动）。 */
    openComposerTick: Int = 0,
    modifier: Modifier = Modifier,
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    onOpenGroup: (Long) -> Unit = {},
    /**
     * 身份读出来了没有。首帧 `author` / `authorId` 还是空串（`DeviceIdentity` 是挂起读取），
     * 这时先别发请求：`who` 一变真值，这一趟就会被取消，而取消会被当成"没答上"
     * （见 `PlanRepository.call`），页面上就闪一句"没拉到"。false 时只是不发，就绪后自己会拉。
     */
    identityReady: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    // 下面这些提示在回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtOffline = stringResource(Res.string.ac_offline)
    val txtListFailed = stringResource(Res.string.ac_list_failed)
    val txtOfflinePledge = stringResource(Res.string.ac_offline_pledge)
    val txtPledgeFailed = stringResource(Res.string.ac_pledge_failed)
    val txtCheckNetwork = stringResource(Res.string.ac_check_network)
    val txtJoinedGroup = stringResource(Res.string.ac_joined_group)
    val txtJoined = stringResource(Res.string.ac_joined)
    val txtOfflinePublish = stringResource(Res.string.ac_offline_publish)
    val txtPublished = stringResource(Res.string.ac_published)
    val txtPublishFailed = stringResource(Res.string.ac_publish_failed)
    val txtEnterGroup = stringResource(Res.string.ac_enter_group)
    val txtJoin = stringResource(Res.string.ac_join)

    val who = remember(authorId, author) { authorId.ifEmpty { author } }

    var catalog by remember { mutableStateOf<List<CatalogAirport>>(emptyList()) }
    LaunchedEffect(repository) {
        catalog = runCatching { AirportCatalog.load().entries }.getOrDefault(emptyList())
    }
    val airportOptions = remember(catalog) {
        catalog.filter { it.name.isNotBlank() }
            .map { CrowdAirportOption(it.name, it.signupUrl, it.icon) }
            .sortedBy { it.name.lowercase() }
    }
    val iconByName = remember(catalog) {
        catalog.filter { it.name.isNotBlank() }
            .associate { normalizeAirportName(it.name) to it.icon }
    }

    var entries by remember(repository, who) {
        // 上一次那份（盘上的）先画上：切 tab、冷启动都不再是空一屏 + 转圈等网络。
        mutableStateOf(repository?.cachedCrowdAirports(who) ?: AirportListCache.readCrowd(who))
    }
    // 已经有列表可画就不挂整屏转圈，网络那一趟在后台补。
    var loading by remember(repository, who) { mutableStateOf(entries.isEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    /** 发起、认筹之后 +1：只有它变了才重新拉一遍。 */
    var reloadKey by remember { mutableIntStateOf(0) }
    /** 正在认筹的那一条：同一个 id 只发一趟，别的行照常可点。 */
    var pledgingId by remember { mutableStateOf(0L) }
    var composerOpen by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var composerError by remember { mutableStateOf<String?>(null) }
    /** 底部弹窗里正在看的那一条；null = 没开。 */
    var sheetEntry by remember(repository, who) { mutableStateOf<CrowdAirport?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    // 右下角那颗按钮按下来：把「发起众筹」的弹层打开（计数递增，不是开关）。
    LaunchedEffect(openComposerTick) {
        if (openComposerTick > 0) {
            composerError = null
            composerOpen = true
        }
    }

    LaunchedEffect(repository, who, reloadKey, identityReady) {
        val repo = repository
        if (repo == null) {
            loading = false
            error = txtOffline
            return@LaunchedEffect
        }
        // 身份还没读出来：这一趟先不发（见 `identityReady`）。它一变真值这个 effect 就会重启。
        if (!identityReady) return@LaunchedEffect
        if (entries.isEmpty()) loading = true
        // 同上：上一次的红字先收起来，别让它成了进页面看到的第一眼。
        error = null
        val fresh = repo.crowdAirports(who)
        ensureActive()
        if (fresh != null) {
            entries = fresh
            // 打开的详情也跟随管理员编辑；项目已归档则关闭弹层。
            sheetEntry = sheetEntry?.let { current -> fresh.firstOrNull { it.id == current.id } }
            error = null
        } else {
            error = repo.lastError ?: txtListFailed
        }
        loading = false
    }

    val enterFailed = stringResource(Res.string.ac_enter_failed)
    fun enterGroup(entry: CrowdAirport) {
        if (pledgingId != 0L || !identityReady) return
        pledgingId = entry.id
        scope.launch {
            try {
                val group = repository?.enterCrowdGroup(entry.id)
                ensureActive()
                if (group == null) {
                    platform.showMessage(if (repository == null) txtOffline else enterFailed)
                } else {
                    sheetEntry = null
                    onOpenGroup(group)
                }
            } finally {
                pledgingId = 0L
            }
        }
    }

    val pledge: (CrowdAirport) -> Unit = pledge@{ entry ->
        val repo = repository
        if (repo == null) {
            platform.showMessage(txtOfflinePledge)
            return@pledge
        }
        if (entry.pledged) {
            platform.showMessage(txtJoined.replace("%1\$s", entry.name))
            return@pledge
        }
        if (pledgingId != 0L || !entry.joinable) return@pledge
        pledgingId = entry.id
        scope.launch {
            val fresh = repo.pledgeCrowdAirport(entry.id, who)
            pledgingId = 0L
            if (fresh == null || !fresh.pledged) {
                platform.showMessage(txtPledgeFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
            } else {
                // 认筹即入群：后端把他拉进去了，这里顺手把详情里的群号也更新上。
                val updated = entry.copy(
                    joined = fresh.joined,
                    target = fresh.target,
                    status = fresh.status,
                    pledged = fresh.pledged,
                    groupId = fresh.groupId?.takeIf { it > 0L },
                )
                entries = entries.map { if (it.id == entry.id) updated else it }
                // 认筹成功后收起详情，回到列表，别让弹层挡住其它众筹。
                sheetEntry = null
                // 加入即入群：后端在认筹那一刻就把人加进群了，这里直接把人送进群，
                // 不用再回来点一次「进群」。
                val joinedGroupId = fresh.groupId?.takeIf { it > 0L }
                if (joinedGroupId != null) {
                    platform.showMessage(txtJoinedGroup.replace("%1\$s", entry.name))
                    onOpenGroup(joinedGroupId)
                } else {
                    platform.showMessage(txtJoined.replace("%1\$s", entry.name))
                }
                reloadKey++
            }
        }
    }

    when {
        loading -> Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            // 没有顶部提示了：状态就在每一行里，动作也在行里（加入 / 进群同一个位置）。
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                if (entries.isEmpty()) {
                    item(key = "crowd-empty") {
                        Text(
                            text = error ?: stringResource(Res.string.ac_empty),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                        )
                    }
                }

                items(entries, key = { "crowd-${it.id}" }) { entry ->
                    // 一个位置两种状态：还没认筹 → 「加入」；认过、群也有了 → 「进群」。
                    // 群在发起时就建好了、认筹即入群，所以这两个动作之间没有第三种状态。
                    val joinedGroup = entry.groupId
                    val action = when {
                        joinedGroup != null && (entry.mine || entry.pledged) -> txtEnterGroup
                        entry.pledged -> stringResource(Res.string.ac_already)
                        entry.joinable -> txtJoin
                        else -> null
                    }
                    CrowdRow(
                        entry = entry,
                        onClick = { sheetEntry = entry },
                        action = action,
                        busy = pledgingId == entry.id,
                        icon = iconByName[normalizeAirportName(entry.name)].orEmpty().takeIf { it.isNotBlank() },
                        onAction = {
                            when {
                                joinedGroup != null && (entry.mine || entry.pledged) -> enterGroup(entry)
                                entry.pledged -> platform.showMessage(txtJoined.replace("%1\$s", entry.name))
                                else -> pledge(entry)
                            }
                        },
                    )
                }
            }
        }
    }

    // 发车细节：从底下弹出来（不是中间那种弹窗），行里只留一行摘要。
    val shown = sheetEntry
    if (shown != null) {
        ModalBottomSheet(
            onDismissRequest = { sheetEntry = null },
            sheetState = sheetState,
        ) {
            CrowdDetailSheet(
                entry = shown,
                pledging = pledgingId == shown.id,
                onOpenGroup = { enterGroup(shown) },
                onPledge = { pledge(shown) },
            )
        }
    }

    if (composerOpen) {
        // 发起也是从底下弹（与详情、筛选同一套），不是中间那种弹窗。
        ModalBottomSheet(
            onDismissRequest = {
                if (!submitting) {
                    composerOpen = false
                    composerError = null
                }
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        ) {
            CrowdComposerSheet(
                airports = airportOptions,
                submitting = submitting,
                error = composerError,
                onDismiss = {
                    composerOpen = false
                    composerError = null
                },
                onSubmit = submit@{ name, url, share, period, total, target, details ->
                    val repo = repository
                    if (!setupGate.ready) {
                        composerError = setupGate.refusal
                        return@submit
                    }
                    if (repo == null) {
                        composerError = txtOfflinePublish
                        return@submit
                    }
                    scope.launch {
                        submitting = true
                        composerError = null
                        val id = repo.addCrowdAirport(
                            name = name,
                            url = url,
                            share = share,
                            summary = details.take(200),
                            target = target,
                            author = author,
                            authorId = who,
                            period = period,
                            total = total,
                            details = details,
                            makeGroup = true,
                        )
                        submitting = false
                        if (id != null) {
                            composerOpen = false
                            reloadKey++
                            platform.showMessage(txtPublished)
                        } else {
                            composerError = repo.lastError ?: txtPublishFailed
                        }
                    }
                },
            )
        }
    }
}

/** 列表最上面那一行入口：加号 + 标题 + 一句说明（与机场那一格的入口同一副样子）。 */
@Composable
private fun CrowdEntryRow(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+", color = scheme.onPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(Res.string.ac_start),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(Res.string.ac_start_sub),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 众筹列表的一行：名字、状态、金额与周期、人数进度，右侧一个图标打开发车细节。
 *
 * 行里不再塞认筹按钮：那个动作在详情里，先看清金额和细节再按，比在列表里误触要好。
 */
@Composable
private fun CrowdRow(
    entry: CrowdAirport,
    onClick: () -> Unit,
    /** 行里那颗动作按钮：`加入` / `进群`，null = 这一团既不归我、也不能加入。 */
    action: String? = null,
    busy: Boolean = false,
    icon: String? = null,
    onAction: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val funded = entry.status.equals("funded", ignoreCase = true)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 7.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppTile(
            mark = entry.tileMark,
            accent = scheme.primary,
            size = AirportTileSize,
            corner = 10.dp,
            icon = icon,
        )
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name.ifBlank { stringResource(Res.string.ac_untitled) },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = entry.statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (funded) scheme.onPrimaryContainer else scheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(if (funded) scheme.primaryContainer else scheme.secondaryContainer)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            // 金额 · 周期 · 人数：用户要的"周期金额都显示"就在这一行。
            Text(
                text = listOfNotNull(
                    entry.amountLine.ifBlank { null },
                    stringResource(Res.string.ac_pledged_of, entry.joined, entry.target.coerceAtLeast(1)),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.totalLine.isNotEmpty()) {
                Text(
                    text = entry.totalLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    maxLines = 1,
                )
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { entry.progress },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(percent = 50)),
                color = if (funded) scheme.primary else scheme.tertiary,
                trackColor = scheme.outlineVariant.copy(alpha = 0.35f),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (action != null) {
            Text(
                text = action,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (busy) scheme.onSurfaceVariant else scheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(scheme.primary.copy(alpha = 0.12f))
                    .clickable(enabled = !busy, role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        // 一个图标：点开就是发车细节（底部弹出）。
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            FlGlyphIcon(glyph = FlGlyphs.info, size = 17.dp, tint = scheme.primary)
        }
    }
}

/**
 * 发车细节（底部弹出）：金额、周期、总价、人数、发起人、说明、细节，以及「进群」「认筹」。
 *
 * 全部是本应用自己的数据：群在我们这边（`conversations`），不出现任何外部链接或邀请码。
 */
@Composable
private fun CrowdDetailSheet(
    entry: CrowdAirport,
    pledging: Boolean,
    onOpenGroup: (Long) -> Unit,
    onPledge: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val group = entry.groupId
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.name.ifBlank { stringResource(Res.string.ac_untitled) },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = entry.statusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(scheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }

        DetailLine(stringResource(Res.string.ac_per_person), entry.share.ifBlank { stringResource(Res.string.ac_not_filled) })
        DetailLine(stringResource(Res.string.ac_period), entry.periodLabel.ifBlank { stringResource(Res.string.ac_not_filled) })
        DetailLine(
            stringResource(Res.string.ac_total),
            entry.groupTotal?.let { "¥${it.toString().removeSuffix(".0")}" }
                ?: stringResource(Res.string.ac_not_filled),
        )
        DetailLine(
            stringResource(Res.string.ac_seats),
            stringResource(
                Res.string.ac_seats_detail,
                entry.joined,
                entry.target.coerceAtLeast(1),
                entry.progressLabel,
            ),
        )
        if (entry.author.isNotBlank()) DetailLine(stringResource(Res.string.ac_starter), entry.author)
        if (entry.summary.isNotBlank()) DetailLine(stringResource(Res.string.ac_summary), entry.summary)
        if (entry.details.isNotBlank()) DetailLine(stringResource(Res.string.ac_details), entry.details)

        Spacer(modifier = Modifier.height(2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 清数据后本机可能没有认筹标记，已成团仍允许向服务端核实资格。
            if (group != null && (entry.mine || entry.pledged || entry.isFunded)) {
                TextButton(enabled = !pledging, onClick = { onOpenGroup(group) }) { Text(stringResource(Res.string.ac_enter_group)) }
            } else {
                Text(
                    text = if (group == null) {
                stringResource(Res.string.ac_no_group)
            } else {
                stringResource(Res.string.ac_group_after, entry.target.coerceAtLeast(1))
            },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            when {
                entry.mine -> Text(
                    text = stringResource(Res.string.ac_mine),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                entry.pledged -> Text(
                    text = stringResource(Res.string.ac_already),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                entry.joinable -> Button(onClick = onPledge, enabled = !pledging) {
                    Text(stringResource(if (pledging) Res.string.ac_pledging else Res.string.ac_pledge))
                }
                else -> Text(
                    text = entry.statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
    }
}

/** 详情里的一行：左边名字，右边值（可换行）。 */
@Composable
private fun DetailLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 发起一团众筹：名字、官网、人均、周期、总价、目标人数、发车细节。
 *
 * 只收两样硬条件：名字不能空、目标人数在 1–999。其余能空——先有人认、再谈细节也是一种用法。
 */
/** 发起众筹时可选的一条已有条目：名字、注册链接、目录图标。 */
private data class CrowdAirportOption(val name: String, val url: String, val icon: String)

@Composable
private fun CrowdComposerSheet(
    airports: List<CrowdAirportOption>,
    submitting: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (name: String, url: String, share: String, period: String, total: Double?, target: Int, details: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var share by remember { mutableStateOf("") }
    var period by remember { mutableStateOf("month") }
    var totalText by remember { mutableStateOf("") }
    var targetText by remember { mutableStateOf("10") }
    var details by remember { mutableStateOf("") }
    var airportMenuOpen by remember { mutableStateOf(false) }

    // 直接铺在底部弹层里（外面那层 ModalBottomSheet 已经给了圆角与贴底），不再套中间弹窗。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = AppCardInset, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(Res.string.ac_start),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = name,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(Res.string.ac_field_name), style = MaterialTheme.typography.labelSmall) },
                placeholder = { Text(stringResource(Res.string.ac_select_airport), style = MaterialTheme.typography.bodySmall) },
                trailingIcon = {
                    IconButton(onClick = { airportMenuOpen = true }) {
                        Icon(Icons.Default.ArrowDropDown, contentDescription = stringResource(Res.string.ac_select_airport))
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
            // 盖一层透明点击区：readOnly 的输入框自己会吃掉点击，直接点只会聚焦不弹菜单。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(role = Role.Button) { airportMenuOpen = true },
            )
            GlassDropdownMenu(
                expanded = airportMenuOpen,
                onDismissRequest = { airportMenuOpen = false },
                modifier = Modifier.heightIn(max = 320.dp),
            ) {
                airports.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppTile(
                                    mark = option.name.trim().take(1).ifBlank { "?" },
                                    accent = MaterialTheme.colorScheme.primary,
                                    size = 24.dp,
                                    corner = 6.dp,
                                    icon = option.icon.takeIf { it.isNotBlank() },
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(option.name, style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        onClick = {
                            name = option.name
                            url = option.url
                            airportMenuOpen = false
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(Res.string.ac_field_url), style = MaterialTheme.typography.labelSmall) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = share,
                onValueChange = { share = it },
                label = { Text(stringResource(Res.string.ac_field_per), style = MaterialTheme.typography.labelSmall) },
                placeholder = { Text("18", style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = totalText,
                onValueChange = { totalText = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                label = { Text(stringResource(Res.string.ac_field_total), style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = targetText,
            onValueChange = { text -> targetText = text.filter { it.isDigit() }.take(3) },
            label = { Text(stringResource(Res.string.ac_field_seats), style = MaterialTheme.typography.labelSmall) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                "month" to stringResource(Res.string.ac_period_month),
                "quarter" to stringResource(Res.string.ac_period_quarter),
                "half" to stringResource(Res.string.ac_period_half),
                "year" to stringResource(Res.string.ac_period_year),
                "once" to stringResource(Res.string.ac_period_once),
            ).forEach { (value, text) ->
                PeriodChip(text = text, selected = period == value) { period = value }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = details,
            onValueChange = { details = it },
            label = {
                Text(
                    stringResource(Res.string.ac_field_details),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            minLines = 2,
            maxLines = 5,
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        // 按钮在底部：表单滚到哪儿都够得着。
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss, enabled = !submitting) { Text(stringResource(Res.string.cancel)) }
            Button(
                onClick = {
                    onSubmit(
                        name.trim(),
                        url.trim(),
                        share.trim(),
                        period,
                        totalText.trim().toDoubleOrNull(),
                        targetText.trim().toIntOrNull() ?: 10,
                        details.trim(),
                    )
                },
                enabled = !submitting && name.isNotBlank(),
            ) {
                Text(stringResource(if (submitting) Res.string.ac_submitting else Res.string.ac_submit))
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

/** 周期选择里的一个小胶囊。 */
@Composable
private fun PeriodChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
