package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import io.github.samolego.canta.generated.resources.store_field_title
import io.github.samolego.canta.generated.resources.store_manage
import io.github.samolego.canta.generated.resources.store_offer_meta
import io.github.samolego.canta.generated.resources.store_order_price
import io.github.samolego.canta.generated.resources.store_relist
import io.github.samolego.canta.generated.resources.store_sales
import io.github.samolego.canta.generated.resources.store_sales_empty
import io.github.samolego.canta.generated.resources.store_sales_failed
import io.github.samolego.canta.generated.resources.store_sales_total
import io.github.samolego.canta.generated.resources.store_status_failed
import io.github.samolego.canta.generated.resources.store_stock_amount
import io.github.samolego.canta.generated.resources.store_stock_hint
import io.github.samolego.canta.generated.resources.store_unlist
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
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
            null -> CantaDialog(
                title = stringResource(Res.string.store_manage),
                onDismissRequest = onDismiss,
                scrollable = true,
                buttons = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
            ) {
                SellerTitle(offer)
                Text(
                    stringResource(Res.string.store_offer_meta, offer.price, offer.stock),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val restock = if (offer.hasPool) SellerAction.CODES else SellerAction.STOCK
                for (item in listOf(SellerAction.EDIT, restock, SellerAction.SALES)) {
                    TextButton(onClick = { selected = item }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(item.label))
                    }
                }
                TextButton(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (offer.active) Res.string.store_unlist else Res.string.store_relist))
                }
                TextButton(onClick = { selected = SellerAction.DELETE }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.store_delete), color = MaterialTheme.colorScheme.error)
                }
            }
            SellerAction.SALES -> SellerSales(offer, cdk, back)
            else -> SellerForm(offer, cdk, action, back, onSaved)
        }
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
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!deleting) SellerTitle(offer)
            when (action) {
                SellerAction.EDIT -> {
                    Text(stringResource(Res.string.store_edit_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = title, onValueChange = { title = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(Res.string.store_field_title)) },
                        isError = title.trim().length !in 1..80,
                    )
                    OutlinedTextField(
                        value = price, onValueChange = { price = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(Res.string.store_field_price)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = priceValue !in 1..5000,
                    )
                    OutlinedTextField(
                        value = detail, onValueChange = { detail = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, minLines = 2, maxLines = 6,
                        label = { Text(stringResource(Res.string.store_field_desc)) },
                        isError = detail.trim().length > 400,
                    )
                }
                SellerAction.STOCK -> {
                    Text(stringResource(Res.string.store_stock_hint, offer.stock), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = input, onValueChange = { input = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(Res.string.store_stock_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = input.isNotEmpty() && !valid,
                    )
                }
                SellerAction.CODES -> {
                    Text(stringResource(Res.string.store_codes_hint, codes.size), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = input, onValueChange = { input = it; error = null },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, minLines = 5, maxLines = 10,
                        label = { Text(stringResource(Res.string.cdk_field_codes)) },
                        isError = input.isNotEmpty() && !valid,
                    )
                }
                SellerAction.DELETE -> Text(stringResource(Res.string.store_delete_confirm, offer.title))
                SellerAction.SALES -> Unit
            }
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
