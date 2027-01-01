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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import io.github.samolego.canta.data.community.OfferSale
import io.github.samolego.canta.data.community.OfferSales
import io.github.samolego.canta.data.community.SalesResult
import io.github.samolego.canta.util.BeijingTime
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
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.generated.resources.store_sales_group
import io.github.samolego.canta.generated.resources.store_sales_identity
import io.github.samolego.canta.generated.resources.store_sales_invalid
import io.github.samolego.canta.generated.resources.store_sales_limit
import io.github.samolego.canta.generated.resources.store_sales_loaded
import io.github.samolego.canta.generated.resources.store_sales_network
import io.github.samolego.canta.generated.resources.store_sales_no_match
import io.github.samolego.canta.generated.resources.store_sales_order
import io.github.samolego.canta.generated.resources.store_sales_search
import io.github.samolego.canta.generated.resources.store_sales_subtotal
import io.github.samolego.canta.generated.resources.store_sales_unavailable
import io.github.samolego.canta.generated.resources.store_sales_unknown_time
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

private enum class SalesLoad { REFRESH, MORE }

// 游标只会读到更早的订单。翻页期间新增的成交和收益留到下次刷新时一起显示。
internal fun OfferSales.appendOlder(page: OfferSales): OfferSales =
    copy(sales = sales + page.sales, more = page.more)

private fun SalesResult.Failure.messageKey(): StringResource = when (this) {
    SalesResult.Failure.IDENTITY -> Res.string.store_sales_identity
    SalesResult.Failure.UNAVAILABLE -> Res.string.store_sales_unavailable
    SalesResult.Failure.RATE_LIMIT -> Res.string.store_sales_limit
    SalesResult.Failure.NETWORK -> Res.string.store_sales_network
    SalesResult.Failure.INVALID -> Res.string.store_sales_invalid
    SalesResult.Failure.SERVICE -> Res.string.store_sales_failed
}

@OptIn(kotlin.time.ExperimentalTime::class)
internal fun salesByDay(rows: List<OfferSale>): Map<String, List<OfferSale>> =
    rows.map { it to BeijingTime.instantOf(it.createdAt) }
        .sortedByDescending { it.second }
        .groupBy({ BeijingTime.fullStamp(it.first.createdAt).take(10) }, { it.first })

internal fun Map<String, List<OfferSale>>.filterSales(query: String): Map<String, List<OfferSale>> {
    val term = query.trim()
    if (term.isEmpty()) return this
    return mapValues { (date, sales) ->
        if ('-' in term) {
            if (date.contains(term)) sales else emptyList()
        } else sales.filter { "#${it.id}".contains(term) }
    }.filterValues { it.isNotEmpty() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SellerSales(offer: PointOffer, cdk: CdkStore, onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    var history by remember { mutableStateOf<OfferSales?>(null) }
    var pending by remember { mutableStateOf<SalesLoad?>(SalesLoad.REFRESH) }
    var failed by remember { mutableStateOf<SalesResult.Failure?>(null) }
    var retry by remember { mutableStateOf(SalesLoad.REFRESH) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(pending) {
        val action = pending ?: return@LaunchedEffect
        failed = null
        val previous = if (action == SalesLoad.MORE) history else null
        val before = previous?.sales?.lastOrNull()?.id
        when (val result = sellerRequest { cdk.loadSales(offer.id, before) } ?: SalesResult.Failure.NETWORK) {
            is SalesResult.Failure -> {
                failed = result
                retry = action
                if (result == SalesResult.Failure.IDENTITY || result == SalesResult.Failure.UNAVAILABLE) {
                    history = null
                    retry = SalesLoad.REFRESH
                }
            }
            is SalesResult.Page -> {
                // 翻页始终取原始 ID 序列的末项，不使用筛选或按成交日期排序后的列表。
                history = previous?.appendOlder(result.value) ?: result.value
                if (action == SalesLoad.REFRESH) list.requestScrollToItem(0)
            }
        }
        pending = null
    }
    val current = history
    val error = failed
    val days = remember(current) { salesByDay(current?.sales.orEmpty()) }
    val groups = remember(days, query) { days.filterSales(query) }
    ModalBottomSheet(
        onDismissRequest = onBack,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FlBarButton(FlGlyphs.chevronBack, stringResource(Res.string.back), onBack)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(stringResource(Res.string.store_sales), style = MaterialTheme.typography.titleLarge)
                Text(offer.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            TextButton(enabled = pending == null, onClick = { pending = SalesLoad.REFRESH }) {
                FlGlyphIcon(FlGlyphs.refresh, size = 18.dp)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.refresh))
            }
        }
        if (pending != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null && pending == null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(error.messageKey()), Modifier.weight(1f), color = scheme.error,
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { pending = retry }) { Text(stringResource(Res.string.checkin_retry)) }
            }
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = 20.dp)) {
            if (current != null) {
                item(key = "summary") {
                    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)
                        .background(scheme.primaryContainer, RoundedCornerShape(20.dp)).padding(vertical = 16.dp)) {
                        SellerMetric(Res.string.store_units_sold, current.count.toString(), Modifier.weight(1f))
                        SellerMetric(Res.string.store_points_earned, current.earned.toString(), Modifier.weight(1.3f))
                    }
                    if (current.sales.isNotEmpty()) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                            leadingIcon = { FlGlyphIcon(FlGlyphs.search, size = 20.dp) },
                            label = { Text(stringResource(Res.string.store_sales_search)) },
                        )
                        Text(stringResource(Res.string.store_sales_loaded, current.sales.size, current.count),
                            Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                        if (query.isNotBlank() || current.more) {
                            Text(stringResource(Res.string.store_sales_subtotal), style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant)
                        }
                    }
                    if (groups.isEmpty()) {
                        Text(stringResource(if (current.sales.isEmpty()) Res.string.store_sales_empty else Res.string.store_sales_no_match),
                            Modifier.padding(vertical = 24.dp), color = scheme.onSurfaceVariant)
                    }
                }
                groups.forEach { (date, sales) ->
                    item(key = "day:$date") {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (date.isEmpty()) stringResource(Res.string.store_sales_unknown_time) else date,
                                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(Res.string.store_sales_group, sales.size, sales.sumOf { it.price.toLong() }),
                                style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                        }
                    }
                    items(sales, key = { it.id }) { sale ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                SelectionContainer {
                                    Text(stringResource(Res.string.store_sales_order, sale.id), style = MaterialTheme.typography.bodyLarge)
                                }
                                if (date.isNotEmpty()) Text(BeijingTime.clock(sale.createdAt),
                                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            }
                            Text("+" + stringResource(Res.string.store_order_price, sale.price),
                                style = MaterialTheme.typography.titleMedium, color = scheme.primary)
                        }
                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
                if (current.more && pending == null && error == null) {
                    item(key = "more") {
                        FilledTonalButton(onClick = { pending = SalesLoad.MORE }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Text(stringResource(Res.string.posts_load_more))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
