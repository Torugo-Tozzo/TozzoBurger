package uk.tozzo.app.core.data

import kotlinx.coroutines.CancellationException
import uk.tozzo.app.core.network.CountryPlaces
import uk.tozzo.app.core.network.PlaceState
import uk.tozzo.app.core.network.PlacesApi
import uk.tozzo.app.core.network.ViaCepApi
import uk.tozzo.app.domain.AddressForm
import uk.tozzo.app.domain.BRAZIL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val CEP_DIGITS = 8

/** The 8 digits of a Brazilian postal code, or null while it is not complete or the country is another. */
fun cepDigits(
    zipCode: String,
    country: String,
): String? = zipCode.filter { it in '0'..'9' }.takeIf { country == BRAZIL && it.length == CEP_DIGITS }

/** What helps to fill an address. Only help: without network everything can still be typed. */
interface AddressLookups {
    /** The states of a country with their cities; empty when they cannot be read. */
    suspend fun states(country: String): List<PlaceState>

    /** The street, neighborhood, city and state of a CEP, applied to a form; null when it finds nothing. */
    suspend fun cep(digits: String): ((AddressForm) -> AddressForm)?

    /** Finds nothing. */
    object None : AddressLookups {
        override suspend fun states(country: String) = emptyList<PlaceState>()

        override suspend fun cep(digits: String) = null
    }
}

/** Reads the places from the API, once per run, keeping the last answer to suggest them offline too. */
@Singleton
@Suppress("TooGenericExceptionCaught")
class OnlineAddressLookups
    @Inject
    constructor(
        private val places: PlacesApi,
        private val viaCep: ViaCepApi,
        private val cache: ApiCache,
    ) : AddressLookups {
        private val read = ConcurrentHashMap<String, List<PlaceState>>()

        override suspend fun states(country: String): List<PlaceState> =
            if (country.isBlank()) emptyList() else read[country] ?: load(country)

        private suspend fun load(country: String): List<PlaceState> {
            val key = "places/$country"
            return try {
                val answer = places.country(country)
                read[country] = answer.states
                cache.write(key, CountryPlaces.serializer(), answer)
                answer.states
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cache.read(key, CountryPlaces.serializer())?.states.orEmpty()
            }
        }

        override suspend fun cep(digits: String): ((AddressForm) -> AddressForm)? =
            try {
                viaCep.address(digits).takeIf { it.erro == null && !it.localidade.isNullOrBlank() }?.let { found ->
                    { form ->
                        // The code of a whole town has no street: what was typed stays.
                        form.copy(
                            street = found.logradouro.or(form.street),
                            neighborhood = found.bairro.or(form.neighborhood),
                            city = found.localidade.or(form.city),
                            state = found.uf.or(form.state),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
    }

private fun String?.or(typed: String) = if (isNullOrBlank()) typed else this
