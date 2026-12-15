package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.samolego.canta.generated.resources.share_sent
import io.github.samolego.canta.generated.resources.share_send_failed
import io.github.samolego.canta.generated.resources.share_share_mine
import io.github.samolego.canta.generated.resources.share_title
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.fl.FlTopBar
import io.github.samolego.canta.ui.fl.FlText
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 「分享方案」这一页：别人把这台手机上留着用的软件列出来分享，看的人照着装、点一下推荐。
 *
 * 与「方案」那一页不是一回事：那边是**要卸掉什么**（`plans`），这边是**留着用什么**
 * （`shared_plans`）。底栏这一格是用户自己按出来的：他要的是一个"我能把自己的软件组合晒出去"
 * 的地方，不是一个卸载清单。
 *
 * 这一版是**骨架**：列表、分享（从本机已装应用里勾）、推荐，三件事都通了；评论、收藏、按机型
 * 过滤这些留给后面加。
 */
@Composable
fun SharePlansScreen(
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
) {
    val scope = rememberCoroutineScope()
    val txtSent = stringResource(Res.string.share_sent)
    val txtNeedApps = stringResource(Res.string.share_need_apps)
    val txtFailed = stringResource(Res.string.share_send_failed)

    var plans by remember { mutableStateOf<List<SharedPlan>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloads by remember { mutableIntStateOf(0) }
    var composerOpen by remember { mutableStateOf(false) }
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

    Scaffold(
        topBar = {
            FlTopBar(
                title = stringResource(Res.string.share_title),
                subtitle = if (plans.isEmpty()) null else stringResource(Res.string.share_apps_n, plans.size),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "share-hero") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(Res.string.share_hint),
                        style = FlText.footnote,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            sendError = null
                            composerOpen = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(Res.string.share_share_mine))
                    }
                }
            }

            if (loading && plans.isEmpty()) {
                item(key = "share-loading") {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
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
    }

    if (composerOpen) {
        ShareComposerDialog(
            sending = sending,
            error = sendError,
            model = model,
            rom = rom,
            onDismiss = { if (!sending) composerOpen = false },
            onSubmit = { title, summary, picked ->
                if (picked.isEmpty()) {
                    sendError = txtNeedApps
                    return@ShareComposerDialog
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
                        composerOpen = false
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
            val where = listOf(plan.author.ifBlank { stringResource(Res.string.share_sender_none) }, plan.model, plan.rom)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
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
 * 分享的表单：名字、一句话，加上从本机已装应用里勾一份清单。
 *
 * 清单是这一页的主体，所以它不是"再点一层"：搜索框 + 一列勾选框就在这张卡里，勾了几个一直写在
 * 按钮旁边。
 */
@Composable
private fun ShareComposerDialog(
    sending: Boolean,
    error: String?,
    model: String,
    rom: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, List<AppInfo>) -> Unit,
    loadApps: suspend () -> List<AppInfo>,
) {
    val scheme = MaterialTheme.colorScheme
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
        if (needle.isEmpty()) apps else apps.filter { it.name.contains(needle, true) || it.packageName.contains(needle, true) }
    }

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.share_share_mine),
        widthFraction = 0.94f,
        buttons = {
            TextButton(onClick = onDismiss, enabled = !sending) { Text(stringResource(Res.string.cancel)) }
            TextButton(
                onClick = { onSubmit(title.trim(), summary.trim(), apps.filter { it.packageName in picked }) },
                enabled = !sending && title.isNotBlank(),
            ) {
                Text(stringResource(Res.string.share_send))
            }
        },
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(40) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.share_field_title)) },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = summary,
            onValueChange = { summary = it.take(120) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.share_field_summary)) },
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.share_pick_apps),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(Res.string.share_picked_n, picked.size),
                style = FlText.footnote,
                color = scheme.primary,
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.share_pick_search)) },
        )
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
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
            Spacer(Modifier.height(6.dp))
            Text(
                text = listOf(model, rom).filter { it.isNotBlank() }.joinToString(" · "),
                style = FlText.footnote,
                color = scheme.outline,
            )
        }
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
        }
    }
}
