package uk.tozzo.app.core.print

import java.io.IOException

enum class PrinterError { BLUETOOTH_OFF, LOCATION_OFF, PERMISSION, SCAN, CONNECTION, NOT_WRITABLE, WRITE }

class PrinterException(
    val error: PrinterError,
    cause: Throwable? = null,
) : IOException("Printer: $error", cause)

/** The Bluetooth side of printing. Every function throws [PrinterException] when it fails. */
interface PrinterLink {
    /** The nearby devices that have a name. */
    suspend fun scan(): List<BluetoothPrinter>

    /** Connects, checks that the device takes data and disconnects. */
    suspend fun check(address: String)

    /** Connects, sends [bytes] and disconnects. */
    suspend fun send(
        address: String,
        bytes: ByteArray,
    )
}
