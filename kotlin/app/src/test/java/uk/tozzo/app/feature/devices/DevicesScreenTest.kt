package uk.tozzo.app.feature.devices

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.tozzo.app.core.network.ListedDevice
import uk.tozzo.app.ui.theme.TozzoTheme

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "pt-rBR-w411dp-h1200dp")
class DevicesScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val removed = mutableListOf<String>()

    private val devices =
        listOf(
            ListedDevice("own", buildJsonObject { put("model", JsonPrimitive("Moto G")) }),
            ListedDevice("other", buildJsonObject { put("model", JsonPrimitive("Galaxy A15")) }),
        )

    private fun show(
        canList: Boolean,
        canRemove: Boolean = false,
        online: Boolean = true,
        list: List<ListedDevice>? = devices,
    ) = rule.setContent {
        TozzoTheme {
            DevicesScreen(DevicesUiState(list, thisDevice = "own"), online, canList, canRemove, { removed += it }) {
                Text("printer-content")
            }
        }
    }

    @Test
    fun theOwnerGetsThePrinterAndRemovesAnotherDevice() {
        show(canList = true, canRemove = true)
        rule.onNodeWithText("printer-content").assertIsDisplayed()
        rule.onNodeWithText("Moto G").assertIsDisplayed()
        rule.onNodeWithText("Este aparelho").assertIsDisplayed()
        // One button only: this device is not removed from here.
        rule.onNodeWithText("Remover").performClick()
        assertEquals(emptyList<String>(), removed)
        rule.onAllNodesWithText("Remover").let { it[it.fetchSemanticsNodes().size - 1].performClick() }
        assertEquals(listOf("other"), removed)
    }

    @Test
    fun theManagerSeesTheListWithoutRemoving() {
        show(canList = true)
        rule.onNodeWithText("printer-content").assertIsDisplayed()
        rule.onNodeWithText("Galaxy A15").assertIsDisplayed()
        rule.onNodeWithText("Remover").assertDoesNotExist()
    }

    @Test
    fun thePrinterShowsBeforeTheListIsRead() {
        show(canList = true, online = false, list = null)
        rule.onNodeWithText("printer-content").assertIsDisplayed()
    }

    @Test
    fun theEmployeeGetsOnlyThePrinter() {
        show(canList = false, online = false)
        rule.onNodeWithText("printer-content").assertIsDisplayed()
        rule.onNodeWithText("Galaxy A15").assertDoesNotExist()
        // Pairing a printer needs no internet, so the offline notice of the list does not show.
        rule.onAllNodesWithText("internet", substring = true).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }
}
