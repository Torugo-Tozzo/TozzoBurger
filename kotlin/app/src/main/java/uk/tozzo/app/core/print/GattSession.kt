package uk.tozzo.app.core.print

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val CONNECT_MS = 15_000L
private const val STEP_MS = 10_000L
private const val DISCONNECT_MS = 2_000L

// Writes without a response are only queued when their callback runs; let the last ones leave the phone.
private const val DRAIN_MS = 500L

/** What fits in one write on every BLE device: the default 23-byte MTU less its 3-byte header. */
internal const val BLE_CHUNK_BYTES = 20

/** One BLE connection: [connect], then [writable] and [write], and always [close]. */
@SuppressLint("MissingPermission") // See BlePrinterLink.
internal class GattSession(
    private val context: Context,
) {
    private enum class Step { CONNECTED, DISCOVERED, WRITTEN }

    private val steps = Channel<Step>(Channel.UNLIMITED)
    private val disconnected = CompletableDeferred<Unit>()
    private var gatt: BluetoothGatt? = null

    private val callback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    steps.trySend(Step.CONNECTED)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    disconnected.complete(Unit)
                    steps.close(PrinterException(PrinterError.CONNECTION))
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) = finish(Step.DISCOVERED, status, PrinterError.CONNECTION)

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) = finish(Step.WRITTEN, status, PrinterError.WRITE)
        }

    private fun finish(
        step: Step,
        status: Int,
        error: PrinterError,
    ) {
        if (status == BluetoothGatt.GATT_SUCCESS) steps.trySend(step) else steps.close(PrinterException(error))
    }

    suspend fun connect(device: BluetoothDevice) {
        val opened = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        gatt = opened ?: throw PrinterException(PrinterError.CONNECTION)
        await(CONNECT_MS, PrinterError.CONNECTION)
        if (!opened.discoverServices()) throw PrinterException(PrinterError.CONNECTION)
        await(STEP_MS, PrinterError.CONNECTION)
    }

    /** The first characteristic that takes writes, in the order of the device, like the React Native app. */
    fun writable(): BluetoothGattCharacteristic =
        gatt
            ?.services
            .orEmpty()
            .flatMap { it.characteristics }
            .firstOrNull { it.confirmsWrites() || it.has(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) }
            ?: throw PrinterException(PrinterError.NOT_WRITABLE)

    suspend fun write(
        target: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ) {
        val confirms = target.confirmsWrites()
        val type =
            if (confirms) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
        bytes.asList().chunked(BLE_CHUNK_BYTES).forEach { chunk ->
            if (!writeChunk(target, chunk.toByteArray(), type)) throw PrinterException(PrinterError.WRITE)
            await(STEP_MS, PrinterError.WRITE)
        }
        if (!confirms) delay(DRAIN_MS)
    }

    @Suppress("DEPRECATION") // The only write there is up to Android 12.
    private fun writeChunk(
        target: BluetoothGattCharacteristic,
        chunk: ByteArray,
        type: Int,
    ): Boolean {
        val open = gatt ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            open.writeCharacteristic(target, chunk, type) == BluetoothStatusCodes.SUCCESS
        } else {
            target.writeType = type
            target.value = chunk
            open.writeCharacteristic(target)
        }
    }

    /** Disconnects, even when the caller was cancelled or failed; the receipt already sent stays printed. */
    suspend fun close() {
        val open = gatt ?: return
        gatt = null
        withContext(NonCancellable) {
            try {
                open.disconnect()
                withTimeoutOrNull(DISCONNECT_MS) { disconnected.await() }
            } finally {
                open.close()
            }
        }
    }

    /** Waits for the one operation in flight; a failure or a lost connection closes [steps] with its error. */
    private suspend fun await(
        timeoutMs: Long,
        error: PrinterError,
    ) {
        withTimeoutOrNull(timeoutMs) { steps.receive() } ?: throw PrinterException(error)
    }

    private fun BluetoothGattCharacteristic.has(property: Int) = properties and property != 0

    private fun BluetoothGattCharacteristic.confirmsWrites() = has(BluetoothGattCharacteristic.PROPERTY_WRITE)
}
