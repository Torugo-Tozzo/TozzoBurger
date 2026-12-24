package uk.tozzo.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.core.network.EstablishmentView
import uk.tozzo.app.core.network.UpdateEstablishmentRequest
import uk.tozzo.app.domain.BusinessModule
import uk.tozzo.app.domain.BusinessProfile
import uk.tozzo.app.domain.DayHours
import uk.tozzo.app.domain.Role
import uk.tozzo.app.domain.profileChoices
import uk.tozzo.app.domain.weekHours
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.LabeledCheckbox
import uk.tozzo.app.ui.components.PlaceFields
import uk.tozzo.app.ui.components.TimeButton
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.TozzoTextField
import uk.tozzo.app.ui.components.ZipCodeField
import uk.tozzo.app.ui.components.openWebPath
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** What the role may see of plan, business hours, profiles and the establishment. COOK and DRIVER: nothing. */
@Composable
fun ManagementSections(viewModel: ManagementViewModel = hiltViewModel()) {
    val role = viewModel.role
    if (role != Role.OWNER && role != Role.MANAGER && role != Role.EMPLOYEE) return
    val state by viewModel.state.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val editable = online && !state.busy
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!online) Text(stringResource(R.string.admin_offline))
        state.message?.let { Text(stringResource(it)) }
        state.view?.let { Plan(it, owner = role == Role.OWNER) }
        if (role != Role.EMPLOYEE) Hours(viewModel, state.hours, editable)
        if (role != Role.OWNER) return@Column
        state.preferences?.let { Preferences(viewModel, it, editable && !state.conflict) }
        if (state.conflict) {
            TozzoButton(stringResource(R.string.set_prefs_reload), viewModel::reload, variant = ButtonVariant.Outline)
        }
        state.info?.let { Info(it, viewModel, editable) }
        TozzoCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_data_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.set_data_description), style = MaterialTheme.typography.bodySmall)
            TozzoButton(
                stringResource(R.string.set_data_web),
                { context.openWebPath("/dashboard/settings") },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
            )
        }
    }
}

private fun planName(plan: String) =
    when (plan) {
        "FREE" -> R.string.set_plan_free
        "LEGACY_PAID" -> R.string.set_plan_legacy
        "ENTERPRISE" -> R.string.set_plan_enterprise
        else -> R.string.set_plan_paid
    }

@Composable
private fun Line(
    label: Int,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(stringResource(label))
        Text(value)
    }
}

@Composable
private fun Plan(
    view: EstablishmentView,
    owner: Boolean,
) {
    val context = LocalContext.current
    val unlimited = stringResource(R.string.set_unlimited)
    val free = view.plan == "FREE"

    fun usage(
        used: Int,
        limit: Int?,
    ) = if (free && limit != null) "$used/$limit" else unlimited
    TozzoCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.set_plan_title), style = MaterialTheme.typography.titleMedium)
        Line(R.string.set_plan_current, stringResource(planName(view.plan)))
        Line(R.string.set_prints_today, usage(view.usage.printsToday, view.limits.printsPerDay))
        Line(R.string.set_reports_month, usage(view.usage.reportsThisMonth, view.limits.reportsPerMonth))
        Line(R.string.set_devices_used, view.usage.devices.toString())
        if (owner && free) {
            TozzoButton(
                stringResource(R.string.set_upgrade),
                { context.openWebPath("/plan") },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
            )
        }
    }
}

// 0 is Sunday, which DayOfWeek calls 7.
private fun dayName(day: Int) =
    DayOfWeek.of(if (day == 0) DayOfWeek.SUNDAY.value else day).getDisplayName(TextStyle.FULL, Locale.getDefault())

@Composable
private fun Hours(
    viewModel: ManagementViewModel,
    editing: List<DayHours>?,
    editable: Boolean,
) {
    val saved by viewModel.hours.collectAsStateWithLifecycle()
    val closed = stringResource(R.string.hours_closed)
    TozzoCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.cal_business_hours), style = MaterialTheme.typography.titleMedium)
        if (editing == null) {
            weekHours(saved).forEach {
                val text = if (it.open) "${it.start}–${it.end}" else closed
                Text("${dayName(it.day)}: $text")
            }
            TozzoButton(
                stringResource(R.string.hours_edit),
                { viewModel.openHours(weekHours(saved)) },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
                enabled = editable,
            )
            return@TozzoCard
        }
        Text(stringResource(R.string.hours_description), style = MaterialTheme.typography.bodySmall)
        editing.forEach { day ->
            LabeledCheckbox(dayName(day.day), day.open, { on -> viewModel.editDay(day.day) { it.copy(open = on) } })
            if (!day.open) return@forEach
            Row(Modifier.padding(start = 24.dp), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.hours_opening))
                TimeButton(day.start) { time -> viewModel.editDay(day.day) { it.copy(start = time) } }
                Text(stringResource(R.string.hours_closing))
                TimeButton(day.end) { time -> viewModel.editDay(day.day) { it.copy(end = time) } }
            }
        }
        TozzoButton(
            stringResource(R.string.hours_save),
            viewModel::saveHours,
            Modifier.fillMaxWidth(),
            enabled = editable,
        )
        TozzoButton(
            stringResource(R.string.common_cancel),
            { viewModel.openHours(null) },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Ghost,
        )
    }
}

