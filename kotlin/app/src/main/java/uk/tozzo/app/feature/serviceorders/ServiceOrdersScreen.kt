@file:Suppress("TooManyFunctions")

package uk.tozzo.app.feature.serviceorders

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.core.data.Choice
import uk.tozzo.app.core.data.OrderLine
import uk.tozzo.app.core.data.OrderSale
import uk.tozzo.app.core.data.ServiceOrderStatus
import uk.tozzo.app.core.data.ServiceOrderView
import uk.tozzo.app.core.data.foldForSearch
import uk.tozzo.app.core.data.linesTotalCents
import uk.tozzo.app.feature.products.FormColumn
import uk.tozzo.app.feature.products.cleanPrice
import uk.tozzo.app.feature.products.rememberCentsTransformation
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.ConfirmDialog
import uk.tozzo.app.ui.components.EmptyState
import uk.tozzo.app.ui.components.LabeledCheckbox
import uk.tozzo.app.ui.components.LoadingState
import uk.tozzo.app.ui.components.MoneyText
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.TozzoTextField
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val MAX_NAME = 200
private const val MAX_TEXT = 5000
private const val MAX_LINE_NAME = 500
private const val MAX_QUANTITY_DIGITS = 6

/**
 * Estimates ([execution] false) or the accepted service orders: the list, the detail, the header form and the
 * line editor, one at a time.
 */
@Composable
fun ServiceOrdersRoute(
    execution: Boolean,
    viewModel: ServiceOrdersViewModel = hiltViewModel(),
) {
    val header by viewModel.header.collectAsStateWithLifecycle()
    val lines by viewModel.lines.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val users by viewModel.users.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()

    val editingHeader = header
    val editingLines = lines
    when {
        editingHeader != null -> {
            BackHandler(onBack = viewModel::closeHeader)
            HeaderScreen(editingHeader, users, failed, viewModel)
        }
        editingLines != null -> {
            val products by viewModel.products.collectAsStateWithLifecycle()
            val services by viewModel.services.collectAsStateWithLifecycle()
            val picker = editingLines.picker
            if (picker == null) {
                BackHandler(onBack = viewModel::closeLines)
                LinesScreen(editingLines, failed, viewModel)
            } else {
                BackHandler { viewModel.editLines { it.copy(picker = null, search = "") } }
                PickerScreen(editingLines, if (picker == Picker.PRODUCT) products else services, viewModel)
            }
        }
        selected != null -> {
            BackHandler { viewModel.select(null) }
            detail?.let { DetailScreen(it, execution, users, failed, viewModel) } ?: LoadingState()
        }
        else -> ListScreen(execution, viewModel)
    }
}

@Composable
private fun ListScreen(
    execution: Boolean,
    viewModel: ServiceOrdersViewModel,
) {
    val orders by viewModel.orders.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    var openOnly by rememberSaveable { mutableStateOf(execution) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TozzoTextField(search, { search = it }, stringResource(R.string.so_search))
        LabeledCheckbox(stringResource(R.string.so_open_only), openOnly, { openOnly = it })
        if (!execution) {
            TozzoButton(
                stringResource(R.string.so_new_order_button),
                { viewModel.openHeader(null) },
                Modifier.fillMaxWidth(),
            )
        }
        val shown =
            remember(orders, execution, openOnly, search) {
                orders?.let { visibleOrders(it, execution, openOnly, search) }
            }
        when {
            shown == null -> LoadingState()
            shown.isEmpty() ->
                EmptyState(stringResource(if (execution) R.string.so_execution_empty else R.string.so_empty))
            else ->
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        shown,
                        key = { it.id },
                    ) { order -> OrderCard(order, execution) { viewModel.select(order.id) } }
                }
        }
    }
}

@Composable
private fun OrderCard(
    order: ServiceOrderView,
    execution: Boolean,
    onClick: () -> Unit,
) {
    TozzoCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(order.customerName, style = MaterialTheme.typography.titleMedium)
            Text(order.description, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(statusLabel(order.status)), modifier = Modifier.weight(1f))
                order.dueDate?.let { Text(shortDate(it)) }
                MoneyText(shownLines(order, execution).linesTotalCents())
            }
        }
    }
}

/** The estimate keeps showing what was accepted; the execution shows the items, supplements included. */
private fun shownLines(
    order: ServiceOrderView,
    execution: Boolean,
) = if (execution) order.items else order.acceptedQuote ?: order.items

