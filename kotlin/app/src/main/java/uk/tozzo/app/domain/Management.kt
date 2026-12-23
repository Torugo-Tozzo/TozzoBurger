package uk.tozzo.app.domain

import uk.tozzo.app.core.data.HoursBlock
import java.time.LocalTime

/** The roles [actor] may give (AssignableRoles of the API). */
fun assignableRoles(actor: Role?): List<Role> =
    when (actor) {
        Role.OWNER -> listOf(Role.MANAGER, Role.EMPLOYEE, Role.COOK, Role.DRIVER, Role.CUSTOMER)
        Role.MANAGER -> listOf(Role.EMPLOYEE, Role.COOK, Role.DRIVER, Role.CUSTOMER)
        else -> emptyList()
    }

/** Who may edit or delete whom: nobody manages an OWNER. */
fun canManage(
    actor: Role?,
    target: Role?,
): Boolean = target != null && target in assignableRoles(actor)

/** The roles offered when editing [target], as the web does. */
fun editableRoles(
    actor: Role?,
    target: Role,
): List<Role> =
    if (target == Role.MANAGER && actor == Role.OWNER) {
        listOf(Role.MANAGER, Role.EMPLOYEE, Role.CUSTOMER)
    } else {
        assignableRoles(actor)
    }

/** One weekday of the business hours editor; 0 is Sunday, as in the API. */
data class DayHours(
    val day: Int,
    val open: Boolean,
    val start: LocalTime,
    val end: LocalTime,
)

private val DEFAULT_OPENING = LocalTime.of(11, 0)
private val DEFAULT_CLOSING = LocalTime.of(23, 0)

@Suppress("MagicNumber")
private val WEEK = listOf(1, 2, 3, 4, 5, 6, 0)

/** Monday first, Sunday last. */
fun weekHours(blocks: List<HoursBlock>): List<DayHours> =
    WEEK.map { day ->
        val block = blocks.firstOrNull { day in it.daysOfWeek }
        DayHours(
            day,
            block != null,
            block?.startTime?.let(::timeOrNull) ?: DEFAULT_OPENING,
            block?.endTime?.let(::timeOrNull) ?: DEFAULT_CLOSING,
        )
    }

/** One block per open day, as the web sends them. */
fun toBlocks(days: List<DayHours>): List<HoursBlock> =
    days.filter { it.open }.map { HoursBlock(listOf(it.day), it.start.toString(), it.end.toString()) }

private fun timeOrNull(value: String): LocalTime? = runCatching { LocalTime.parse(value) }.getOrNull()
