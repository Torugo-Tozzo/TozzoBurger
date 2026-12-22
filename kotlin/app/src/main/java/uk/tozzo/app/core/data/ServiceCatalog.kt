package uk.tozzo.app.core.data

import kotlinx.coroutines.flow.Flow
import uk.tozzo.app.domain.Money
import java.util.UUID
import javax.inject.Inject

/** A service of the catalog; [referencePriceCents] is optional. */
data class Service(
    val id: String,
    val name: String,
    val description: String?,
    val referencePriceCents: Long?,
)

/** Reads and writes the local service catalog; each write becomes an op of the upload queue. */
class ServiceCatalog
    @Inject
    constructor(
        private val sql: LocalSql,
    ) {
        fun services(): Flow<List<Service>> =
            sql.watch("SELECT id, name, description, reference_price FROM services ORDER BY name COLLATE NOCASE, id") {
                Service(
                    id = it.string("id").orEmpty(),
                    name = it.string("name").orEmpty(),
                    description = it.string("description"),
                    referencePriceCents = Money.parseDecimalToCents(it.string("reference_price")),
                )
            }

        /** Creates the service, or updates the one of [id]. */
        suspend fun save(
            id: String?,
            name: String,
            description: String,
            referencePriceCents: Long?,
        ) {
            val values =
                listOf(
                    name.trim(),
                    description.trim().ifEmpty { null },
                    referencePriceCents?.let(Money::centsToDecimal),
                )
            if (id == null) {
                sql.execute(
                    "INSERT INTO services (name, description, reference_price, id) VALUES (?, ?, ?, ?)",
                    values + UUID.randomUUID().toString(),
                )
            } else {
                sql.execute(
                    "UPDATE services SET name = ?, description = ?, reference_price = ? WHERE id = ?",
                    values + id,
                )
            }
        }

        suspend fun delete(id: String) = sql.execute("DELETE FROM services WHERE id = ?", listOf(id))
    }
