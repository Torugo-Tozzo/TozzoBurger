package uk.tozzo.app.ui.components

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.ui.theme.TozzoTheme

@RunWith(RobolectricTestRunner::class)
class LabeledCheckboxTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun tappingTheLabelToggles() {
        var checked: Boolean? = null
        rule.setContent { TozzoTheme { LabeledCheckbox("Delivery", false, { checked = it }) } }

        rule.onNodeWithText("Delivery").performClick()

        assertEquals(true, checked)
    }
}