/** Which part of the order this stage can still change. */
private class Stage(
    val execution: Boolean,
    order: ServiceOrderView,
) {
    val canQuote =
        !execution &&
            !order.accepted &&
            (order.status == ServiceOrderStatus.ABERTA || order.status == ServiceOrderStatus.ORCADA)
    val executing =
        execution &&
            (order.status == ServiceOrderStatus.APROVADA || order.status == ServiceOrderStatus.EM_EXECUCAO)
    val open = canQuote || executing
}

@Composable
private fun DetailScreen(
    detail: Detail,
    execution: Boolean,
    users: List<Choice>,
    failed: Boolean,
    viewModel: ServiceOrdersViewModel,
) {
    val order = detail.order
    val stage = Stage(execution, order)
    FormColumn {
        Header(order, execution, users, viewModel)
        if (failed) Failure()
        if (stage.open) Outline(R.string.so_edit_details) { viewModel.openHeader(order) }
        Quote(order, stage, viewModel)
        if (execution) Supplements(detail, stage, viewModel)
        Actions(detail, stage, viewModel)
        if (detail.events.isNotEmpty()) {
            Section(R.string.so_history)
            detail.events.forEach {
                Text("${stringResource(statusLabel(it.toStatus))} · ${shortDate(it.createdAt.take(DATE_LENGTH))}")
            }
        }
    }
}

@Composable
private fun Header(
    order: ServiceOrderView,
    execution: Boolean,
    users: List<Choice>,
    viewModel: ServiceOrdersViewModel,
) {
    TozzoButton(
        stringResource(if (execution) R.string.so_back_to_services else R.string.so_back),
        { viewModel.select(null) },
        variant = ButtonVariant.Ghost,
    )
    Text(order.customerName, style = MaterialTheme.typography.titleLarge)
    Text(order.description)
    Text(stringResource(statusLabel(order.status)), style = MaterialTheme.typography.titleMedium)
    order.dueDate?.let { Text("${stringResource(R.string.so_due_at)}: ${shortDate(it)}") }
    users.firstOrNull { it.id == order.responsibleId }?.let {
        Text("${stringResource(R.string.so_responsible)}: ${it.name}")
    }
}

@Composable
private fun Quote(
    order: ServiceOrderView,
    stage: Stage,
    viewModel: ServiceOrdersViewModel,
) {
    val shown = shownLines(order, stage.execution)
    Section(
        when {
            stage.execution -> R.string.so_approved_work
            order.accepted -> R.string.so_accepted_quote
            else -> R.string.so_quote
        },
    )
    Lines(shown)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${stringResource(R.string.so_total)}:", style = MaterialTheme.typography.titleMedium)
        MoneyText(shown.linesTotalCents(), style = MaterialTheme.typography.titleMedium)
    }
    if (stage.canQuote) {
        Outline(R.string.so_edit_quote) { viewModel.openLines(order, supplements = false) }
        if (order.status == ServiceOrderStatus.ORCADA) Primary(R.string.so_approve) { viewModel.approve(order.id) }
    }
}

@Composable
private fun Supplements(
    detail: Detail,
    stage: Stage,
    viewModel: ServiceOrdersViewModel,
) {
    val order = detail.order
    val pending = order.pendingItems.isNotEmpty()
    Section(R.string.so_supplements)
    if (pending) {
        Lines(order.pendingItems)
        Text(stringResource(R.string.so_pending_approval))
    }
    if (!stage.executing || detail.sale != null) return
    Outline(R.string.so_edit_supplements) { viewModel.openLines(order, supplements = true) }
    if (pending) {
        Primary(R.string.so_approve_supplements) { viewModel.approveSupplements(order.id) }
        Outline(R.string.so_discard_supplements) { viewModel.discardSupplements(order.id) }
    }
}

