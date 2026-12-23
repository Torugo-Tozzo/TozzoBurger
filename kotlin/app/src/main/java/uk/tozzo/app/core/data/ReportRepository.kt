package uk.tozzo.app.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import uk.tozzo.app.domain.DbTime
import uk.tozzo.app.domain.ProductLine
import uk.tozzo.app.domain.ProductReport
import uk.tozzo.app.domain.ReportSale
import java.time.Instant
import javax.inject.Inject

// The rules of the API (internal/db/queries/report.sql): live items of sales that are not cancelled, at the
// price of the sale. Service items do not count here, only in the sales of the day.
private const val ITEMS =
    "FROM sale_items i JOIN sales s ON s.id = i.sale_id JOIN products p ON p.id = i.product_id " +
        "WHERE COALESCE(s.is_cancelled, 0) = 0 AND i.deleted_at IS NULL " +
        "AND julianday(s.sold_at) >= julianday(?) AND julianday(s.sold_at) <= julianday(?)"

private const val CENTS = "CAST(ROUND(CAST(%s AS REAL) * 100) AS INTEGER)"

/** The reports, computed on the synced sales. */
class ReportRepository
    @Inject
    constructor(
        private val sql: LocalSql,
    ) {
        fun types(): Flow<List<Choice>> =
            sql.watch("SELECT id, description FROM product_types ORDER BY description COLLATE NOCASE, id") {
                Choice(it.string("id").orEmpty(), it.string("description").orEmpty())
            }

        /** Products sold in [from, to] (inclusive), by revenue then id. */
        fun products(
            from: Instant,
            to: Instant,
            typeId: String?,
        ): Flow<ProductReport> {
            val where = if (typeId == null) ITEMS else "$ITEMS AND p.product_type_id = ?"
            val params = listOfNotNull(DbTime.format(from), DbTime.format(to), typeId)
            val price = CENTS.format("i.unit_price")
            val lines =
                sql.watch(
                    "SELECT p.id, p.name, SUM(i.quantity) AS qty, SUM(i.quantity * $price) AS cents $where " +
                        "GROUP BY p.id, p.name ORDER BY cents DESC, p.id",
                    params,
                ) {
                    ProductLine(it.string("name").orEmpty(), it.long("qty") ?: 0L, it.long("cents") ?: 0L)
                }
            val sales = sql.watch("SELECT COUNT(DISTINCT s.id) AS n $where", params) { it.long("n") ?: 0L }
            return combine(lines, sales) { found, count -> ProductReport(found, count.firstOrNull() ?: 0L) }
        }

        /** The live sales in [from, until), oldest first. */
        fun sales(
            from: Instant,
            until: Instant,
        ): Flow<List<ReportSale>> =
            sql.watch(
                "SELECT sold_at, ${CENTS.format("total")} AS cents FROM sales " +
                    "WHERE COALESCE(is_cancelled, 0) = 0 " +
                    "AND julianday(sold_at) >= julianday(?) AND julianday(sold_at) < julianday(?) " +
                    "ORDER BY julianday(sold_at), id",
                listOf(DbTime.format(from), DbTime.format(until)),
            ) { row -> ReportSale(DbTime.parse(row.string("sold_at")), row.long("cents") ?: 0L) }
    }
