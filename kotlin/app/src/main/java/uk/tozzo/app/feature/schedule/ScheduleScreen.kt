@file:Suppress("TooManyFunctions")

package uk.tozzo.app.feature.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.core.data.Choice
import uk.tozzo.app.core.data.HoursBlock
import uk.tozzo.app.domain.Entry
import uk.tozzo.app.domain.EntryError
import uk.tozzo.app.domain.EntryKind
import uk.tozzo.app.domain.Span
import uk.tozzo.app.domain.error
import uk.tozzo.app.feature.products.FormColumn
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.ConfirmDialog
import uk.tozzo.app.ui.components.EmptyState
import uk.tozzo.app.ui.components.LabeledCheckbox
import uk.tozzo.app.ui.components.LoadingState
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.TozzoTextField
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private const val MAX_TITLE = 120

private fun shortDate(date: LocalDate) = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(date)

private fun weekday(date: LocalDate) =
    "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())}, ${shortDate(date)}"

@Composable
private fun period(span: Span) =
    if (span.allDay) {
        stringResource(R.string.cal_all_day)
    } else {
        "${span.start.toLocalTime()}–${span.end.toLocalTime()}"
    }

@Composable
private fun entryName(
    entry: Entry,
    employees: List<Choice>,
): String =
    when (entry.kind) {
        EntryKind.SHIFT ->
            "${entry.title.ifBlank { stringResource(R.string.cal_shift) }} (${entry.visibleMembers.size})"
        EntryKind.SPECIAL -> entry.title
        EntryKind.SINGLE -> employeeName(entry.employeeId, employees)
    }

@Composable
private fun employeeName(
    id: String?,
    employees: List<Choice>,
) = employees.firstOrNull { it.id == id }?.name ?: stringResource(R.string.cal_removed_employee)

/** The staff calendar as a weekly list, or the editor of one entry. */
@Composable
fun ScheduleRoute(viewModel: ScheduleViewModel = hiltViewModel()) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val employees by viewModel.employees.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val current = form
    val all = entries
    if (current != null) {
        BackHandler(onBack = viewModel::close)
        EntryScreen(current, employees, failed, viewModel)
    } else if (all == null) {
        LoadingState()
    } else {
        WeekScreen(all, employees, failed, viewModel)
    }
}

@Composable
private fun WeekScreen(
    entries: List<Entry>,
    employees: List<Choice>,
    failed: Boolean,
    viewModel: ScheduleViewModel,
) {
    val week by viewModel.week.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val hours by viewModel.hours.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf<Entry?>(null) }
    val days = Entry.week(entries, week, filter)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        WeekHeader(week, filter, employees, viewModel)
        if (failed) Failed()
        WeekList(days, hours, employees, Modifier.weight(1f)) { opened = it }
        if (viewModel.canManage) {
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TozzoButton(
                    stringResource(R.string.cal_new_special),
                    { viewModel.openNew(EntryKind.SPECIAL) },
                    Modifier.weight(1f),
                    variant = ButtonVariant.Outline,
                )
                TozzoButton(
                    stringResource(R.string.cal_new_shift),
                    { viewModel.openNew(EntryKind.SHIFT) },
                    Modifier.weight(1f),
                )
            }
        }
    }
    opened?.let { entry ->
        DetailDialog(
            entry,
            employees,
            viewModel.canManage,
            onEdit = {
                opened = null
                viewModel.openEdit(entry.id)
            },
            onDelete = {
                opened = null
                deleting = entry
            },
            onClose = { opened = null },
        )
    }
    deleting?.let { entry ->
        DeleteDialog(entry, employees, viewModel::delete) { deleting = null }
    }
}

@Composable
private fun WeekList(
    days: Map<LocalDate, List<Entry>>,
    hours: List<HoursBlock>,
    employees: List<Choice>,
    modifier: Modifier,
    onOpen: (Entry) -> Unit,
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { BusinessHoursCard(hours) }
        if (days.isEmpty()) item { EmptyState(stringResource(R.string.cal_empty)) }
        days.forEach { (day, list) ->
            item { Text(weekday(day), style = MaterialTheme.typography.titleMedium) }
            items(list) { entry ->
                TozzoCard(Modifier.fillMaxWidth(), onClick = { onOpen(entry) }) {
                    Text(period(entry.span.on(day)), style = MaterialTheme.typography.labelLarge)
                    Text(entryName(entry, employees))
                }
            }
        }
    }
}

