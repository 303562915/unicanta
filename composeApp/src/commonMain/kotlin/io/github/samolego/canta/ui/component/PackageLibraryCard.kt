package io.github.samolego.canta.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.PackageAddition
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.package_library_agree
import io.github.samolego.canta.generated.resources.package_library_disagree
import io.github.samolego.canta.generated.resources.package_library_hint
import io.github.samolego.canta.generated.resources.package_library_in
import io.github.samolego.canta.generated.resources.package_library_pending
import io.github.samolego.canta.generated.resources.package_library_report
import io.github.samolego.canta.generated.resources.package_library_reported
import io.github.samolego.canta.generated.resources.package_library_title
import io.github.samolego.canta.generated.resources.package_library_votes
import org.jetbrains.compose.resources.stringResource

/**
 * 应用详情页里的那块「本机有、总库里没有」卡。
 *
 * 为什么放在这一页而不是搜索框：需要上报的包，**正在他的手机上**——他在列表里点得到、在详情页
 * 看得见名字和图标，只是名单里没有它这一条。把入口放在「搜不到」那一屏，等于让最该上报的人
 * 找不到门。搜索框那条入口留着，是给"包已经被删掉、本机也扫不到"的另一半场景。
 *
 * 三种状态：
 *  - 还没有人上报 → 说清"库里没有它"，一个按钮把人带到表单；
 *  - 已经有人上报 → 把那条说明摊开，给「认同 / 不认同」两个键：票数是给后来人看的参考；
 *  - 已收进库 → 只写状态，键灰掉——已经在下发链路里了，再投也没有意义。
 */
@Composable
fun PackageLibraryCard(
    packageName: String,
    addition: PackageAddition?,
    busy: Boolean,
    notice: String?,
    onReport: () -> Unit,
    onVote: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            val settled = addition != null && (addition.applied || addition.published)
            Text(
                text = stringResource(
                    if (addition == null) Res.string.package_library_title else Res.string.package_library_reported
                ),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))

            if (addition == null) {
                Text(
                    text = stringResource(Res.string.package_library_hint),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onReport, enabled = !busy) {
                    Text(stringResource(Res.string.package_library_report), fontSize = 12.sp)
                }
            } else {
                // 说明与包名分开两行：上面是人话，下面是逐字可核对的包名（这一页的读者常常要拿它
                // 去别处查）。
                val name = addition.name.ifBlank { addition.pkg }
                Text(text = name, fontSize = 12.sp, color = scheme.onSurface)
                if (addition.notes.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = addition.notes,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = packageName,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    color = scheme.outline,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            Res.string.package_library_votes,
                            addition.agrees,
                            addition.disagrees,
                        ),
                        fontSize = 10.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (settled) {
                        Text(
                            text = stringResource(
                                if (addition.published) Res.string.package_library_in else Res.string.package_library_pending
                            ),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                        )
                    }
                }
                if (!settled) {
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val mine = addition.mine
                        Button(
                            onClick = { onVote(true) },
                            enabled = !busy && mine != true,
                        ) {
                            Text(stringResource(Res.string.package_library_agree), fontSize = 11.sp)
                        }
                        TextButton(
                            onClick = { onVote(false) },
                            enabled = !busy && mine != false,
                        ) {
                            Text(stringResource(Res.string.package_library_disagree), fontSize = 11.sp)
                        }
                        if (busy) {
                            Spacer(Modifier.width(4.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary,
                            )
                        }
                    }
                }
            }

            if (notice != null) {
                Spacer(Modifier.height(6.dp))
                Text(text = notice, fontSize = 10.sp, lineHeight = 13.sp, color = scheme.primary)
            }
        }
    }
}
