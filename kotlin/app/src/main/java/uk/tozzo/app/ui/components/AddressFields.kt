package uk.tozzo.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import uk.tozzo.app.R
import uk.tozzo.app.core.data.AddressLookups
import uk.tozzo.app.core.data.cepDigits
import uk.tozzo.app.core.data.foldForSearch
import uk.tozzo.app.core.network.PlaceState
import uk.tozzo.app.domain.AddressForm
import uk.tozzo.app.domain.MAX_ADDRESS_NUMBER
import uk.tozzo.app.domain.MAX_ADDRESS_REFERENCE
import uk.tozzo.app.domain.MAX_ADDRESS_SHORT
import uk.tozzo.app.domain.MAX_ADDRESS_STATE
import uk.tozzo.app.domain.MAX_ADDRESS_STREET
import uk.tozzo.app.domain.MAX_ADDRESS_ZIP
import uk.tozzo.app.domain.countryName
import java.util.Locale

private const val MAX_SUGGESTIONS = 30

/** Changes the form as it is when the change arrives, so the answer of a CEP never undoes what was typed. */
typealias EditAddress = ((AddressForm) -> AddressForm) -> Unit

/** The delivery address of an order, in fields. */
@Composable
fun AddressFields(
    form: AddressForm,
    onEdit: EditAddress,
    lookups: AddressLookups,
) {
    val required = stringResource(R.string.address_required)

    @Composable
    fun field(
        value: String,
        label: Int,
        max: Int,
        mandatory: Boolean = false,
        change: AddressForm.(String) -> AddressForm,
    ) = TozzoTextField(
        value,
        { typed -> onEdit { it.change(typed.take(max)) } },
        stringResource(label),
        error = required.takeIf { mandatory && value.isBlank() },
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // What the establishment gives is missing: the owner completes it once, in the settings.
        val incomplete = remember { form.city.isBlank() || form.country.isBlank() }
        if (incomplete) Hint(R.string.address_incomplete_place)
        ZipCodeField(form.zipCode, form.country, onEdit, lookups)
        field(form.street, R.string.address_street, MAX_ADDRESS_STREET, mandatory = true) { copy(street = it) }
        if (!form.noNumber) {
            field(form.number, R.string.address_number, MAX_ADDRESS_NUMBER, mandatory = true) { copy(number = it) }
        }
        LabeledCheckbox(
            stringResource(R.string.address_no_number),
            form.noNumber,
            { checked -> onEdit { it.copy(noNumber = checked, number = "") } },
        )
        field(form.neighborhood, R.string.address_neighborhood, MAX_ADDRESS_SHORT) { copy(neighborhood = it) }
        Hint(R.string.address_neighborhood_hint)
        field(form.complement, R.string.address_complement, MAX_ADDRESS_SHORT) { copy(complement = it) }
        field(form.reference, R.string.address_reference, MAX_ADDRESS_REFERENCE) { copy(reference = it) }
        PlaceFields(form, onEdit, lookups, requiredText = required)
    }
}

/** The postal code; a Brazilian one fills the street, neighborhood, city and state. */
@Composable
fun ZipCodeField(
    zipCode: String,
    country: String,
    onEdit: EditAddress,
    lookups: AddressLookups,
) {
    val edit by rememberUpdatedState(onEdit)
    val digits = cepDigits(zipCode, country)
    // Only a code typed here is looked up: opening a saved address must not rewrite it.
    var known by remember { mutableStateOf(digits) }
    var missed by remember { mutableStateOf(false) }
    LaunchedEffect(digits) {
        missed = false
        if (digits == null || digits == known) return@LaunchedEffect
        val found = lookups.cep(digits)
        known = digits
        if (found != null) edit(found) else missed = true
    }
    TozzoTextField(
        zipCode,
        { typed -> onEdit { it.copy(zipCode = typed.take(MAX_ADDRESS_ZIP)) } },
        stringResource(R.string.address_zip),
        keyboardOptions =
            if (country ==
                "BR"
            ) {
                KeyboardOptions(keyboardType = KeyboardType.Number)
            } else {
                KeyboardOptions()
            },
    )
    if (missed) Hint(R.string.address_zip_not_found)
}

/**
 * Country, state and city. State and city suggest the API's names but take any text: no list has every place,
 * and the form must work offline.
 */
@Composable
fun PlaceFields(
    form: AddressForm,
    onEdit: EditAddress,
    lookups: AddressLookups,
    requiredText: String? = null,
) {
    val states by produceState(emptyList<PlaceState>(), form.country) { value = lookups.states(form.country) }
    val state = states.named(form.state)
    CountryField(form.country, requiredText) { code ->
        // Another country has its own states and cities.
        onEdit { if (it.country == code) it else it.copy(country = code, state = "", city = "") }
    }
    SuggestField(
        form.state,
        { typed -> onEdit { it.copy(state = typed.take(MAX_ADDRESS_STATE)) } },
        stringResource(R.string.address_state),
        states.map { Suggestion(it.value, if (it.value == it.name) it.name else "${it.name} (${it.value})") },
    )
    SuggestField(
        form.city,
        { typed -> onEdit { it.copy(city = typed.take(MAX_ADDRESS_SHORT)) } },
        stringResource(R.string.address_city),
        state?.cities.orEmpty().map { Suggestion(it, it) },
        error = requiredText?.takeIf { form.city.isBlank() },
    )
    // The credit the licence of the data (ODbL) asks for.
    if (states.isNotEmpty()) Hint(R.string.address_places_source)
}

private fun List<PlaceState>.named(text: String): PlaceState? =
    foldForSearch(text).takeIf { it.isNotEmpty() }?.let { wanted ->
        firstOrNull { foldForSearch(it.value) == wanted || foldForSearch(it.name) == wanted }
    }

@Composable
private fun CountryField(
    code: String,
    requiredText: String?,
    onCode: (String) -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val countries =
        remember(locale) {
            Locale
                .getISOCountries()
                .map { Suggestion(it, countryName(it, locale)) }
                .sortedBy { foldForSearch(it.label) }
        }
    // The name being typed; the form only takes a country that exists.
    var typed by remember(code, locale) { mutableStateOf(if (code.isBlank()) "" else countryName(code, locale)) }
    SuggestField(
        typed,
        { text ->
            typed = text
            val wanted = foldForSearch(text)
            countries.firstOrNull { it.value == text || foldForSearch(it.label) == wanted }?.let { onCode(it.value) }
        },
        stringResource(R.string.address_country),
        countries,
        error = requiredText?.takeIf { code.isBlank() },
    )
}

private data class Suggestion(
    val value: String,
    val label: String,
)

/** A text field with suggestions under it while it is being typed in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuggestField(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    suggestions: List<Suggestion>,
    error: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val matches =
        remember(value, suggestions) {
            val wanted = foldForSearch(value)
            suggestions
                .filter { foldForSearch(it.label).contains(wanted) }
                .filterNot { it.value == value || it.label == value }
                .take(MAX_SUGGESTIONS)
        }
    ExposedDropdownMenuBox(expanded && matches.isNotEmpty(), { expanded = it }) {
        TozzoTextField(
            value,
            {
                expanded = true
                onValue(it)
            },
            label,
            Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            error = error,
        )
        ExposedDropdownMenu(expanded && matches.isNotEmpty(), { expanded = false }) {
            matches.forEach { match ->
                DropdownMenuItem(
                    text = { Text(match.label) },
                    onClick = {
                        expanded = false
                        onValue(match.value)
                    },
                )
            }
        }
    }
}

@Composable
private fun Hint(text: Int) =
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
