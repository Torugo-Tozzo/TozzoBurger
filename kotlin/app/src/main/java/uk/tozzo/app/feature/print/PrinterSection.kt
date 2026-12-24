package uk.tozzo.app.feature.print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.core.print.BluetoothPrinter
import uk.tozzo.app.domain.PrinterWidth
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.TypeChip

/** The printer of this device, in Settings. */
@Composable
fun PrinterSection(viewModel: PrinterViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val withPermission = rememberBluetoothPermission(scans = true, onDenied = viewModel::onPermissionDenied)
    val current = settings ?: return
    TozzoCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.printer_title), style = MaterialTheme.typography.titleMedium)
            val printer = current.printer
            if (printer != null) {
                Text(stringResource(R.string.printer_connected_as, printer.name))
                TozzoButton(
                    stringResource(R.string.printer_remove),
                    viewModel::remove,
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Destructive,
                )
            } else {
                TozzoButton(
                    stringResource(R.string.printer_scan),
                    { withPermission(viewModel::scan) },
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                    enabled = !state.busy,
                    loading = state.scanning,
                )
                state.found.forEach { found ->
                    FoundPrinter(found, state) { withPermission { viewModel.connect(found) } }
                }
            }
            state.message?.let {
                val scheme = MaterialTheme.colorScheme
                Text(stringResource(it), color = if (state.failed) scheme.error else scheme.onSurface)
            }
            PaperWidth(current.width, viewModel::setWidth)
        }
    }
}

@Composable
private fun FoundPrinter(
    printer: BluetoothPrinter,
    state: PrinterUiState,
    onConnect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(printer.name)
            Text(printer.address, style = MaterialTheme.typography.bodySmall)
        }
        TozzoButton(
            stringResource(R.string.printer_connect),
            onConnect,
            enabled = !state.busy,
            loading = state.connecting == printer.address,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaperWidth(
    selected: PrinterWidth,
    onSelect: (PrinterWidth) -> Unit,
) {
    Text(stringResource(R.string.printer_paper_width), style = MaterialTheme.typography.labelMedium)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrinterWidth.entries.forEach { TypeChip(it.label, it == selected, { onSelect(it) }) }
    }
}
