package uk.tozzo.app.core.print

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import uk.tozzo.app.core.data.SaleView
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.domain.Receipt
import uk.tozzo.app.domain.ReceiptFormatter
import uk.tozzo.app.domain.ReceiptLabels
import uk.tozzo.app.domain.ReceiptLine
import java.time.ZoneId
import javax.inject.Inject

internal const val FREE_PRINTS_PER_DAY = 30
private const val FREE_PLAN = "FREE"

sealed interface PrintResult {
    data object Sent : PrintResult

    data object NoPrinter : PrintResult

    data object LimitReached : PrintResult

    data class Failed(
        val error: PrinterError,
    ) : PrintResult
}

/** Prints the receipt of a sale: the FREE quota, the chosen printer, the layout, the sending and its log. */
class PrintSale
    @Inject
    constructor(
        private val store: PrinterStore,
        private val link: PrinterLink,
        private val logs: PrintLogs,
        private val binding: DeviceBinding,
    ) {
        suspend fun print(
            sale: SaleView,
            labels: ReceiptLabels,
        ): PrintResult {
            val settings = store.settings.first()
            val printer = settings.printer
            return when {
                printer == null -> PrintResult.NoPrinter
                limitReached() -> PrintResult.LimitReached
                else -> {
                    val zone = ZoneId.systemDefault()
                    send(printer, ReceiptFormatter.format(sale.toReceipt(labels), labels, settings.width, zone))
                }
            }
        }

        private suspend fun send(
            printer: BluetoothPrinter,
            text: String,
        ): PrintResult =
            try {
                // ASCII, except in Hindi and Chinese.
                link.send(printer.address, text.toByteArray(Charsets.UTF_8))
                record()
                PrintResult.Sent
            } catch (e: PrinterException) {
                Log.w("PrintSale", "The receipt was not printed", e)
                PrintResult.Failed(e.error)
            }

        private suspend fun limitReached(): Boolean {
            val plan = binding.current.value?.plan ?: FREE_PLAN
            return plan == FREE_PLAN && logs.countToday() >= FREE_PRINTS_PER_DAY
        }

        /** The paper is already out: a log that fails must not tell the user to print again. */
        @Suppress("TooGenericExceptionCaught")
        private suspend fun record() {
            try {
                logs.record()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PrintSale", "Printed, but the print log was not saved", e)
            }
        }

        private fun SaleView.toReceipt(labels: ReceiptLabels) =
            Receipt(
                saleId = id,
                customerName = customerName,
                soldAt = soldAt,
                lines =
                    lines.map {
                        ReceiptLine(it.productName ?: labels.unknownProduct, it.quantity, it.unitPriceCents)
                    },
                totalCents = totalCents,
            )
    }
