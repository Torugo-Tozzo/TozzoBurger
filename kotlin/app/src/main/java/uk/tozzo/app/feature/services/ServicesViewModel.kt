package uk.tozzo.app.feature.services

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.core.data.Service
import uk.tozzo.app.core.data.ServiceCatalog
import uk.tozzo.app.core.data.foldForSearch
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.domain.Role
import javax.inject.Inject

data class ServiceFormState(
    val id: String? = null,
    val name: String = "",
    val description: String = "",
    val priceDigits: String = "",
    val saving: Boolean = false,
    val nameError: Boolean = false,
    val saveError: Boolean = false,
)

@Suppress("TooGenericExceptionCaught")
@HiltViewModel
class ServicesViewModel
    @Inject
    constructor(
        private val catalog: ServiceCatalog,
        deviceBinding: DeviceBinding,
    ) : ViewModel() {
        private val searchState = MutableStateFlow("")
        private val formState = MutableStateFlow<ServiceFormState?>(null)
        private val errorState = MutableStateFlow(false)

        val search: StateFlow<String> = searchState.asStateFlow()
        val form: StateFlow<ServiceFormState?> = formState.asStateFlow()

        /** A delete that could not be written. */
        val deleteFailed: StateFlow<Boolean> = errorState.asStateFlow()

        /** Only the OWNER writes services (`ownerOnly` in the API); the rest of the staff reads. */
        val canEdit: StateFlow<Boolean> =
            deviceBinding.current
                .map { it?.role == Role.OWNER }
                .stateIn(viewModelScope, SharingStarted.Eagerly, deviceBinding.current.value?.role == Role.OWNER)

        /** Null until the first read. */
        val services: StateFlow<List<Service>?> =
            combine(catalog.services(), searchState) { all, text ->
                val needle = foldForSearch(text)
                all.filter {
                    needle.isEmpty() ||
                        foldForSearch("${it.name} ${it.description.orEmpty()}").contains(needle)
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        fun setSearch(text: String) {
            searchState.value = text
        }

        /** Opens the form of a new service (null) or of [service]. */
        fun open(service: Service?) {
            if (!canEdit.value) return
            formState.value =
                if (service == null) {
                    ServiceFormState()
                } else {
                    ServiceFormState(
                        id = service.id,
                        name = service.name,
                        description = service.description.orEmpty(),
                        priceDigits = service.referencePriceCents?.toString().orEmpty(),
                    )
                }
        }

        fun close() {
            formState.value = null
        }

        fun edit(change: (ServiceFormState) -> ServiceFormState) {
            formState.update { it?.let(change) }
        }

        fun save() {
            val form = formState.value?.takeIf { canEdit.value && !it.saving } ?: return
            if (form.name.isBlank()) {
                formState.value = form.copy(nameError = true)
                return
            }
            formState.value = form.copy(saving = true, saveError = false)
            viewModelScope.launch {
                try {
                    // The field holds at most 10 digits (cleanPrice), which is what the API takes.
                    catalog.save(form.id, form.name, form.description, form.priceDigits.toLongOrNull())
                    formState.value = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    formState.update { it?.copy(saving = false, saveError = true) }
                }
            }
        }

        fun delete(id: String) {
            if (!canEdit.value) return
            viewModelScope.launch {
                try {
                    catalog.delete(id)
                    errorState.value = false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    errorState.value = true
                }
            }
        }
    }
