@file:Suppress("TooManyFunctions")

package uk.tozzo.app.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import uk.tozzo.app.core.network.ApiJson
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.domain.DbTime
import uk.tozzo.app.domain.Money
import java.time.Clock
import java.util.UUID
import javax.inject.Inject

/** The statuses as the database keeps them. */
enum class ServiceOrderStatus { ABERTA, ORCADA, APROVADA, EM_EXECUCAO, CONCLUIDA, CANCELADA }

/** The history actions as the database keeps them. */
enum class ServiceOrderAction {
    CRIAR,
    ORCAR,
    APROVAR,
    INICIAR,
    CONCLUIR,
    CANCELAR,
    REABRIR,
    ADICIONAIS,
    APROVAR_ADICIONAIS,
}

/** A line of a quote, of the items or of the pending supplements. */
data class OrderLine(
    val productId: String? = null,
    val serviceId: String? = null,
    val description: String,
    val details: String? = null,
    val quantity: Int = 1,
    val unitPriceCents: Long,
    val isSupplement: Boolean = false,
)

fun List<OrderLine>.linesTotalCents(): Long = sumOf { it.unitPriceCents * it.quantity }

data class ServiceOrderView(
    val id: String,
    val customerName: String,
    val description: String,
    val status: ServiceOrderStatus,
    /** `YYYY-MM-DD`; the web keeps due dates at midnight UTC. */
    val dueDate: String?,
    val responsibleId: String?,
    val updatedAt: String,
    val items: List<OrderLine>,
    /** Null until the quote is approved. */
    val acceptedQuote: List<OrderLine>?,
    val pendingItems: List<OrderLine>,
) {
    val accepted: Boolean
        get() =
            acceptedQuote != null ||
                status in
                setOf(ServiceOrderStatus.APROVADA, ServiceOrderStatus.EM_EXECUCAO, ServiceOrderStatus.CONCLUIDA)
}

data class OrderEvent(
    val action: ServiceOrderAction?,
    val toStatus: ServiceOrderStatus,
    val createdAt: String,
)

data class OrderSale(
    val id: String,
    val isCancelled: Boolean,
)

/** The header the user types. */
data class OrderHeader(
    val customerName: String,
    val description: String,
    val dueDate: String? = null,
    val responsibleId: String? = null,
)

data class Choice(
    val id: String,
    val name: String,
    val details: String? = null,
    val priceCents: Long? = null,
)

private const val ORDER_SQL =
    "SELECT id, customer_name, description, status, due_at, responsible_id, updated_at, accepted_quote, " +
        "pending_items FROM service_orders"

private const val ITEM_SQL =
    "SELECT service_order_id, product_id, service_id, description, details, quantity, unit_price, is_supplement " +
        "FROM service_order_items"

/**
 * Service orders of the local database. Every action queues one row of `service_order_commands` (the only thing
 * that is uploaded) and applies its effect to the synced tables, so the next action works offline. The server
 * runs the commands again with its own rules and the download replaces the local effect.
 */
