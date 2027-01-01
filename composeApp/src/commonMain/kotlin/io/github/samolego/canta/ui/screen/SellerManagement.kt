package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.CdkStore
import io.github.samolego.canta.data.community.OfferSales
import io.github.samolego.canta.data.recommend.PointOffer
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.back
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.cdk_field_codes
import io.github.samolego.canta.generated.resources.checkin_retry
import io.github.samolego.canta.generated.resources.close
import io.github.samolego.canta.generated.resources.posts_load_more
import io.github.samolego.canta.generated.resources.save
import io.github.samolego.canta.generated.resources.store_add_stock
import io.github.samolego.canta.generated.resources.store_append_codes
import io.github.samolego.canta.generated.resources.store_codes_hint
import io.github.samolego.canta.generated.resources.store_delete
import io.github.samolego.canta.generated.resources.store_delete_confirm
import io.github.samolego.canta.generated.resources.store_discard
import io.github.samolego.canta.generated.resources.store_discard_confirm
import io.github.samolego.canta.generated.resources.store_edit
import io.github.samolego.canta.generated.resources.store_edit_hint
import io.github.samolego.canta.generated.resources.store_field_desc
import io.github.samolego.canta.generated.resources.store_field_price
import io.github.samolego.canta.generated.resources.store_field_stock
import io.github.samolego.canta.generated.resources.store_field_title
import io.github.samolego.canta.generated.resources.store_listed
import io.github.samolego.canta.generated.resources.store_offer_price
import io.github.samolego.canta.generated.resources.store_order_price
import io.github.samolego.canta.generated.resources.store_points_earned
import io.github.samolego.canta.generated.resources.store_relist
import io.github.samolego.canta.generated.resources.store_sales
import io.github.samolego.canta.generated.resources.store_sales_empty
import io.github.samolego.canta.generated.resources.store_sales_failed
import io.github.samolego.canta.generated.resources.store_sales_total
import io.github.samolego.canta.generated.resources.store_sold_out
import io.github.samolego.canta.generated.resources.store_status_failed
import io.github.samolego.canta.generated.resources.store_stock_amount
import io.github.samolego.canta.generated.resources.store_stock_hint
import io.github.samolego.canta.generated.resources.store_units_sold
import io.github.samolego.canta.generated.resources.store_unlist
import io.github.samolego.canta.generated.resources.store_unlisted
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class SellerAction(val label: StringResource) {
    EDIT(Res.string.store_edit),
    STOCK(Res.string.store_add_stock),
    CODES(Res.string.store_append_codes),
    SALES(Res.string.store_sales),
    DELETE(Res.string.store_delete),
}

@Composable
internal fun SellerManagement(
    offer: PointOffer,
    cdk: CdkStore,
    onDismiss: () -> Unit,
    onToggle: () -> Unit,
    onSaved: (PointOffer?) -> Unit,
) {
    key(cdk, offer.id) {
        var selected by remember { mutableStateOf<SellerAction?>(null) }
        val back = { selected = null }
        when (val action = selected) {
            null -> SellerMenu(offer, onDismiss, onToggle) { selected = it }
            SellerAction.SALES -> SellerSales(offer, cdk, back)
            else -> SellerForm(offer, cdk, action, back, onSaved)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SellerMenu(
    offer: PointOffer,
    onDismiss: () -> Unit,
    onToggle: () -> Unit,
    onAction: (SellerAction) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        offer.title, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(Res.string.store_offer_price, offer.price),
                            style = MaterialTheme.typography.titleMedium, color = scheme.primary,
                        )
                        val listed = offer.active && !offer.soldOut
                        Text(
                            stringResource(when {
                                !offer.active -> Res.string.store_unlisted
                                offer.soldOut -> Res.string.store_sold_out
                                else -> Res.string.store_listed
                            }),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (listed) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            modifier = Modifier.background(
                                if (listed) scheme.primaryContainer else scheme.surfaceContainerHigh, CircleShape,
                            ).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
                FlBarButton(FlGlyphs.close, stringResource(Res.string.close), onDismiss, size = 36.dp, iconSize = 20.dp)
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth().background(scheme.surfaceContainerLow, RoundedCornerShape(18.dp))
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SellerMetric(Res.string.store_field_stock, offer.stock.toString(), Modifier.weight(1f))
                VerticalDivider(Modifier.height(28.dp))
                SellerMetric(Res.string.store_units_sold, offer.sold.toString(), Modifier.weight(1f))
                VerticalDivider(Modifier.height(28.dp))
                // 旧缓存没有成交总额，不能用现价推算历史收入。
                SellerMetric(Res.string.store_points_earned, offer.earned?.toString() ?: "—", Modifier.weight(1.6f))
            }
            Spacer(Modifier.height(10.dp))
            SellerMenuRow(SellerAction.EDIT, FlGlyphs.edit, onAction)
            if (offer.hasPool) {
                SellerMenuRow(SellerAction.CODES, FlGlyphs.key, onAction)
            } else {
                SellerMenuRow(SellerAction.STOCK, FlGlyphs.addCircle, onAction)
            }
            SellerMenuRow(SellerAction.SALES, FlGlyphs.requests, onAction)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = scheme.outlineVariant.copy(alpha = 0.6f))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = { onAction(SellerAction.DELETE) },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                ) {
                    FlGlyphIcon(FlGlyphs.delete, size = 18.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.store_delete))
                }
                FilledTonalButton(onClick = onToggle) {
                    FlGlyphIcon(if (offer.active) FlGlyphs.eyeOff else FlGlyphs.eye, size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (offer.active) Res.string.store_unlist else Res.string.store_relist))
                }
            }
        }
    }
}

