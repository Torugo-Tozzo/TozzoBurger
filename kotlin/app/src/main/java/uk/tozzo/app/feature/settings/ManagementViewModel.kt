package uk.tozzo.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.R
import uk.tozzo.app.core.data.AddressLookups
import uk.tozzo.app.core.data.ApiCache
import uk.tozzo.app.core.data.HoursBlock
import uk.tozzo.app.core.data.StaffCalendar
import uk.tozzo.app.core.network.AdminApi
import uk.tozzo.app.core.network.BusinessHoursBody
import uk.tozzo.app.core.network.EstablishmentView
import uk.tozzo.app.core.network.UpdateEstablishmentRequest
import uk.tozzo.app.core.network.UpdatePreferencesRequest
import uk.tozzo.app.core.network.toApiProblem
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.core.session.ProfileRefresher
import uk.tozzo.app.core.sync.Connectivity
import uk.tozzo.app.domain.AddressForm
import uk.tozzo.app.domain.BusinessModule
import uk.tozzo.app.domain.BusinessProfile
import uk.tozzo.app.domain.DayHours
import uk.tozzo.app.domain.Role
import uk.tozzo.app.domain.defaultCountry
import uk.tozzo.app.domain.toBlocks
import uk.tozzo.app.domain.toggleModule
import uk.tozzo.app.domain.toggleProfile
import uk.tozzo.app.ui.adminMessage
import java.util.Locale
import javax.inject.Inject

private const val CACHE_KEY = "establishment"
private const val HTTP_CONFLICT = 409

data class PreferencesForm(
    val profiles: List<BusinessProfile>,
    val modules: List<BusinessModule>,
    val revision: Int,
)

data class ManagementUiState(
    val view: EstablishmentView? = null,
    val info: UpdateEstablishmentRequest? = null,
    val preferences: PreferencesForm? = null,
    /** The hours being edited, one entry per weekday; null when the editor is closed. */
    val hours: List<DayHours>? = null,
    val busy: Boolean = false,
    /** The result of the last write, or why the data could not be read. */
    val message: Int? = null,
    val conflict: Boolean = false,
)

private fun EstablishmentView.form() =
    UpdateEstablishmentRequest(
        tradeName = tradeName,
        phone = phone.orEmpty(),
        zipCode = address.zipCode.orEmpty(),
        addressStreet = address.street.orEmpty(),
        addressNumber = address.number.orEmpty(),
        addressComplement = address.complement.orEmpty(),
        addressNeighborhood = address.neighborhood.orEmpty(),
        addressCity = address.city.orEmpty(),
        addressState = address.state.orEmpty(),
        addressCountry = address.country?.takeIf { it.isNotBlank() } ?: defaultCountry(Locale.getDefault()),
        cnpj = cnpj.orEmpty(),
    )

internal fun UpdateEstablishmentRequest.addressForm() =
    AddressForm(
        street = addressStreet,
        neighborhood = addressNeighborhood,
        zipCode = zipCode,
        city = addressCity,
        state = addressState,
        country = addressCountry,
    )

