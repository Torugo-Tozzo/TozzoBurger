package uk.tozzo.app.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import uk.tozzo.app.R
import uk.tozzo.app.core.data.ApiCache
import uk.tozzo.app.core.network.AdminApi
import uk.tozzo.app.core.network.ListedDevice
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.core.session.DeviceIdentity
import uk.tozzo.app.core.sync.Connectivity
import uk.tozzo.app.domain.Role
import uk.tozzo.app.ui.adminMessage
import javax.inject.Inject

private const val CACHE_KEY = "devices"

data class DevicesUiState(
    /** Null until something was read (the saved list, or the server's). */
    val devices: List<ListedDevice>? = null,
    val thisDevice: String? = null,
    val busy: Boolean = false,
    val error: Int? = null,
)

@Suppress("TooGenericExceptionCaught")
@HiltViewModel
class DevicesViewModel
    @Inject
    constructor(
        private val api: AdminApi,
        private val cache: ApiCache,
        identity: DeviceIdentity,
        binding: DeviceBinding,
        connectivity: Connectivity,
    ) : ViewModel() {
        private val role = binding.current.value?.role

        /** The API gives the list to the OWNER and the MANAGER; the others only get the printer here. */
        val canList = role == Role.OWNER || role == Role.MANAGER

        /** The API gives the removal to the OWNER only. */
        val canRemove = role == Role.OWNER
        val online: StateFlow<Boolean> = connectivity.online
        private val ui = MutableStateFlow(DevicesUiState())
        val state: StateFlow<DevicesUiState> = ui.asStateFlow()
        private val serializer = ListSerializer(ListedDevice.serializer())

        init {
            if (canList) {
                viewModelScope.launch {
                    val id = identity.id()
                    val saved = cache.read(CACHE_KEY, serializer)
                    ui.update { it.copy(thisDevice = id, devices = saved) }
                    connectivity.online.collect { if (it) load() }
                }
            }
        }

        /** This device leaves by "unbind" in the settings, never from here. */
        fun remove(id: String) {
            val now = ui.value
            if (!canRemove || now.busy || id == now.thisDevice) return
            ui.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                try {
                    api.deleteDevice(id)
                    load()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ui.update { it.copy(error = e.adminMessage(R.string.dev_remove_failed)) }
                } finally {
                    ui.update { it.copy(busy = false) }
                }
            }
        }

        private suspend fun load() {
            try {
                val devices = api.devices()
                cache.write(CACHE_KEY, serializer, devices)
                ui.update { it.copy(devices = devices, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(error = e.adminMessage(R.string.dev_load_failed)) }
            }
        }
    }
