package uk.tozzo.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AddressTest {
    private val place = Place("São Paulo", "SP", "BR")
    private val details =
        AddressDetails(
            street = "Rua das Flores",
            city = "São Paulo",
            country = "BR",
            number = "120",
            complement = "Apto 3",
            neighborhood = "Centro",
            reference = "portão azul",
            state = "SP",
            zipCode = "01001-000",
        )

    /** The same lines as the API's address_test.go: the server must not rewrite what the device wrote. */
    @Test
    fun theTextIsTheOneTheApiWrites() {
        val line = "Rua das Flores, 120, Apto 3, Centro, São Paulo - SP, 01001-000"
        assertEquals("$line (portão azul)", details.text("BR"))
        assertEquals("$line (portão azul)", details.text(null))
        assertEquals("$line, BR (portão azul)", details.text("PT"))
        assertEquals("Rua A, Lisboa", AddressDetails("Rua A", "Lisboa", "PT").text("PT"))
    }

    @Test
    fun theFormStartsInTheEstablishmentAndGoesToFieldsAndBack() {
        assertEquals(AddressForm(city = "São Paulo", state = "SP", country = "BR"), AddressForm.at(place))
        assertEquals("BR", AddressForm.at(null, Locale.forLanguageTag("pt-BR")).country)
        assertEquals("", AddressForm.at(null, Locale.ENGLISH).country)
        assertEquals(details, AddressForm.of(details).details())
        assertNull(AddressForm(street = "Rua A", number = "1", noNumber = true).details().number)
    }

    @Test
    fun aDeliveryNeedsStreetNumberCityAndCountry() {
        val form = AddressForm.at(place).copy(street = "Rua A")
        assertFalse(form.complete)
        assertTrue(form.copy(number = "1").complete)
        assertTrue(form.copy(noNumber = true).complete)
        assertFalse(form.copy(number = "1", city = " ").complete)
        assertFalse(form.copy(number = "1", country = "").complete)
    }

    @Test
    fun theMapsAppGetsNoComplementNorReference() {
        assertEquals(
            "Rua das Flores, 120, Centro, São Paulo - SP, 01001-000, Brazil",
            navigationQuery("ignored", details, place),
        )
        assertEquals("Rua Augusta, 300, São Paulo - SP, Brazil", navigationQuery("Rua Augusta, 300", null, place))
        assertEquals("Rua Augusta, são paulo", navigationQuery("Rua Augusta, são paulo", null, place))
        assertEquals("Rua Augusta", navigationQuery("Rua Augusta", null, null))
        assertNull(navigationQuery(" ", null, place))
    }
}