/** The parts of the settings that talk to the server: read offline from the last answer, written online. */
@Suppress("TooGenericExceptionCaught", "TooManyFunctions", "LongParameterList")
@HiltViewModel
class ManagementViewModel
    @Inject
    constructor(
        private val api: AdminApi,
        private val cache: ApiCache,
        staff: StaffCalendar,
        private val profile: ProfileRefresher,
        binding: DeviceBinding,
        connectivity: Connectivity,
        /** What helps to fill the address. */
        val lookups: AddressLookups,
    ) : ViewModel() {
        val role = binding.current.value?.role
        val online: StateFlow<Boolean> = connectivity.online
        private val ui = MutableStateFlow(ManagementUiState())
        val state: StateFlow<ManagementUiState> = ui.asStateFlow()

        /** The synced business hours: what a save sends comes back through here. */
        val hours: StateFlow<List<HoursBlock>> =
            staff.businessHours().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        private val manager = role == Role.OWNER || role == Role.MANAGER
        private val staffRole = manager || role == Role.EMPLOYEE

        init {
            if (staffRole) {
                viewModelScope.launch {
                    cache.read(CACHE_KEY, EstablishmentView.serializer())?.let(::show)
                    connectivity.online.collect { if (it) load() }
                }
            }
        }

        private fun show(view: EstablishmentView) = ui.update { it.copy(view = view, info = view.form()) }

        fun reload() {
            viewModelScope.launch { load() }
        }

        private suspend fun load() {
            try {
                val view = api.establishment()
                cache.write(CACHE_KEY, EstablishmentView.serializer(), view)
                show(view)
                if (role == Role.OWNER) loadPreferences()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(message = e.adminMessage(R.string.set_load_failed)) }
            }
        }

        private suspend fun loadPreferences() {
            val saved = api.preferences()
            val form =
                PreferencesForm(
                    saved.profiles.mapNotNull { name -> BusinessProfile.entries.find { it.name == name } },
                    saved.visibleModules.mapNotNull { name -> BusinessModule.entries.find { it.name == name } },
                    saved.revision,
                )
            ui.update { it.copy(preferences = form, conflict = false) }
        }

        fun editInfo(change: (UpdateEstablishmentRequest) -> UpdateEstablishmentRequest) =
            ui.update { it.copy(info = it.info?.let(change)) }

        /** The address of the establishment through the same fields an order uses. */
        fun editAddress(change: (AddressForm) -> AddressForm) =
            editInfo { info ->
                val form = change(info.addressForm())
                info.copy(
                    zipCode = form.zipCode,
                    addressStreet = form.street,
                    addressNeighborhood = form.neighborhood,
                    addressCity = form.city,
                    addressState = form.state,
                    addressCountry = form.country,
                )
            }

        fun saveInfo() {
            val info = ui.value.info?.takeIf { role == Role.OWNER && it.tradeName.isNotBlank() } ?: return
            write(R.string.set_info_failed, R.string.set_info_saved) {
                show(api.updateEstablishment(info))
                profile.refreshBindingFromServer()
            }
        }

        fun chooseProfile(chosen: BusinessProfile) =
            editPreferences {
                val (profiles, modules) = toggleProfile(it.profiles, it.modules, chosen)
                it.copy(profiles = profiles, modules = modules)
            }

        fun chooseModule(module: BusinessModule) =
            editPreferences { it.copy(modules = toggleModule(it.modules, module)) }

        private fun editPreferences(change: (PreferencesForm) -> PreferencesForm) =
            ui.update { it.copy(preferences = it.preferences?.let(change)) }

        fun savePreferences() {
            val form = ui.value.preferences?.takeIf { role == Role.OWNER && it.profiles.isNotEmpty() } ?: return
            write(R.string.set_prefs_failed, R.string.set_prefs_saved) {
                api.updatePreferences(
                    UpdatePreferencesRequest(
                        form.profiles.map { it.name },
                        form.modules.map { it.name },
                        form.revision,
                    ),
                )
                loadPreferences()
                profile.refreshBindingFromServer()
            }
        }

        fun openHours(days: List<DayHours>?) = ui.update { it.copy(hours = days, message = null) }

        fun editDay(
            day: Int,
            change: (DayHours) -> DayHours,
        ) = ui.update { state -> state.copy(hours = state.hours?.map { if (it.day == day) change(it) else it }) }

        fun saveHours() {
            val days = ui.value.hours?.takeIf { manager } ?: return
            if (days.any { it.open && it.start == it.end }) {
                ui.update { it.copy(message = R.string.hours_invalid) }
                return
            }
            write(R.string.hours_failed, null) {
                api.setBusinessHours(BusinessHoursBody(toBlocks(days)))
                ui.update { it.copy(hours = null) }
            }
        }

        private fun write(
            failed: Int,
            done: Int?,
            action: suspend () -> Unit,
        ) {
            if (ui.value.busy) return
            ui.update { it.copy(busy = true, message = null) }
            viewModelScope.launch {
                try {
                    action()
                    ui.update { it.copy(message = done) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val conflict = e.toApiProblem()?.status == HTTP_CONFLICT
                    val message = if (conflict) R.string.set_prefs_conflict else e.adminMessage(failed)
                    ui.update { it.copy(message = message, conflict = conflict) }
                } finally {
                    ui.update { it.copy(busy = false) }
                }
            }
        }
    }
