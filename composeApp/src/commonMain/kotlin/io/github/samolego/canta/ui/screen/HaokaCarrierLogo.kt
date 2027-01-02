package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.haoka_carrier_broadcast
import io.github.samolego.canta.generated.resources.haoka_carrier_mobile
import io.github.samolego.canta.generated.resources.haoka_carrier_telecom
import io.github.samolego.canta.generated.resources.haoka_carrier_unicom
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

internal enum class HaokaCarrier(val operatorFilter: String) {
    MOBILE("移动"),
    UNICOM("联通"),
    TELECOM("电信"),
    BROADCAST("广电"),
}

/** Provider values vary between short Chinese labels and full API names. */
internal fun haokaCarrierOf(operator: String): HaokaCarrier? = when {
    operator.contains("移动") || operator.contains("MOBILE", ignoreCase = true) || operator.contains("CMCC", ignoreCase = true) -> HaokaCarrier.MOBILE
    operator.contains("联通") || operator.contains("UNICOM", ignoreCase = true) -> HaokaCarrier.UNICOM
    operator.contains("电信") || operator.contains("TELECOM", ignoreCase = true) -> HaokaCarrier.TELECOM
    operator.contains("广电") || operator.contains("CBN", ignoreCase = true) -> HaokaCarrier.BROADCAST
    else -> null
}

private fun HaokaCarrier.logo(): DrawableResource = when (this) {
    HaokaCarrier.MOBILE -> Res.drawable.haoka_carrier_mobile
    HaokaCarrier.UNICOM -> Res.drawable.haoka_carrier_unicom
    HaokaCarrier.TELECOM -> Res.drawable.haoka_carrier_telecom
    HaokaCarrier.BROADCAST -> Res.drawable.haoka_carrier_broadcast
}

@Composable
internal fun HaokaCarrierLogo(
    operator: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    haokaCarrierOf(operator)?.let { HaokaCarrierLogo(it, size, modifier) }
}

@Composable
internal fun HaokaCarrierLogo(
    carrier: HaokaCarrier,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(carrier.logo()),
        contentDescription = carrier.operatorFilter,
        modifier = modifier.size(size),
        contentScale = ContentScale.Fit,
    )
}