@Suppress("TooManyFunctions")
class ServiceOrders
    @Inject
    constructor(
        private val sql: LocalSql,
        private val binding: DeviceBinding,
        private val clock: Clock,
    ) {
        fun orders(): Flow<List<ServiceOrderView>> =
            combine(
                sql.watch("$ORDER_SQL ORDER BY julianday(updated_at) DESC, id", map = ::toOrder),
                sql.watch("$ITEM_SQL ORDER BY julianday(created_at), id", map = ::toItem),
            ) { orders, items ->
                val byOrder = items.groupBy({ it.first }, { it.second })
                orders.map { it.copy(items = byOrder[it.id].orEmpty()) }
            }

        fun order(id: String): Flow<ServiceOrderView?> = orders().map { all -> all.firstOrNull { it.id == id } }

        fun events(id: String): Flow<List<OrderEvent>> =
            sql.watch(
                "SELECT action, to_status, created_at FROM service_order_events WHERE service_order_id = ? " +
                    "ORDER BY julianday(created_at), id",
                listOf(id),
            ) { row ->
                OrderEvent(
                    action = ServiceOrderAction.entries.firstOrNull { it.name == row.string("action") },
                    toStatus = status(row.string("to_status")),
                    createdAt = row.string("created_at").orEmpty(),
                )
            }

        /** The sale of a completed order; it only exists after the completion reaches the server. */
        fun sale(id: String): Flow<OrderSale?> =
            sql
                .watch("SELECT id, is_cancelled FROM sales WHERE service_order_id = ?", listOf(id)) {
                    OrderSale(it.string("id").orEmpty(), it.long("is_cancelled") == 1L)
                }.map { it.firstOrNull() }

        /** Users of the establishment, for the responsible of an order. */
        fun users(): Flow<List<Choice>> =
            sql.watch("SELECT id, name FROM users ORDER BY name COLLATE NOCASE, id") {
                Choice(it.string("id").orEmpty(), it.string("name").orEmpty())
            }

        fun products(): Flow<List<Choice>> =
            sql.watch(
                "SELECT id, name, ingredients, price FROM products WHERE deleted_at IS NULL " +
                    "ORDER BY name COLLATE NOCASE, id",
            ) {
                Choice(
                    it.string("id").orEmpty(),
                    it.string("name").orEmpty(),
                    it.string("ingredients"),
                    Money.parseDecimalToCents(it.string("price")),
                )
            }

        fun services(): Flow<List<Choice>> =
            sql.watch(
                "SELECT id, name, description, reference_price FROM services ORDER BY name COLLATE NOCASE, id",
            ) {
                Choice(
                    it.string("id").orEmpty(),
                    it.string("name").orEmpty(),
                    it.string("description"),
                    Money.parseDecimalToCents(it.string("reference_price")),
                )
            }

        suspend fun create(header: OrderHeader): String {
            val id = UUID.randomUUID().toString()
            val h = header.clean()
            val now = now()
            sql.writeTransaction { tx ->
                tx.execute(
                    "INSERT INTO service_orders (id, customer_name, description, status, due_at, responsible_id, " +
                        "created_at, updated_at, pending_items) VALUES (?, ?, ?, ?, ?, ?, ?, ?, '[]')",
                    listOf(
                        id,
                        h.customerName,
                        h.description,
                        ServiceOrderStatus.ABERTA.name,
                        h.dueDate?.let(::dueAt),
                        h.responsibleId,
                        now,
                        now,
                    ),
                )
                tx.event(id, ServiceOrderAction.CRIAR, ServiceOrderStatus.ABERTA, now)
                tx.command(id, "CREATE", h)
            }
            return id
        }

        suspend fun update(
            id: String,
            header: OrderHeader,
        ) {
            val h = header.clean()
            val order = current(id)
            check(order.status != ServiceOrderStatus.CONCLUIDA && order.status != ServiceOrderStatus.CANCELADA)
            sql.writeTransaction { tx ->
                tx.execute(
                    "UPDATE service_orders SET customer_name = ?, description = ?, due_at = ?, responsible_id = ?, " +
                        "updated_at = ? WHERE id = ?",
                    listOf(h.customerName, h.description, h.dueDate?.let(::dueAt), h.responsibleId, now(), id),
                )
                tx.command(id, "UPDATE", h)
            }
        }

        /** Replaces the quote; only before one is accepted. */
        suspend fun quote(
            id: String,
            lines: List<OrderLine>,
        ) {
            require(lines.isNotEmpty())
            val order = current(id)
            check(!order.accepted && order.status in setOf(ServiceOrderStatus.ABERTA, ServiceOrderStatus.ORCADA))
            act(order, "QUOTE", ServiceOrderAction.ORCAR, ServiceOrderStatus.ORCADA, lines) { tx, now ->
                tx.execute("DELETE FROM service_order_items WHERE service_order_id = ?", listOf(id))
                tx.insertItems(id, lines, now)
            }
        }

        suspend fun approve(id: String) {
            val order = current(id)
            check(order.status == ServiceOrderStatus.ORCADA && order.items.isNotEmpty())
            act(order, "APPROVE", ServiceOrderAction.APROVAR, ServiceOrderStatus.APROVADA) { tx, _ ->
                tx.execute(
                    "UPDATE service_orders SET accepted_quote = ? WHERE id = ?",
                    listOf(snapshot(order.items.map { it.copy(serviceId = null) }), id),
                )
            }
        }

        suspend fun start(id: String) {
            val order = current(id)
            check(order.status == ServiceOrderStatus.APROVADA)
            act(order, "START", ServiceOrderAction.INICIAR, ServiceOrderStatus.EM_EXECUCAO)
        }

        /** Replaces the pending supplements; an empty list discards them. */
        suspend fun supplements(
            id: String,
            lines: List<OrderLine>,
        ) {
            val order = openForSupplements(id)
            val pending = lines.map { it.copy(isSupplement = true) }
            act(order, "SUPPLEMENTS", ServiceOrderAction.ADICIONAIS, order.status, pending) { tx, _ ->
                tx.execute("UPDATE service_orders SET pending_items = ? WHERE id = ?", listOf(snapshot(pending), id))
            }
        }

        suspend fun approveSupplements(id: String) {
            val order = openForSupplements(id)
            check(order.pendingItems.isNotEmpty())
            act(order, "APPROVE_SUPPLEMENTS", ServiceOrderAction.APROVAR_ADICIONAIS, order.status) { tx, now ->
                tx.insertItems(id, order.pendingItems, now)
                tx.execute("UPDATE service_orders SET pending_items = '[]' WHERE id = ?", listOf(id))
            }
        }

        suspend fun complete(id: String) {
            val order = current(id)
            check(order.status == ServiceOrderStatus.EM_EXECUCAO && order.pendingItems.isEmpty())
            act(order, "COMPLETE", ServiceOrderAction.CONCLUIR, ServiceOrderStatus.CONCLUIDA)
        }

        suspend fun cancel(id: String) {
            val order = current(id)
            check(order.status != ServiceOrderStatus.CONCLUIDA && order.status != ServiceOrderStatus.CANCELADA)
            act(order, "CANCEL", ServiceOrderAction.CANCELAR, ServiceOrderStatus.CANCELADA)
        }

        /** A completed order goes back to execution; a cancelled one to the status it had before. */
        suspend fun reopen(id: String) {
            val order = current(id)
            val target =
                when (order.status) {
                    ServiceOrderStatus.CONCLUIDA -> ServiceOrderStatus.EM_EXECUCAO
                    ServiceOrderStatus.CANCELADA ->
                        sql
                            .getAll(
                                "SELECT to_status FROM service_order_events WHERE service_order_id = ? " +
                                    "AND to_status <> 'CANCELADA' ORDER BY julianday(created_at) DESC, id DESC LIMIT 1",
                                listOf(id),
                            ) { status(it.string("to_status")) }
                            .firstOrNull() ?: ServiceOrderStatus.ABERTA
                    else -> error("the order cannot be reopened")
                }
            act(order, "REOPEN", ServiceOrderAction.REABRIR, target)
        }

        /** Only an order whose quote was never accepted. */
        suspend fun delete(id: String) {
            val order = current(id)
            check(!order.accepted)
            sql.writeTransaction { tx ->
                tx.command(id, "DELETE", order.header())
                tx.execute("DELETE FROM service_order_items WHERE service_order_id = ?", listOf(id))
                tx.execute("DELETE FROM service_order_events WHERE service_order_id = ?", listOf(id))
                tx.execute("DELETE FROM service_orders WHERE id = ?", listOf(id))
            }
        }

        private suspend fun current(id: String): ServiceOrderView {
            val order =
                checkNotNull(sql.getAll("$ORDER_SQL WHERE id = ?", listOf(id), ::toOrder).firstOrNull()) {
                    "the order does not exist"
                }
            val items =
                sql.getAll(
                    "$ITEM_SQL WHERE service_order_id = ? ORDER BY julianday(created_at), id",
                    listOf(id),
                    ::toItem,
                )
            return order.copy(items = items.map { it.second })
        }

        private suspend fun openForSupplements(id: String): ServiceOrderView {
            val order = current(id)
            check(order.status == ServiceOrderStatus.APROVADA || order.status == ServiceOrderStatus.EM_EXECUCAO)
            return order
        }

        private suspend fun act(
            order: ServiceOrderView,
            command: String,
            action: ServiceOrderAction,
            to: ServiceOrderStatus,
            lines: List<OrderLine>? = null,
            effect: suspend (SqlTx, String) -> Unit = { _, _ -> },
        ) {
            val now = now()
            sql.writeTransaction { tx ->
                effect(tx, now)
                tx.execute(
                    "UPDATE service_orders SET status = ?, updated_at = ? WHERE id = ?",
                    listOf(to.name, now, order.id),
                )
                tx.event(order.id, action, to, now)
                tx.command(order.id, command, order.header(), lines)
            }
        }

        private suspend fun SqlTx.command(
            orderId: String,
            action: String,
            header: OrderHeader,
            lines: List<OrderLine>? = null,
        ) = execute(
            // The header goes with every command: CREATE and UPDATE use it, and a refusal names the customer.
            "INSERT INTO service_order_commands (id, order_id, action, customer_name, description, due_at, " +
                "responsible_id, items_json) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            listOf(
                UUID.randomUUID().toString(),
                orderId,
                action,
                header.customerName,
                header.description,
                header.dueDate?.let { "${it}T00:00:00.000Z" },
                header.responsibleId,
                lines?.let(::commandItems),
            ),
        )

        private suspend fun SqlTx.event(
            orderId: String,
            action: ServiceOrderAction,
            to: ServiceOrderStatus,
            now: String,
        ) = execute(
            "INSERT INTO service_order_events (id, service_order_id, to_status, action, user_id, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?)",
            listOf(UUID.randomUUID().toString(), orderId, to.name, action.name, binding.requireUserId(), now),
        )

        private suspend fun SqlTx.insertItems(
            orderId: String,
            lines: List<OrderLine>,
            now: String,
        ) = lines.forEachIndexed { index, line ->
            execute(
                "INSERT INTO service_order_items (id, service_order_id, product_id, service_id, kind, description, " +
                    "details, quantity, unit_price, is_supplement, created_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                listOf(
                    UUID.randomUUID().toString(),
                    orderId,
                    line.productId,
                    line.serviceId,
                    kind(line),
                    line.description,
                    line.details,
                    line.quantity,
                    Money.centsToDecimal(line.unitPriceCents),
                    if (line.isSupplement) 1 else 0,
                    // One millisecond apart: the lines are listed in the order they were typed.
                    DbTime.format(checkNotNull(DbTime.parse(now)).plusMillis(index.toLong())),
                ),
            )
        }

        private fun now() = DbTime.format(clock.instant())

        private fun dueAt(date: String) = "$date 00:00:00.000"
    }

