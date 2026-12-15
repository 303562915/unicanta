package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.share_apps_n
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.generated.resources.share_field_summary
import io.github.samolego.canta.generated.resources.share_field_title
import io.github.samolego.canta.generated.resources.share_hint
import io.github.samolego.canta.generated.resources.share_load_error
import io.github.samolego.canta.generated.resources.share_need_apps
import io.github.samolego.canta.generated.resources.share_pick_apps
import io.github.samolego.canta.generated.resources.share_pick_search
import io.github.samolego.canta.generated.resources.share_picked_n
import io.github.samolego.canta.generated.resources.share_recommend
import io.github.samolego.canta.generated.resources.share_recommended_n
import io.github.samolego.canta.generated.resources.share_send
import io.github.samolego.canta.generated.resources.share_sender_none
import io.github.samolego.canta.generated.resources.share_send_failed
import io.github.samolego.canta.generated.resources.share_sent
import io.github.samolego.canta.generated.resources.share_share_mine
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.fl.FlText
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 推荐页的第三格：**分享方案**——别人把这台手机留着用的软件列出来，看的人照着装、点一下推荐。
 *
 * 为什么在这条底栏上而不是主底栏：这一格和「目录」「投票」读的是同一件事——哪些应用值得装。
 * 目录是"值得装什么"，投票是"还有谁想加"，分享是"别人一整套是怎么配的"。放到主底栏会变成
 * 一个和推荐页平行的独立页，三件事被拆到两个地方。
 *
 * 与「方案」那一页不是一回事：那边是**要卸掉什么**（`plans`），这边是**留着用什么**
 * （`shared_plans`，见 `20261215160000_shared_plans.sql`）。
 */