@Composable
private fun DeleteDialog(
    entry: Entry,
    employees: List<Choice>,
    onDelete: (Entry) -> Unit,
    onDismiss: () -> Unit,
) {
    val message =
        when {
            entry.repeatWeekly -> R.string.cal_delete_series
            entry.kind == EntryKind.SPECIAL -> R.string.cal_delete_special
            else -> R.string.cal_delete_shift_confirm
        }
    ConfirmDialog(
        title = entryName(entry, employees),
        message = stringResource(message),
        confirmText = stringResource(R.string.common_delete),
        onConfirm = {
            onDismiss()
            onDelete(entry)
        },
        onDismiss = onDismiss,
        destructive = true,
    )
}

@Composable
private fun WeekHeader(
    week: LocalDate,
    filter: String?,
    employees: List<Choice>,
    viewModel: ScheduleViewModel,
) {
    var picking by remember { mutableStateOf(false) }
    val previous = stringResource(R.string.cal_previous_week)
    val next = stringResource(R.string.cal_next_week)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ArrowButton("‹", previous) { viewModel.moveWeek(-1) }
        Text(
            "${shortDate(week)} – ${shortDate(week.plusDays(DayOfWeek.entries.size - 1L))}",
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
        )
        ArrowButton("›", next) { viewModel.moveWeek(1) }
        TozzoButton(stringResource(R.string.cal_today), viewModel::goToToday, variant = ButtonVariant.Ghost)
    }
    Column(Modifier.padding(bottom = 8.dp)) {
        val all = stringResource(R.string.cal_all_employees)
        val name = employees.firstOrNull { it.id == filter }?.name ?: all
        TozzoButton(
            "${stringResource(R.string.cal_employee)}: $name",
            { picking = true },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
        DropdownMenu(picking, { picking = false }) {
            (listOf(null to all) + employees.map { it.id to it.name }).forEach { (id, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        picking = false
                        viewModel.filterBy(id)
                    },
                )
            }
        }
    }
}

@Composable
private fun ArrowButton(
    symbol: String,
    description: String,
    onClick: () -> Unit,
) = TozzoButton(
    symbol,
    onClick,
    Modifier.semantics { contentDescription = description },
    variant = ButtonVariant.Ghost,
)

/** Read only: the business hours are edited online. */
@Composable
private fun BusinessHoursCard(hours: List<HoursBlock>) {
    TozzoCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.cal_business_hours), style = MaterialTheme.typography.titleSmall)
        if (hours.isEmpty()) Text(stringResource(R.string.cal_hours_not_configured))
        hours.forEach { block ->
            // 0 is Sunday, which DayOfWeek calls 7.
            val names =
                block.daysOfWeek.sorted().joinToString {
                    DayOfWeek.of(if (it == 0) 7 else it).getDisplayName(TextStyle.SHORT, Locale.getDefault())
                }
            Text("$names: ${block.startTime}–${block.endTime}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun DetailDialog(
    entry: Entry,
    employees: List<Choice>,
    canManage: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(entryName(entry, employees)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(
                    "${weekday(entry.span.start.toLocalDate())} ${entry.span.start.toLocalTime()} – " +
                        "${weekday(entry.span.end.toLocalDate())} ${entry.span.end.toLocalTime()}",
                )
                if (entry.repeatWeekly) Text(stringResource(R.string.cal_repeat_weekly))
                entry.visibleMembers.forEach {
                    Text(
                        "${employeeName(it.employeeId, employees)}: " +
                            "${it.span.start.toLocalTime()}–${it.span.end.toLocalTime()}",
                    )
                }
                if (canManage) {
                    val series = entry.repeatWeekly && entry.kind == EntryKind.SHIFT
                    TozzoButton(
                        stringResource(if (series) R.string.cal_edit_shift_series else R.string.cal_edit),
                        onEdit,
                        Modifier.fillMaxWidth(),
                    )
                    TozzoButton(
                        stringResource(R.string.common_delete),
                        onDelete,
                        Modifier.fillMaxWidth(),
                        variant = ButtonVariant.Destructive,
                    )
                }
            }
        },
        confirmButton = {
            TozzoButton(stringResource(R.string.common_cancel), onClose, variant = ButtonVariant.Ghost)
        },
    )
}