private fun OrderHeader.clean() =
    OrderHeader(customerName.trim(), description.trim(), dueDate, responsibleId).also {
        require(it.customerName.isNotEmpty() && it.description.isNotEmpty())
    }

private fun ServiceOrderView.header() = OrderHeader(customerName, description, dueDate, responsibleId)

private fun status(raw: String?) =
    ServiceOrderStatus.entries.firstOrNull { it.name == raw } ?: ServiceOrderStatus.ABERTA

private fun toOrder(row: SqlRow) =
    ServiceOrderView(
        id = row.string("id").orEmpty(),
        customerName = row.string("customer_name").orEmpty(),
        description = row.string("description").orEmpty(),
        status = status(row.string("status")),
        dueDate = row.string("due_at")?.take(DATE_LENGTH),
        responsibleId = row.string("responsible_id"),
        updatedAt = row.string("updated_at").orEmpty(),
        items = emptyList(),
        acceptedQuote = row.string("accepted_quote")?.let(::parseSnapshot),
        pendingItems = row.string("pending_items")?.let(::parseSnapshot).orEmpty(),
    )

private fun toItem(row: SqlRow) =
    row.string("service_order_id").orEmpty() to
        OrderLine(
            productId = row.string("product_id"),
            serviceId = row.string("service_id"),
            description = row.string("description").orEmpty(),
            details = row.string("details"),
            quantity = row.long("quantity")?.toInt() ?: 0,
            unitPriceCents = Money.parseDecimalToCents(row.string("unit_price")) ?: 0L,
            isSupplement = row.long("is_supplement") == 1L,
        )