private fun profileName(profile: BusinessProfile) =
    when (profile) {
        BusinessProfile.FOOD -> R.string.set_food
        BusinessProfile.STORE -> R.string.set_store
        BusinessProfile.SERVICES -> R.string.set_services
    }

private fun moduleName(module: BusinessModule) =
    when (module) {
        BusinessModule.ORDERS -> R.string.nav_orders
        BusinessModule.KITCHEN -> R.string.nav_kitchen
        BusinessModule.DELIVERIES -> R.string.nav_deliveries
        BusinessModule.SERVICES -> R.string.nav_services
        BusinessModule.ESTIMATES -> R.string.nav_estimates
        BusinessModule.SERVICE_ORDERS -> R.string.nav_service_orders
        else -> R.string.nav_schedule
    }

@Composable
private fun Preferences(
    viewModel: ManagementViewModel,
    form: PreferencesForm,
    editable: Boolean,
) {
    TozzoCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.set_profiles), style = MaterialTheme.typography.titleMedium)
        BusinessProfile.entries.forEach { profile ->
            val chosen = profile in form.profiles
            LabeledCheckbox(
                stringResource(profileName(profile)),
                chosen,
                { if (editable) viewModel.chooseProfile(profile) },
            )
            if (!chosen) return@forEach
            profileChoices(profile).forEach { module -> Module(viewModel, form, module, editable) }
        }
        Text(stringResource(R.string.set_modules), style = MaterialTheme.typography.titleSmall)
        Module(viewModel, form, BusinessModule.SCHEDULE, editable)
        TozzoButton(
            stringResource(R.string.set_prefs_save),
            viewModel::savePreferences,
            Modifier.fillMaxWidth(),
            enabled = editable && form.profiles.isNotEmpty(),
        )
    }
}

@Composable
private fun Module(
    viewModel: ManagementViewModel,
    form: PreferencesForm,
    module: BusinessModule,
    editable: Boolean,
) = LabeledCheckbox(
    stringResource(moduleName(module)),
    module in form.modules,
    { if (editable) viewModel.chooseModule(module) },
    Modifier.padding(start = 24.dp),
)

@Composable
private fun Info(
    info: UpdateEstablishmentRequest,
    viewModel: ManagementViewModel,
    editable: Boolean,
) {
    @Composable
    fun field(
        value: String,
        label: Int,
        change: UpdateEstablishmentRequest.(String) -> UpdateEstablishmentRequest,
    ) = TozzoTextField(value, { typed -> viewModel.editInfo { it.change(typed) } }, stringResource(label))
    TozzoCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.set_info_title), style = MaterialTheme.typography.titleMedium)
        field(info.tradeName, R.string.set_trade_name) { copy(tradeName = it) }
        field(info.phone, R.string.set_phone) { copy(phone = it) }
        val address = info.addressForm()
        ZipCodeField(address.zipCode, address.country, viewModel::editAddress, viewModel.lookups)
        field(info.addressStreet, R.string.set_street) { copy(addressStreet = it) }
        field(info.addressNumber, R.string.set_number) { copy(addressNumber = it) }
        field(info.addressComplement, R.string.set_complement) { copy(addressComplement = it) }
        field(info.addressNeighborhood, R.string.set_neighborhood) { copy(addressNeighborhood = it) }
        PlaceFields(address, viewModel::editAddress, viewModel.lookups)
        field(info.cnpj, R.string.set_cnpj) { copy(cnpj = it) }
        TozzoButton(
            stringResource(R.string.set_info_save),
            viewModel::saveInfo,
            Modifier.fillMaxWidth(),
            enabled = editable && info.tradeName.isNotBlank(),
        )
    }
}
