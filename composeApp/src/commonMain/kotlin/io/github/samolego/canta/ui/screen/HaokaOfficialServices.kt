package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.haoka_tongcha_apps_guide
import io.github.samolego.canta.generated.resources.haoka_tongcha_apps_title
import io.github.samolego.canta.generated.resources.haoka_tongcha_close
import io.github.samolego.canta.generated.resources.haoka_tongcha_order_cancel
import io.github.samolego.canta.generated.resources.haoka_tongcha_order_query
import io.github.samolego.canta.generated.resources.haoka_tongcha_sim_query
import io.github.samolego.canta.generated.resources.haoka_tongcha_sim_title
import io.github.samolego.canta.generated.resources.haoka_tongcha_title
import org.jetbrains.compose.resources.stringResource

/** 商家「一证通查」弹窗里的官方渠道链接；App 只负责打开，不收集身份信息。 */
internal object HaokaOfficialLinks {
    const val SIM_CARD_COUNT = "https://getsimnum.caict.ac.cn/m/#/"
    const val MOBILE_ORDER_QUERY = "https://dev.coc.10086.cn/coc/web/coc2020/cardqueryorder/"
    const val UNICOM_ORDERS = "https://m.10010.com/myorder/"
    const val TELECOM_ORDERS =
        "https://pms.189.cn/cljy-web/static/xshkzzfw/xshkzzfw_index.html?shopid=szs-ah&cmpid=szs-ah"
}

internal data class HaokaOfficialChannel(val label: String, val url: String)

internal val HaokaOfficialOrderChannels = listOf(
    HaokaOfficialChannel("移动", HaokaOfficialLinks.MOBILE_ORDER_QUERY),
    HaokaOfficialChannel("联通", HaokaOfficialLinks.UNICOM_ORDERS),
    HaokaOfficialChannel("电信", HaokaOfficialLinks.TELECOM_ORDERS),
)

internal val HaokaOfficialCancelChannels = listOf(
    HaokaOfficialChannel("联通", HaokaOfficialLinks.UNICOM_ORDERS),
    HaokaOfficialChannel("电信", HaokaOfficialLinks.TELECOM_ORDERS),
)

/** 与商家「一证通查 便捷百宝箱」弹窗一致：名下电话卡数量、官方查单 / 撤销、互联网账号说明。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaokaTongchaDialog(
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        title = { Text(stringResource(Res.string.haoka_tongcha_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HaokaTongchaHeading(stringResource(Res.string.haoka_tongcha_sim_title), scheme.onSurface)
                    Button(onClick = { onOpenUrl(HaokaOfficialLinks.SIM_CARD_COUNT) }) {
                        Text(stringResource(Res.string.haoka_tongcha_sim_query))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HaokaTongchaHeading(stringResource(Res.string.haoka_tongcha_order_query), scheme.onSurface)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HaokaOfficialOrderChannels.forEach { channel ->
                            OutlinedButton(onClick = { onOpenUrl(channel.url) }) { Text(channel.label) }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HaokaTongchaHeading(stringResource(Res.string.haoka_tongcha_order_cancel), scheme.onSurface)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HaokaOfficialCancelChannels.forEach { channel ->
                            OutlinedButton(onClick = { onOpenUrl(channel.url) }) { Text(channel.label) }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HaokaTongchaHeading(stringResource(Res.string.haoka_tongcha_apps_title), scheme.onSurface)
                    Text(
                        text = stringResource(Res.string.haoka_tongcha_apps_guide),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.haoka_tongcha_close)) }
        },
    )
}

@Composable
private fun HaokaTongchaHeading(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}
