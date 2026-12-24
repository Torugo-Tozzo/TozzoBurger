package uk.tozzo.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.tozzo.app.core.data.AddressLookups
import uk.tozzo.app.core.network.PlaceState
import uk.tozzo.app.domain.AddressForm
import uk.tozzo.app.domain.Place
import uk.tozzo.app.ui.components.AddressFields
import uk.tozzo.app.ui.theme.TozzoTheme

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "pt-rBR-w411dp-h2400dp")
class AddressFieldsTest {
    @get:Rule
    val rule = createComposeRule()

    private var form by mutableStateOf(AddressForm.at(Place("São Paulo", "SP", "BR")))
    private var cepRequests = 0
    private val lookups =
        object : AddressLookups {
            override suspend fun states(country: String) =
                when (country) {
                    "BR" -> listOf(PlaceState("SP", "São Paulo", listOf("Santos", "São Paulo")))
                    else -> emptyList()
                }

            override suspend fun cep(digits: String): ((AddressForm) -> AddressForm)? {
                cepRequests++
                return if (digits == "11010000") ({ it.copy(street = "Rua do Porto", city = "Santos") }) else null
            }
        }

    private fun show() =
        rule.setContent {
            TozzoTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AddressFields(form, { change -> form = change(form) }, lookups)
                }
            }
        }

    @Test
    fun aCepTypedHereFillsTheAddress() {
        form = form.copy(zipCode = "01001-000")
        show()
        rule.waitForIdle()
        assertEquals("a saved code is not looked up again", 0, cepRequests)

        rule.onNodeWithText("01001-000").performTextReplacement("11010-000")
        rule.waitForIdle()
        assertEquals("Rua do Porto", form.street)
        assertEquals("Santos", form.city)

        rule.onNodeWithText("11010-000").performTextReplacement("99999-999")
        rule.onNodeWithText("Não achamos esse CEP. Preencha o endereço à mão.").assertExists()
        assertEquals("Rua do Porto", form.street)
    }

    @Test
    fun theCitySuggestsButTakesAnyName() {
        show()
        rule.onNodeWithText("São Paulo").performTextReplacement("sant")
        rule.onNodeWithText("Santos").performClick()
        assertEquals("Santos", form.city)
        rule.onNodeWithText("Santos").performTextReplacement("Vila Nova")
        assertEquals("Vila Nova", form.city)
    }

    @Test
    fun anotherCountryStartsItsOwnStateAndCity() {
        show()
        rule.onNodeWithText("Brasil").performTextReplacement("portugal")
        rule.waitForIdle()
        assertEquals(AddressForm(country = "PT"), form)
        // The credit goes with the suggestions.
        rule.onAllNodesWithText("Lugares: Countries States Cities Database (ODbL)").assertCountEquals(0)
    }

    @Test
    fun withoutANumber() {
        show()
        rule.onNodeWithText("Sem número").performClick()
        rule.onAllNodesWithText("Número").assertCountEquals(0)
        assertEquals(true, form.noNumber)
    }
}
