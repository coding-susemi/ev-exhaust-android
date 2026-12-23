package com.evexhaust.android.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.evexhaust.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class OmoBrandCreditTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun icOmoMarkVectorDrawableLoadsCleanly() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val drawable = ContextCompat.getDrawable(context, R.drawable.ic_omo_mark)
        assertNotNull("ic_omo_mark VectorDrawable must inflate cleanly", drawable)
        assertTrue(drawable!!.intrinsicWidth > 0)
        assertTrue(drawable.intrinsicHeight > 0)
    }

    @Test
    fun settingsBottomCreditCardOpensOmoDevInExternalBrowserAndMainHudRemainsClean() {
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state = RiderDashboardUiState(),
                    actions = DashboardActions(),
                )
            }
        }

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.INTRO_OMO_WATERMARK, useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag("r05_sound_tab").assertDoesNotExist()
        composeRule.onNodeWithTag("r05_ride_tab").assertDoesNotExist()
        composeRule.onNodeWithText("고급 설정").performScrollTo().performClick()

        composeRule.onNodeWithTag(DashboardTestTags.DRIVING_SAFETY_NOTICE_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        val creditCard = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        creditCard.assertTextContains(OMO_CREDIT_SECTION_LABEL)
        creditCard.assertTextContains(OMO_CREDIT_TITLE)
        creditCard.assertTextContains(OMO_CREDIT_SUBTITLE)
        composeRule.onNodeWithText("↗", useUnmergedTree = true).assertDoesNotExist()
        val arrowBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(32.dp, arrowBounds.width)
        assertEquals(32.dp, arrowBounds.height)

        val safetyBounds = composeRule.onNodeWithTag(DashboardTestTags.DRIVING_SAFETY_NOTICE_CARD)
            .getUnclippedBoundsInRoot()
        val creditBounds = creditCard.getUnclippedBoundsInRoot()
        assertTrue(
            "Credit card should sit below DrivingSafetyNoticeCard inside scroll: safety=$safetyBounds credit=$creditBounds",
            creditBounds.top >= safetyBounds.bottom,
        )
        assertTrue(
            "Credit card touch height must be >= 48dp, was ${creditBounds.height}",
            creditBounds.height >= 48.dp,
        )

        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).clearNextStartedActivities()

        creditCard.performClick()

        val launchedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull("Tapping settings credit card must launch external browser Intent", launchedIntent)
        assertEquals(Intent.ACTION_VIEW, launchedIntent.action)
        assertEquals(Uri.parse(OMO_WEBSITE_URL), launchedIntent.data)
        assertTrue(launchedIntent.hasCategory(Intent.CATEGORY_BROWSABLE))
    }

    @Test
    fun openOmoWebsiteSafelyDoesNotCrashWhenNoBrowserHandlesIntent() {
        val baseContext = ApplicationProvider.getApplicationContext<Application>()
        val noBrowserContext = object : ContextWrapper(baseContext) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No browser installed")
            }
        }

        assertFalse(openOmoWebsiteSafely(noBrowserContext))
    }
}