@Composable
private fun Actions(
    detail: Detail,
    stage: Stage,
    viewModel: ServiceOrdersViewModel,
) {
    val order = detail.order
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (order.status == ServiceOrderStatus.CONCLUIDA) SaleNote(detail.sale)
    if (stage.execution && order.status == ServiceOrderStatus.APROVADA) {
        Primary(R.string.so_start) { viewModel.start(order.id) }
    }
    if (stage.execution && order.status == ServiceOrderStatus.EM_EXECUCAO && order.pendingItems.isEmpty()) {
        Primary(R.string.so_close) { confirmClose = true }
    }
    if (stage.open) Outline(R.string.so_cancel_order) { viewModel.cancel(order.id) }
    if (reopenable(detail, stage.execution)) Outline(R.string.so_reopen) { viewModel.reopen(order.id) }
    if (!stage.execution && !order.accepted) Outline(R.string.so_delete_quote) { confirmDelete = true }
    if (confirmClose) {
        ConfirmDialog(
            title = stringResource(R.string.so_close),
            message = stringResource(R.string.so_confirm_close),
            confirmText = stringResource(R.string.so_close),
            onConfirm = {
                confirmClose = false
                viewModel.complete(order.id)
            },
            onDismiss = { confirmClose = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.so_delete_quote),
            message = stringResource(R.string.so_confirm_delete_quote),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                confirmDelete = false
                viewModel.delete(order.id)
            },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

@Composable
private fun SaleNote(sale: OrderSale?) =
    Text(
        stringResource(
            when {
                sale == null -> R.string.so_sale_after_sync
                !sale.isCancelled -> R.string.so_reopen_needs_cancel
                else -> R.string.so_linked_sale
            },
        ),
    )

/** A completed order reopens once its sale is cancelled; a cancelled one where it stopped. */
private fun reopenable(
    detail: Detail,
    execution: Boolean,
) = when (detail.order.status) {
    ServiceOrderStatus.CONCLUIDA -> execution && detail.sale?.isCancelled == true
    ServiceOrderStatus.CANCELADA -> execution == detail.order.accepted
    else -> false
}

@Composable
private fun Lines(lines: List<OrderLine>) {
    if (lines.isEmpty()) Text(stringResource(R.string.so_empty_items))
    lines.forEach { line ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("${line.quantity} × ${line.description}")
                line.details?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            MoneyText(line.unitPriceCents * line.quantity)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod")
@Composable
private fun HeaderScreen(
    form: HeaderForm,
    users: List<Choice>,
    failed: Boolean,
    viewModel: ServiceOrdersViewModel,
) {
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingUser by remember { mutableStateOf(false) }
    FormColumn {
        Text(
            stringResource(if (form.id == null) R.string.so_new_order else R.string.so_details),
            style = MaterialTheme.typography.titleLarge,
        )
        TozzoTextField(
            form.customerName,
            { typed -> viewModel.editHeader { it.copy(customerName = typed.take(MAX_NAME)) } },
            stringResource(R.string.so_customer_name),
        )
        TozzoTextField(
            form.description,
            { typed -> viewModel.editHeader { it.copy(description = typed.take(MAX_TEXT)) } },
            stringResource(R.string.so_work_description),
        )
        TozzoButton(
            "${stringResource(R.string.so_due_at)}: ${form.dueDate?.let(::shortDate) ?: "—"}",
            { pickingDate = true },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
        if (form.dueDate != null) {
            TozzoButton(
                stringResource(R.string.so_clear_date),
                { viewModel.editHeader { it.copy(dueDate = null) } },
                variant = ButtonVariant.Ghost,
            )
        }
        Column {
            val none = stringResource(R.string.so_no_responsible)
            TozzoButton(
                "${stringResource(R.string.so_responsible)}: " +
                    (users.firstOrNull { it.id == form.responsibleId }?.name ?: none),
                { pickingUser = true },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
            )
            DropdownMenu(pickingUser, { pickingUser = false }) {
                (listOf(null) + users).forEach { user ->
                    DropdownMenuItem(
                        text = { Text(user?.name ?: none) },
                        onClick = {
                            pickingUser = false
                            viewModel.editHeader { it.copy(responsibleId = user?.id) }
                        },
                    )
                }
            }
        }
        if (failed) Failure()
        SaveRow(form.valid, viewModel::saveHeader, viewModel::closeHeader)
    }
    if (pickingDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = form.dueDate?.let(::dateMillis))
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TozzoButton(
                    stringResource(R.string.common_save),
                    {
                        pickingDate = false
                        state.selectedDateMillis?.let { millis ->
                            viewModel.editHeader { it.copy(dueDate = millisDate(millis)) }
                        }
                    },
                )
            },
        ) { DatePicker(state) }
    }
}

@Suppress("LongMethod")
@Composable
private fun LinesScreen(
    form: LinesForm,
    failed: Boolean,
    viewModel: ServiceOrdersViewModel,
) {
    fun change(
        index: Int,
        edit: (DraftLine) -> DraftLine,
    ) = viewModel.editLines { f -> f.copy(lines = f.lines.mapIndexed { i, d -> if (i == index) edit(d) else d }) }
    FormColumn {
        Text(
            stringResource(if (form.supplements) R.string.so_supplements else R.string.so_quote),
            style = MaterialTheme.typography.titleLarge,
        )
        Outline(R.string.so_add_product) { viewModel.editLines { it.copy(picker = Picker.PRODUCT) } }
        Outline(R.string.so_add_service) { viewModel.editLines { it.copy(picker = Picker.SERVICE) } }
        Outline(R.string.so_add_labor) {
            viewModel.editLines {
                it.copy(lines = it.lines + DraftLine(OrderLine(description = "", unitPriceCents = 0)))
            }
        }
        if (form.lines.isEmpty()) Text(stringResource(R.string.so_empty_items))
        form.lines.forEachIndexed { index, draft ->
            val line = draft.line
            TozzoCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (line.productId != null || line.serviceId != null) {
                        Text(line.description, style = MaterialTheme.typography.titleMedium)
                    } else {
                        TozzoTextField(
                            line.description,
                            { typed ->
                                change(index) { it.copy(line = it.line.copy(description = typed.take(MAX_LINE_NAME))) }
                            },
                            stringResource(R.string.so_line_name),
                        )
                    }
                    TozzoTextField(
                        line.details.orEmpty(),
                        { typed ->
                            change(index) {
                                it.copy(line = it.line.copy(details = typed.take(MAX_TEXT).ifEmpty { null }))
                            }
                        },
                        stringResource(R.string.so_line_details),
                    )
                    TozzoTextField(
                        draft.quantity,
                        { typed ->
                            change(index) { d ->
                                d.copy(quantity = typed.filter { it in '0'..'9' }.take(MAX_QUANTITY_DIGITS))
                            }
                        },
                        stringResource(R.string.so_quantity),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    // A product line always takes the price of the product.
                    TozzoTextField(
                        draft.price,
                        { typed -> change(index) { it.copy(price = cleanPrice(typed, it.price)) } },
                        stringResource(R.string.so_unit_price),
                        enabled = line.productId == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = rememberCentsTransformation(),
                    )
                    Outline(R.string.so_remove) {
                        viewModel.editLines { f -> f.copy(lines = f.lines.filterIndexed { i, _ -> i != index }) }
                    }
                }
            }
        }
        if (failed) Failure()
        SaveRow(form.valid, viewModel::saveLines, viewModel::closeLines)
    }
}

@Composable
private fun PickerScreen(
    form: LinesForm,
    choices: List<Choice>,
    viewModel: ServiceOrdersViewModel,
) {
    val needle = foldForSearch(form.search)
    val shown = choices.filter { needle.isEmpty() || foldForSearch(it.name).contains(needle) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TozzoTextField(
            form.search,
            { typed -> viewModel.editLines { it.copy(search = typed) } },
            stringResource(
                if (form.picker == Picker.PRODUCT) R.string.so_search_products else R.string.so_search_services,
            ),
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { choice ->
                TozzoCard(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.pick(choice) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(choice.name, Modifier.weight(1f))
                        choice.priceCents?.let { MoneyText(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SaveRow(
    valid: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TozzoButton(
            stringResource(R.string.common_cancel),
            onCancel,
            Modifier.weight(1f),
            variant = ButtonVariant.Outline,
        )
        TozzoButton(stringResource(R.string.common_save), onSave, Modifier.weight(1f), enabled = valid)
    }
}

@Composable
private fun Section(
    @StringRes title: Int,
) = Text(stringResource(title), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Failure() = Text(stringResource(R.string.so_save_error), color = MaterialTheme.colorScheme.error)

@Composable
private fun Primary(
    @StringRes text: Int,
    onClick: () -> Unit,
) = TozzoButton(stringResource(text), onClick, Modifier.fillMaxWidth())

@Composable
private fun Outline(
    @StringRes text: Int,
    onClick: () -> Unit,
) = TozzoButton(stringResource(text), onClick, Modifier.fillMaxWidth(), variant = ButtonVariant.Outline)

@StringRes
private fun statusLabel(status: ServiceOrderStatus): Int =
    when (status) {
        ServiceOrderStatus.ABERTA -> R.string.so_status_aberta
        ServiceOrderStatus.ORCADA -> R.string.so_status_orcada
        ServiceOrderStatus.APROVADA -> R.string.so_status_aprovada
        ServiceOrderStatus.EM_EXECUCAO -> R.string.so_status_em_execucao
        ServiceOrderStatus.CONCLUIDA -> R.string.so_status_concluida
        ServiceOrderStatus.CANCELADA -> R.string.so_status_cancelada
    }

private const val DATE_LENGTH = 10
private const val MILLIS_PER_DAY = 86_400_000L

/** `YYYY-MM-DD` in the date format of the device. */
private fun shortDate(date: String): String =
    runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)) }
        .getOrDefault(date)

private fun dateMillis(date: String): Long? =
    runCatching { LocalDate.parse(date).toEpochDay() * MILLIS_PER_DAY }.getOrNull()

private fun millisDate(millis: Long): String =
    Instant
        .ofEpochMilli(millis)
        .atOffset(ZoneOffset.UTC)
        .toLocalDate()
        .toString()
