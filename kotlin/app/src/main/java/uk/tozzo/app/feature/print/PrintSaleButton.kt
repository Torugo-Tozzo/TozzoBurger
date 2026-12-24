package uk.tozzo.app.feature.print

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.tozzo.app.R
import uk.tozzo.app.core.data.SaleView
import uk.tozzo.app.core.print.PrintResult
import uk.tozzo.app.core.print.PrintSale
import uk.tozzo.app.domain.ReceiptLabels
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.TozzoButton
import javax.inject.Inject

data class PrintUiState(
    val printing: Boolean = false,
    @param:StringRes val message: Int? = null,
    val failed: Boolean = false,
)

@HiltViewModel
class PrintSaleViewModel
    @Inject
    constructor(
        private val printSale: PrintSale,
    ) : ViewModel() {
        private val uiState = MutableStateFlow(PrintUiState())

        val state: StateFlow<PrintUiState> = uiState.asStateFlow()

        fun print(
            sale: SaleView,
            labels: ReceiptLabels,
        ) {
            if (uiState.value.printing) return
            uiState.value = PrintUiState(printing = true)
            viewModelScope.launch {
                @Suppress("TooGenericExceptionCaught")
                try {
                    // Leaving the screen must not cut the receipt in half; every Bluetooth step has a timeout.
                    val result = withContext(NonCancellable) { printSale.print(sale, labels) }
                    show(printResultRes(result), failed = result != PrintResult.Sent)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    show(R.string.printer_print_failed, failed = true)
                }
            }
        }

        fun onPermissionDenied() = show(R.string.printer_permission_denied, failed = true)

        private fun show(
            @StringRes message: Int,
            failed: Boolean,
        ) {
            uiState.value = PrintUiState(message = message, failed = failed)
        }
    }

/** "Print" and, under it, how the last print went. */
@Composable
fun PrintSaleButton(
    sale: SaleView,
    viewModel: PrintSaleViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val labels = receiptLabels()
    val withPermission = rememberBluetoothPermission(scans = false, onDenied = viewModel::onPermissionDenied)
    state.message?.let {
        Text(
            stringResource(it),
            color = if (state.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
    TozzoButton(
        text = stringResource(R.string.printer_print),
        onClick = { withPermission { viewModel.print(sale, labels) } },
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Outline,
        loading = state.printing,
    )
}
