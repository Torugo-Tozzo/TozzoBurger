package uk.tozzo.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import uk.tozzo.app.R
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.TozzoButton
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateButton(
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
internal fun TimeButton(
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

internal fun shortDate(date: LocalDate) = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(date)
