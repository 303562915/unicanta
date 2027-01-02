package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.ResearchInvitation
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_community_retry
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.generated.resources.research_invitation_ambassador_awarded
import io.github.samolego.canta.generated.resources.research_invitation_ambassador_rule
import io.github.samolego.canta.generated.resources.research_invitation_code_hint
import io.github.samolego.canta.generated.resources.research_invitation_code_label
import io.github.samolego.canta.generated.resources.research_invitation_copied
import io.github.samolego.canta.generated.resources.research_invitation_copy
import io.github.samolego.canta.generated.resources.research_invitation_count
import io.github.samolego.canta.generated.resources.research_invitation_description
import io.github.samolego.canta.generated.resources.research_invitation_failed
import io.github.samolego.canta.generated.resources.research_invitation_loading
import io.github.samolego.canta.generated.resources.research_invitation_my_code
import io.github.samolego.canta.generated.resources.research_invitation_no_code
import io.github.samolego.canta.generated.resources.research_invitation_progress
import io.github.samolego.canta.generated.resources.research_invitation_redeem
import io.github.samolego.canta.generated.resources.research_invitation_redeem_description
import io.github.samolego.canta.generated.resources.research_invitation_redeem_title
import io.github.samolego.canta.generated.resources.research_invitation_redeemed
import io.github.samolego.canta.generated.resources.research_invitation_reward_rule
import io.github.samolego.canta.generated.resources.research_invitation_success
import io.github.samolego.canta.generated.resources.research_invitation_title
import io.github.samolego.canta.generated.resources.research_invitation_unavailable
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ResearchInvitationScreen(
    data: ResearchInvitation?,
    loading: Boolean,
    error: Boolean,
    onRefresh: () -> Unit,
    onRedeem: suspend (String) -> Boolean,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var enteredCode by remember { mutableStateOf("") }
    var copied by remember(data?.code) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var redeemedHere by remember { mutableStateOf(false) }
    val redeemed = data?.redeemed == true || redeemedHere

    fun redeem() {
        val code = enteredCode.trim()
        if (busy || loading || data == null || redeemed || code.isEmpty()) return
        busy = true
        failed = false
        scope.launch {
            try {
                if (onRedeem(code)) {
                    enteredCode = ""
                    redeemedHere = true
                } else {
                    failed = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            ScreenTopBar(title = stringResource(Res.string.research_invitation_title), onNavigateBack = onBack)
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Surface(shape = RoundedCornerShape(24.dp), color = colors.primaryContainer) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                stringResource(Res.string.research_invitation_title),
                                style = typography.headlineSmall,
                                color = colors.onPrimaryContainer,
                            )
                            Text(
                                stringResource(Res.string.research_invitation_description),
                                style = typography.bodyMedium,
                                color = colors.onPrimaryContainer,
                            )
                            if (data != null) {
                                Text(
                                    stringResource(Res.string.research_invitation_reward_rule, data.rewardPoints),
                                    style = typography.bodyMedium,
                                    color = colors.onPrimaryContainer,
                                )
                                if (data.ambassadorThreshold > 0) {
                                    Text(
                                        stringResource(Res.string.research_invitation_ambassador_rule, data.ambassadorThreshold),
                                        style = typography.bodyMedium,
                                        color = colors.onPrimaryContainer,
                                    )
                                }
                            }
                            TextButton(onClick = onRefresh, enabled = !busy && !loading) {
                                Text(stringResource(Res.string.refresh), color = colors.onPrimaryContainer)
                            }
                        }
                    }
                }
                if (loading) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(stringResource(Res.string.research_invitation_loading), style = typography.bodySmall)
                        }
                    }
                }
                if (error || (data == null && !loading)) {
                    item {
                        Surface(shape = RoundedCornerShape(20.dp), color = colors.errorContainer) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(Res.string.research_invitation_unavailable), color = colors.onErrorContainer)
                                TextButton(onClick = onRefresh, enabled = !busy && !loading) {
                                    Text(stringResource(Res.string.app_community_retry))
                                }
                            }
                        }
                    }
                }
                if (data != null) {
                    item {
                        Surface(shape = RoundedCornerShape(24.dp), color = colors.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(stringResource(Res.string.research_invitation_my_code), style = typography.titleMedium)
                                val ownCode = data.code?.takeIf { it.isNotBlank() && data.canInvite }
                                if (ownCode != null) {
                                    SelectionContainer {
                                        Text(ownCode, style = typography.titleLarge, fontFamily = FontFamily.Monospace)
                                    }
                                    Button(
                                        onClick = { clipboard.setText(AnnotatedString(ownCode)); copied = true },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(if (copied) Res.string.research_invitation_copied else Res.string.research_invitation_copy))
                                    }
                                } else {
                                    Text(
                                        stringResource(Res.string.research_invitation_no_code),
                                        style = typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(data.inviteCount.toString(), style = typography.headlineMedium, color = colors.primary)
                                        Text(stringResource(Res.string.research_invitation_count), style = typography.bodySmall)
                                    }
                                    if (data.ambassadorThreshold > 0) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                "${data.inviteCount} / ${data.ambassadorThreshold}",
                                                style = typography.titleLarge,
                                                color = colors.primary,
                                            )
                                            Text(
                                                stringResource(
                                                    if (data.inviteCount >= data.ambassadorThreshold) Res.string.research_invitation_ambassador_awarded
                                                    else Res.string.research_invitation_progress,
                                                ),
                                                style = typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Surface(shape = RoundedCornerShape(24.dp), color = colors.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(Res.string.research_invitation_redeem_title), style = typography.titleMedium)
                            Text(
                                stringResource(Res.string.research_invitation_redeem_description),
                                style = typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                            if (redeemed) {
                                Text(
                                    stringResource(if (redeemedHere) Res.string.research_invitation_success else Res.string.research_invitation_redeemed),
                                    color = colors.primary,
                                    style = typography.bodyMedium,
                                )
                            } else {
                                OutlinedTextField(
                                    value = enteredCode,
                                    onValueChange = { enteredCode = it.take(64); failed = false },
                                    label = { Text(stringResource(Res.string.research_invitation_code_label)) },
                                    supportingText = { Text(stringResource(Res.string.research_invitation_code_hint)) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    enabled = !busy,
                                    isError = failed,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                                )
                            }
                            if (failed) {
                                Text(
                                    stringResource(Res.string.research_invitation_failed),
                                    color = colors.error,
                                    style = typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(
                onClick = ::redeem,
                enabled = data != null && !loading && !busy && !redeemed && enteredCode.trim().isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
            ) {
                Text(stringResource(if (redeemed) Res.string.research_invitation_redeemed else Res.string.research_invitation_redeem))
            }
        }
    }
}
