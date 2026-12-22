package uk.tozzo.app.feature.serviceorders

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.core.data.OrderHeader
import uk.tozzo.app.core.data.OrderLine
import uk.tozzo.app.core.data.SaleRepository
import uk.tozzo.app.core.data.ServiceOrderStatus
import uk.tozzo.app.core.data.ServiceOrders
import uk.tozzo.app.core.data.linesTotalCents
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.core.sync.PendingOp
import uk.tozzo.app.core.sync.UploadMapper
import uk.tozzo.app.core.sync.toPendingOp
import uk.tozzo.app.domain.Role
import uk.tozzo.app.testing.CrudRecorder
import uk.tozzo.app.testing.MemoryStore
import uk.tozzo.app.testing.RobolectricSql
import uk.tozzo.app.testing.foodOwnerBinding
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ServiceOrdersTest {
    private val sql = RobolectricSql()

    private fun deviceBinding(role: Role) =
        DeviceBinding(MemoryStore()).also { runBlocking { it.save(foodOwnerBinding(role)) } }

    private fun commands() =
        runBlocking {
            sql.getAll("SELECT action, due_at, items_json FROM service_order_commands ORDER BY rowid") {
                Triple(it.string("action"), it.string("due_at"), it.string("items_json"))
            }
        }

    @Test
    fun aWholeJobOfflineQueuesOneCommandPerActionAndShowsItsEffect() =
        runBlocking {
            val orders =
                ServiceOrders(
                    sql,
                    deviceBinding(Role.OWNER),
                    Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC),
                )
            val id = orders.create(OrderHeader(" Ana ", "Fix", dueDate = "2027-01-10"))
            val labor = OrderLine(description = "Labor", quantity = 2, unitPriceCents = 1050)
            orders.quote(id, listOf(labor))
            orders.approve(id)
            orders.start(id)
            orders.supplements(id, listOf(labor.copy(quantity = 1)))
            orders.approveSupplements(id)
            orders.complete(id)

            val order = orders.order(id).first()!!
            assertEquals(ServiceOrderStatus.CONCLUIDA, order.status)
            assertEquals("Ana", order.customerName)
            assertEquals("2027-01-10", order.dueDate)
            assertEquals(3150L, order.items.linesTotalCents())
            assertEquals(2100L, order.acceptedQuote!!.linesTotalCents())
            assertTrue(order.pendingItems.isEmpty())
            assertEquals(
                listOf("CREATE", "QUOTE", "APPROVE", "START", "SUPPLEMENTS", "APPROVE_SUPPLEMENTS", "COMPLETE"),
                commands().map { it.first },
            )
            assertEquals("2027-01-10T00:00:00.000Z", commands().first().second)
        }

    @Test
    fun aCancelledOrderReopensToWhereItWas() =
        runBlocking {
            var now = Instant.parse("2026-12-22T12:00:00Z")
            val clock =
                object : Clock() {
                    override fun getZone() = ZoneOffset.UTC

                    override fun withZone(zone: java.time.ZoneId) = this

                    override fun instant() = now.also { now = it.plusSeconds(1) }
                }
            val orders = ServiceOrders(sql, deviceBinding(Role.OWNER), clock)
            val id = orders.create(OrderHeader("Ana", "Fix"))
            orders.quote(id, listOf(OrderLine(description = "Labor", unitPriceCents = 100)))
            orders.cancel(id)
            orders.reopen(id)
            assertEquals(ServiceOrderStatus.ORCADA, orders.order(id).first()!!.status)
            orders.delete(id)
            assertNull(orders.order(id).first())
            assertEquals("DELETE", commands().last().first)
        }

    @Test
    fun theQueueThePowerSyncKeepsUploadsOnlyTheCommandsWithTheirItems() =
        runBlocking {
            val queue = CrudRecorder(sql)
            val orders = ServiceOrders(queue, deviceBinding(Role.OWNER), Clock.systemUTC())
            val labor = listOf(OrderLine(description = "Labor", unitPriceCents = 100))
            val id = orders.create(OrderHeader("Ana", "Fix"))
            orders.quote(id, labor)
            orders.approve(id)
            orders.supplements(id, labor)
            val other = orders.create(OrderHeader("Bia", "Wash"))
            orders.delete(other)

            val sent = queue.entries.mapNotNull { UploadMapper.toJson(it.toPendingOp(), "d") }

            assertTrue(sent.all { it["table"]!!.jsonPrimitive.content == "service_order_commands" })
            val data = sent.map { it["data"]!!.jsonObject }
            assertEquals(
                listOf("CREATE", "QUOTE", "APPROVE", "SUPPLEMENTS", "CREATE", "DELETE"),
                data.map { it["action"]!!.jsonPrimitive.content },
            )
            assertEquals(listOf(1, 3), data.indices.filter { data[it]["items"] != null })
        }

    @Test
    fun aSaleWithOnlyServiceLinesShowsThem() =
        runBlocking {
            sql.execute("INSERT INTO sales (id, total, sold_at) VALUES ('s1', '30.00', '2026-12-22 12:00:00.000')")
            sql.execute(
                "INSERT INTO sale_service_items (id, sale_id, description, quantity, unit_price) " +
                    "VALUES ('v1', 's1', 'Labor', 2, '15.00')",
            )
            val sale = SaleRepository(sql).sale("s1").first()!!
            assertEquals(listOf("Labor" to 2), sale.lines.map { it.productName to it.quantity })
            assertEquals(3000L, sale.totalCents)
        }

    @Test
    fun theLinesKeepTheOrderTheyWereTypedIn() =
        runBlocking {
            val orders = ServiceOrders(sql, deviceBinding(Role.OWNER), Clock.systemUTC())
            val names = List(8) { "line $it" }
            val id = orders.create(OrderHeader("Ana", "Fix"))
            orders.quote(id, names.map { OrderLine(description = it, unitPriceCents = 1) })
            assertEquals(
                names,
                orders
                    .order(id)
                    .first()!!
                    .items
                    .map { it.description },
            )
        }

    @Test
    fun onlyTheCommandGoesUp() {
        for (table in listOf("service_orders", "service_order_items", "service_order_events")) {
            assertNull(UploadMapper.toJson(PendingOp(1, "PUT", table, "x", mapOf("status" to "ABERTA")), "d"))
        }
        val data =
            UploadMapper
                .toJson(
                    PendingOp(
                        2,
                        "PUT",
                        "service_order_commands",
                        "c1",
                        mapOf("order_id" to "o1", "action" to "QUOTE", "items_json" to """[{"quantity":1}]"""),
                    ),
                    "d",
                )!!["data"]!!
                .jsonObject
        assertEquals("o1", data["order_id"]!!.jsonPrimitive.content)
        assertEquals(1, data["items"]!!.jsonArray.size)
        assertNull(data["items_json"])
    }
}
