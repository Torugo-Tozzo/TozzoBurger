package uk.tozzo.app.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.tozzo.app.core.network.ApiJson
import uk.tozzo.app.domain.Entry
import uk.tozzo.app.domain.EntryKind
import uk.tozzo.app.domain.Member
import uk.tozzo.app.domain.Span
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject

/** One block of the business hours: the same opening on some days of the week (0 is Sunday). */
@Serializable
data class HoursBlock(
    val daysOfWeek: List<Int>,
    val startTime: String,
    val endTime: String,
)

private const val SPAN = "start_date, start_time, end_date, end_time"
private const val EVENT_SQL =
    "SELECT id, type, title, employee_id, $SPAN, repeat_weekly, repeat_until FROM calendar_events"
private const val SHIFT_SQL = "SELECT id, title, $SPAN, repeat_weekly, repeat_until FROM calendar_shifts"
private const val MEMBER_SQL = "SELECT shift_id, employee_id, $SPAN FROM calendar_shift_assignments"
private const val SPECIAL = "SPECIAL"

/**
 * The staff calendar of the local database. A save or a delete queues one row of `calendar_commands` with the
 * whole entry (the only thing uploaded) and applies it to the synced tables, so it shows right away.
 */
class StaffCalendar
    @Inject
    constructor(
        private val sql: LocalSql,
    ) {
        /** Events and shifts together. An unreadable row is left out. */
        fun entries(): Flow<List<Entry>> =
            combine(
                sql.watch(EVENT_SQL, map = ::toEvent),
                sql.watch(SHIFT_SQL, map = ::toShift),
                sql.watch("$MEMBER_SQL ORDER BY start_date, start_time, id") { row ->
                    row.span()?.let { row.string("shift_id") to Member(row.string("employee_id").orEmpty(), it) }
                },
            ) { events, shifts, members ->
                val byShift = members.filterNotNull().groupBy({ it.first }, { it.second })
                events.filterNotNull() + shifts.filterNotNull().map { it.copy(members = byShift[it.id].orEmpty()) }
            }

        /** Who may be scheduled. */
        fun employees(): Flow<List<Choice>> =
            sql.watch(
                "SELECT id, name FROM users WHERE role IN ('OWNER', 'MANAGER', 'EMPLOYEE', 'COOK', 'DRIVER') " +
                    "ORDER BY name COLLATE NOCASE, id",
            ) { Choice(it.string("id").orEmpty(), it.string("name").orEmpty()) }

        fun businessHours(): Flow<List<HoursBlock>> =
            sql
                .watch("SELECT business_hours FROM establishment") { it.string("business_hours") }
                .map { rows -> parseHours(rows.firstOrNull()) }

        /** Creates ([Entry.id] empty) or replaces the entry. */
        suspend fun save(entry: Entry) {
            val new = entry.id.isEmpty()
            val saved = if (new) entry.copy(id = UUID.randomUUID().toString()) else entry
            val kind = if (saved.kind == EntryKind.SHIFT) "SHIFT" else "EVENT"
            sql.writeTransaction { tx ->
                tx.command(saved, "${kind}_${if (new) "CREATE" else "UPDATE"}")
                tx.remove(saved)
                tx.insert(saved)
            }
        }

        /** Deletes the entry: the whole series when it repeats. */
        suspend fun delete(entry: Entry) {
            val kind = if (entry.kind == EntryKind.SHIFT) "SHIFT" else "EVENT"
            sql.writeTransaction { tx ->
                tx.command(entry, "${kind}_DELETE")
                tx.remove(entry)
            }
        }

        private suspend fun SqlTx.command(
            entry: Entry,
            action: String,
        ) = execute(
            "INSERT INTO calendar_commands (id, entry_id, action, payload_json) VALUES (?, ?, ?, ?)",
            listOf(UUID.randomUUID().toString(), entry.id, action, payload(entry)),
        )

        private suspend fun SqlTx.remove(entry: Entry) {
            if (entry.kind == EntryKind.SHIFT) {
                execute("DELETE FROM calendar_shift_assignments WHERE shift_id = ?", listOf(entry.id))
                execute("DELETE FROM calendar_shifts WHERE id = ?", listOf(entry.id))
            } else {
                execute("DELETE FROM calendar_events WHERE id = ?", listOf(entry.id))
            }
        }

        private suspend fun SqlTx.insert(entry: Entry) {
            val repeat =
                listOf(if (entry.repeatWeekly) 1 else 0, entry.repeatUntil?.takeIf { entry.repeatWeekly }?.toString())
            if (entry.kind != EntryKind.SHIFT) {
                execute(
                    "INSERT INTO calendar_events (id, type, title, employee_id, $SPAN, repeat_weekly, repeat_until) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    listOf(entry.id, entry.type, entry.cleanTitle, entry.employee) + entry.span.columns() + repeat,
                )
                return
            }
            execute(
                "INSERT INTO calendar_shifts (id, title, $SPAN, repeat_weekly, repeat_until) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                listOf(entry.id, entry.cleanTitle) + entry.span.columns() + repeat,
            )
            entry.members.forEach {
                execute(
                    "INSERT INTO calendar_shift_assignments (id, shift_id, employee_id, $SPAN) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    listOf(UUID.randomUUID().toString(), entry.id, it.employeeId) + it.span.columns(),
                )
            }
        }
    }

