package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.community.AmbassadorClaim
import io.github.samolego.canta.data.community.AmbassadorEntry
import io.github.samolego.canta.data.community.AmbassadorOverview
import io.github.samolego.canta.data.community.AmbassadorRule
import io.github.samolego.canta.data.community.PromotionAmbassadorStore
import io.github.samolego.canta.data.community.AMBASSADOR_PLATFORMS
import io.github.samolego.canta.data.community.ambassadorCount
import io.github.samolego.canta.data.community.validAmbassadorPostUrl
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.bug_feedback_rate_limited
import io.github.samolego.canta.generated.resources.ts_ambassador_approved
import io.github.samolego.canta.generated.resources.ts_ambassador_backend_missing
import io.github.samolego.canta.generated.resources.ts_ambassador_apply
import io.github.samolego.canta.generated.resources.ts_ambassador_bilibili
import io.github.samolego.canta.generated.resources.ts_ambassador_coolapk
import io.github.samolego.canta.generated.resources.ts_ambassador_empty
import io.github.samolego.canta.generated.resources.ts_ambassador_evidence_ready
import io.github.samolego.canta.generated.resources.ts_ambassador_failed
import io.github.samolego.canta.generated.resources.ts_ambassador_favorites
import io.github.samolego.canta.generated.resources.ts_ambassador_likes
import io.github.samolego.canta.generated.resources.ts_ambassador_loading
import io.github.samolego.canta.generated.resources.ts_ambassador_my_applications
import io.github.samolego.canta.generated.resources.ts_ambassador_my_rank
import io.github.samolego.canta.generated.resources.ts_ambassador_no_evidence
import io.github.samolego.canta.generated.resources.ts_ambassador_note
import io.github.samolego.canta.generated.resources.ts_ambassador_not_ranked
import io.github.samolego.canta.generated.resources.pi_close
import io.github.samolego.canta.generated.resources.ts_ambassador_pending
import io.github.samolego.canta.generated.resources.ts_ambassador_pick_evidence
import io.github.samolego.canta.generated.resources.ts_ambassador_platform
import io.github.samolego.canta.generated.resources.ts_ambassador_post_url
import io.github.samolego.canta.generated.resources.ts_ambassador_rank
import io.github.samolego.canta.generated.resources.ts_ambassador_recent
import io.github.samolego.canta.generated.resources.ts_ambassador_rejected
import io.github.samolego.canta.generated.resources.ts_ambassador_rule_any
import io.github.samolego.canta.generated.resources.ts_ambassador_rule_favorites
import io.github.samolego.canta.generated.resources.ts_ambassador_rule_likes
import io.github.samolego.canta.generated.resources.ts_ambassador_rule_views
import io.github.samolego.canta.generated.resources.ts_ambassador_rules
import io.github.samolego.canta.generated.resources.ts_ambassador_sign_in
import io.github.samolego.canta.generated.resources.ts_ambassador_submit
import io.github.samolego.canta.generated.resources.ts_ambassador_submit_failed
import io.github.samolego.canta.generated.resources.ts_ambassador_submitting
import io.github.samolego.canta.generated.resources.ts_ambassador_subtitle
import io.github.samolego.canta.generated.resources.ts_ambassador_tab_rank
import io.github.samolego.canta.generated.resources.ts_ambassador_title
import io.github.samolego.canta.generated.resources.ts_ambassador_views
import io.github.samolego.canta.generated.resources.ts_ambassador_douyin
import io.github.samolego.canta.generated.resources.ts_ambassador_other
import io.github.samolego.canta.generated.resources.ts_ambassador_level_title
import io.github.samolego.canta.generated.resources.ts_ambassador_level
import io.github.samolego.canta.generated.resources.ts_ambassador_rules_unavailable
import io.github.samolego.canta.generated.resources.ts_ambassador_invalid_url
import io.github.samolego.canta.generated.resources.ts_ambassador_invalid_counts
import io.github.samolego.canta.generated.resources.ts_ambassador_invalid_evidence
import io.github.samolego.canta.generated.resources.ts_ambassador_preparing_evidence
import io.github.samolego.canta.generated.resources.ts_ambassador_upload_failed
import io.github.samolego.canta.generated.resources.ts_ambassador_already_pending
import io.github.samolego.canta.generated.resources.ts_ambassador_threshold_not_met
import io.github.samolego.canta.generated.resources.ts_ambassador_banned
import io.github.samolego.canta.generated.resources.ts_ambassador_service_unavailable
import io.github.samolego.canta.generated.resources.ts_ambassador_network_error
import io.github.samolego.canta.generated.resources.ts_ambassador_submitted
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.ui.component.personAvatarUrl
import io.github.samolego.canta.ui.component.UserAvatar
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PromotionAmbassadorTab(
    overview: AmbassadorOverview?,
    loading: Boolean,
    failed: Boolean,
    functionMissing: Boolean,
    hasIdentity: Boolean,
    canSubmit: Boolean,
    onRules: () -> Unit,
    onLevel: (Int) -> Unit,
    onSubmit: () -> Unit,
    onRefresh: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenPost: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("hero") {
            Column(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.68f)).padding(16.dp),
            ) {
                Text(stringResource(Res.string.ts_ambassador_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(Res.string.ts_ambassador_subtitle), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRules) { Text(stringResource(Res.string.ts_ambassador_rules)) }
                    if (hasIdentity && canSubmit) Button(onClick = onSubmit) { Text(stringResource(Res.string.ts_ambassador_apply)) }
                }
                TextButton(onClick = onRefresh, enabled = !loading) { Text(stringResource(Res.string.refresh)) }
                if (!hasIdentity) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(Res.string.ts_ambassador_sign_in), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        if (overview?.me != null) {
            item("my-rank") { AmbassadorEntryCard(overview.me, true, onClick = { onOpenProfile(overview.me.owner) }) }
        } else if (!loading && overview != null && hasIdentity) {
            item("my-rank-empty") {
                Text(
                    stringResource(Res.string.ts_ambassador_my_rank) + " · " + stringResource(Res.string.ts_ambassador_not_ranked),
                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerLow).padding(12.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (loading) item("loading") { AmbassadorState(stringResource(Res.string.ts_ambassador_loading), false) }
        if (failed) {
            item("failed") {
                val message = if (functionMissing) stringResource(Res.string.ts_ambassador_backend_missing) else stringResource(Res.string.ts_ambassador_failed)
                AmbassadorState(message, !functionMissing)
            }
        }
        if (overview != null) {
            item("leaderboard-title") { AmbassadorSectionTitle(stringResource(Res.string.ts_ambassador_tab_rank)) }
            if (overview.leaderboard.isEmpty()) item("empty") { AmbassadorState(stringResource(Res.string.ts_ambassador_empty), false) }
            items(overview.leaderboard.filterNot { it.owner == overview.me?.owner }, key = { it.owner }) { row ->
                AmbassadorEntryCard(row, false, onClick = { onOpenProfile(row.owner) })
            }
            item("recent-title") { AmbassadorSectionTitle(stringResource(Res.string.ts_ambassador_recent)) }
            if (overview.recent_grants.isEmpty()) item("recent-empty") { AmbassadorState(stringResource(Res.string.ts_ambassador_empty), false) }
            items(overview.recent_grants.take(12), key = { "grant-${it.claim_id}" }) { row ->
                AmbassadorRecentGrantRow(row, onClick = { onOpenProfile(row.owner) })
            }
            if (hasIdentity) {
                item("my-applications-title") { AmbassadorSectionTitle(stringResource(Res.string.ts_ambassador_my_applications)) }
                if (overview.items.isEmpty()) item("applications-empty") { AmbassadorState(stringResource(Res.string.ts_ambassador_empty), false) }
                items(overview.items, key = { "claim-${it.id}" }) { claim -> AmbassadorClaimRow(claim, onOpenPost) }
            }
        }
        listOf(1, 2, 3).forEach { level ->
            item("level-$level") {
                AmbassadorLevelCard(level, overview?.rules.orEmpty(), onClick = { onLevel(level) })
            }
        }
    }
}

@Composable
private fun AmbassadorRecentGrantRow(entry: AmbassadorEntry, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(name = entry.name, url = personAvatarUrl(entry.owner), size = 36.dp, background = scheme.tertiary, letterColor = scheme.onTertiary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name.ifBlank { entry.owner }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(Res.string.ts_ambassador_level_title, entry.level), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        Text(entry.granted_at.take(10), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun AmbassadorClaimRow(claim: AmbassadorClaim, onOpenPost: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val status = when (claim.status) {
        "approved" -> stringResource(Res.string.ts_ambassador_approved, claim.reviewed_level ?: claim.requested_level)
        "rejected" -> stringResource(Res.string.ts_ambassador_rejected)
        else -> stringResource(Res.string.ts_ambassador_pending)
    }
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(status, style = MaterialTheme.typography.labelMedium, color = if (claim.status == "approved") scheme.primary else scheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        Text(claim.post_url, modifier = Modifier.clickable(enabled = validAmbassadorPostUrl(claim.post_url)) { onOpenPost(claim.post_url) }, style = MaterialTheme.typography.bodySmall, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${stringResource(Res.string.ts_ambassador_views)} ${claim.views} · ${stringResource(Res.string.ts_ambassador_favorites)} ${claim.favorites} · ${stringResource(Res.string.ts_ambassador_likes)} ${claim.likes}",
            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
        )
        if (claim.review_note.isNotBlank()) Text(claim.review_note, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun AmbassadorSectionTitle(title: String) {
    Text(title, modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun AmbassadorState(text: String, error: Boolean) {
    Text(
        text, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(14.dp),
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun AmbassadorEntryCard(entry: AmbassadorEntry, mine: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (mine) scheme.secondaryContainer.copy(alpha = 0.66f) else scheme.surfaceContainerLow)
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(entry.rank.toString(), modifier = Modifier.width(30.dp), color = scheme.primary, fontWeight = FontWeight.Bold)
        UserAvatar(
            name = entry.name,
            url = personAvatarUrl(entry.owner),
            size = 38.dp,
            background = scheme.tertiary,
            letterColor = scheme.onTertiary,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name.ifBlank { entry.owner }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(Res.string.ts_ambassador_rank, entry.rank, entry.level), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        Text("L${entry.level}", color = scheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AmbassadorLevelCard(level: Int, rules: Map<String, List<AmbassadorRule>>, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("L$level", style = MaterialTheme.typography.titleMedium, color = scheme.primary, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            AMBASSADOR_PLATFORMS.forEach { name ->
                val rule = rules[name]?.firstOrNull { it.level == level }
                val threshold = if (rule == null) stringResource(Res.string.ts_ambassador_rules_unavailable)
                    else ">${rule.views} ${stringResource(Res.string.ts_ambassador_rule_views)}"
                Text("${ambassadorPlatformLabel(name)} · $threshold", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun ambassadorPlatformLabel(platform: String): String = stringResource(
    when (platform) {
        "coolapk" -> Res.string.ts_ambassador_coolapk
        "bilibili" -> Res.string.ts_ambassador_bilibili
        "douyin" -> Res.string.ts_ambassador_douyin
        else -> Res.string.ts_ambassador_other
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AmbassadorRulesSheet(rules: Map<String, List<AmbassadorRule>>, onDismiss: () -> Unit) {
    AmbassadorSheet(onDismiss) {
        Text(stringResource(Res.string.ts_ambassador_rules), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.ts_ambassador_rule_any), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AMBASSADOR_PLATFORMS.forEach { platform ->
            Text(ambassadorPlatformLabel(platform), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            AmbassadorRuleTable(rules[platform].orEmpty())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AmbassadorLevelSheet(level: Int, rules: Map<String, List<AmbassadorRule>>, onDismiss: () -> Unit) {
    AmbassadorSheet(onDismiss) {
        Text(stringResource(Res.string.ts_ambassador_level_title, level), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.ts_ambassador_rule_any), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AMBASSADOR_PLATFORMS.forEach { platform ->
            Text(ambassadorPlatformLabel(platform), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            AmbassadorRuleTable(rules[platform].orEmpty().filter { it.level == level })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmbassadorSheet(onDismiss: () -> Unit, busy: Boolean = false, content: @Composable () -> Unit) {
    val currentBusy by rememberUpdatedState(busy)
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !currentBusy }),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 700.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
            TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.align(Alignment.End)) { Text(stringResource(Res.string.pi_close)) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AmbassadorRuleTable(rows: List<AmbassadorRule>) {
    val scheme = MaterialTheme.colorScheme
    if (rows.isEmpty()) {
        Text(stringResource(Res.string.ts_ambassador_rules_unavailable), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        return
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerLow).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(Res.string.ts_ambassador_level), modifier = Modifier.weight(0.55f), style = MaterialTheme.typography.labelSmall, color = scheme.primary)
            Text(stringResource(Res.string.ts_ambassador_rule_views), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = scheme.primary)
            Text(stringResource(Res.string.ts_ambassador_rule_favorites), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = scheme.primary)
            Text(stringResource(Res.string.ts_ambassador_rule_likes), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = scheme.primary)
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("L${row.level}", modifier = Modifier.weight(0.55f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                Text(">${row.views}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                Text(">${row.favorites}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                Text(">${row.likes}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AmbassadorSubmitSheet(
    store: PromotionAmbassadorStore,
    platform: CantaPlatform,
    onDismiss: () -> Unit,
    onSubmitted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selectedPlatform by remember { mutableStateOf("coolapk") }
    var menuOpen by remember { mutableStateOf(false) }
    var postUrl by remember { mutableStateOf("") }
    var views by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf("") }
    var likes by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var evidence by remember { mutableStateOf<ByteArray?>(null) }
    var evidenceBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember { mutableStateOf(false) }
    var preparingEvidence by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val noEvidenceText = stringResource(Res.string.ts_ambassador_no_evidence)
    val invalidText = stringResource(Res.string.ts_ambassador_submit_failed)
    val invalidUrlText = stringResource(Res.string.ts_ambassador_invalid_url)
    val invalidCountsText = stringResource(Res.string.ts_ambassador_invalid_counts)
    val invalidEvidenceText = stringResource(Res.string.ts_ambassador_invalid_evidence)
    val submittedText = stringResource(Res.string.ts_ambassador_submitted)
    val submissionErrors = mapOf(
        "invalid_material" to invalidUrlText,
        "invalid_counts" to invalidCountsText,
        "invalid_evidence" to invalidEvidenceText,
        "identity_required" to stringResource(Res.string.ts_ambassador_sign_in),
        "already_pending" to stringResource(Res.string.ts_ambassador_already_pending),
        "threshold_not_met" to stringResource(Res.string.ts_ambassador_threshold_not_met),
        "evidence_upload_failed" to stringResource(Res.string.ts_ambassador_upload_failed),
        "banned" to stringResource(Res.string.ts_ambassador_banned),
        "rate_limited" to stringResource(Res.string.bug_feedback_rate_limited),
        "service_unavailable" to stringResource(Res.string.ts_ambassador_service_unavailable),
        "data_unavailable" to stringResource(Res.string.ts_ambassador_service_unavailable),
        "network_error" to stringResource(Res.string.ts_ambassador_network_error),
    )
    val busy = loading || preparingEvidence
    AmbassadorSheet(onDismiss, busy = busy) {
        Text(stringResource(Res.string.ts_ambassador_apply), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Box {
            OutlinedButton(onClick = { menuOpen = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("${stringResource(Res.string.ts_ambassador_platform)} · ${ambassadorPlatformLabel(selectedPlatform)}")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                AMBASSADOR_PLATFORMS.forEach { key ->
                    DropdownMenuItem(text = { Text(ambassadorPlatformLabel(key)) }, enabled = !busy, onClick = { selectedPlatform = key; menuOpen = false })
                }
            }
        }
        OutlinedTextField(postUrl, { postUrl = it.take(500) }, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), label = { Text(stringResource(Res.string.ts_ambassador_post_url)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(views, { if (it.length <= 10 && it.all { c -> c in '0'..'9' }) views = it }, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(Res.string.ts_ambassador_views)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(favorites, { if (it.length <= 10 && it.all { c -> c in '0'..'9' }) favorites = it }, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(Res.string.ts_ambassador_favorites)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(likes, { if (it.length <= 10 && it.all { c -> c in '0'..'9' }) likes = it }, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(Res.string.ts_ambassador_likes)) }, singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(note, { note = it.take(500) }, enabled = !busy, label = { Text(stringResource(Res.string.ts_ambassador_note)) }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
        OutlinedButton(
            onClick = {
                preparingEvidence = true
                error = ""
                scope.launch {
                    try {
                        val bytes = platform.pickImage() ?: return@launch
                        val ready = withContext(Dispatchers.Default) {
                            if (bytes.size <= ImageBed.MAX_BYTES && ImageBed.isWebReadable(bytes)) bytes
                            else platform.compressImage(bytes, ImageBed.MAX_BYTES)
                        }
                        if (ready == null || ready.isEmpty() || ready.size > ImageBed.MAX_BYTES || !ImageBed.isWebReadable(ready)) {
                            error = invalidEvidenceText
                            return@launch
                        }
                        val bitmap = withContext(Dispatchers.Default) { ready.decodeToImageBitmap() }
                        evidence = ready
                        evidenceBitmap = bitmap
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = invalidEvidenceText
                    } finally {
                        preparingEvidence = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        ) {
            Text(stringResource(when {
                preparingEvidence -> Res.string.ts_ambassador_preparing_evidence
                evidence == null -> Res.string.ts_ambassador_pick_evidence
                else -> Res.string.ts_ambassador_evidence_ready
            }))
        }
        evidenceBitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(12.dp))) }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        Button(
            onClick = {
                val image = evidence ?: run { error = noEvidenceText; return@Button }
                val parsedViews = ambassadorCount(views)
                val parsedFavorites = ambassadorCount(favorites)
                val parsedLikes = ambassadorCount(likes)
                if (parsedViews == null || parsedFavorites == null || parsedLikes == null) { error = invalidCountsText; return@Button }
                val submittedPlatform = selectedPlatform
                val submittedUrl = postUrl.trim()
                val submittedNote = note.trim()
                if (!validAmbassadorPostUrl(submittedUrl)) { error = invalidUrlText; return@Button }
                loading = true
                error = ""
                scope.launch {
                    try {
                        if (store.submit(submittedPlatform, submittedUrl, image, parsedViews, parsedFavorites, parsedLikes, submittedNote)) {
                            platform.showMessage(submittedText)
                            onSubmitted()
                        } else {
                            error = submissionErrors[store.lastError] ?: invalidText
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = invalidText
                    } finally { loading = false }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(if (loading) Res.string.ts_ambassador_submitting else Res.string.ts_ambassador_submit)) }
    }
}
