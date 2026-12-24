package uk.tozzo.app.core.data

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.core.network.ApiJson
import uk.tozzo.app.core.network.CountryPlaces
import uk.tozzo.app.core.network.PlaceState
import uk.tozzo.app.core.network.PlacesApi
import uk.tozzo.app.core.network.ViaCepAddress
import uk.tozzo.app.core.network.ViaCepApi
import uk.tozzo.app.domain.AddressForm
import uk.tozzo.app.testing.RobolectricSql
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class AddressLookupsTest {
    private lateinit var sql: RobolectricSql
    private var online = true
    private var requests = 0
    private var cepAnswer = "{}"
    private val states = listOf(PlaceState("SP", "São Paulo", listOf("Santos")))

    private val places =
        object : PlacesApi {
            override suspend fun country(code: String): CountryPlaces {
                requests++
                return if (online) CountryPlaces(states) else throw IOException("offline")
            }
        }
    private val viaCep =
        object : ViaCepApi {
            override suspend fun address(digits: String): ViaCepAddress =
                if (online) ApiJson.decodeFromString(cepAnswer) else throw IOException("offline")
        }

    private fun lookups() = OnlineAddressLookups(places, viaCep, ApiCache(sql))

    @Before
    fun setUp() {
        sql = RobolectricSql()
    }

    @After
    fun tearDown() = sql.close()

    @Test
    fun theStatesAreReadOnceAndKeptForOffline() =
        runTest {
            val first = lookups()
            assertEquals(states, first.states("BR"))
            assertEquals(states, first.states("BR"))
            assertEquals(1, requests)

            online = false
            assertEquals(states, lookups().states("BR"))
            assertEquals(emptyList<PlaceState>(), lookups().states("PT"))
            assertEquals(emptyList<PlaceState>(), lookups().states(""))
        }

    @Test
    fun aCepFillsTheFormAndKeepsWhatItDoesNotKnow() =
        runTest {
            cepAnswer = """{"logradouro":"","bairro":"","localidade":"Santos","uf":"SP"}"""
            val typed = AddressForm(street = "Rua A", number = "1", city = "São Paulo", state = "SP")
            assertEquals(typed.copy(city = "Santos"), lookups().cep("11000000")!!(typed))

            cepAnswer = """{"erro":"true"}"""
            assertNull(lookups().cep("99999999"))
            online = false
            assertNull(lookups().cep("11000000"))
        }

    @Test
    fun onlyACompleteBrazilianCodeIsLookedUp() {
        assertEquals("01001000", cepDigits("01001-000", "BR"))
        assertNull(cepDigits("0100", "BR"))
        assertNull(cepDigits("01001-000", "PT"))
    }
}
