package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.data.community.PackageAddition
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.no_apps_found
import io.github.samolego.canta.generated.resources.package_open_in_library
import io.github.samolego.canta.generated.resources.package_report_entry
import io.github.samolego.canta.generated.resources.package_report_hint
import io.github.samolego.canta.generated.resources.package_report_level_label
import io.github.samolego.canta.generated.resources.package_report_name_label
import io.github.samolego.canta.generated.resources.package_report_notes_label
import io.github.samolego.canta.generated.resources.package_report_pkg_label
import io.github.samolego.canta.generated.resources.package_report_submit
import io.github.samolego.canta.generated.resources.package_report_submitting
import io.github.samolego.canta.generated.resources.package_report_title
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import org.jetbrains.compose.resources.stringResource

/** 档位胶囊一排的档位顺序：最宽松的排前面，和最长的那个枚举顺序一致。 */
private val REPORT_LEVELS = listOf(
    AppBadgeInfo.RECOMMENDED,
    AppBadgeInfo.ADVANCED,
    AppBadgeInfo.EXPERT,
    AppBadgeInfo.UNSAFE,
)

/**
 * 把一个**总库里没有的包**上报进来。
 *
 * 为什么不是自动收：应用列表里能点到的包本来就在总库或本机里，需要上报的恰恰是两者都没有的
 * 那个 —— 别人删掉之后本机扫不到它，上游名单也没收它。所以这里要手打包名，也要写清"它是什么"，
 * 否则总库里多出来的只是一行没人看得懂的名字。
 *
 * 提交键在包名、名字、说明都合格之前是灰的：包名按与后端同一条正则先拦一次，说明少于
 * [PackageAddition.NOTES_MIN] 个字也算没写 —— 让用户在点之前就看见门槛，比发一趟请求换回
 * 一句"后端没接受"好。
 *
 * @param initialPackage 从搜索框带过来的包名（用户多半刚在搜索框里打了它）。
 * @param deviceLabel 本机型号 / ROM 一句话，随上报一起发：核实的人要知道这条在哪台机器上见过。
 * @param submitting 调用方还在发：整张卡不响应关闭，按钮换成转圈。
 * @param error 上一次提交失败的原因；null 表示还没失败过。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackageReportDialog(
    initialPackage: String,
    deviceLabel: String,
    onSubmit: (pkg: String, name: String, removal: String, notes: String) -> Unit,
    onDismiss: () -> Unit,
    submitting: Boolean = false,
    error: String? = null,
    /** 本机装着这个包时，名字与建议档位从它身上带过来：能少打两个字就少打两个字。 */
    initialName: String = "",
    initialRemoval: String? = null,
) {
    var pkg by rememberSaveable(initialPackage) { mutableStateOf(initialPackage) }
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    var notes by rememberSaveable { mutableStateOf("") }
    var removal by rememberSaveable(initialRemoval ?: "") {
        mutableStateOf(initialRemoval ?: AppBadgeInfo.RECOMMENDED.name)
    }

    val close: () -> Unit = { if (!submitting) onDismiss() }
    val notesTooShort = notes.trim().length < PackageAddition.NOTES_MIN
    val maySubmit = !submitting &&
        PackageAddition.looksLikePackage(pkg) &&
        name.isNotBlank() &&
        !notesTooShort

    BasicAlertDialog(
        onDismissRequest = close,
        properties = DialogProperties(
            dismissOnBackPress = !submitting,
            dismissOnClickOutside = !submitting,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = FlSurfaceLevel.Block.colorOf(MaterialTheme.colorScheme),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Text(
                    text = stringResource(Res.string.package_report_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(Res.string.package_report_hint),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = pkg,
                    onValueChange = { if (it.length <= 200) pkg = it.trim() },
                    label = { Text(stringResource(Res.string.package_report_pkg_label), fontSize = 12.sp) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 80) name = it },
                    label = { Text(stringResource(Res.string.package_report_name_label), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))

                Text(
                    text = stringResource(Res.string.package_report_level_label),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    REPORT_LEVELS.forEach { level ->
                        val picked = removal == level.name
                        Text(
                            text = stringResource(level.nameRes),
                            fontSize = 11.sp,
                            fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (picked) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier
                                .background(
                                    if (picked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable { removal = level.name }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = notes,
                    onValueChange = { if (it.length <= 400) notes = it },
                    label = { Text(stringResource(Res.string.package_report_notes_label), fontSize = 12.sp) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (deviceLabel.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = deviceLabel,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = close, enabled = !submitting) {
                        Text(stringResource(Res.string.cancel))
                    }
                    Button(
                        onClick = { onSubmit(pkg.trim(), name.trim(), removal, notes.trim()) },
                        enabled = maySubmit,
                    ) {
                        if (submitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            if (submitting) {
                                stringResource(Res.string.package_report_submitting)
                            } else {
                                stringResource(Res.string.package_report_submit)
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * 搜索无结果时那一行：说明本机没有这个包，并给出两个能做的事。
 *
 * 单独一个 composable 是为了 AppList 里那段空状态读起来还是一句话 —— 那里本来就只有一行
 * 「没有找到」的文字，加了按钮之后不该变成一个嵌套三层的 if。
 *
 * 两个动作对应两种真实情况：
 *  - **总库里有、这台手机没有**（包被删了，或者本来就没装）→ 打开它在总库里的那一页，
 *    说明、级别、别人的投票都在那里；
 *  - **两处都没有** → 上报进总库，凑够认同之后所有手机都能查到它。
 *
 * 输入还不像一个包名时只留上报（那样打开详情页只会是一页空壳）。
 */
@Composable
fun PackageMissingHint(
    query: String,
    onReport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(Res.string.no_apps_found),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        if (onOpen != null && PackageAddition.looksLikePackage(query)) {
            Box(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(Res.string.package_open_in_library),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                .clickable(onClick = onReport)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(Res.string.package_report_entry, query),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