private val Entry.type get() = if (kind == EntryKind.SPECIAL) SPECIAL else "SHIFT"

// As the API keeps them: a single shift has no title, a special day no employee.
private val Entry.cleanTitle get() = title.trim().takeIf { it.isNotEmpty() && kind != EntryKind.SINGLE }

private val Entry.employee get() = employeeId.takeIf { kind == EntryKind.SINGLE }

private fun Span.columns() =
    listOf(
        start.toLocalDate().toString(),
        start.toLocalTime().toString(),
        end.toLocalDate().toString(),
        end.toLocalTime().toString(),
    )

private fun JsonObjectBuilder.span(span: Span) {
    listOf("start_date", "start_time", "end_date", "end_time").zip(span.columns()).forEach { (key, value) ->
        put(key, value)
    }
}

/** The fields of the command, merged into the uploaded data by the mapper. */
private fun payload(entry: Entry): String =
    buildJsonObject {
        entry.cleanTitle?.let { put("title", it) }
        span(entry.span)
        put("repeat_weekly", entry.repeatWeekly)
        entry.repeatUntil?.takeIf { entry.repeatWeekly }?.let { put("repeat_until", it.toString()) }
        if (entry.kind == EntryKind.SHIFT) {
            put(
                "members",
                buildJsonArray {
                    entry.members.forEach {
                        add(
                            buildJsonObject {
                                put("employee_id", it.employeeId)
                                span(it.span)
                            },
                        )
                    }
                },
            )
        } else {
            put("type", entry.type)
            entry.employee?.let { put("employee_id", it) }
        }
    }.toString()

private fun SqlRow.span(): Span? {
    fun at(prefix: String): LocalDateTime? =
        runCatching {
            LocalDate
                .parse(
                    string("${prefix}_date").orEmpty(),
                ).atTime(LocalTime.parse(string("${prefix}_time").orEmpty()))
        }.getOrNull()
    val start = at("start") ?: return null
    return at("end")?.let { Span(start, it) }
}

private fun SqlRow.entry(kind: EntryKind): Entry? {
    val span = span() ?: return null
    return Entry(
        id = string("id").orEmpty(),
        kind = kind,
        span = span,
        title = string("title").orEmpty(),
        repeatWeekly = long("repeat_weekly") == 1L,
        repeatUntil = string("repeat_until")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
    )
}

private fun toEvent(row: SqlRow): Entry? =
    if (row.string("type") == SPECIAL) {
        row.entry(EntryKind.SPECIAL)
    } else {
        row.entry(EntryKind.SINGLE)?.copy(employeeId = row.string("employee_id"))
    }

private fun toShift(row: SqlRow): Entry? = row.entry(EntryKind.SHIFT)

private fun parseHours(json: String?): List<HoursBlock> =
    try {
        json?.let { ApiJson.decodeFromString(ListSerializer(HoursBlock.serializer()), it) }.orEmpty()
    } catch (_: SerializationException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
