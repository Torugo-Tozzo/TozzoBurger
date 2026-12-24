package uk.tozzo.app.core.print

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import uk.tozzo.app.domain.PrinterWidth
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class BluetoothPrinter(
    val address: String,
    val name: String,
)

data class PrinterSettings(
    val printer: BluetoothPrinter? = null,
    val width: PrinterWidth = PrinterWidth.DEFAULT,
)

/** The printer of this device: never synced, and kept when the user signs out or unbinds the device. */
interface PrinterStore {
    val settings: Flow<PrinterSettings>

    /** Null forgets the printer; the width stays. */
    suspend fun setPrinter(printer: BluetoothPrinter?)

    suspend fun setWidth(width: PrinterWidth)
}

@Singleton
class DataStorePrinterStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : PrinterStore {
        private val dataStore: DataStore<Preferences> =
            PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("printer") }

        override val settings: Flow<PrinterSettings> =
            dataStore.data
                // An unreadable file means no printer chosen, not a crash.
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .map { prefs ->
                    PrinterSettings(
                        printer = prefs[ADDRESS]?.let { BluetoothPrinter(it, prefs[NAME] ?: it) },
                        width = PrinterWidth.fromLabel(prefs[WIDTH]),
                    )
                }

        override suspend fun setPrinter(printer: BluetoothPrinter?) {
            dataStore.edit { prefs ->
                if (printer == null) {
                    prefs.remove(ADDRESS)
                    prefs.remove(NAME)
                } else {
                    prefs[ADDRESS] = printer.address
                    prefs[NAME] = printer.name
                }
            }
        }

        override suspend fun setWidth(width: PrinterWidth) {
            dataStore.edit { it[WIDTH] = width.label }
        }

        private companion object {
            val ADDRESS = stringPreferencesKey("address")
            val NAME = stringPreferencesKey("name")
            val WIDTH = stringPreferencesKey("width")
        }
    }
