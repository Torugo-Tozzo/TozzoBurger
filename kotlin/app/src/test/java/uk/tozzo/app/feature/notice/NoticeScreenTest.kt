package uk.tozzo.app.feature.notice

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import uk.tozzo.app.feature.login.Notice
import uk.tozzo.app.ui.theme.TozzoTheme

@RunWith(RobolectricTestRunner::class)
class NoticeScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var backs = 0

    private fun show(notice: Notice) = rule.setContent { TozzoTheme { NoticeScreen(notice) { backs++ } } }

    /** Google Play refuses a link to where the plan is paid. */
    private fun assertOnlyOkToTap() = rule.onAllNodes(hasClickAction()).assertCountEquals(1)

    @Test
    fun webSetupOpensTheSiteAndCanSignOut() {
        show(Notice.NeedsWebSetup)
        rule.onNodeWithText("Open website").performClick()
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("https://dev.tozzo.uk/login", shadowOf(app).nextStartedActivity.data.toString())
        rule.onNodeWithText("Sign out").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun noAccessOffersSignOut() {
        show(Notice.NoAccess)
        rule.onNodeWithText("Sign out").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun deviceLimitNamesTheLimitWithoutLinkingToThePlans() {
        show(Notice.DeviceLimitReached(3))
        rule.onNodeWithText("limit of 3 devices", substring = true).assertExists()
        assertOnlyOkToTap()
        rule.onNodeWithText("OK").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun deviceLimitWithoutANumberStillExplains() {
        show(Notice.DeviceLimitReached(null))
        rule.onNodeWithText("reached its device limit", substring = true).assertExists()
    }

    @Test
    fun paymentRequiredExplainsWithoutLinkingToThePlans() {
        show(Notice.PaymentRequired)
        assertOnlyOkToTap()
        rule.onNodeWithText("OK").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun deletedEstablishmentOffersOk() {
        show(Notice.EstablishmentDeleted)
        rule.onNodeWithText("OK").performClick()
        assertEquals(1, backs)
    }
}
