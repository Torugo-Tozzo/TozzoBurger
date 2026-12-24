package uk.tozzo.app.testing

import kotlinx.coroutines.flow.MutableStateFlow
import uk.tozzo.app.core.print.BluetoothPrinter
import uk.tozzo.app.core.print.PrinterError
import uk.tozzo.app.core.print.PrinterException
import uk.tozzo.app.core.print.PrinterLink
import uk.tozzo.app.core.print.PrinterSettings
import uk.tozzo.app.core.print.PrinterStore
import uk.tozzo.app.domain.PrinterWidth

class FakePrinterStore(
    initial: PrinterSettings = PrinterSettings(),
) : PrinterStore {
    override val settings = MutableStateFlow(initial)

    override suspend fun setPrinter(printer: BluetoothPrinter?) {
        settings.value = settings.value.copy(printer = printer)
    }

    override suspend fun setWidth(width: PrinterWidth) {
        settings.value = settings.value.copy(width = width)
    }
}

class FakePrinterLink(
    private val nearby: List<BluetoothPrinter> = emptyList(),
) : PrinterLink {
    /** Makes every call throw. */
    var failure: PrinterError? = null
    val sent = mutableListOf<Pair<String, String>>()

    override suspend fun scan(): List<BluetoothPrinter> {
        fail()
        return nearby
    }

    override suspend fun check(address: String) = fail()

    override suspend fun send(
        address: String,
        bytes: ByteArray,
    ) {
        fail()
        sent += address to String(bytes, Charsets.UTF_8)
    }

    private fun fail() {
        failure?.let { throw PrinterException(it) }
    }
}
