package uk.tozzo.app.feature.print

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.R
import uk.tozzo.app.core.print.BluetoothPrinter
import uk.tozzo.app.core.print.PrinterException
import uk.tozzo.app.core.print.PrinterLink
import uk.tozzo.app.core.print.PrinterSettings
import uk.tozzo.app.core.print.PrinterStore
import uk.tozzo.app.domain.PrinterWidth
import java.io.IOException
import javax.inject.Inject

private const val STOP_TIMEOUT_MS = 5_000L

data class PrinterUiState(
    val scanning: Boolean = false,
    val found: List<BluetoothPrinter> = emptyList(),
    /** The address being connected to. */
    val connecting: String? = null,
    @param:StringRes val message: Int? = null,
    val failed: Boolean = false,
) {
    val busy get() = scanning || connecting != null
}

/** Chooses the printer and the paper width of this device. */
@HiltViewModel
class PrinterViewModel
    @Inject
    constructor(
        private val store: PrinterStore,
        private val link: PrinterLink,
    ) : ViewModel() {
        private val uiState = MutableStateFlow(PrinterUiState())

        val state: StateFlow<PrinterUiState> = uiState.asStateFlow()

        /** Null until the first read. */
        val settings: StateFlow<PrinterSettings?> =
            store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

        fun scan() {
            if (uiState.value.busy) return
            uiState.value = PrinterUiState(scanning = true)
            attempt {
                val found = link.scan()
                uiState.value =
                    PrinterUiState(
                        found = found,
                        message = R.string.printer_scan_empty.takeIf { found.isEmpty() },
                    )
            }
        }

        /** Saves [printer] only after a connection that worked. */
        fun connect(printer: BluetoothPrinter) {
            if (uiState.value.busy) return
            uiState.update { it.copy(connecting = printer.address, message = null, failed = false) }
            attempt {
                link.check(printer.address)
                store.setPrinter(printer)
                uiState.value = PrinterUiState(message = R.string.printer_connected)
            }
        }

        fun remove() =
            attempt {
                store.setPrinter(null)
                uiState.value = PrinterUiState(message = R.string.printer_removed)
            }

        fun setWidth(width: PrinterWidth) = attempt { store.setWidth(width) }

        fun onPermissionDenied() = fail(R.string.printer_permission_denied)

        /** A failure keeps the list of devices, so another one can be tried. */
        private fun attempt(block: suspend () -> Unit) {
            viewModelScope.launch {
                try {
                    block()
                } catch (e: PrinterException) {
                    fail(printerErrorRes(e.error))
                } catch (_: IOException) {
                    fail(R.string.printer_save_failed)
                }
            }
        }

        private fun fail(
            @StringRes message: Int,
        ) = uiState.update { PrinterUiState(found = it.found, message = message, failed = true) }
    }
