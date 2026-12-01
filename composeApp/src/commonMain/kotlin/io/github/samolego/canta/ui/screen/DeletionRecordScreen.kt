package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.DeletionRecord
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.util.SafetyRules
import io.github.samolego.canta.util.SafetyStatus
import io.github.samolego.canta.util.SafetyVerdict

/**
 * 「卸载记录」详情：某人同步到云端的那份名单。样式照应用列表——每行图标 + 名称 + 包名 + 安全标记，
 * 点进去进那个包的应用详情页。标记用随包的安全规则现算（`profile = null`，只认全机型规则）。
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
) {
    val scheme = MaterialTheme.colorScheme
    var record by remember(owner) { mutableStateOf<DeletionRecord?>(null) }
    var rules by remember { mutableStateOf<SafetyRules?>(null) }
    var loading by remember(owner) { mutableStateOf(true) }
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }

    LaunchedEffect(owner) {
        rules = SafetyRules.bundled()
        record = repository.deletionGet(owner)
        loading = false
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "卸载记录", onNavigateBack = onNavigateBack) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                record == null -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有同步的卸载记录", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                }
                else -> {
                    val r = record!!
                    val verdicts = rules?.verdicts(r.uninstall + r.frozen, null).orEmpty()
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
                                    text = "同步到云端 · ${r.updatedAt.take(10)}",
                                    fontSize = 11.sp,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        if (r.uninstall.isNotEmpty()) {
                            item {
                                SectionHeader("已卸载（${r.uninstall.size}）")
                            }
                            items(r.uninstall, key = { "u-$it" }) { pkg ->
                                DeletionPackageRow(
                                    app = byPackage[pkg],
                                    pkg = pkg,
                                    verdict = verdicts[pkg],
                                    onClick = { onOpenApp(pkg) },
                                )
                            }
                        }
                        if (r.frozen.isNotEmpty()) {
                            item {
                                SectionHeader("已冻结（${r.frozen.size}）")
                            }
                            items(r.frozen, key = { "f-$it" }) { pkg ->
                                DeletionPackageRow(
                                    app = byPackage[pkg],
                                    pkg = pkg,
                                    verdict = verdicts[pkg],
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
    verdict: SafetyVerdict?,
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
            verdict?.why?.takeIf { it.isNotBlank() }?.let { why ->
                Text(
                    text = why,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        DeletionChip(verdict)
    }
}

@Composable
private fun DeletionChip(verdict: SafetyVerdict?) {
    val colors = MaterialTheme.colorScheme
    val (label, color) = when (verdict?.status) {
        SafetyStatus.CRITICAL -> "禁区" to colors.error
        SafetyStatus.RISKY -> "有代价" to colors.tertiary
        SafetyStatus.SAFE -> "可卸" to colors.primary
        null -> "未知" to colors.outline
    }
    Text(
        text = label,
        fontSize = 9.sp,
        lineHeight = 11.sp,
        color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