@Composable
private fun Failed() {
    Text(stringResource(R.string.cal_write_failed), color = MaterialTheme.colorScheme.error)
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
private fun EntryScreen(
    form: EntryForm,
    employees: List<Choice>,
    failed: Boolean,
    viewModel: ScheduleViewModel,
) {
    val entry = form.entry
    val error = entry.error()
    FormColumn {
        Text(
            stringResource(
                when {
                    entry.id.isNotEmpty() -> R.string.cal_edit
                    entry.kind == EntryKind.SHIFT -> R.string.cal_new_shift
                    else -> R.string.cal_new_special
                },
            ),
            style = MaterialTheme.typography.titleLarge,
        )
        if (failed) Failed()
        if (entry.kind == EntryKind.SINGLE) {
            EmployeePicker(entry.employeeId, employees) { id ->
                viewModel.edit { it.copy(entry = it.entry.copy(employeeId = id)) }
            }
        } else {
            TozzoTextField(
                entry.title,
                { typed -> viewModel.edit { it.copy(entry = it.entry.copy(title = typed.take(MAX_TITLE))) } },
                stringResource(
                    if (entry.kind == EntryKind.SHIFT) R.string.cal_shift_title else R.string.cal_special_title,
                ),
            )
        }
        SpanFields(entry.span) { span -> viewModel.edit { it.withSpan(span) } }
        if (entry.kind == EntryKind.SPECIAL) {
            LabeledCheckbox(stringResource(R.string.cal_all_day), entry.span.allDay, { on ->
                val day = entry.span.start.toLocalDate()
                val span =
                    if (on) {
                        Span(day.atStartOfDay(), day.plusDays(1).atStartOfDay())
                    } else {
                        newEntry(EntryKind.SPECIAL, day, emptyList()).span
                    }
                viewModel.edit { it.withSpan(span) }
            })
        } else {
            RepeatFields(entry, viewModel)
        }
        if (entry.kind == EntryKind.SHIFT) Members(form, employees, viewModel)
        error?.let { Text(stringResource(errorText(it)), color = MaterialTheme.colorScheme.error) }
        // A removed employee is refused by the API: take them out first.
        val scheduled = entry.members.map { it.employeeId } + listOfNotNull(entry.employeeId)
        val gone = scheduled.any { id -> employees.none { it.id == id } }
        TozzoButton(
            stringResource(if (entry.kind == EntryKind.SHIFT) R.string.cal_save_shift else R.string.cal_save_event),
            viewModel::save,
            Modifier.fillMaxWidth(),
            enabled = error == null && !gone,
        )
        TozzoButton(
            stringResource(R.string.common_cancel),
            viewModel::close,
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Ghost,
        )
    }
}

private fun errorText(error: EntryError) =
    when (error) {
        EntryError.PERIOD -> R.string.cal_error_period
        EntryError.TITLE -> R.string.cal_error_title
        EntryError.EMPLOYEE -> R.string.cal_error_employee
        EntryError.MEMBERS -> R.string.cal_error_members
        EntryError.MEMBER_PERIOD -> R.string.cal_error_member_period
    }

/** The employee of an old single shift. */
@Composable
private fun EmployeePicker(
    selected: String?,
    employees: List<Choice>,
    onPick: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    Column {
        TozzoButton(
            "${stringResource(R.string.cal_employee)}: ${employeeName(selected, employees)}",
            { picking = true },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
        DropdownMenu(picking, { picking = false }) {
            employees.forEach {
                DropdownMenuItem(
                    text = { Text(it.name) },
                    onClick = {
                        picking = false
                        onPick(it.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun RepeatFields(
    entry: Entry,
    viewModel: ScheduleViewModel,
) {
    LabeledCheckbox(stringResource(R.string.cal_repeat_weekly), entry.repeatWeekly, { on ->
        viewModel.edit { it.copy(entry = it.entry.copy(repeatWeekly = on)) }
    })
    if (!entry.repeatWeekly) return
    DateButton(stringResource(R.string.cal_repeat_until), entry.repeatUntil) { date ->
        viewModel.edit { it.copy(entry = it.entry.copy(repeatUntil = date)) }
    }
    if (entry.repeatUntil != null) {
        TozzoButton(
            stringResource(R.string.so_clear_date),
            { viewModel.edit { it.copy(entry = it.entry.copy(repeatUntil = null)) } },
            variant = ButtonVariant.Ghost,
        )
    }
    Text(stringResource(R.string.cal_repeat_until_help), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Members(
    form: EntryForm,
    employees: List<Choice>,
    viewModel: ScheduleViewModel,
) {
    Text(stringResource(R.string.cal_employees_in_shift), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.cal_shift_members_help), style = MaterialTheme.typography.bodySmall)
    val members = form.entry.members.associateBy { it.employeeId }
    val removed =
        members.keys
            .filter { id -> employees.none { it.id == id } }
            .map { Choice(it, stringResource(R.string.cal_removed_employee)) }
    (employees + removed).forEach { employee ->
        val member = members[employee.id]
        LabeledCheckbox(employee.name, member != null, { viewModel.edit { it.toggle(employee.id) } })
        if (member == null) return@forEach
        val custom = employee.id in form.custom
        LabeledCheckbox(
            stringResource(R.string.cal_custom_member_hours, employee.name),
            custom,
            { on -> viewModel.edit { it.setCustom(employee.id, on) } },
            Modifier.padding(start = 24.dp),
        )
        if (custom) {
            SpanFields(member.span) { span -> viewModel.edit { it.member(employee.id, span) } }
        }
    }
}

/** Start and end, each a date and a time. A new start date moves the end by as much. */
@Composable
private fun SpanFields(
    span: Span,
    onChange: (Span) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateButton(stringResource(R.string.cal_start), span.start.toLocalDate(), Modifier.weight(1f)) { date ->
            val days = date.toEpochDay() - span.start.toLocalDate().toEpochDay()
            onChange(span.plusDays(days))
        }
        TimeButton(span.start.toLocalTime()) {
            onChange(span.copy(start = LocalDateTime.of(span.start.toLocalDate(), it)))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateButton(stringResource(R.string.cal_end), span.end.toLocalDate(), Modifier.weight(1f)) {
            onChange(span.copy(end = LocalDateTime.of(it, span.end.toLocalTime())))
        }
        TimeButton(span.end.toLocalTime()) {
            onChange(span.copy(end = LocalDateTime.of(span.end.toLocalDate(), it)))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(
    label: String,
    date: LocalDate?,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onPick: (LocalDate) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    TozzoButton(
        "$label: ${date?.let(::shortDate) ?: "—"}",
        { picking = true },
        modifier,
        variant = ButtonVariant.Outline,
    )
    if (!picking) return
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
    DatePickerDialog(
        onDismissRequest = { picking = false },
        confirmButton = {
            TozzoButton(stringResource(R.string.common_save), {
                picking = false
                state.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
            })
        },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeButton(
    time: LocalTime,
    onPick: (LocalTime) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    TozzoButton(time.toString(), { picking = true }, variant = ButtonVariant.Outline)
    if (!picking) return
    val state = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = { picking = false },
        text = { TimePicker(state) },
        confirmButton = {
            TozzoButton(stringResource(R.string.common_save), {
                picking = false
                onPick(LocalTime.of(state.hour, state.minute))
            })
        },
        dismissButton = {
            TozzoButton(stringResource(R.string.common_cancel), { picking = false }, variant = ButtonVariant.Ghost)
        },
    )
}
