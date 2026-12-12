package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.packages.OperationResult
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AssistChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.DeviceUser
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.telemetry_guide_title
import io.github.samolego.canta.generated.resources.tg_c10_name
import io.github.samolego.canta.generated.resources.tg_c10_perms
import io.github.samolego.canta.generated.resources.tg_c10_what
import io.github.samolego.canta.generated.resources.tg_c11_name
import io.github.samolego.canta.generated.resources.tg_c11_perms
import io.github.samolego.canta.generated.resources.tg_c11_what
import io.github.samolego.canta.generated.resources.tg_c12_name
import io.github.samolego.canta.generated.resources.tg_c12_note
import io.github.samolego.canta.generated.resources.tg_c12_perms
import io.github.samolego.canta.generated.resources.tg_c12_what
import io.github.samolego.canta.generated.resources.tg_c13_name
import io.github.samolego.canta.generated.resources.tg_c13_note
import io.github.samolego.canta.generated.resources.tg_c13_perms
import io.github.samolego.canta.generated.resources.tg_c13_what
import io.github.samolego.canta.generated.resources.tg_c14_name
import io.github.samolego.canta.generated.resources.tg_c14_note
import io.github.samolego.canta.generated.resources.tg_c14_perms
import io.github.samolego.canta.generated.resources.tg_c14_what
import io.github.samolego.canta.generated.resources.tg_c15_name
import io.github.samolego.canta.generated.resources.tg_c15_note
import io.github.samolego.canta.generated.resources.tg_c15_perms
import io.github.samolego.canta.generated.resources.tg_c15_what
import io.github.samolego.canta.generated.resources.tg_c16_name
import io.github.samolego.canta.generated.resources.tg_c16_perms
import io.github.samolego.canta.generated.resources.tg_c16_what
import io.github.samolego.canta.generated.resources.tg_c17_name
import io.github.samolego.canta.generated.resources.tg_c17_perms
import io.github.samolego.canta.generated.resources.tg_c17_what
import io.github.samolego.canta.generated.resources.tg_c18_name
import io.github.samolego.canta.generated.resources.tg_c18_note
import io.github.samolego.canta.generated.resources.tg_c18_perms
import io.github.samolego.canta.generated.resources.tg_c18_what
import io.github.samolego.canta.generated.resources.tg_c19_name
import io.github.samolego.canta.generated.resources.tg_c19_note
import io.github.samolego.canta.generated.resources.tg_c19_perms
import io.github.samolego.canta.generated.resources.tg_c19_what
import io.github.samolego.canta.generated.resources.tg_c1_name
import io.github.samolego.canta.generated.resources.tg_c1_note
import io.github.samolego.canta.generated.resources.tg_c1_perms
import io.github.samolego.canta.generated.resources.tg_c1_what
import io.github.samolego.canta.generated.resources.tg_c20_name
import io.github.samolego.canta.generated.resources.tg_c20_note
import io.github.samolego.canta.generated.resources.tg_c20_perms
import io.github.samolego.canta.generated.resources.tg_c20_what
import io.github.samolego.canta.generated.resources.tg_c21_name
import io.github.samolego.canta.generated.resources.tg_c21_note
import io.github.samolego.canta.generated.resources.tg_c21_perms
import io.github.samolego.canta.generated.resources.tg_c21_what
import io.github.samolego.canta.generated.resources.tg_c22_name
import io.github.samolego.canta.generated.resources.tg_c22_perms
import io.github.samolego.canta.generated.resources.tg_c22_what
import io.github.samolego.canta.generated.resources.tg_c23_name
import io.github.samolego.canta.generated.resources.tg_c23_perms
import io.github.samolego.canta.generated.resources.tg_c23_what
import io.github.samolego.canta.generated.resources.tg_c24_name
import io.github.samolego.canta.generated.resources.tg_c24_perms
import io.github.samolego.canta.generated.resources.tg_c24_what
import io.github.samolego.canta.generated.resources.tg_c25_name
import io.github.samolego.canta.generated.resources.tg_c25_perms
import io.github.samolego.canta.generated.resources.tg_c25_what
import io.github.samolego.canta.generated.resources.tg_c26_name
import io.github.samolego.canta.generated.resources.tg_c26_perms
import io.github.samolego.canta.generated.resources.tg_c26_what
import io.github.samolego.canta.generated.resources.tg_c27_name
import io.github.samolego.canta.generated.resources.tg_c27_perms
import io.github.samolego.canta.generated.resources.tg_c27_what
import io.github.samolego.canta.generated.resources.tg_c28_name
import io.github.samolego.canta.generated.resources.tg_c28_perms
import io.github.samolego.canta.generated.resources.tg_c28_what
import io.github.samolego.canta.generated.resources.tg_c29_name
import io.github.samolego.canta.generated.resources.tg_c29_note
import io.github.samolego.canta.generated.resources.tg_c29_perms
import io.github.samolego.canta.generated.resources.tg_c29_what
import io.github.samolego.canta.generated.resources.tg_c30_name
import io.github.samolego.canta.generated.resources.tg_c30_what
import io.github.samolego.canta.generated.resources.tg_c30_perms
import io.github.samolego.canta.generated.resources.tg_c30_note
import io.github.samolego.canta.generated.resources.tg_c2_name
import io.github.samolego.canta.generated.resources.tg_c2_note
import io.github.samolego.canta.generated.resources.tg_c2_perms
import io.github.samolego.canta.generated.resources.tg_c2_what
import io.github.samolego.canta.generated.resources.tg_c3_name
import io.github.samolego.canta.generated.resources.tg_c3_note
import io.github.samolego.canta.generated.resources.tg_c3_perms
import io.github.samolego.canta.generated.resources.tg_c3_what
import io.github.samolego.canta.generated.resources.tg_c4_name
import io.github.samolego.canta.generated.resources.tg_c4_perms
import io.github.samolego.canta.generated.resources.tg_c4_what
import io.github.samolego.canta.generated.resources.tg_c5_name
import io.github.samolego.canta.generated.resources.tg_c5_perms
import io.github.samolego.canta.generated.resources.tg_c5_what
import io.github.samolego.canta.generated.resources.tg_c6_name
import io.github.samolego.canta.generated.resources.tg_c6_perms
import io.github.samolego.canta.generated.resources.tg_c6_what
import io.github.samolego.canta.generated.resources.tg_c7_name
import io.github.samolego.canta.generated.resources.tg_c7_note
import io.github.samolego.canta.generated.resources.tg_c7_perms
import io.github.samolego.canta.generated.resources.tg_c7_what
import io.github.samolego.canta.generated.resources.tg_c8_name
import io.github.samolego.canta.generated.resources.tg_c8_perms
import io.github.samolego.canta.generated.resources.tg_c8_what
import io.github.samolego.canta.generated.resources.tg_c9_name
import io.github.samolego.canta.generated.resources.tg_c9_note
import io.github.samolego.canta.generated.resources.tg_c9_perms
import io.github.samolego.canta.generated.resources.tg_c9_what
import io.github.samolego.canta.generated.resources.tg_cmp_cost
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_cost
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_disable
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_identity
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_protected
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_restart
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_scope
import io.github.samolego.canta.generated.resources.tg_cmp_dhizuku_what
import io.github.samolego.canta.generated.resources.tg_cmp_disable
import io.github.samolego.canta.generated.resources.tg_cmp_footnote
import io.github.samolego.canta.generated.resources.tg_cmp_identity
import io.github.samolego.canta.generated.resources.tg_cmp_protected
import io.github.samolego.canta.generated.resources.tg_cmp_restart
import io.github.samolego.canta.generated.resources.tg_cmp_scope
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_cost
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_disable
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_identity
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_protected
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_restart
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_scope
import io.github.samolego.canta.generated.resources.tg_cmp_shizuku_what
import io.github.samolego.canta.generated.resources.tg_cmp_what
import io.github.samolego.canta.generated.resources.tg_perms_line
import io.github.samolego.canta.generated.resources.tg_route_avoid
import io.github.samolego.canta.generated.resources.tg_route_blocked
import io.github.samolego.canta.generated.resources.tg_route_ok
import io.github.samolego.canta.generated.resources.tg_route_untested
import io.github.samolego.canta.generated.resources.tg_v1_sub
import io.github.samolego.canta.generated.resources.tg_v1_title
import io.github.samolego.canta.generated.resources.tg_v2_sub
import io.github.samolego.canta.generated.resources.tg_v2_title
import io.github.samolego.canta.generated.resources.tg_v3_sub
import io.github.samolego.canta.generated.resources.tg_v3_title
import io.github.samolego.canta.generated.resources.tg_v4_sub
import io.github.samolego.canta.generated.resources.tg_v4_title
import io.github.samolego.canta.generated.resources.tg_v5_sub
import io.github.samolego.canta.generated.resources.tg_v5_title
import io.github.samolego.canta.generated.resources.tg_v6_sub
import io.github.samolego.canta.generated.resources.tg_v6_title
import io.github.samolego.canta.generated.resources.tg_download_sub
import io.github.samolego.canta.generated.resources.tg_download_title
import io.github.samolego.canta.generated.resources.tg_fallback_body
import io.github.samolego.canta.generated.resources.tg_fallback_title
import io.github.samolego.canta.generated.resources.tg_freeze_note
import io.github.samolego.canta.generated.resources.tg_route_root
import io.github.samolego.canta.generated.resources.tg_routes_title
import io.github.samolego.canta.generated.resources.tg_source
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource

