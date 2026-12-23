package uk.tozzo.app.feature.schedule

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.core.data.StaffCalendar
import uk.tozzo.app.core.sync.UploadMapper
import uk.tozzo.app.core.sync.toPendingOp
import uk.tozzo.app.domain.Entry
import uk.tozzo.app.domain.EntryError
import uk.tozzo.app.domain.EntryKind
import uk.tozzo.app.domain.Member
import uk.tozzo.app.domain.Span
import uk.tozzo.app.domain.error
import uk.tozzo.app.testing.CrudRecorder
import uk.tozzo.app.testing.RobolectricSql
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class ScheduleTest {
    private fun span(
        start: String,
        end: String,
    ) = Span(LocalDateTime.parse(start), LocalDateTime.parse(end))

    private fun day(value: String) = LocalDate.parse(value)

    // Monday 2026-12-07, 18:00 to 02:00 of the next day, every week until the 21st.
    private val night =
        Entry(
            "s",
            EntryKind.SHIFT,
            span("2026-12-07T18:00", "2026-12-08T02:00"),
            repeatWeekly = true,
            repeatUntil = day("2026-12-21"),
            members =
                listOf(
                    Member("ana", span("2026-12-07T18:00", "2026-12-08T02:00")),
                    Member("bia", span("2026-12-07T17:00", "2026-12-07T18:01")),
                ),
        )

    @Test
    fun aWeeklyShiftCrossingMidnightShowsBothDaysUntilTheLastDate() {
        val week = Entry.week(listOf(night), day("2026-12-21"))
        assertEquals(listOf(day("2026-12-21"), day("2026-12-22")), week.keys.toList())
        // The members move with the occurrence.
        assertEquals(
            LocalDateTime.parse("2026-12-21T18:00"),
            week
                .getValue(day("2026-12-21"))[0]
                .members[0]
                .span.start,
        )
        assertTrue(Entry.week(listOf(night), day("2026-12-28")).isEmpty())
        // The tail of a Sunday night shows on the Monday that starts the range.
        val sunday = night.copy(span = span("2026-12-13T18:00", "2026-12-14T02:00"), members = emptyList())
        assertTrue(day("2026-12-14") in Entry.week(listOf(sunday), day("2026-12-14")))
    }

    @Test
    fun anAllDayStaysOnItsDayAndAPeriodShowsOnEveryDay() {
        val eve = Entry("e", EntryKind.SPECIAL, span("2026-12-24T00:00", "2026-12-25T00:00"), "Eve")
        val trip = Entry("t", EntryKind.SPECIAL, span("2026-12-21T11:00", "2026-12-23T19:00"), "Trip")
        val week = Entry.week(listOf(eve, trip), day("2026-12-21"))
        assertEquals(listOf("2026-12-21", "2026-12-22", "2026-12-23", "2026-12-24"), week.keys.map { it.toString() })
        assertEquals(listOf("e"), week.getValue(day("2026-12-24")).map { it.id })
    }

    @Test
    fun eachDayShowsItsOwnHours() {
        fun shown(
            span: Span,
            date: String,
        ) = span.on(day(date))
        // The night keeps its hours where it starts; the next day only has the tail.
        assertEquals(night.span, shown(night.span, "2026-12-07"))
        assertEquals(span("2026-12-08T00:00", "2026-12-08T02:00"), shown(night.span, "2026-12-08"))
        // The middle of a trip, and every day of a long closure, are whole days.
        val trip = span("2026-12-21T11:00", "2026-12-23T19:00")
        assertEquals(span("2026-12-21T11:00", "2026-12-22T00:00"), shown(trip, "2026-12-21"))
        assertTrue(shown(trip, "2026-12-22").allDay)
        assertTrue(shown(span("2026-12-24T00:00", "2026-12-27T00:00"), "2026-12-25").allDay)
    }

    @Test
    fun theFilterKeepsSpecialsAndIgnoresWhoOnlyTouchesAShift() {
        val eve = Entry("e", EntryKind.SPECIAL, span("2026-12-07T00:00", "2026-12-08T00:00"), "Eve")

        fun ids(user: String) =
            Entry
                .week(listOf(night, eve), day("2026-12-07"), user)
                .values
                .flatten()
                .map { it.id }
                .toSet()
        assertEquals(setOf("s", "e"), ids("ana"))
        // Bia shares exactly one minute with the shift.
        assertEquals(setOf("e"), ids("bia"))
    }

    @Test
    fun whatTheApiWouldRefuseIsFoundOnTheDevice() {
        assertNull(night.error())
        assertEquals(EntryError.PERIOD, night.copy(span = span("2026-12-07T18:00", "2026-12-07T18:00")).error())
        assertEquals(EntryError.PERIOD, night.copy(span = span("2026-12-07T18:00", "2026-12-09T02:00")).error())
        assertEquals(EntryError.PERIOD, night.copy(repeatUntil = day("2026-12-06")).error())
        assertEquals(EntryError.MEMBERS, night.copy(members = emptyList()).error())
        assertEquals(EntryError.TITLE, Entry("e", EntryKind.SPECIAL, night.span, " ").error())
    }

    @Test
    fun savingQueuesTheWholeEntryAndShowsItOffline() =
        runBlocking {
            val sql = CrudRecorder(RobolectricSql())
            val calendar = StaffCalendar(sql)
            calendar.save(night.copy(id = "", title = " Night "))
            val created = calendar.entries().first().single()
            assertEquals("Night", created.title)
            assertEquals(2, created.members.size)

            sql.clear()
            calendar.save(created.copy(members = created.members.take(1)))
            assertEquals(
                1,
                calendar
                    .entries()
                    .first()
                    .single()
                    .members.size,
            )
            val data =
                sql.entries
                    .mapNotNull { UploadMapper.toJson(it.toPendingOp(), "d") }
                    .single()["data"]!!
                    .jsonObject
            assertEquals("SHIFT_UPDATE", data["action"]!!.jsonPrimitive.content)
            assertEquals(created.id, data["entry_id"]!!.jsonPrimitive.content)
            assertEquals(true, data["repeat_weekly"]!!.jsonPrimitive.boolean)
            assertEquals("02:00", data["end_time"]!!.jsonPrimitive.content)
            assertEquals(1, data["members"]!!.jsonArray.size)
            assertNull(data["payload_json"])

            calendar.delete(created)
            assertTrue(calendar.entries().first().isEmpty())
        }

    @Test
    fun anOldSingleShiftIsEditedAsAnEventOfOneEmployee() =
        runBlocking {
            val sql = CrudRecorder(RobolectricSql())
            val calendar = StaffCalendar(sql)
            val old = Entry("", EntryKind.SINGLE, night.span, employeeId = "ana", repeatWeekly = true)
            calendar.save(old)
            val stored = calendar.entries().first().single()

            sql.clear()
            calendar.save(stored.copy(employeeId = "bia"))
            val edited = calendar.entries().first().single()
            assertEquals(EntryKind.SINGLE, edited.kind)
            assertEquals("bia", edited.employeeId)
            val data =
                sql.entries
                    .mapNotNull { UploadMapper.toJson(it.toPendingOp(), "d") }
                    .single()["data"]!!
                    .jsonObject
            assertEquals("EVENT_UPDATE", data["action"]!!.jsonPrimitive.content)
            assertEquals("SHIFT", data["type"]!!.jsonPrimitive.content)
            assertEquals("bia", data["employee_id"]!!.jsonPrimitive.content)
            assertNull(data["title"])
            assertNull(data["members"])
        }

    @Test
    fun aNewStartDateCarriesTheCustomHoursAndTheOthersFollowTheShift() {
        val form = EntryForm(night)
        assertEquals(setOf("bia"), form.custom)
        val moved = form.withSpan(night.span.plusDays(2)).entry.members
        assertEquals(night.span.plusDays(2), moved[0].span)
        assertEquals(span("2026-12-09T17:00", "2026-12-09T18:01"), moved[1].span)
    }
}
