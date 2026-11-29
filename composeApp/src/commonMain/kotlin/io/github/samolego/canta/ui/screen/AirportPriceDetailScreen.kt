package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.recommend.AirportCatalog
import io.github.samolego.canta.data.recommend.CatalogAirport
import io.github.samolego.canta.data.recommend.money
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.ui.component.AppCardCorner
import io.github.samolego.canta.ui.component.AppCardInset
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf

/**
 * 价目里的一条，摊开看：价格、周期、流量、速度、设备数。
 *
 * **不链到任何外部站点**：这一页就是这条的详情，页面里不放"去某站购买/看官网"的按钮——
 * 把流量送给第三方导航站不是这个功能的目的。要看这家的官网和真实评价，走社区里用户贴的那一条：
 * 这一页自己按名字去社区找，找到就给一个「看详情」的入口，那一份是我们自己的数据。
 *
 * @param slug 目录里的稳定标识（见 [CatalogAirport.slug]），路由参数就是它。
 * @param repository 社区后端：按名字找同名条目用；null 就只画参数。
 * @param who 这一趟用哪个身份去问（决定"我投过没有"这类字段，这里只用来匹配名字）。
 */
@Composable
fun AirportPriceDetailScreen(
    slug: String,
    onNavigateBack: () -> Unit,
    repository: PlanRepository? = null,
    who: String = "",
    onOpenCommunity: (CommunityAirport) -> Unit = {},
) {
    var entry by remember(slug) { mutableStateOf<CatalogAirport?>(null) }
    var loaded by remember(slug) { mutableStateOf(false) }
    /** 社区里同名的那一条；null = 没有或没拉到。 */
    var community by remember(slug) { mutableStateOf<CommunityAirport?>(null) }

    LaunchedEffect(slug) {
        entry = AirportCatalog.bundled().entries.firstOrNull { it.slug == slug }
        loaded = true
    }

    // 社区交叉：进页面顺手问一次社区，按名字找同名条目。拉不到就少画那一段，不当成错误。
    LaunchedEffect(slug, repository, who, entry) {
        val wanted = entry?.name ?: return@LaunchedEffect
        val fresh = repository?.airports(who) ?: return@LaunchedEffect
        community = fresh.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = entry?.name ?: "机场价目",
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(top = 10.dp, bottom = 120.dp),
        ) {
            val shown = entry
            if (!loaded) {
                Note("正在读目录…")
            } else if (shown == null) {
                Note("目录里没有这一条了：应用更新过之后它可能已经被删掉。")
            } else {
                PriceCard(entry = shown)
                Spacer(Modifier.height(10.dp))

                // 社区交叉：这一份是我们自己的数据，投票、评论、订阅都在里面。
                // 先落成局部 val：`community` 是委托属性，直接判空接不住 smart cast。
                val matched = community
                if (matched != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppCardInset, vertical = 4.dp)
                            .clip(RoundedCornerShape(AppCardCorner))
                            .background(FlSurfaceLevel.Card.colorOf(MaterialTheme.colorScheme))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "社区里有这家",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = matched.metaLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { onOpenCommunity(matched) }) { Text("看详情") }
                    }
                } else {
                    Note(
                        "社区里还没有这家。想让大家知道它怎么样，去「投票」那一格贴一条：" +
                            "贴过的人多了，投票和评论才有人看。",
                    )
                }

                Spacer(Modifier.height(10.dp))
                Note(
                    "这里的价格是参考金额：各家会调价、做活动，最终以官网为准。" +
                        "本应用不卖订阅、不提供节点，也不收录邀请码或推广链接。",
                )
            }
        }
    }
}

/** 一条的参数卡：一行一个字段，左边名字、右边值。 */
@Composable
private fun PriceCard(entry: CatalogAirport) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = 4.dp)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        PriceLine("参考金额", "¥${money(entry.price)}")
        PriceLine("付费周期", entry.periodLabel)
        entry.cnyPerMonth?.let { PriceLine("折合月价", "≈ ¥${money(it)} / 月") }
        PriceLine("套餐流量", entry.trafficLabel.ifEmpty { "未标注" })
        PriceLine("速度上限", entry.speed.ifBlank { "未标注" })
        PriceLine("设备数", entry.devices.ifBlank { "未标注" })
    }
}

@Composable
private fun PriceLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 一句说明。 */
@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset + 4.dp, vertical = 6.dp),
    )
}
