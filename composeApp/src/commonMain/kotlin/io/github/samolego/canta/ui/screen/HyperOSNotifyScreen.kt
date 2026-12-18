package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.HYPEROS_SUBSCRIPTION_KEY
import io.github.samolego.canta.data.community.HyperOSCatalogStore
import io.github.samolego.canta.data.community.HyperOSEmailSubscription
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch

/**
 * 邮箱绑定页（从「我的」页的「澎湃更新提醒」进入；点机型详情的「关注」时若还没绑邮箱也会跳到这里）。
 * 邮箱和关注机型保存在本机并提交给 Worker，Worker 在监控到关注的机型有新版本时发邮件。
 */
@Composable
fun HyperOSNotifyScreen(
    store: HyperOSCatalogStore,
    onNavigateBack: () -> Unit,
) {
    var subscription by remember {
        mutableStateOf(ScreenCache.get<HyperOSEmailSubscription>(HYPEROS_SUBSCRIPTION_KEY) ?: HyperOSEmailSubscription())
    }
    var emailDraft by remember { mutableStateOf(subscription.email) }
    var status by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun persist(updated: HyperOSEmailSubscription) {
        subscription = updated
        ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, updated)
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = "邮箱更新提醒",
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("绑定邮箱", style = MaterialTheme.typography.titleLarge)
            Text(
                "绑定邮箱后，你关注的机型有新版本时会收到邮件通知；没有新版本不会发送邮件。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = emailDraft,
                onValueChange = { emailDraft = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("邮箱地址") },
                singleLine = true,
            )
            Button(
                onClick = {
                    val email = emailDraft.trim()
                    if (!email.contains("@") || !email.substringAfter("@").contains(".")) {
                        status = "邮箱格式不正确"
                    } else {
                        val updated = subscription.copy(email = email, enabled = true)
                        persist(updated)
                        saving = true
                        status = "正在保存…"
                        scope.launch {
                            val ok = store.saveSubscription(email, updated.deviceCodenames.toList(), enabled = true)
                            saving = false
                            status = if (ok) "已保存，关注机型有新版本时会发邮件通知。" else "保存失败，请稍后重试。"
                        }
                    }
                },
                enabled = !saving,
            ) { Text("保存邮箱") }
            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "已关注机型：${if (subscription.deviceCodenames.isEmpty()) "暂无（在机型详情页点「关注」添加）" else subscription.deviceCodenames.joinToString("、")}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
