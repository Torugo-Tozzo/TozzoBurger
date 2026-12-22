package uk.tozzo.app.feature.serviceorders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.core.data.Choice
import uk.tozzo.app.core.data.OrderEvent
import uk.tozzo.app.core.data.OrderHeader
import uk.tozzo.app.core.data.OrderLine
import uk.tozzo.app.core.data.OrderSale
import uk.tozzo.app.core.data.ServiceOrderStatus
import uk.tozzo.app.core.data.ServiceOrderView
import uk.tozzo.app.core.data.ServiceOrders
import uk.tozzo.app.core.data.foldForSearch
import javax.inject.Inject

/** The header form; [id] null is a new order. */
data class HeaderForm(
    val id: String? = null,
    val customerName: String = "",
    val description: String = "",
    val dueDate: String? = null,
    val responsibleId: String? = null,
) {
    val valid get() = customerName.isNotBlank() && description.isNotBlank()
}

/** A line being typed: the quantity and the price (in cents) stay digits until saved. */
data class DraftLine(
    val line: OrderLine,
    val quantity: String = line.quantity.toString(),
    val price: String = line.unitPriceCents.toString(),
) {
    val result: OrderLine?
        get() {
            val q = quantity.toIntOrNull()?.takeIf { it > 0 } ?: return null
            if (line.description.isBlank()) return null
            return line.copy(quantity = q, unitPriceCents = price.toLongOrNull() ?: return null)
        }
}

enum class Picker { PRODUCT, SERVICE }

/** The line editor of the quote, or of the pending supplements. */
data class LinesForm(
    val orderId: String,
    val supplements: Boolean,
    val lines: List<DraftLine>,
    val picker: Picker? = null,
    val search: String = "",
) {
    /** A quote needs a line; an empty list of supplements discards them. */
    val valid get() = lines.all { it.result != null } && (supplements || lines.isNotEmpty())
}

data class Detail(
    val order: ServiceOrderView,
    val events: List<OrderEvent>,
    val sale: OrderSale?,
)

/** What the list shows: the execution stage only has accepted orders. */
fun visibleOrders(
    all: List<ServiceOrderView>,
    execution: Boolean,
    openOnly: Boolean,
    search: String,
): List<ServiceOrderView> {
    val open =
        if (execution) {
            setOf(ServiceOrderStatus.APROVADA, ServiceOrderStatus.EM_EXECUCAO)
        } else {
            setOf(ServiceOrderStatus.ABERTA, ServiceOrderStatus.ORCADA)
        }
    val needle = foldForSearch(search)
    return all.filter {
        (!execution || it.accepted) &&
            (!openOnly || it.status in open) &&
            (needle.isEmpty() || foldForSearch("${it.customerName} ${it.description}").contains(needle))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
@HiltViewModel
class ServiceOrdersViewModel
    @Inject
    constructor(
        private val repository: ServiceOrders,
    ) : ViewModel() {
        private val selectedState = MutableStateFlow<String?>(null)
        private val headerState = MutableStateFlow<HeaderForm?>(null)
        private val linesState = MutableStateFlow<LinesForm?>(null)
        private val failedState = MutableStateFlow(false)
        private val busy = MutableStateFlow(false)

        val header: StateFlow<HeaderForm?> = headerState.asStateFlow()
        val lines: StateFlow<LinesForm?> = linesState.asStateFlow()

        /** The last action could not be written. */
        val failed: StateFlow<Boolean> = failedState.asStateFlow()

        /** Null until the first read. */
        val orders: StateFlow<List<ServiceOrderView>?> = repository.orders().state(null)
        val users: StateFlow<List<Choice>> = repository.users().state(emptyList())
        val products: StateFlow<List<Choice>> = repository.products().state(emptyList())
        val services: StateFlow<List<Choice>> = repository.services().state(emptyList())

        val detail: StateFlow<Detail?> =
            selectedState
                .flatMapLatest { id ->
                    if (id == null) {
                        flowOf(null)
                    } else {
                        combine(
                            repository.order(id),
                            repository.events(id),
                            repository.sale(id),
                        ) { order, events, sale ->
                            order?.let { Detail(it, events, sale) }
                        }
                    }
                }.state(null)

        val selected: StateFlow<String?> = selectedState.asStateFlow()

        private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.Eagerly, initial)

        fun select(id: String?) {
            selectedState.value = id
            failedState.value = false
        }

        fun openHeader(order: ServiceOrderView?) {
            headerState.value =
                order?.let { HeaderForm(it.id, it.customerName, it.description, it.dueDate, it.responsibleId) }
                    ?: HeaderForm()
        }

        fun editHeader(change: (HeaderForm) -> HeaderForm) = headerState.update { it?.let(change) }

        fun closeHeader() {
            headerState.value = null
        }

        fun saveHeader() {
            val form = headerState.value?.takeIf { it.valid } ?: return
            val header = OrderHeader(form.customerName, form.description, form.dueDate, form.responsibleId)
            run {
                if (form.id == null) {
                    selectedState.value = repository.create(header)
                } else {
                    repository.update(form.id, header)
                }
                headerState.value = null
            }
        }

        fun openLines(
            order: ServiceOrderView,
            supplements: Boolean,
        ) {
            val current = if (supplements) order.pendingItems else order.items
            linesState.value = LinesForm(order.id, supplements, current.map { DraftLine(it) })
        }

        fun editLines(change: (LinesForm) -> LinesForm) = linesState.update { it?.let(change) }

        fun closeLines() {
            linesState.value = null
        }

        /** A line of a product or a service of the catalog. */
        fun pick(choice: Choice) =
            linesState.update { form ->
                val picker = form?.picker ?: return@update form
                val line =
                    OrderLine(
                        productId = choice.id.takeIf { picker == Picker.PRODUCT },
                        serviceId = choice.id.takeIf { picker == Picker.SERVICE },
                        description = choice.name,
                        details = choice.details,
                        unitPriceCents = choice.priceCents ?: 0L,
                    )
                form.copy(lines = form.lines + DraftLine(line), picker = null, search = "")
            }

        fun saveLines() {
            val form = linesState.value?.takeIf { it.valid } ?: return
            val result = form.lines.mapNotNull { it.result }
            run {
                if (form.supplements) {
                    repository.supplements(form.orderId, result)
                } else {
                    repository.quote(form.orderId, result)
                }
                linesState.value = null
            }
        }

        fun approve(id: String) = run { repository.approve(id) }

        fun start(id: String) = run { repository.start(id) }

        fun complete(id: String) = run { repository.complete(id) }

        fun cancel(id: String) = run { repository.cancel(id) }

        fun reopen(id: String) = run { repository.reopen(id) }

        fun approveSupplements(id: String) = run { repository.approveSupplements(id) }

        fun discardSupplements(id: String) = run { repository.supplements(id, emptyList()) }

        fun delete(id: String) =
            run {
                repository.delete(id)
                selectedState.value = null
            }

        // One action at a time: a second tap would queue the command twice.
        private fun run(action: suspend () -> Unit) {
            if (!busy.compareAndSet(expect = false, update = true)) return
            failedState.value = false
            viewModelScope.launch {
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failedState.value = true
                } finally {
                    busy.value = false
                }
            }
        }
    }
