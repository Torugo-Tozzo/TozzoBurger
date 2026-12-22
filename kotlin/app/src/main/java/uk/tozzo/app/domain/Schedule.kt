package uk.tozzo.app.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// The calendar rules of the API (internal/calendar/rules.go) and of the web's weekly list. Wall-clock dates and
// times only: the calendar has no time zone.

private const val DAYS_PER_WEEK = 7L
private const val MAX_TITLE = 120
private const val MAX_MEMBERS = 100

data class Span(
    val start: LocalDateTime,
    val end: LocalDateTime,
) {
    fun plusDays(days: Long) = Span(start.plusDays(days), end.plusDays(days))

    /** Midnight to midnight of the next day. */
    val allDay: Boolean
        get() = start.toLocalTime() == LocalTime.MIDNIGHT && end == start.plusDays(1)

    /** The last day with time on it: an end at 00:00 does not reach that day. */
    val lastDay: LocalDate
        get() = end.minusNanos(1).toLocalDate()

    /**
     * What the list shows for [day]: the part of the span inside it. A span of up to 24 hours keeps its own hours
     * on the day it starts, even when it ends after midnight.
     */
    fun on(day: LocalDate): Span {
        val from = day.atStartOfDay()
        val to = from.plusDays(1)
        val clipped = Span(maxOf(start, from), minOf(end, to))
        val startsHere = start.toLocalDate() == day && Duration.between(start, end) <= Duration.ofDays(1)
        return if (startsHere) this else clipped
    }

    private fun overlapMinutes(other: Span) =
        Duration.between(maxOf(start, other.start), minOf(end, other.end)).toMinutes()

    /** A member who only touches the edge of a shift does not count as part of it. */
    fun sharesMoreThanAMinute(other: Span) = overlapMinutes(other) > 1
}

data class Member(
    val employeeId: String,
    val span: Span,
)

/** A SHIFT is a group with [members]; a SPECIAL is a titled day; a SINGLE is an old one-employee shift. */
enum class EntryKind { SHIFT, SPECIAL, SINGLE }

data class Entry(
    val id: String,
    val kind: EntryKind,
    val span: Span,
    val title: String = "",
    val employeeId: String? = null,
    val repeatWeekly: Boolean = false,
    /** Last day a weekly series may start on; null repeats forever. */
    val repeatUntil: LocalDate? = null,
    val members: List<Member> = emptyList(),
) {
    val visibleMembers: List<Member>
        get() = members.filter { it.span.sharesMoreThanAMinute(span) }

    private fun matches(userId: String) =
        when (kind) {
            EntryKind.SPECIAL -> true
            EntryKind.SINGLE -> employeeId == userId
            EntryKind.SHIFT -> visibleMembers.any { it.employeeId == userId }
        }

    private fun shifted(days: Long) =
        copy(span = span.plusDays(days), members = members.map { it.copy(span = it.span.plusDays(days)) })

    /** The occurrences that may show in [from, to): the entry itself, or one per week of the series. */
    private fun occurrences(
        from: LocalDate,
        to: LocalDate,
    ): List<Entry> {
        if (!repeatWeekly) return listOf(this)
        val start = span.start.toLocalDate()
        // A week back covers the occurrence that started before the range and crosses into it.
        val first = maxOf(0L, ChronoUnit.DAYS.between(start, from) / DAYS_PER_WEEK - 1)
        return generateSequence(first) { it + 1 }
            .map { it * DAYS_PER_WEEK }
            .takeWhile { start.plusDays(it) < to && (repeatUntil == null || start.plusDays(it) <= repeatUntil) }
            .map(::shifted)
            .toList()
    }

    companion object {
        /** What shows on each day of [from, from + 7 days), optionally only what concerns [userId]. */
        fun week(
            entries: List<Entry>,
            from: LocalDate,
            userId: String? = null,
        ): Map<LocalDate, List<Entry>> {
            val to = from.plusDays(DAYS_PER_WEEK)
            val all =
                entries
                    .filter { userId == null || it.matches(userId) }
                    .flatMap { it.occurrences(from, to) }
            return (0 until DAYS_PER_WEEK)
                .map(from::plusDays)
                .associateWith { day ->
                    all
                        .filter { day >= it.span.start.toLocalDate() && day <= it.span.lastDay }
                        // What came from the day before shows first.
                        .sortedWith(
                            compareBy<Entry> {
                                it.span
                                    .on(day)
                                    .start
                                    .toLocalTime()
                            }.thenBy { it.id },
                        )
                }.filterValues { it.isNotEmpty() }
        }

        fun monday(of: LocalDate): LocalDate = of.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
}

private fun Span.valid(weekly: Boolean) = end > start && (!weekly || Duration.between(start, end) <= Duration.ofDays(1))

enum class EntryError { PERIOD, TITLE, EMPLOYEE, MEMBERS, MEMBER_PERIOD }

/** Why the API would refuse this entry, or null. Checked on the device so it is not only refused later. */
fun Entry.error(): EntryError? {
    val until = repeatUntil.takeIf { repeatWeekly }
    return when {
        !span.valid(repeatWeekly) || (until != null && until < span.start.toLocalDate()) -> EntryError.PERIOD
        title.trim().length > MAX_TITLE || (kind == EntryKind.SPECIAL && title.isBlank()) -> EntryError.TITLE
        kind == EntryKind.SINGLE && employeeId == null -> EntryError.EMPLOYEE
        kind != EntryKind.SHIFT -> null
        members.isEmpty() || members.size > MAX_MEMBERS -> EntryError.MEMBERS
        members.any { !it.span.valid(repeatWeekly) } -> EntryError.MEMBER_PERIOD
        else -> null
    }
}
