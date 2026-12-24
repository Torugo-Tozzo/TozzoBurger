package uk.tozzo.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.GET
import retrofit2.http.Path

/** A state or province; [value] is what an address carries ("SP"), [name] its full name. */
@Serializable
data class PlaceState(
    val value: String,
    val name: String,
    val cities: List<String> = emptyList(),
)

@Serializable
data class CountryPlaces(
    val states: List<PlaceState> = emptyList(),
)

/** The states and cities of the world, shipped with the API. */
interface PlacesApi {
    @GET("/v1/places/countries/{code}")
    suspend fun country(
        @Path("code") code: String,
    ): CountryPlaces
}

@Serializable
data class ViaCepAddress(
    val logradouro: String? = null,
    val bairro: String? = null,
    val localidade: String? = null,
    val uf: String? = null,
    /** Present when the code does not exist. */
    val erro: JsonElement? = null,
)

/** viacep.com.br, public and without a key: the address of a Brazilian postal code. */
interface ViaCepApi {
    @GET("ws/{digits}/json/")
    suspend fun address(
        @Path("digits") digits: String,
    ): ViaCepAddress
}
