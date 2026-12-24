package uk.tozzo.app.core.print

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.location.LocationManager
import android.os.Build
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val SCAN_MS = 3_000L

/** [PrinterLink] over Bluetooth Low Energy, ported from `useBLE.ts`. One scan, check or print at a time. */
@Singleton
@SuppressLint("MissingPermission") // The screens ask for it; a missing one surfaces as PrinterError.PERMISSION.
class BlePrinterLink
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : PrinterLink {
        private val mutex = Mutex()

        override suspend fun scan(): List<BluetoothPrinter> =
            exclusive { adapter ->
                if (locationIsOff()) throw PrinterException(PrinterError.LOCATION_OFF)
                val scanner = adapter.bluetoothLeScanner ?: throw PrinterException(PrinterError.BLUETOOTH_OFF)
                val found = ConcurrentHashMap<String, BluetoothPrinter>()
                val failure = CompletableDeferred<Unit>()
                val callback =
                    object : ScanCallback() {
                        override fun onScanResult(
                            callbackType: Int,
                            result: ScanResult,
                        ) {
                            val name = result.scanRecord?.deviceName ?: result.device.name
                            if (name.isNullOrBlank()) return
                            found.putIfAbsent(result.device.address, BluetoothPrinter(result.device.address, name))
                        }

                        override fun onScanFailed(errorCode: Int) {
                            failure.complete(Unit)
                        }
                    }
                val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
                scanner.startScan(null, settings, callback)
                val failed =
                    try {
                        withTimeoutOrNull(SCAN_MS) { failure.await() } != null
                    } finally {
                        scanner.stopScan(callback)
                    }
                if (failed) throw PrinterException(PrinterError.SCAN)
                found.values.sortedBy { it.name }
            }

        override suspend fun check(address: String) = connected(address) { it.writable() }

        override suspend fun send(
            address: String,
            bytes: ByteArray,
        ) = connected(address) { it.write(it.writable(), bytes) }

        private suspend fun connected(
            address: String,
            block: suspend (GattSession) -> Unit,
        ) = exclusive { adapter ->
            val session = GattSession(context)
            try {
                session.connect(adapter.getRemoteDevice(address))
                block(session)
            } finally {
                session.close()
            }
        }

        private suspend fun <T> exclusive(block: suspend (BluetoothAdapter) -> T): T =
            mutex.withLock {
                withContext(Dispatchers.IO) {
                    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                    try {
                        if (adapter?.isEnabled != true) throw PrinterException(PrinterError.BLUETOOTH_OFF)
                        block(adapter)
                    } catch (e: SecurityException) {
                        throw PrinterException(PrinterError.PERMISSION, e)
                    } catch (e: CancellationException) {
                        // Before IllegalStateException, its superclass.
                        throw e
                    } catch (e: IllegalStateException) {
                        // The scanner throws it when Bluetooth is turned off meanwhile.
                        throw PrinterException(PrinterError.BLUETOOTH_OFF, e)
                    }
                }
            }

        /** Up to Android 11 a scan finds nothing, without an error, while the location is off. */
        private fun locationIsOff(): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return false
            val location = context.getSystemService(LocationManager::class.java)
            return location != null && !LocationManagerCompat.isLocationEnabled(location)
        }
    }