private const val DATE_LENGTH = 10

private fun kind(line: OrderLine) = if (line.productId != null) "PRODUCT" else "SERVICE"

private fun JsonObjectBuilder.text(
    key: String,
    value: String?,
) = put(key, value?.let(::JsonPrimitive) ?: JsonNull)

/** The `acceptedQuote` and `pendingItems` JSON of the server (prices in currency units). */
private fun snapshot(lines: List<OrderLine>): String =
    buildJsonArray {
        lines.forEach {
            add(
                buildJsonObject {
                    text("productId", it.productId)
                    text("serviceOfferingId", it.serviceId)
                    put("kind", kind(it))
                    put("description", it.description)
                    text("details", it.details)
                    put("quantity", it.quantity)
                    put("unitPrice", Money.centsToDecimal(it.unitPriceCents))
                    put("isSupplement", it.isSupplement)
                },
            )
        }
    }.toString()

private fun JsonObject.value(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

private fun parseSnapshot(json: String): List<OrderLine> =
    ApiJson.parseToJsonElement(json).jsonArray.map { element ->
        val line = element.jsonObject
        OrderLine(
            productId = line.value("productId"),
            serviceId = line.value("serviceOfferingId"),
            description = line.value("description").orEmpty(),
            details = line.value("details"),
            quantity = line.value("quantity")?.toIntOrNull() ?: 0,
            unitPriceCents = Money.parseDecimalToCents(line.value("unitPrice")) ?: 0L,
            isSupplement = line.value("isSupplement") == "true",
        )
    }

/** The `items` of a QUOTE or SUPPLEMENTS command. */
private fun commandItems(lines: List<OrderLine>): String =
    buildJsonArray {
        lines.forEach {
            add(
                buildJsonObject {
                    it.productId?.let { id -> put("product_id", id) }
                    it.serviceId?.let { id -> put("service_id", id) }
                    put("description", it.description)
                    text("details", it.details)
                    put("quantity", it.quantity)
                    put("unit_price_cents", it.unitPriceCents)
                },
            )
        }
    }.toString()
