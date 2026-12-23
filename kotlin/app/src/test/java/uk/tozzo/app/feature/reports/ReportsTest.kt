package uk.tozzo.app.feature.reports

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.core.data.ReportRepository
import uk.tozzo.app.domain.ProductLine
import uk.tozzo.app.domain.ProductReport
import uk.tozzo.app.domain.ReportSale
import uk.tozzo.app.domain.peakHour
import uk.tozzo.app.domain.salesByHour
import uk.tozzo.app.testing.RobolectricSql
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class ReportsTest {
    private val sql = RobolectricSql()
    private val day = Instant.parse("2026-12-22T03:00:00Z")
    private val end = Instant.parse("2026-12-23T02:59:59.999Z")

    private suspend fun sale(
        id: String,
        soldAt: String,
        total: String,
        cancelled: Int = 0,
    ) = sql.execute(
        "INSERT INTO sales (id, sold_at, total, is_cancelled) VALUES (?, ?, ?, ?)",
        listOf(id, soldAt, total, cancelled),
    )

    private suspend fun item(
        sale: String,
        product: String,
        quantity: Int,
        price: String,
        deleted: String? = null,
    ) = sql.execute(
        "INSERT INTO sale_items (id, sale_id, product_id, quantity, unit_price, deleted_at) VALUES (?, ?, ?, ?, ?, ?)",
        listOf("$sale-$product-$quantity", sale, product, quantity, price, deleted),
    )

    private suspend fun seed() {
        sql.execute("INSERT INTO products (id, name, product_type_id) VALUES ('a', 'Burger', 'food')")
        sql.execute("INSERT INTO products (id, name, product_type_id) VALUES ('b', 'Juice', 'drink')")
        // The two timestamp formats of the local database, on both edges of the local day.
        sale("first", "2026-12-22 03:00:00.000", "25.30")
        sale("last", "2026-12-23T02:59:59.500000", "7.50")
        sale("before", "2026-12-22 02:59:59.999", "99.00")
        sale("after", "2026-12-23T03:00:00", "99.00")
        sale("cancelled", "2026-12-22 12:00:00.000", "99.00", cancelled = 1)
        item("first", "a", 2, "10.10")
        item("first", "b", 1, "5.10")
        item("first", "a", 9, "10.10", deleted = "2026-12-22 04:00:00.000")
        item("last", "b", 1, "7.50")
        item("before", "a", 1, "99.00")
        item("after", "a", 1, "99.00")
        item("cancelled", "a", 1, "99.00")
    }

    @Test
    fun countsLiveItemsOfLiveSalesInThePeriodAtThePriceOfTheSale() =
        runBlocking {
            seed()
            val repository = ReportRepository(sql)
            val all = repository.products(day, end, null).first()
            assertEquals(listOf(ProductLine("Burger", 2, 2020), ProductLine("Juice", 2, 1260)), all.products)
            assertEquals(2L, all.salesCount)
            val drinks = repository.products(day, end, "drink").first()
            assertEquals(1260L, drinks.cents)
            assertEquals(2L, drinks.salesCount)
            val sales = repository.sales(day, end.plusMillis(1)).first()
            assertEquals(listOf(2530L, 750L), sales.map { it.cents })
        }

    @Test
    fun theChartKeepsTenProductsAndSumsTheRest() {
        val report = ProductReport((1..12).map { ProductLine("p$it", 1, 100L * (20 - it)) }, 12)
        val bars = report.chart("Others")
        assertEquals(11, bars.size)
        assertEquals(ProductLine("Others", 2, 1700), bars.last())
    }

    @Test
    fun hoursAreLocalAndThePeakBreaksTiesByRevenue() {
        val zone = ZoneId.of("America/Sao_Paulo")

        fun at(
            time: String,
            cents: Long,
        ) = ReportSale(Instant.parse(time), cents)
        val hours = salesByHour(listOf(at("2026-12-22T15:10:00Z", 100), at("2026-12-22T22:00:00Z", 900)), zone)
        assertEquals(1, hours[12].count)
        assertEquals(19, peakHour(hours))
        assertNull(peakHour(salesByHour(emptyList(), zone)))
    }
}
