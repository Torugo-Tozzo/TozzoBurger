package uk.tozzo.app.feature.print

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import uk.tozzo.app.R
import uk.tozzo.app.core.print.BluetoothPrinter
import uk.tozzo.app.core.print.PrinterError
import uk.tozzo.app.domain.PrinterWidth
import uk.tozzo.app.testing.FakePrinterLink
import uk.tozzo.app.testing.FakePrinterStore

@OptIn(ExperimentalCoroutinesApi::class)
class PrinterViewModelTest {
    private val printer = BluetoothPrinter("AA:BB", "MTP-II")
    private val store = FakePrinterStore()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `scan, connect and remove`() {
        val viewModel = PrinterViewModel(store, FakePrinterLink(listOf(printer)))
        viewModel.scan()
        assertEquals(listOf(printer), viewModel.state.value.found)

        viewModel.connect(printer)
        assertEquals(printer, store.settings.value.printer)
        assertEquals(PrinterUiState(message = R.string.printer_connected), viewModel.state.value)

        viewModel.setWidth(PrinterWidth.MM_58)
        viewModel.remove()
        assertNull(store.settings.value.printer)
        assertEquals(PrinterWidth.MM_58, store.settings.value.width)
    }

    @Test
    fun `a failed connection saves nothing and keeps the list`() {
        val link = FakePrinterLink(listOf(printer))
        val viewModel = PrinterViewModel(store, link)
        viewModel.scan()
        link.failure = PrinterError.NOT_WRITABLE
        viewModel.connect(printer)

        assertNull(store.settings.value.printer)
        val state = viewModel.state.value
        assertEquals(R.string.printer_not_writable, state.message)
        assertTrue(state.failed)
        assertFalse(state.busy)
        assertEquals(listOf(printer), state.found)
    }

    @Test
    fun `an empty scan and Bluetooth off say so`() {
        val link = FakePrinterLink()
        val viewModel = PrinterViewModel(store, link)
        viewModel.scan()
        assertEquals(R.string.printer_scan_empty, viewModel.state.value.message)
        link.failure = PrinterError.BLUETOOTH_OFF
        viewModel.scan()
        assertEquals(R.string.printer_bluetooth_off, viewModel.state.value.message)
    }
}