/**
 * 遥测组件指南：各厂商预置的运营商 / 行为采集组件、它们声明的权限，以及三条权限通道下的卸载结论。
 *
 * 为什么值得单开一页：这类包在「应用」列表里只有包名和一个英文说明，用户在群里问的都是同一组问题
 * ——「这个能不能删」「为什么我删了提示失败」「换 Dhizuku 到底有没有用」。答案不是简单的能/不能：
 * 同一个包在 Shizuku（UID 2000）、Dhizuku（Device Owner）、Root（UID 0）下结论完全不同，
 * 所以这里按厂商分段，每一行同时给出三条通道的结论。
 *
 * 数据来源：`Eynnzerr/TelemetryCleaner` 的内置清单与它的 `docs/reports` 实测报告
 * （ColorOS 16 / PGEM10 的 `com.oplus.olc`、OriginOS 6 / V2454DA 的 `com.vivo.devicereg`），
 * 加上本应用总库（UAD 名单 + `bloat_extra.json`）里这些包的说明。
 */
@Composable
internal fun TelemetryGuideScreen(
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
    loadApps: suspend () -> List<AppInfo> = { emptyList() },
    onUninstall: suspend (String) -> List<OperationResult> = { emptyList() },
    onRestore: suspend (String) -> List<OperationResult> = { emptyList() },
    isAuthorized: Boolean = false,
    listRestricted: Boolean = false,
    userId: Int? = null,
    users: List<DeviceUser> = emptyList(),
    onUserSelected: (Int) -> Unit = {},
    permissionProbe: (AppInfo) -> List<String> = { emptyList() },
    permissionProbeSupported: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    var installedPackages by remember { mutableStateOf<Map<String, AppInfo>>(emptyMap()) }
    var scanKnown by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val scanScope = rememberCoroutineScope()
    var operationNotice by remember { mutableStateOf<String?>(null) }
    suspend fun scan() {
        loading = true
        scanKnown = false
        operationNotice = null
        try {
            val apps = loadApps()
            installedPackages = apps.associateBy { it.packageName }
            scanKnown = isAuthorized && !listRestricted && apps.isNotEmpty()
            if (!isAuthorized) operationNotice = "权限服务未连接，扫描结果可能不完整；连接 Shizuku 或切换 Root 后再扫描。"
            else if (listRestricted) operationNotice = "系统限制了应用列表读取，扫描结果可能不完整。"
        } catch (error: Exception) {
            operationNotice = "扫描失败：${error.message ?: "读取应用列表失败"}"
        } finally {
            loading = false
        }
    }
    fun refreshPackages() { scanScope.launch { scan() } }
    LaunchedEffect(userId) { scan() }
    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.telemetry_guide_title),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        ) {
            item(key = "routes") { RoutesCard() }
            item(key = "scan") {
                if (users.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        users.forEach { user ->
                            FilterChip(
                                selected = user.id == userId,
                                onClick = { onUserSelected(user.id) },
                                label = { Text(user.name.ifBlank { "用户 ${user.id}" }) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = ::refreshPackages, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text(if (loading) "正在扫描…" else "重新扫描本机组件")
                }
                operationNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
            }
            items(TelemetryVendors, key = { it.titleRes.key }) { vendor ->
                VendorCard(
                    vendor = vendor,
                    installedPackages = installedPackages,
                    scanKnown = scanKnown,
                    permissionProbe = permissionProbe,
                    permissionProbeSupported = permissionProbeSupported,
                    isAuthorized = isAuthorized,
                    busy = loading,
                    onSelectAction = { pendingAction = it },
                )
            }
            item(key = "dns") { NetworkFallbackCard() }
            item(key = "download") {
                DownloadCard(onOpen = { platform.openUrl(DOWNLOAD_PAGE_URL) })
            }
            item(key = "source") {
                Text(
                    text = stringResource(Res.string.tg_source),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                )
            }
        }
        pendingAction?.let { (pkg, restore) ->
            AlertDialog(
                onDismissRequest = { pendingAction = null },
                title = { Text(if (restore) "为当前用户恢复组件？" else "从当前用户卸载组件？") },
                text = { Text("${pkg}\n${if (restore) "恢复系统预置版本到当前用户。" else "仅对当前用户生效，系统分区中的预置 APK 会保留。"}") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingAction = null
                        operationNotice = null
                        scanScope.launch {
                            loading = true
                            val results = runCatching {
                                if (restore) onRestore(pkg) else onUninstall(pkg)
                            }
                            val resultList = results.getOrElse { emptyList() }
                            val itemResult = resultList.lastOrNull { it.packageName == pkg } ?: resultList.singleOrNull()
                            val refreshed = runCatching { loadApps() }
                            refreshed.onSuccess { apps -> installedPackages = apps.associateBy { it.packageName } }
                            scanKnown = refreshed.isSuccess && isAuthorized && !listRestricted
                            loading = false
                            operationNotice = when {
                                results.isFailure -> "操作失败：${results.exceptionOrNull()?.message ?: pkg}"
                                refreshed.isFailure -> "操作已返回结果，但刷新扫描失败；请重新扫描。"
                                itemResult == null -> "${pkg} 未返回操作结果，请检查权限服务与连接状态。"
                                itemResult.success -> "${if (restore) "恢复成功" else "卸载成功"}：$pkg"
                                else -> "操作失败：${itemResult.message.ifBlank { "状态码 ${itemResult.status}" }}"
                            }
                        }
                    }) { Text(if (restore) "恢复" else "卸载") }
                },
                dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("取消") } },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 数据
// ---------------------------------------------------------------------------------------------

/**
 * 一条通道上的结论，只有三态。
 *
 * 不写「需 Dhizuku」这种跨通道的说法：徽章前面已经写了通道名（`Shizuku` / `Dhizuku` / `Root`），
 * 再写「需 Dhizuku」会读成「Dhizuku 需要 Dhizuku」。被拦时该换哪条路，由那一行的说明文字交代。
 */
private val TelemetryKnownPackages by lazy { TelemetryVendors.flatMap { vendor -> vendor.components.map { it.pkg } }.toSet() }

private enum class Route(val labelRes: StringResource) {
    OK(Res.string.tg_route_ok),
    BLOCKED(Res.string.tg_route_blocked),
    UNTESTED(Res.string.tg_route_untested),
    AVOID(Res.string.tg_route_avoid),
}

/**
 * 对比表的一行：左边一个问题，右边两条通道各自的答案。
 *
 * 行数与文案都写死在 [RouteCompareRows] 里，不按包生成：这张表讲的是两条通道的身份差异，
 * 与具体哪个遥测包无关，所以它不是数据驱动的。
 */
private data class CompareRow(
    val labelRes: StringResource,
    val shizukuRes: StringResource,
    val dhizukuRes: StringResource,
)

private val RouteCompareRows = listOf(
    CompareRow(
        labelRes = Res.string.tg_cmp_identity,
        shizukuRes = Res.string.tg_cmp_shizuku_identity,
        dhizukuRes = Res.string.tg_cmp_dhizuku_identity,
    ),
    CompareRow(
        labelRes = Res.string.tg_cmp_what,
        shizukuRes = Res.string.tg_cmp_shizuku_what,
        dhizukuRes = Res.string.tg_cmp_dhizuku_what,
    ),
    CompareRow(
        labelRes = Res.string.tg_cmp_protected,
        shizukuRes = Res.string.tg_cmp_shizuku_protected,
        dhizukuRes = Res.string.tg_cmp_dhizuku_protected,
    ),
    CompareRow(
        labelRes = Res.string.tg_cmp_disable,
        shizukuRes = Res.string.tg_cmp_shizuku_disable,
        dhizukuRes = Res.string.tg_cmp_dhizuku_disable,
    ),
    CompareRow(
        labelRes = Res.string.tg_cmp_scope,
        shizukuRes = Res.string.tg_cmp_shizuku_scope,
        dhizukuRes = Res.string.tg_cmp_dhizuku_scope,
    ),
    CompareRow(
        labelRes = Res.string.tg_cmp_restart,
        shizukuRes = Res.string.tg_cmp_shizuku_restart,
        dhizukuRes = Res.string.tg_cmp_dhizuku_restart,
    ),
    CompareRow(
        labelRes = Res.string.tg_cmp_cost,
        shizukuRes = Res.string.tg_cmp_shizuku_cost,
        dhizukuRes = Res.string.tg_cmp_dhizuku_cost,
    ),
)

/**
 * 一个包。
 *
 * [perms] 写它真正要/被默认授予的那几项，不是全部 manifest 权限：用户关心的是「它能看见什么」。
 */
private data class Component(
    val pkg: String,
    val nameRes: StringResource,
    val whatRes: StringResource,
    val permsRes: StringResource,
    val shizuku: Route,
    val dhizuku: Route,
    val root: Route = Route.OK,
    val noteRes: StringResource? = null,
)

private data class Vendor(
    val titleRes: StringResource,
    val subtitleRes: StringResource,
    val components: List<Component>,
)

private val TelemetryVendors = listOf(
    Vendor(
        titleRes = Res.string.tg_v1_title,
        subtitleRes = Res.string.tg_v1_sub,
        components = listOf(
            Component(
                pkg = "com.motorola.regservice",
                nameRes = Res.string.tg_c30_name,
                whatRes = Res.string.tg_c30_what,
                permsRes = Res.string.tg_c30_perms,
                shizuku = Route.UNTESTED,
                dhizuku = Route.UNTESTED,
                root = Route.UNTESTED,
                noteRes = Res.string.tg_c30_note,
            ),
        ),
    ),
    Vendor(
        titleRes = Res.string.tg_v1_title,
        subtitleRes = Res.string.tg_v1_sub,
        components = listOf(
            Component(
                pkg = "com.mobiletools.systemhelper",
                nameRes = Res.string.tg_c1_name,
                whatRes = Res.string.tg_c1_what,
                permsRes = Res.string.tg_c1_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c1_note,
            ),
            Component(
                pkg = "cn.richinfo.dm",
                nameRes = Res.string.tg_c2_name,
                whatRes = Res.string.tg_c2_what,
                permsRes = Res.string.tg_c2_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c2_note,
            ),
            Component(
                pkg = "com.qti.qcc",
                nameRes = Res.string.tg_c3_name,
                whatRes = Res.string.tg_c3_what,
                permsRes = Res.string.tg_c3_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c3_note,
            ),
            Component(
                pkg = "com.qualcomm.qti.devicestatisticsservice",
                nameRes = Res.string.tg_c4_name,
                whatRes = Res.string.tg_c4_what,
                permsRes = Res.string.tg_c4_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
        ),
    ),
    Vendor(
        titleRes = Res.string.tg_v2_title,
        subtitleRes = Res.string.tg_v2_sub,
        components = listOf(
            Component(
                pkg = "com.xiaomi.registration",
                nameRes = Res.string.tg_c5_name,
                whatRes = Res.string.tg_c5_what,
                permsRes = Res.string.tg_c5_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.miui.dmregservice",
                nameRes = Res.string.tg_c6_name,
                whatRes = Res.string.tg_c6_what,
                permsRes = Res.string.tg_c6_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.miui.analytics",
                nameRes = Res.string.tg_c7_name,
                whatRes = Res.string.tg_c7_what,
                permsRes = Res.string.tg_c7_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c7_note,
            ),
            Component(
                pkg = "com.miui.misightservice",
                nameRes = Res.string.tg_c8_name,
                whatRes = Res.string.tg_c8_what,
                permsRes = Res.string.tg_c8_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.xiaomi.security.onetrack",
                nameRes = Res.string.tg_c9_name,
                whatRes = Res.string.tg_c9_what,
                permsRes = Res.string.tg_c9_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c9_note,
            ),
        ),
    ),
    Vendor(
        titleRes = Res.string.tg_v3_title,
        subtitleRes = Res.string.tg_v3_sub,
        components = listOf(
            Component(
                pkg = "com.oppo.ctautoregist",
                nameRes = Res.string.tg_c10_name,
                whatRes = Res.string.tg_c10_what,
                permsRes = Res.string.tg_c10_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.coloros.regservice",
                nameRes = Res.string.tg_c11_name,
                whatRes = Res.string.tg_c11_what,
                permsRes = Res.string.tg_c11_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.oplus.olc",
                nameRes = Res.string.tg_c12_name,
                whatRes = Res.string.tg_c12_what,
                permsRes = Res.string.tg_c12_perms,
                shizuku = Route.BLOCKED,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c12_note,
            ),
        ),
    ),
    Vendor(
        titleRes = Res.string.tg_v4_title,
        subtitleRes = Res.string.tg_v4_sub,
        components = listOf(
            Component(
                pkg = "com.vivo.devicereg",
                nameRes = Res.string.tg_c13_name,
                whatRes = Res.string.tg_c13_what,
                permsRes = Res.string.tg_c13_perms,
                shizuku = Route.BLOCKED,
                dhizuku = Route.UNTESTED,
                noteRes = Res.string.tg_c13_note,
            ),
            Component(
                pkg = "com.bbk.iqoo.logsystem",
                nameRes = Res.string.tg_c14_name,
                whatRes = Res.string.tg_c14_what,
                permsRes = Res.string.tg_c14_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c14_note,
            ),
            Component(
                pkg = "com.vivo.networkimprove",
                nameRes = Res.string.tg_c15_name,
                whatRes = Res.string.tg_c15_what,
                permsRes = Res.string.tg_c15_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c15_note,
            ),
            Component(
                pkg = "com.vivo.nps",
                nameRes = Res.string.tg_c16_name,
                whatRes = Res.string.tg_c16_what,
                permsRes = Res.string.tg_c16_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.vivo.epm",
                nameRes = Res.string.tg_c17_name,
                whatRes = Res.string.tg_c17_what,
                permsRes = Res.string.tg_c17_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.vivo.magazine",
                nameRes = Res.string.tg_c18_name,
                whatRes = Res.string.tg_c18_what,
                permsRes = Res.string.tg_c18_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c18_note,
            ),
            Component(
                pkg = "com.vivo.aiengine",
                nameRes = Res.string.tg_c19_name,
                whatRes = Res.string.tg_c19_what,
                permsRes = Res.string.tg_c19_perms,
                shizuku = Route.AVOID,
                dhizuku = Route.AVOID,
                root = Route.AVOID,
                noteRes = Res.string.tg_c19_note,
            ),
            Component(
                pkg = "com.vivo.abe",
                nameRes = Res.string.tg_c20_name,
                whatRes = Res.string.tg_c20_what,
                permsRes = Res.string.tg_c20_perms,
                shizuku = Route.AVOID,
                dhizuku = Route.AVOID,
                root = Route.AVOID,
                noteRes = Res.string.tg_c20_note,
            ),
            Component(
                pkg = "com.vivo.vms",
                nameRes = Res.string.tg_c21_name,
                whatRes = Res.string.tg_c21_what,
                permsRes = Res.string.tg_c21_perms,
                shizuku = Route.AVOID,
                dhizuku = Route.AVOID,
                root = Route.AVOID,
                noteRes = Res.string.tg_c21_note,
            ),
        ),
    ),
    Vendor(
        titleRes = Res.string.tg_v5_title,
        subtitleRes = Res.string.tg_v5_sub,
        components = listOf(
            Component(
                pkg = "com.huawei.android.UEInfoCheck",
                nameRes = Res.string.tg_c22_name,
                whatRes = Res.string.tg_c22_what,
                permsRes = Res.string.tg_c22_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.huawei.android.AutoRegSms",
                nameRes = Res.string.tg_c23_name,
                whatRes = Res.string.tg_c23_what,
                permsRes = Res.string.tg_c23_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.huawei.regservice",
                nameRes = Res.string.tg_c24_name,
                whatRes = Res.string.tg_c24_what,
                permsRes = Res.string.tg_c24_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.hihonor.android.UEInfoCheck",
                nameRes = Res.string.tg_c25_name,
                whatRes = Res.string.tg_c25_what,
                permsRes = Res.string.tg_c25_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.hihonor.android.AutoRegSms",
                nameRes = Res.string.tg_c26_name,
                whatRes = Res.string.tg_c26_what,
                permsRes = Res.string.tg_c26_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "com.hihonor.regservice",
                nameRes = Res.string.tg_c27_name,
                whatRes = Res.string.tg_c27_what,
                permsRes = Res.string.tg_c27_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
        ),
    ),
    Vendor(
        titleRes = Res.string.tg_v6_title,
        subtitleRes = Res.string.tg_v6_sub,
        components = listOf(
            Component(
                pkg = "com.meizu.regservice",
                nameRes = Res.string.tg_c28_name,
                whatRes = Res.string.tg_c28_what,
                permsRes = Res.string.tg_c28_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
            ),
            Component(
                pkg = "cn.nubia.register",
                nameRes = Res.string.tg_c29_name,
                whatRes = Res.string.tg_c29_what,
                permsRes = Res.string.tg_c29_perms,
                shizuku = Route.OK,
                dhizuku = Route.OK,
                noteRes = Res.string.tg_c29_note,
            ),
        ),
    ),
)

// ---------------------------------------------------------------------------------------------
// 界面
// ---------------------------------------------------------------------------------------------

@Composable
private fun RoutesCard() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(Res.string.tg_routes_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        RouteCompareTable()
        RouteLine(
            badge = "Root",
            body = stringResource(Res.string.tg_route_root),
        )
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(Res.string.tg_cmp_footnote),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.tg_freeze_note),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

/**
 * Shizuku / Dhizuku 两张表：左列是问题，右边两列各给一条通道的答案。
 *
 * 只讲这两条通道：它们是同一个包「能卸 / 被拦」的分水岭，Root 单独一行放在下面。
 * 每条格子都写到身份或方法名，不写「权限更高」这种结论句——结论在表下面的脚注里。
 */
@Composable
private fun RouteCompareTable() {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp)) {
            Spacer(Modifier.width(64.dp))
            Text(
                text = "Shizuku",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
            )
            Text(
                text = "Dhizuku",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
        RouteCompareRows.forEachIndexed { index, row ->
            if (index > 0) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f))
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = stringResource(row.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.width(64.dp).padding(end = 4.dp),
                )
                Text(
                    text = stringResource(row.shizukuRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                )
                Text(
                    text = stringResource(row.dhizukuRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DownloadCard(onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.primary.copy(alpha = 0.10f))
            .clickable(onClick = onOpen)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = FlGlyphs.cloudDownload, size = 20.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.tg_download_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.tg_download_sub, DOWNLOAD_PAGE_URL),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun RouteLine(badge: String, body: String) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = badge,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VendorCard(
    vendor: Vendor,
    installedPackages: Map<String, AppInfo>,
    scanKnown: Boolean,
    permissionProbe: (AppInfo) -> List<String>,
    permissionProbeSupported: Boolean,
    isAuthorized: Boolean,
    busy: Boolean,
    onSelectAction: (Pair<String, Boolean>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Text(
            text = stringResource(vendor.titleRes),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(vendor.subtitleRes),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(8.dp))
        vendor.components.forEachIndexed { index, component ->
            if (index > 0) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))
                Spacer(Modifier.height(8.dp))
            }
            ComponentBlock(component)
            val app = installedPackages[component.pkg]
            if (app != null) {
                Text("设备实际授予权限", style = MaterialTheme.typography.labelSmall)
                val grants = if (isAuthorized) permissionProbe(app) else emptyList()
                if (!permissionProbeSupported) {
                    Text("当前平台不支持权限明细查询", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                } else if (!isAuthorized) {
                    Text("连接 Shizuku / Root 后查询", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                } else if (grants.isEmpty()) {
                    Text("未检测到已授予权限", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                } else {
                    Column {
                        grants.forEach { permission ->
                            AssistChip(onClick = {}, label = { Text(permission.substringAfterLast('.')) })
                        }
                    }
                }
            }
            when {
                !scanKnown -> Text("状态未知", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                app?.details?.installed == true -> {
                    Text("当前用户已安装", style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                    OutlinedButton(enabled = !busy, onClick = { onSelectAction(component.pkg to false) }) { Text("从当前用户卸载") }
                }
                app != null -> {
                    Text("已为当前用户卸载", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    OutlinedButton(enabled = !busy, onClick = { onSelectAction(component.pkg to true) }) { Text("恢复到当前用户") }
                }
                component.pkg in TelemetryKnownPackages -> Text(
                    "设备未发现此组件",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ComponentBlock(component: Component) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(component.nameRes),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        // 三条通道的结论单独一行：跟名字挤在一行时，长名字（「移动 + 电信 + 卫星自注册」）
        // 会把徽章压出去。
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(top = 3.dp),
        ) {
            val allAvoid = component.shizuku == Route.AVOID &&
                component.dhizuku == Route.AVOID &&
                component.root == Route.AVOID
            if (allAvoid) {
                // 三条路都一样的时候写三遍「别卸」只是噪音，一个徽章就够，理由在下面的说明里。
                RouteBadge("", Route.AVOID)
            } else {
                RouteBadge("Shizuku", component.shizuku)
                RouteBadge("Dhizuku", component.dhizuku)
                // Root 只在另外两条通道不是「可卸」时才列出来：全都可卸的包写三个徽章是噪音。
                if (component.shizuku != Route.OK || component.dhizuku != Route.OK) {
                    RouteBadge("Root", component.root)
                }
            }
        }
        Text(
            text = component.pkg,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = scheme.primary,
            modifier = Modifier.padding(top = 3.dp),
        )
        Text(
            text = stringResource(component.whatRes),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurface,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = stringResource(Res.string.tg_perms_line, stringResource(component.permsRes)),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (component.noteRes != null) {
            Text(
                text = stringResource(component.noteRes!!),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * 通道徽章：`Shizuku 可卸` / `Dhizuku 被拦` / `别卸`。
 *
 * 一条通道只出三态（外加「未验证」），不同通道之间怎么换路由不写在徽章上——那属于说明文字。
 */
@Composable
private fun RouteBadge(route: String, capability: Route) {
    val color = routeColor(capability)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (capability == Route.AVOID) {
            stringResource(capability.labelRes)
        } else {
            "$route ${stringResource(capability.labelRes)}"
        },
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

@Composable
private fun routeColor(route: Route): Color {
    val scheme = MaterialTheme.colorScheme
    return when (route) {
        Route.OK -> scheme.primary
        Route.BLOCKED -> scheme.tertiary
        Route.UNTESTED -> scheme.secondary
        Route.AVOID -> scheme.error
    }
}

@Composable
private fun NetworkFallbackCard() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(Res.string.tg_fallback_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.tg_fallback_body),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "(^|\\.|-)stsdk\\.vivo\\.com\\.cn$\nvcode-od.vivo.com.cn\nvcode-api.vivo.com.cn\ndsplog.vivo.com.cn\ntdc.vivo.com.cn",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = scheme.primary,
        )
    }
}