@Composable
fun SharePlanSection(
    store: SharedPlanStore,
    platform: CantaPlatform,
    /** 这台手机的显示名（分享时记在作者那一栏）。 */
    author: String,
    /** 这台手机的身份号：「我投过没有」按它算。 */
    authorId: String,
    /** 机型与 ROM：分享时一起写进去，读的人好判断能不能照抄。 */
    model: String = "",
    rom: String = "",
    /** 本机已装应用：分享时从这里挑。 */
    loadApps: suspend () -> List<AppInfo>,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val txtSent = stringResource(Res.string.share_sent)
    val txtNeedApps = stringResource(Res.string.share_need_apps)
    val txtFailed = stringResource(Res.string.share_send_failed)

    var plans by remember { mutableStateOf<List<SharedPlan>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloads by remember { mutableIntStateOf(0) }
    var sheetOpen by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var votingId by remember { mutableStateOf(0L) }

    val voter = authorId.ifEmpty { author }

    LaunchedEffect(reloads, voter) {
        loading = true
        val fresh = store.list(voter)
        if (fresh != null) {
            plans = fresh
            loadError = null
        } else {
            loadError = store.lastError
        }
        loading = false
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "share-entry") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(Res.string.share_hint),
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 与投票那一格的「+ 推荐应用」同一个形态：一行入口，点开是从下面滑上来的表单。
                ShareEntryRow(
                    label = stringResource(Res.string.share_share_mine),
                    onClick = {
                        sendError = null
                        sheetOpen = true
                    },
                )
            }
        }

        if (loading && plans.isEmpty()) {
            item(key = "share-loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
        }

        val error = loadError
        if (error != null && plans.isEmpty()) {
            item(key = "share-error") {
                Text(
                    text = stringResource(Res.string.share_load_error, error),
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        if (!loading && plans.isEmpty() && error == null) {
            item(key = "share-empty") {
                Text(
                    text = stringResource(Res.string.share_empty),
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(plans, key = { "share-${it.id}" }) { plan ->
            SharedPlanCard(
                plan = plan,
                voting = votingId == plan.id,
                canVote = voter.isNotEmpty(),
                onVote = {
                    if (votingId == 0L) {
                        votingId = plan.id
                        scope.launch {
                            val fresh = store.vote(plan.id, voter)
                            votingId = 0L
                            if (fresh == null) {
                                platform.showMessage(txtFailed.replace("%1\$s", store.lastError ?: ""))
                            } else {
                                reloads++
                            }
                        }
                    }
                },
            )
        }
    }

    if (sheetOpen) {
        SharePlanSheet(
            sending = sending,
            error = sendError,
            model = model,
            rom = rom,
            onDismiss = { if (!sending) sheetOpen = false },
            onSubmit = { title, summary, picked ->
                if (picked.isEmpty()) {
                    sendError = txtNeedApps
                    return@SharePlanSheet
                }
                scope.launch {
                    sending = true
                    sendError = null
                    val id = store.add(
                        title = title,
                        summary = summary,
                        apps = picked,
                        author = author,
                        authorId = authorId,
                        model = model,
                        rom = rom,
                    )
                    sending = false
                    if (id != null) {
                        sheetOpen = false
                        reloads++
                        platform.showMessage(txtSent)
                    } else {
                        sendError = txtFailed.replace("%1\$s", store.lastError ?: "")
                    }
                }
            },
            loadApps = loadApps,
        )
    }
}

/** 「分享我的方案」那一行入口：一个加号 + 两行说明，与投票那一格的入口同一个样子。 */
@Composable
private fun ShareEntryRow(label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .clickable(onClick = onClick)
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
        Spacer(Modifier.padding(start = 10.dp))
        Text(text = label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

/** 一张分享卡：标题、作者与机型、一句话、清单摘要，右下角一颗「推荐」。 */
@Composable
private fun SharedPlanCard(
    plan: SharedPlan,
    voting: Boolean,
    canVote: Boolean,
    onVote: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(Res.string.share_apps_n, plan.appCount),
                    style = FlText.footnote,
                    color = scheme.primary,
                )
            }
            val where = listOf(
                plan.author.ifBlank { stringResource(Res.string.share_sender_none) },
                plan.model,
                plan.rom,
            ).filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                text = where + if (plan.createdAt.isBlank()) "" else " · " + shortStamp(plan.createdAt),
                style = FlText.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (plan.summary.isNotBlank()) {
                Text(
                    text = plan.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurface,
                )
            }
            Text(
                text = plan.apps.joinToString("、") { it.label },
                style = FlText.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.share_recommended_n, plan.recommends),
                    style = FlText.footnote,
                    color = if (plan.mine) scheme.primary else scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (voting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    // 投过之后按钮就灰着不动：一台机器对一份清单只算一票，再点也不会有第二票。
                    TextButton(onClick = onVote, enabled = canVote && !plan.mine) {
                        Text(stringResource(Res.string.share_recommend))
                    }
                }
            }
        }
    }
}

/**
 * 分享表单：**从下面滑上来**（同页其它表单也是这么开的），名字 + 一句话 + 从本机已装应用里勾清单。
 *
 * 清单是这一页的主体，所以它不是"再点一层"：搜索框 + 一列勾选框就在这张表里，勾了几个一直写在
 * 提交键旁边。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharePlanSheet(
    sending: Boolean,
    error: String?,
    model: String,
    rom: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, List<AppInfo>) -> Unit,
    loadApps: suspend () -> List<AppInfo>,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        apps = runCatching { loadApps() }
            .getOrDefault(emptyList())
            .filter { !it.isUninstalled }
            .sortedBy { it.name.lowercase() }
        loading = false
    }

    val shown = remember(apps, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            apps
        } else {
            apps.filter { it.name.contains(needle, true) || it.packageName.contains(needle, true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.share_share_mine),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(40) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(Res.string.share_field_title)) },
            )
            OutlinedTextField(
                value = summary,
                onValueChange = { summary = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(Res.string.share_field_summary)) },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.share_pick_apps),
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(Res.string.share_picked_n, picked.size),
                    style = FlText.footnote,
                    color = scheme.primary,
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(Res.string.share_pick_search)) },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainer)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (loading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else {
                    shown.forEachIndexed { index, app ->
                        if (index > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    picked = if (app.packageName in picked) {
                                        picked - app.packageName
                                    } else {
                                        picked + app.packageName
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = app.packageName in picked,
                                onCheckedChange = { on ->
                                    picked = if (on) picked + app.packageName else picked - app.packageName
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.packageName,
                                    fontSize = 10.sp,
                                    color = scheme.outline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (model.isNotBlank() || rom.isNotBlank()) {
                Text(
                    text = listOf(model, rom).filter { it.isNotBlank() }.joinToString(" · "),
                    style = FlText.footnote,
                    color = scheme.outline,
                )
            }
            if (error != null) {
                Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss, enabled = !sending, modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.cancel))
                }
                Button(
                    onClick = { onSubmit(title.trim(), summary.trim(), apps.filter { it.packageName in picked }) },
                    enabled = !sending && title.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(Res.string.share_send))
                }
            }
        }
    }
}
