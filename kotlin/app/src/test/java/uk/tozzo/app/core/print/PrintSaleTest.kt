package uk.tozzo.app.core.print

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.core.data.SaleLineView
import uk.tozzo.app.core.data.SaleView
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.core.session.DeviceIdentity
import uk.tozzo.app.domain.PrinterWidth
import uk.tozzo.app.domain.ReceiptLabels
import uk.tozzo.app.testing.FakePrinterLink
import uk.tozzo.app.testing.FakePrinterStore
import uk.tozzo.app.testing.MemoryStore
import uk.tozzo.app.testing.RobolectricSql
import uk.tozzo.app.testing.foodOwnerBinding
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class PrintSaleTest {
    private val defaultZone = TimeZone.getDefault()
    private val printer = BluetoothPrinter("AA:BB", "MTP-II")
    private val store = FakePrinterStore(PrinterSettings(printer, PrinterWidth.MM_58))
    private val link = FakePrinterLink()
    private val identity = DeviceIdentity(MemoryStore())
    private val binding = DeviceBinding(MemoryStore())
    private lateinit var sql: RobolectricSql
    private lateinit var printSale: PrintSale

    private val labels =
        ReceiptLabels("pt-BR", "Info", "Número", "Cliente", "Data", "às", "Itens", "Unit", "Conta", "Total", "-", "?")
    private val sale =
        SaleView(
            id = "s1",
            soldAt = Instant.parse("2026-12-24T12:00:00Z"),
            customerName = "Mesa 1",
            sellerName = "Ana",
            payment = null,
            totalCents = 2500,
            isCancelled = false,
            lines = listOf(SaleLineView("X-Burger", 2, 1000), SaleLineView(null, 1, 500)),
        )

    @Before
    fun setUp() {
        // UTC-3: the local midnight is 03:00 UTC.
        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"))
        sql = RobolectricSql()
        val clock = Clock.fixed(Instant.parse("2026-12-24T15:00:00Z"), ZoneOffset.UTC)
        printSale = PrintSale(store, link, PrintLogs(sql, identity, clock), binding)
        bindPlan("FREE")
    }

    @After
    fun tearDown() {
        sql.close()
        TimeZone.setDefault(defaultZone)
    }

    private fun bindPlan(plan: String) = runBlocking { binding.save(foodOwnerBinding().copy(plan = plan)) }

    private fun print() = runBlocking { printSale.print(sale, labels) }

    private fun logs() =
        runBlocking { sql.getAll("SELECT device_id, printed_at FROM print_logs") { it.string("device_id") } }

    private fun seedLogs(
        count: Int,
        printedAt: String,
    ) = runBlocking {
        repeat(count) {
            sql.execute("INSERT INTO print_logs (id, printed_at) VALUES (?, ?)", listOf("$printedAt-$it", printedAt))
        }
    }

    @Test
    fun sendsTheReceiptInThePaperWidthAndLogsIt() {
        assertEquals(PrintResult.Sent, print())

        val (address, text) = link.sent.single()
        assertEquals("AA:BB", address)
        // 32 columns: 8 of "( 2 x ) ", the name, the dots and the total.
        val item = text.lines().first { "X-Burger" in it }
        assertEquals("\u001bE1( 2 x ) X-Burger........R$\u00a020,00\u001bE0", item)
        assertTrue("( 1 x ) ?" in text)
        assertEquals(listOf(runBlocking { identity.id() }), logs())
    }

    @Test
    fun withoutAPrinterNothingIsSent() {
        runBlocking { store.setPrinter(null) }
        assertEquals(PrintResult.NoPrinter, print())
        assertTrue(link.sent.isEmpty() && logs().isEmpty())
    }

    @Test
    fun aFailedPrintIsNotLogged() {
        link.failure = PrinterError.CONNECTION
        assertEquals(PrintResult.Failed(PrinterError.CONNECTION), print())
        assertTrue(logs().isEmpty())
    }

    @Test
    fun theFreePlanStopsAt30PrintsSinceTheLocalMidnight() {
        // Before the local midnight (03:00 UTC): yesterday's, in the server's format.
        seedLogs(40, "2026-12-24T02:59:59.000")
        seedLogs(29, "2026-12-24T03:00:00.000")
        assertEquals(PrintResult.Sent, print())
        assertEquals(PrintResult.LimitReached, print())
        assertEquals(1, link.sent.size)
    }

    @Test
    fun aPaidPlanHasNoLimit() {
        bindPlan("PAGO")
        seedLogs(30, "2026-12-24 14:00:00.000")
        assertEquals(PrintResult.Sent, print())
    }

    @Test
    fun aLogThatCannotBeSavedStillCountsAsPrinted() {
        runBlocking { sql.execute("DROP TABLE print_logs") }
        bindPlan("PAGO")
        assertEquals(PrintResult.Sent, print())
    }
}
