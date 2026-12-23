package uk.tozzo.app.domain

import java.time.Instant
import java.time.ZoneId

private const val TOP_PRODUCTS = 10
private const val HOURS = 24

data class ProductLine(
    val name: String,
    val quantity: Long,
    val cents: Long,
)

/** [products] by revenue; [salesCount] is the number of sales they appear in. */
data class ProductReport(
    val products: List<ProductLine>,
    val salesCount: Long,
) {
    val cents: Long get() = products.sumOf { it.cents }
    val units: Long get() = products.sumOf { it.quantity }

    /** The bars of the chart: the 10 first products and the rest summed under [others], like the web. */
    fun chart(others: String): List<ProductLine> {
        val rest = products.drop(TOP_PRODUCTS)
        val top = products.take(TOP_PRODUCTS)
        if (rest.isEmpty()) return top
        return top + ProductLine(others, rest.sumOf { it.quantity }, rest.sumOf { it.cents })
    }
}

data class ReportSale(
    val soldAt: Instant?,
    val cents: Long,
)

data class HourTotal(
    val hour: Int,
    val count: Int,
    val cents: Long,
)

/** The 24 local hours of the day. */
fun salesByHour(
    sales: List<ReportSale>,
    zone: ZoneId,
): List<HourTotal> {
    val byHour = sales.filter { it.soldAt != null }.groupBy { it.soldAt!!.atZone(zone).hour }
    return (0 until HOURS).map { hour ->
        val of = byHour[hour].orEmpty()
        HourTotal(hour, of.size, of.sumOf { it.cents })
    }
}

/** Most sales, then most revenue; null without sales. */
fun peakHour(hours: List<HourTotal>): Int? =
    hours
        .filter { it.count > 0 }
        .maxWithOrNull(compareBy<HourTotal> { it.count }.thenBy { it.cents })
        ?.hour
