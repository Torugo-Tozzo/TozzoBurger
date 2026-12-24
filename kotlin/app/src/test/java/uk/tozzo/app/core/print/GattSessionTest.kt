package uk.tozzo.app.core.print

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBluetoothGatt
import java.util.UUID

/** The connection against Robolectric's Bluetooth, which plays the printer; it does not replace a real one. */
@RunWith(RobolectricTestRunner::class)
class GattSessionTest {
    private val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:FF")
    private val session = GattSession(RuntimeEnvironment.getApplication())

    /** Keeps every value written to it. */
    private class Characteristic(
        properties: Int,
    ) : BluetoothGattCharacteristic(UUID.randomUUID(), properties, PERMISSION_WRITE) {
        val written = mutableListOf<ByteArray>()

        @Deprecated("Robolectric's gatt still sets the value through it")
        override fun setValue(value: ByteArray): Boolean {
            written += value
            return true
        }
    }

    private fun characteristic(properties: Int) = Characteristic(properties)

    private fun service(vararg characteristics: BluetoothGattCharacteristic) =
        BluetoothGattService(UUID.randomUUID(), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
            characteristics.forEach { addCharacteristic(it) }
        }

    /** Connects [session] to a device with [services] and returns its shadow. */
    private fun connect(vararg services: BluetoothGattService): ShadowBluetoothGatt =
        runBlocking {
            val connecting = async(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { session.connect(device) }
            val gatt: BluetoothGatt = shadowOf(device).bluetoothGatts.single()
            val shadow = shadowOf(gatt)
            services.forEach { shadow.addDiscoverableService(it) }
            shadow.notifyConnection(device.address)
            connecting.await()
            shadow
        }

    @Test
    fun writesInOrderInChunksThatFitEveryDevice() {
        val target = characteristic(BluetoothGattCharacteristic.PROPERTY_WRITE)
        val shadow = connect(service(characteristic(BluetoothGattCharacteristic.PROPERTY_READ)), service(target))
        val bytes = ByteArray(45) { it.toByte() }

        runBlocking {
            assertEquals(target.uuid, session.writable().uuid)
            session.write(session.writable(), bytes)
            session.close()
        }

        assertEquals(listOf(20, 20, 5), target.written.map { it.size })
        assertEquals(bytes.toList(), target.written.flatMap { it.toList() })
        assertTrue(shadow.isClosed)
    }

    @Test
    fun aDeviceThatTakesNoDataIsNotAPrinter() {
        connect(service(characteristic(BluetoothGattCharacteristic.PROPERTY_READ)))
        val e = assertThrows(PrinterException::class.java) { session.writable() }
        assertEquals(PrinterError.NOT_WRITABLE, e.error)
    }
}