@Composable
private fun SellerMetric(label: StringResource, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SellerMenuRow(action: SellerAction, icon: FlGlyph, onAction: (SellerAction) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button) { onAction(action) }.heightIn(min = 56.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FlGlyphIcon(icon, size = 22.dp, tint = scheme.primary)
        Text(stringResource(action.label), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        FlGlyphIcon(FlGlyphs.chevronForward, size = 18.dp, tint = scheme.outline)
    }
}

@Composable
private fun SellerTitle(offer: PointOffer) {
    Text(offer.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

// 切换商品或离开页面后，即使数据层把取消转换成失败，也不再通知旧宿主。
private suspend fun <T> sellerRequest(block: suspend () -> T?): T? {
    val result = try {
        block()
    } catch (_: Exception) {
        null
    }
    currentCoroutineContext().ensureActive()
    return result
}

@Composable
private fun SellerForm(
    offer: PointOffer,
    cdk: CdkStore,
    action: SellerAction,
    onBack: () -> Unit,
    onSaved: (PointOffer?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val deleting = action == SellerAction.DELETE
    var title by remember { mutableStateOf(offer.title) }
    var detail by remember { mutableStateOf(offer.detail) }
    var price by remember { mutableStateOf(offer.price.toString()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    val fallback = stringResource(Res.string.store_status_failed)
    val dirty = if (action == SellerAction.EDIT) {
        title != offer.title || detail != offer.detail || price != offer.price.toString()
    } else input.isNotEmpty()
    val leave: () -> Unit = {
        if (!busy) {
            if (dirty) discard = true else onBack()
        }
    }
    val priceValue = price.toIntOrNull() ?: 0
    val amount = input.toIntOrNull() ?: 0
    val codes = remember(input) {
        if (action == SellerAction.CODES) {
            input.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        } else emptyList()
    }
    val valid = when (action) {
        SellerAction.EDIT -> title.trim().length in 1..80 && detail.trim().length <= 400 &&
            priceValue in 1..5000 && (title.trim() != offer.title || detail.trim() != offer.detail || priceValue != offer.price)
        SellerAction.STOCK -> amount in 1..999 && offer.stock + amount <= 999
        SellerAction.CODES -> codes.size in 1..200 && codes.all { it.length in 1..600 }
        SellerAction.DELETE -> true
        SellerAction.SALES -> false
    }

    fun submit() {
        if (busy || !valid || discard) return
        busy = true
        error = null
        scope.launch {
            var updated: PointOffer? = null
            val success = sellerRequest {
                when (action) {
                    SellerAction.EDIT -> {
                        // 历史收入按实际成交价统计，改价不重算。
                        updated = offer.copy(title = title.trim(), detail = detail.trim(), price = priceValue)
                        cdk.editOffer(offer.id, title.trim(), detail.trim(), priceValue)
                    }
                    SellerAction.STOCK -> {
                        updated = offer.copy(stock = offer.stock + amount, soldOut = false)
                        cdk.addStock(offer.id, amount, offer.stock)
                    }
                    SellerAction.CODES -> {
                        val added = cdk.appendCodes(offer.id, codes) ?: return@sellerRequest false
                        updated = offer.copy(stock = offer.stock + added, soldOut = false)
                        true
                    }
                    SellerAction.DELETE -> cdk.deleteOffer(offer.id)
                    SellerAction.SALES -> false
                }
            }
            if (success == true) {
                onSaved(updated)
            } else {
                error = cdk.lastError?.takeIf { it.isNotBlank() } ?: fallback
                busy = false
            }
        }
    }

    CantaDialog(
        title = stringResource(action.label),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        dismissible = !busy && !discard,
        onDismissRequest = leave,
        buttons = {
            TextButton(onClick = leave, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
            Button(
                enabled = !busy && valid,
                onClick = { submit() },
                colors = if (deleting) ButtonDefaults.buttonColors(
                    containerColor = scheme.error, contentColor = scheme.onError,
                ) else ButtonDefaults.buttonColors(),
            ) { Text(stringResource(if (deleting) Res.string.store_delete else Res.string.save)) }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val fieldShape = RoundedCornerShape(14.dp)
            if (action == SellerAction.STOCK || action == SellerAction.CODES) SellerTitle(offer)
            when (action) {
                SellerAction.EDIT -> {
                    OutlinedTextField(
                        shape = fieldShape,
                        value = title, onValueChange = { title = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(Res.string.store_field_title)) },
                        isError = title.trim().length !in 1..80,
                    )
                    OutlinedTextField(
                        shape = fieldShape,
                        value = detail, onValueChange = { detail = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, minLines = 2, maxLines = 6,
                        label = { Text(stringResource(Res.string.store_field_desc)) },
                        isError = detail.trim().length > 400,
                    )
                    OutlinedTextField(
                        shape = fieldShape,
                        value = price, onValueChange = { price = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(Res.string.store_field_price)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = priceValue !in 1..5000,
                    )
                }
                SellerAction.STOCK -> {
                    OutlinedTextField(
                        shape = fieldShape,
                        value = input, onValueChange = { input = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(Res.string.store_stock_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = input.isNotEmpty() && !valid,
                    )
                }
                SellerAction.CODES -> {
                    OutlinedTextField(
                        shape = fieldShape,
                        value = input, onValueChange = { input = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, minLines = 5, maxLines = 10,
                        label = { Text(stringResource(Res.string.cdk_field_codes)) },
                        isError = input.isNotEmpty() && !valid,
                    )
                }
                SellerAction.DELETE -> Text(stringResource(Res.string.store_delete_confirm, offer.title))
                SellerAction.SALES -> Unit
            }
            val hint = when (action) {
                SellerAction.EDIT -> stringResource(Res.string.store_edit_hint)
                SellerAction.STOCK -> stringResource(Res.string.store_stock_hint, offer.stock)
                SellerAction.CODES -> stringResource(Res.string.store_codes_hint, codes.size)
                else -> null
            }
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (discard) {
        CantaDialog(
            onDismissRequest = { discard = false },
            buttons = {
                TextButton(onClick = { discard = false }) { Text(stringResource(Res.string.cancel)) }
                Button(onClick = onBack) { Text(stringResource(Res.string.store_discard)) }
            },
        ) { Text(stringResource(Res.string.store_discard_confirm)) }
    }
}

@Composable
private fun SellerSales(offer: PointOffer, cdk: CdkStore, onBack: () -> Unit) {
    var history by remember { mutableStateOf<OfferSales?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (!loading) return@LaunchedEffect
        failed = false
        val previous = history?.sales.orEmpty()
        val before = previous.lastOrNull()?.id
        val page = sellerRequest { cdk.offerSales(offer.id, before) }
        val merged = (previous + page?.sales.orEmpty()).distinctBy { it.id }
        if (page == null || (page.more && merged.size == previous.size)) {
            failed = true
        } else {
            history = page.copy(sales = merged)
        }
        loading = false
    }
    val current = history
    CantaDialog(
        title = stringResource(Res.string.store_sales),
        widthFraction = WIDE_DIALOG_WIDTH,
        onDismissRequest = onBack,
        buttons = {
            TextButton(onClick = onBack) { Text(stringResource(Res.string.back)) }
            if (!loading && (failed || current?.more == true)) {
                TextButton(onClick = { loading = true }) {
                    Text(stringResource(if (failed) Res.string.checkin_retry else Res.string.posts_load_more))
                }
            }
        },
    ) {
        SellerTitle(offer)
        if (current != null) {
            Text(
                stringResource(Res.string.store_sales_total, current.count, current.earned),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
            )
            if (current.sales.isEmpty()) Text(stringResource(Res.string.store_sales_empty))
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 400.dp)) {
                items(current.sales, key = { it.id }) { sale ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("#${sale.id}", style = MaterialTheme.typography.labelMedium)
                            Text(sale.createdAt, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(stringResource(Res.string.store_order_price, sale.price), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed && !loading) Text(stringResource(Res.string.store_sales_failed), color = MaterialTheme.colorScheme.error)
    }
}
