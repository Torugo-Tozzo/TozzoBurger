package uk.tozzo.app.core.print

import uk.tozzo.app.core.data.LocalSql
import uk.tozzo.app.core.session.DeviceIdentity
import uk.tozzo.app.domain.DbTime
import java.time.Clock
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

/** The `print_logs` of the establishment: every device's, as the FREE quota counts them. */
class PrintLogs
    @Inject
    constructor(
        private val sql: LocalSql,
        private val device: DeviceIdentity,
        private val clock: Clock,
    ) {
        /** Prints since the local midnight. */
        suspend fun countToday(): Int {
            val zone = ZoneId.systemDefault()
            val midnight =
                clock
                    .instant()
                    .atZone(zone)
                    .toLocalDate()
                    .atStartOfDay(zone)
                    .toInstant()
            // `julianday`: the server's rows have a `T` in the text and the local ones do not.
            return sql
                .getAll(
                    "SELECT COUNT(*) AS n FROM print_logs WHERE julianday(printed_at) >= julianday(?)",
                    listOf(DbTime.format(midnight)),
                ) { it.long("n") }
                .firstOrNull()
                ?.toInt() ?: 0
        }

        /** Goes up with the sync. */
        suspend fun record() =
            sql.execute(
                "INSERT INTO print_logs (id, device_id, printed_at) VALUES (?, ?, ?)",
                listOf(UUID.randomUUID().toString(), device.id(), DbTime.format(clock.instant())),
            )
    }
