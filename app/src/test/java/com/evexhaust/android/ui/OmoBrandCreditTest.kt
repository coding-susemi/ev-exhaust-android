package com.evexhaust.android.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.evexhaust.android.R
import com.evexhaust.android.storage.CockpitAccentPreset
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
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .performScrollTo()
            .assertIsDisplayed()

        val simRowBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_SIMULATOR)
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val creditCard = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        creditCard.assertTextContains(OMO_CREDIT_SECTION_LABEL)
        creditCard.assertTextContains(OMO_CREDIT_TITLE)
        creditCard.assertTextContains(OMO_CREDIT_SUBTITLE)
        composeRule.onNodeWithText("↗", useUnmergedTree = true).assertDoesNotExist()
        val headerBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_HEADER, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val arrowBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val dividerBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_DIVIDER, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val emblemBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_EMBLEM, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue("Header height must be >= 28dp: $headerBounds", headerBounds.height >= 28.dp)
        assertEquals(28.dp, arrowBounds.width)
        assertEquals(28.dp, arrowBounds.height)
        val headerCenterY = (headerBounds.top.value + headerBounds.bottom.value) / 2f
        val arrowCenterY = (arrowBounds.top.value + arrowBounds.bottom.value) / 2f
        assertTrue(
            "28dp arrow badge must vertically center with header row (deltaY<=0.5dp): header=$headerBounds arrow=$arrowBounds",
            abs(arrowCenterY - headerCenterY) <= 0.5f,
        )
        assertEquals(1.dp, dividerBounds.height)
        assertEquals(7f, dividerBounds.top.value - headerBounds.bottom.value, 0.75f)
        assertEquals(7f, emblemBounds.top.value - dividerBounds.bottom.value, 0.75f)
        assertEquals(44.dp, emblemBounds.width)
        assertEquals(44.dp, emblemBounds.height)

        val creditBounds = creditCard.getUnclippedBoundsInRoot()
        assertTrue(
            "Credit card should sit below hub menu rows inside settings root: row=$simRowBounds credit=$creditBounds",
            creditBounds.top >= simRowBounds.bottom,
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

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.DRIVING_SAFETY_NOTICE_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BACK_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun angularCutCornerShapesMatchEvExhaustCockpitSpec() {
        assertEquals(
            CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp, topStart = 2.dp, bottomEnd = 2.dp),
            CockpitShapes.cutCard,
        )
        assertEquals(
            CutCornerShape(topEnd = 6.dp, bottomStart = 6.dp, topStart = 1.dp, bottomEnd = 1.dp),
            OmoEmblemShape,
        )
        assertEquals(
            CutCornerShape(topEnd = 5.dp, bottomStart = 5.dp, topStart = 1.dp, bottomEnd = 1.dp),
            OmoArrowBadgeShape,
        )
    }

    @Test
    fun creditCardKeeps14spHeaderAndSingleLineCopyWithoutEllipsisAtLargeFontScales() {
        var scale by mutableFloatStateOf(1.0f)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = scale)) {
                EvExhaustTheme {
                    Box(Modifier.requiredWidth(360.dp).padding(horizontal = 16.dp)) {
                        OmoCreditSettingsCard(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        for (targetScale in listOf(1.0f, 1.3f, 1.5f)) {
            composeRule.runOnUiThread { scale = targetScale }
            composeRule.waitForIdle()

            val headerLayout = textLayoutFor(OMO_CREDIT_SECTION_LABEL)
            assertEquals("Header fontSize must be 14sp at scale=$targetScale", 14.sp, headerLayout.layoutInput.style.fontSize)
            assertEquals("Header weight must be Bold at scale=$targetScale", FontWeight.Bold, headerLayout.layoutInput.style.fontWeight)
            assertEquals("Header must remain 1 line at scale=$targetScale", 1, headerLayout.lineCount)
            assertFalse("Header must not ellipsize at scale=$targetScale", headerLayout.isLineEllipsized(0))
            assertEquals(
                "Header must render all chars at scale=$targetScale",
                OMO_CREDIT_SECTION_LABEL.length,
                headerLayout.getLineEnd(0, visibleEnd = true),
            )

            val titleLayout = textLayoutFor(OMO_CREDIT_TITLE)
            assertEquals("Title fontSize must be 16sp at scale=$targetScale", 16.sp, titleLayout.layoutInput.style.fontSize)
            assertEquals("Title must remain 1 line at scale=$targetScale", 1, titleLayout.lineCount)
            assertFalse("Title must not ellipsize at scale=$targetScale", titleLayout.isLineEllipsized(0))

            val subtitleLayout = textLayoutFor(OMO_CREDIT_SUBTITLE)
            if (targetScale < 1.25f) {
                assertEquals(
                    "Subtitle fontSize must be 12sp at scale=$targetScale",
                    12.sp,
                    subtitleLayout.layoutInput.style.fontSize,
                )
            } else if (targetScale <= 1.35f) {
                assertTrue(
                    "Subtitle fontSize must be in 10.5..11.0sp at scale=$targetScale, was ${subtitleLayout.layoutInput.style.fontSize}",
                    subtitleLayout.layoutInput.style.fontSize.value in 10.5f..11.0f,
                )
            }
            assertEquals("Subtitle must remain 1 line at scale=$targetScale", 1, subtitleLayout.lineCount)
            assertFalse("Subtitle must not ellipsize at scale=$targetScale", subtitleLayout.isLineEllipsized(0))
            assertEquals(
                "Subtitle must render all chars at scale=$targetScale",
                OMO_CREDIT_SUBTITLE.length,
                subtitleLayout.getLineEnd(0, visibleEnd = true),
            )
            assertTrue(
                "Subtitle line width must fit within layout width at scale=$targetScale: ${subtitleLayout.getLineRight(0) - subtitleLayout.getLineLeft(0)} vs ${subtitleLayout.size.width}",
                subtitleLayout.getLineRight(0) - subtitleLayout.getLineLeft(0) <= subtitleLayout.size.width + 1f,
            )
        }
    }

    @Test
    fun foregroundAccentPreservesDarkNeonAndMeetsWcagContrastOnLightSurfaceForAllPresets() {
        val darkSurface = CockpitNightOledColorScheme.surface
        val lightSurface = Color(0xFFFAFCFA)

        for (preset in CockpitAccentPreset.entries) {
            val accent = resolveCockpitExtendedColors(preset).accent
            assertEquals(
                "Dark surface must preserve exact accent for $preset",
                accent,
                resolveOmoForegroundAccent(accent, darkSurface),
            )
            val lightAccent = resolveOmoForegroundAccent(accent, lightSurface)
            val gradientEnd = accent.copy(alpha = 0.13f).compositeOver(lightSurface)
            for (bg in listOf(lightSurface, gradientEnd)) {
                val l1 = lightAccent.luminance()
                val l2 = bg.luminance()
                val ratio = (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
                assertTrue(
                    "Light surface accent for $preset against $bg must achieve >= 4.5:1 WCAG AA contrast, was $ratio",
                    ratio >= 4.5f,
                )
            }
        }
    }

    @Test
    fun lightThemeCreditCardRendersAndInvokesWebsiteCallback() {
        var opened = 0
        composeRule.setContent {
            CompositionLocalProvider(
                LocalCockpitExtendedColors provides resolveCockpitExtendedColors(CockpitAccentPreset.CYBER_BLUE),
            ) {
                MaterialTheme(
                    colorScheme = lightColorScheme(
                        surface = Color(0xFFFAFCFA),
                        onSurface = Color(0xFF0F172A),
                        onSurfaceVariant = Color(0xFF475569),
                    ),
                ) {
                    Box(Modifier.requiredWidth(360.dp).padding(16.dp)) {
                        OmoCreditSettingsCard(onOpenWebsite = { opened++ })
                    }
                }
            }
        }
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, opened)
    }

    private fun textLayoutFor(text: String): TextLayoutResult {
        val node = composeRule.onNode(
            hasAnyAncestor(hasTestTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)) and hasText(text),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        val results = mutableListOf<TextLayoutResult>()
        assertTrue(action?.invoke(results) == true)
        return results.first()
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
