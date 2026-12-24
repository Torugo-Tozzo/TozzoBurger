package uk.tozzo.app.domain

import kotlinx.serialization.Serializable
import java.util.Locale

/** The API's limits of each field (internal/order/address.go). */
const val MAX_ADDRESS_ZIP = 20
const val MAX_ADDRESS_STREET = 200
const val MAX_ADDRESS_NUMBER = 20
const val MAX_ADDRESS_SHORT = 120
const val MAX_ADDRESS_STATE = 100
const val MAX_ADDRESS_REFERENCE = 200

const val BRAZIL = "BR"

/** City, state and country: what an order takes from the establishment. */
@Serializable
data class Place(
    val city: String? = null,
    /** The abbreviation where addresses use one (BR, US, CA, AU), the name elsewhere. */
    val state: String? = null,
    /** ISO 3166-1 alpha-2. */
    val country: String? = null,
)

/** A delivery address in fields: the JSON of `orders.delivery_address_details`, the same the API stores. */
@Serializable
data class AddressDetails(
    val street: String,
    val city: String,
    val country: String,
    /** Null for an address without a number. */
    val number: String? = null,
    val complement: String? = null,
    val neighborhood: String? = null,
    /** A hint for the driver, not part of the address. */
    val reference: String? = null,
    val state: String? = null,
    val zipCode: String? = null,
) {
    /** The address on one line, written as the API writes it; the country only when it is not [homeCountry]. */
    fun text(homeCountry: String?): String {
        val away = country.takeIf { !homeCountry.isNullOrBlank() && it != homeCountry }
        val line = listOf(street, number, complement, neighborhood, cityAndState(city, state), zipCode, away)
        val hint = reference?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return line.joinFilled() + hint
    }
}

/** The address being typed. */
data class AddressForm(
    val street: String = "",
    val number: String = "",
    val noNumber: Boolean = false,
    val complement: String = "",
    val neighborhood: String = "",
    val reference: String = "",
    val zipCode: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
) {
    /** What a delivery cannot do without is there. */
    val complete: Boolean
        get() = street.isNotBlank() && (noNumber || number.isNotBlank()) && city.isNotBlank() && country.isNotBlank()

    fun details() =
        AddressDetails(
            street = street.squash(),
            city = city.squash(),
            country = country,
            number = number.filled().takeIf { !noNumber },
            complement = complement.filled(),
            neighborhood = neighborhood.filled(),
            reference = reference.filled(),
            state = state.filled(),
            zipCode = zipCode.filled(),
        )

    companion object {
        /**
         * An empty address in the city of the establishment. One that never told its country gets Brazil only
         * when the app is in Brazilian Portuguese.
         */
        fun at(
            place: Place?,
            locale: Locale = Locale.getDefault(),
        ) = AddressForm(
            city = place?.city.orEmpty(),
            state = place?.state.orEmpty(),
            country = place?.country?.takeIf { it.isNotBlank() } ?: defaultCountry(locale),
        )

        fun of(details: AddressDetails) =
            AddressForm(
                street = details.street,
                number = details.number.orEmpty(),
                noNumber = details.number.isNullOrBlank(),
                complement = details.complement.orEmpty(),
                neighborhood = details.neighborhood.orEmpty(),
                reference = details.reference.orEmpty(),
                zipCode = details.zipCode.orEmpty(),
                city = details.city,
                state = details.state.orEmpty(),
                country = details.country,
            )
    }
}

fun defaultCountry(locale: Locale): String = if (locale.language == "pt" && locale.country == BRAZIL) BRAZIL else ""

/** The country's name in [locale]; the code itself when the system does not know it. */
fun countryName(
    code: String,
    locale: Locale,
): String =
    Locale
        .Builder()
        .setRegion(code)
        .build()
        .getDisplayCountry(locale)

/**
 * What the maps app looks for. The complement and the reference stay out: they are for the driver and only
 * confuse the search. An old order has just the [text], so the establishment's city completes it when it is
 * not there. Null without an address.
 */
fun navigationQuery(
    text: String?,
    details: AddressDetails?,
    place: Place?,
): String? =
    if (details != null) {
        val city = cityAndState(details.city, details.state)
        val country = countryName(details.country, Locale.ENGLISH)
        listOf(details.street, details.number, details.neighborhood, city, details.zipCode, country).joinFilled()
    } else {
        text?.trim()?.takeIf { it.isNotEmpty() }?.let { completed(it, place) }
    }

private fun completed(
    address: String,
    place: Place?,
): String {
    val city = place?.city?.takeIf { it.isNotBlank() }
    if (city == null || address.contains(city, ignoreCase = true)) return address
    val country = place.country?.takeIf { it.isNotBlank() }?.let { countryName(it, Locale.ENGLISH) }
    return listOf(address, cityAndState(city, place.state), country).joinFilled()
}

private fun cityAndState(
    city: String,
    state: String?,
) = if (state.isNullOrBlank()) city else "$city - $state"

private fun List<String?>.joinFilled() = filterNot { it.isNullOrBlank() }.joinToString(", ")

private fun String.squash() = trim().replace(Regex("\\s+"), " ")

private fun String.filled() = squash().takeIf { it.isNotEmpty() }
