package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.TitleItem
import io.github.samolego.canta.data.community.TitleSheet
import io.github.samolego.canta.data.community.TitleStore
import io.github.samolego.canta.data.community.UserTitle
import io.github.samolego.canta.ui.component.AppLinkGroup
import io.github.samolego.canta.ui.component.TitleChip
import io.github.samolego.canta.ui.component.titleColorOf
import io.github.samolego.canta.ui.component.titleMutedColor
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.generated.resources.Res
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.ts_auto_note
import io.github.samolego.canta.generated.resources.ts_backend_none
import io.github.samolego.canta.generated.resources.ts_coverage
import io.github.samolego.canta.generated.resources.ts_earned_n
import io.github.samolego.canta.generated.resources.ts_have
import io.github.samolego.canta.generated.resources.ts_intro
import io.github.samolego.canta.generated.resources.ts_load_failed
import io.github.samolego.canta.generated.resources.ts_loading
import io.github.samolego.canta.generated.resources.ts_no_identity
import io.github.samolego.canta.generated.resources.ts_not_have
import io.github.samolego.canta.generated.resources.ts_section_auto
import io.github.samolego.canta.generated.resources.ts_section_manual
import io.github.samolego.canta.generated.resources.ts_title

/**
 * 称号页：全部称号、获得条件，以及这个身份的进度。
 *
 * 目录与判定都来自后端 `titles_for()`（[TitleStore]），这一页不自己写条件——评价那条
 * 「50 条且覆盖 15 个页面」如果两端各写一份，迟早会有一边先改、另一边还按旧规则发称号。
 *
 * [owner] 为空也照开：没绑号的人也能看这一页的介绍，只是每项都画未获得。
 */
@Composable
fun TitlesScreen(
    store: TitleStore?,
    owner: String,
    onNavigateBack: () -> Unit,
) {
    var sheet by remember(owner) { mutableStateOf<TitleSheet?>(null) }
    var loading by remember(owner) { mutableStateOf(true) }
    var failed by remember(owner) { mutableStateOf(false) }

    LaunchedEffect(store, owner) {
        loading = true
        failed = false
        val fresh = store?.titlesFor(owner)
        if (fresh != null) sheet = fresh
        failed = fresh == null
        loading = false
    }

    val allItems = sheet?.items.orEmpty()
    val auto = allItems.filter { it.key != "staff" }
    val manual = allItems.filter { it.key == "staff" }

    Scaffold(
        topBar = { ScreenTopBar(title = stringResource(Res.string.ts_title), onNavigateBack = onNavigateBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "intro") {
                val scheme = MaterialTheme.colorScheme
                AppLinkGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(Res.string.ts_intro),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (sheet != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(scheme.primaryContainer.copy(alpha = 0.72f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            Res.string.ts_earned_n,
                                            sheet?.earned?.size ?: 0,
                                            allItems.size,
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = scheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(Res.string.ts_auto_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = titleMutedColor(),
                        )
                        if (sheet != null && allItems.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            ThinProgress(
                                fraction = sheet?.earned?.size?.toFloat()?.div(allItems.size)?.coerceIn(0f, 1f) ?: 0f,
                                color = scheme.primary,
                            )
                            if (owner.isEmpty()) {
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    text = stringResource(Res.string.ts_no_identity),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = titleMutedColor(),
                                )
                            }
                        }
                    }
                }
            }

            if (loading && sheet == null) {
                item(key = "loading") {
                    Text(
                        text = stringResource(Res.string.ts_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = titleMutedColor(),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            } else if (failed && sheet == null) {
                item(key = "failed") {
                    Text(
                        text = if (store?.functionMissing == true) {
                            stringResource(Res.string.ts_backend_none)
                        } else {
                            stringResource(Res.string.ts_load_failed)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }

            if (auto.isNotEmpty()) {
                item(key = "auto-head") { SectionHead(stringResource(Res.string.ts_section_auto)) }
                items(auto, key = { it.key }) { title ->
                    TitleRow(title, sheet, owner.isNotEmpty())
                }
            }
            if (manual.isNotEmpty()) {
                item(key = "manual-head") { SectionHead(stringResource(Res.string.ts_section_manual)) }
                items(manual, key = { it.key }) { title ->
                    TitleRow(title, sheet, owner.isNotEmpty())
                }
            }
        }
    }
}

@Composable
private fun SectionHead(text: String) {
    Row(
        modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(7.dp)
                .height(7.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * 一行称号：标签本身 + 名字 + 一句说明 + 进度。
 *
 * 进度条只在 [TitleItem.need] 大于 1 时画（评价那三档）；别的称号是"有/没有"，
 * 画一条永远满或永远空的条子没有信息量。
 */
@Composable
private fun TitleRow(title: TitleItem, sheet: TitleSheet?, hasIdentity: Boolean) {
    val color = titleColorOf(title.variant)
    val earnedTint = color.copy(alpha = if (title.have) 0.10f else 0.055f)
    AppLinkGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .background(earnedTint),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(if (title.have) 4.dp else 2.dp)
                    .fillMaxHeight()
                    .background(if (title.have) color else color.copy(alpha = 0.28f)),
            )
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TitleChip(
                        title = UserTitle(key = title.key, label = title.label, variant = title.variant),
                        fontSize = 10.sp,
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = title.desc.ifBlank { title.label },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (title.have) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (title.have) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (title.have || hasIdentity) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (title.have) color.copy(alpha = 0.13f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (title.have) stringResource(Res.string.ts_have)
                                else stringResource(Res.string.ts_not_have),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (title.have) color else titleMutedColor(),
                                fontWeight = if (title.have) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = title.how,
                    style = MaterialTheme.typography.bodySmall,
                    color = titleMutedColor(),
                )
                if (title.need > 1) {
                    Spacer(Modifier.height(9.dp))
                    ThinProgress(
                        fraction = (title.value.toFloat() / title.need.toFloat()).coerceIn(0f, 1f),
                        color = color,
                    )
                    Spacer(Modifier.height(5.dp))
                    val extra = if (title.key.startsWith("reviewer_") && sheet != null) {
                        stringResource(Res.string.ts_coverage, sheet.targets)
                    } else {
                        ""
                    }
                    Text(
                        text = "${title.value} / ${title.need} ${title.unit}$extra",
                        style = MaterialTheme.typography.labelSmall,
                        color = titleMutedColor(),
                    )
                }
            }
        }
    }
}

/** 3dp 的细进度条：Material 的进度组件在这一行里偏高，自己画一条更贴。 */
@Composable
private fun ThinProgress(fraction: Float, color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(color.copy(alpha = 0.15f)),
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(color),
            )
        }
    }
}
