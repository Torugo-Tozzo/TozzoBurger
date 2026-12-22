package uk.tozzo.app.feature.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.core.data.Choice
import uk.tozzo.app.core.data.HoursBlock
import uk.tozzo.app.core.data.StaffCalendar
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.domain.Entry
import uk.tozzo.app.domain.EntryKind
import uk.tozzo.app.domain.Member
import uk.tozzo.app.domain.Role
import uk.tozzo.app.domain.Span
import uk.tozzo.app.domain.error
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

private val OPENING = LocalTime.of(11, 0)
private val CLOSING = LocalTime.of(19, 0)

/** The editor; [custom] are the members whose hours differ from the shift's. */
data class EntryForm(
    val entry: Entry,
    val custom: Set<String> =
        entry.members
            .filter { it.span != entry.span }
            .map { it.employeeId }
            .toSet(),
) {
    /** A new start date carries the custom hours along; the other members always take the shift's. */
    fun withSpan(span: Span): EntryForm {
        val days = ChronoUnit.DAYS.between(entry.span.start.toLocalDate(), span.start.toLocalDate())
        val members =
            entry.members.map { it.copy(span = if (it.employeeId in custom) it.span.plusDays(days) else span) }
        return copy(entry = entry.copy(span = span, members = members))
    }

    fun toggle(employeeId: String) =
        if (entry.members.any { it.employeeId == employeeId }) {
            copy(
                entry = entry.copy(members = entry.members.filter { it.employeeId != employeeId }),
                custom = custom - employeeId,
            )
        } else {
            copy(entry = entry.copy(members = entry.members + Member(employeeId, entry.span)))
        }

    fun setCustom(
        employeeId: String,
        on: Boolean,
    ) = if (on) {
        copy(custom = custom + employeeId)
    } else {
        member(employeeId, entry.span).copy(custom = custom - employeeId)
    }

    fun member(
        employeeId: String,
        span: Span,
    ) = copy(
        entry =
            entry.copy(members = entry.members.map { if (it.employeeId == employeeId) it.copy(span = span) else it }),
    )
}

/** A new entry on [day]: a shift takes the business hours of that weekday. */
fun newEntry(
    kind: EntryKind,
    day: LocalDate,
    hours: List<HoursBlock>,
    employeeId: String? = null,
): Entry {
    // The API counts the days of the week from Sunday = 0.
    val block = hours.firstOrNull { day.dayOfWeek.value % DAYS in it.daysOfWeek && kind == EntryKind.SHIFT }
    val opening = block?.let { runCatching { LocalTime.parse(it.startTime) }.getOrNull() } ?: OPENING
    val closing = block?.let { runCatching { LocalTime.parse(it.endTime) }.getOrNull() } ?: CLOSING
    val start = LocalDateTime.of(day, opening)
    val end = LocalDateTime.of(if (closing <= opening) day.plusDays(1) else day, closing)
    val span = Span(start, end)
    val members = listOfNotNull(employeeId?.takeIf { kind == EntryKind.SHIFT }?.let { Member(it, span) })
    return Entry("", kind, span, members = members)
}

private const val DAYS = 7

@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
@HiltViewModel
class ScheduleViewModel
    @Inject
    constructor(
        private val repository: StaffCalendar,
        binding: DeviceBinding,
        private val clock: Clock,
    ) : ViewModel() {
        val canManage =
            binding.current.value
                ?.role
                .let { it == Role.OWNER || it == Role.MANAGER }

        fun today(): LocalDate = LocalDate.now(clock.withZone(ZoneId.systemDefault()))

        private val weekState = MutableStateFlow(Entry.monday(today()))
        private val filterState = MutableStateFlow<String?>(null)
        private val formState = MutableStateFlow<EntryForm?>(null)
        private val failedState = MutableStateFlow(false)
        private val busy = MutableStateFlow(false)

        /** The Monday of the week on screen. */
        val week: StateFlow<LocalDate> = weekState.asStateFlow()
        val filter: StateFlow<String?> = filterState.asStateFlow()
        val form: StateFlow<EntryForm?> = formState.asStateFlow()

        /** The last write failed. */
        val failed: StateFlow<Boolean> = failedState.asStateFlow()

        /** Null until the first read. */
        val entries: StateFlow<List<Entry>?> = repository.entries().state(null)
        val employees: StateFlow<List<Choice>> = repository.employees().state(emptyList())
        val hours: StateFlow<List<HoursBlock>> = repository.businessHours().state(emptyList())

        private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.Eagerly, initial)

        fun moveWeek(weeks: Long) = weekState.update { it.plusWeeks(weeks) }

        fun goToToday() {
            weekState.value = Entry.monday(today())
        }

        fun filterBy(userId: String?) {
            filterState.value = userId
        }

        fun openNew(kind: EntryKind) {
            // Today when it is on screen, else the Monday of the week shown.
            val day = today().takeIf { Entry.monday(it) == weekState.value } ?: weekState.value
            failedState.value = false
            formState.value = EntryForm(newEntry(kind, day, hours.value, filterState.value))
        }

        /** Edits the stored entry, not the occurrence tapped: saving must not move the start of a series. */
        fun openEdit(id: String) {
            failedState.value = false
            formState.value = entries.value?.firstOrNull { it.id == id }?.let { EntryForm(it) }
        }

        fun edit(change: (EntryForm) -> EntryForm) = formState.update { it?.let(change) }

        fun close() {
            formState.value = null
        }

        fun save() {
            val entry = formState.value?.entry?.takeIf { it.error() == null } ?: return
            run { repository.save(entry) }
        }

        fun delete(entry: Entry) = run { repository.delete(entry) }

        // One write at a time: a second tap would queue the command twice.
        private fun run(action: suspend () -> Unit) {
            if (!busy.compareAndSet(expect = false, update = true)) return
            failedState.value = false
            viewModelScope.launch {
                try {
                    action()
                    formState.value = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failedState.value = true
                } finally {
                    busy.value = false
                }
            }
        }
    }
