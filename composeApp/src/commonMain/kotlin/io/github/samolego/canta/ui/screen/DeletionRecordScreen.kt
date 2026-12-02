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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DisabledByDefault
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
import io.github.samolego.canta.core.PrivilegeKind
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.CapabilityVerdict
import io.github.samolego.canta.data.app.PackageCapability
import io.github.samolego.canta.data.app.capabilityOf
import io.github.samolego.canta.data.community.DeletionRecord
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.CapabilityChip
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.label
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
    /**
     * 这台机器的 ROM（`hyperos`、`funtouch`…）：行上「可卸 / 可停」两枚标记跟应用列表用同一份判断
     * （[capabilityOf]），那条判断要吃 ROM 才知道厂商的保护名单。
     */
    loadRom: suspend () -> String = { "" },
    /** 现在这条链实际在走的通道：同一台机器换通道，结论会不一样。 */
    privilege: PrivilegeKind = PrivilegeKind.NONE,
) {
    val scheme = MaterialTheme.colorScheme
    var record by remember(owner) { mutableStateOf<DeletionRecord?>(null) }
    var rules by remember { mutableStateOf<SafetyRules?>(null) }
    var rom by remember { mutableStateOf("") }
    var loading by remember(owner) { mutableStateOf(true) }
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }

    LaunchedEffect(owner) {
        rules = SafetyRules.bundled()
        record = repository.deletionGet(owner)
        // ROM 放在名单后面读：名单决定这一页能不能画出来，ROM 只决定行上那两枚标记。
        rom = runCatching { loadRom() }.getOrDefault("")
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
                    // 按**这份名单的来源设备**算标记，不是按本机：别人的 ColorOS 记录里全是
                    // `com.oplus.*`，用它自己的 ROM 才命中得了 ROM 级规则；拿本机（可能是小米）
                    // 去套只会全落「未知」。老记录没有设备列，这里退成 null = 只认全机型规则。
                    val sourceProfile = r.deviceProfile()
                    val verdicts = rules?.verdicts(r.uninstall + r.frozen, sourceProfile).orEmpty()
                    // 行尾「可卸 / 可停」：本机装着的包按这台机器现算（与应用列表同一份 capabilityOf）；
                    // 本机没有的包（记录里的「已卸载」本来就卸掉了）给两枚「?」——没有包信息就判不了
                    // 它是不是系统应用，写「可卸」等于编一个结论。
                    val capabilityFor = { pkg: String ->
                        byPackage[pkg]?.let { capabilityOf(it, rom, privilege) }
                            ?: PackageCapability(CapabilityVerdict.UNSURE, CapabilityVerdict.UNSURE)
                    }
                    val missingHere = (r.uninstall + r.frozen).count { byPackage[it] == null }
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
                                // 哪台手机同步上来的：标记是按这台机的规则算的，写出来才说得通。
                                r.deviceLabel.takeIf { it.isNotBlank() }?.let { label ->
                                    Text(
                                        text = "来自 $label",
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                // 规则只覆盖几十个常见包，别人的名单里大多数包根本没有规则。那种情况下
                                // 每行都挂一个「未知」等于一屏灰字、什么也没说，所以整份都没有命中时，
                                // 改成这里说一句，行内不再画标记。
                                if (verdicts.isEmpty()) {
                                    Text(
                                        text = "这份名单里的包还没有安全规则数据，所以不标「可卸 / 有代价」；" +
                                            "灰字不是「危险」，只是「没查过」。",
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                                // 行尾两枚「可卸 / 可停」只有本机真装着的包才给得出结论：记录里的包
                                // 本来就已经卸掉了，剩不下包信息。这里把那几行标「?」的原因写清楚。
                                if (missingHere > 0) {
                                    Text(
                                        text = "其中 $missingHere 个包本机没装（记录里已经卸掉了），那几行标「卸? / 停?」；" +
                                            "本机装着的那些给的是这台机器上的确定结论。",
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
                                SectionHeader("已卸载（${r.uninstall.size}）")
                            }
                            items(r.uninstall, key = { "u-$it" }) { pkg ->
                                DeletionPackageRow(
                                    app = byPackage[pkg],
                                    pkg = pkg,
                                    verdict = verdicts[pkg],
                                    capability = capabilityFor(pkg),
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
                                    capability = capabilityFor(pkg),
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
    /** 「可卸 / 可停」：与应用列表同一份判断（见 [capabilityOf]）。 */
    capability: PackageCapability?,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = pkg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // 两枚能力标记跟包名同一行，位置与「已安装」列表一致：先看它是什么包，再看这台
                // 机器拿它有没有办法。
                capability?.let { cap ->
                    Spacer(Modifier.width(6.dp))
                    CapabilityChip(
                        label = cap.uninstall.label("卸"),
                        verdict = cap.uninstall,
                        icon = Icons.Default.Delete,
                    )
                    Spacer(Modifier.width(2.dp))
                    CapabilityChip(
                        label = cap.disable.label("停"),
                        verdict = cap.disable,
                        icon = Icons.Default.DisabledByDefault,
                    )
                }
            }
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
        // 没有规则就不画标记：一整列「未知」既占地方又会被读成「危险」。
        verdict?.let { DeletionChip(it) }
    }
}

@Composable
private fun DeletionChip(verdict: SafetyVerdict) {
    val colors = MaterialTheme.colorScheme
    val (label, color) = when (verdict.status) {
        SafetyStatus.CRITICAL -> "禁区" to colors.error
        SafetyStatus.RISKY -> "有代价" to colors.tertiary
        SafetyStatus.SAFE -> "可卸" to colors.primary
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
