package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.telemetry.ExhaustPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class KoreanLineBreakTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun largeFontStacksActionsAndKeepsPresetWordsTogether() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                EvExhaustTheme {
                    Box(Modifier.requiredSize(360.dp, 640.dp)) {
                        EvExhaustDashboardScreen(
                            state = RiderDashboardUiState(
                                gpsPermissionDenied = true,
                                notificationPermissionDenied = true,
                            ),
                            actions = DashboardActions(),
                        )
                    }
                }
            }
        }

        with(DashboardTestTags) {
            assertStacked(GPS_PERMISSION_REQUEST_BUTTON, BANNER_SWITCH_SIMULATOR_BUTTON)
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag("r05_boost").performScrollTo().performClick()
            val boostBody = "외부 스피커 음량을 1.0×~5.0×로 조절하며 소프트 리미터로 찢어짐을 막습니다."
            val boostLayout = layoutFor(OUTPUT_BOOST_CARD, boostBody)
            val boostLastLine = boostBody.substring(boostLayout.getLineStart(boostLayout.lineCount - 1))
            assertTrue("Boost last line: $boostLastLine", boostLastLine.endsWith("막습니다."))
            compose.onNodeWithText("오디오 · 컬러").performScrollTo().performClick()
            val accentBody = "정지 안내와 피크 표시의 색은 바뀌지 않습니다."
            val accent = layoutFor(ACCENT_COLOR_SELECTOR, accentBody)
            val accentLastLine = accentBody.substring(accent.getLineStart(accent.lineCount - 1))
            assertTrue("Accent last line: $accentLastLine", accentLastLine.endsWith("않습니다."))
            val activeAccentLabel = layoutFor(ACCENT_COLOR_SELECTOR, "일렉트릭 그린")
            assertEquals(1, activeAccentLabel.lineCount)
            assertTrue(!activeAccentLabel.isLineEllipsized(activeAccentLabel.lineCount - 1))

            compose.onNodeWithTag("r05_ride_tab").performClick()
            compose.onNodeWithTag(MODE_GPS_BUTTON).assertDoesNotExist()
            compose.onNodeWithTag(MODE_SIMULATOR_BUTTON).assertDoesNotExist()
            val body = "알림 권한이 없어도 계기판을 터치하면 언제든 주행음을 멈출 수 있습니다."
            val notification = layoutFor(NOTIFICATION_PERMISSION_BANNER, body)
            val lastLine = body.substring(notification.getLineStart(notification.lineCount - 1))
            assertTrue("Notification last line: $lastLine", lastLine.endsWith("있습니다."))
            compose.onNodeWithText("고급 설정").performScrollTo().performClick()
            val usbHelper = "USB-C AUX 젠더를 외부 스피커로 허용 · 기본 켜짐"
            val usbHelperLayout = layoutFor(AUDIO_ROUTING_CARD, usbHelper)
            val usbHelperLastLine = usbHelper.substring(usbHelperLayout.getLineStart(usbHelperLayout.lineCount - 1))
            assertTrue("USB helper last line: $usbHelperLastLine", usbHelperLastLine.endsWith("켜짐"))
            val output = layoutFor(OUTPUT_SYSTEM_DEFAULT_CHIP, "시스템 기본(분리 재생 권장)")
            assertTrue(output.lineCount in 1..2)
            assertTrue(!output.isLineEllipsized(output.lineCount - 1))
            assertTrue(output.layoutInput.text.text.substring(output.getLineStart(output.lineCount - 1)) != "장)")
            val safetyHeadline = "운전 중 화면 조작 금지 · 실제 배기음 보조 시뮬레이터"
            val safetyHeadlineLayout = layoutFor(DRIVING_SAFETY_NOTICE_CARD, safetyHeadline)
            assertTrue(safetyHeadlineLayout.lineCount in 1..3)
            val safetyBody = "모든 설정 변경은 반드시 정차 상태에서 조작하세요. GPS 속도는 기기 내 계산 전용이며 외부 서버로 전송되지 않습니다."
            val safetyBodyLayout = layoutFor(DRIVING_SAFETY_NOTICE_CARD, safetyBody)
            val safetyLastLine = safetyBody.substring(safetyBodyLayout.getLineStart(safetyBodyLayout.lineCount - 1))
            assertTrue("Safety last line: $safetyLastLine", safetyLastLine.endsWith("않습니다."))
            compose.onNodeWithTag(CLOSE_SETTINGS).performClick()
            assertVerticalModeMenuRows(MODE_GPS_BUTTON, "GPS 실주행", "GPS", MODE_SIMULATOR_BUTTON, "시뮬레이터", "SIM")
            compose.onNodeWithTag("preset_selector").performClick()
            for (preset in listOf(ExhaustPreset.SF_HYPER_ION, ExhaustPreset.SF_STEALTH_GLIDE)) {
                val title = preset.toKoreanTitle()
                val layout = layoutFor(presetCardTag(preset), title)
                assertTrue(title, layout.lineCount in 1..2)
                for (line in 0 until layout.lineCount) {
                    val start = layout.getLineStart(line)
                    val end = layout.getLineEnd(line, visibleEnd = true)
                    assertTrue(title, title.substring(start, end).trim().length >= 2)
                    assertTrue(title, start == 0 || title[start - 1].isWhitespace())
                }
            }
        }
    }

    private fun assertStacked(first: String, second: String) {
        val top = compose.onNodeWithTag(first).getUnclippedBoundsInRoot()
        val bottom = compose.onNodeWithTag(second).getUnclippedBoundsInRoot()
        assertTrue(second, bottom.top >= top.bottom + 8.dp)
        assertEquals(1, layoutFor(second, "실내 시뮬레이터").lineCount)
    }

    private fun assertVerticalModeMenuRows(
        first: String,
        firstLabel: String,
        firstTag: String,
        second: String,
        secondLabel: String,
        secondTag: String,
    ) {
        val selectorLayout = layoutFor("mode_selector", firstLabel)
        assertEquals(1, selectorLayout.lineCount)
        assertTrue(!selectorLayout.isLineEllipsized(0))

        compose.onNodeWithTag("mode_selector").performClick()
        compose.onNodeWithTag("mode_menu").assertIsDisplayed()

        val top = compose.onNodeWithTag(first)
            .assertIsSelected()
            .assertTextContains(firstLabel)
            .assertTextContains(firstTag)
            .getUnclippedBoundsInRoot()
        val bottom = compose.onNodeWithTag(second)
            .assertTextContains(secondLabel)
            .assertTextContains(secondTag)
            .getUnclippedBoundsInRoot()
        assertTrue("Mode rows must keep touch height >= 56dp: top=$top bottom=$bottom", top.height >= 56.dp && bottom.height >= 56.dp)
        assertEquals("Mode rows must have equal widths: top=$top bottom=$bottom", top.width, bottom.width)
        assertEquals("Mode rows must align left edges: top=$top bottom=$bottom", top.left, bottom.left)
        assertEquals("Mode rows must align right edges: top=$top bottom=$bottom", top.right, bottom.right)
        assertEquals("Mode rows must share height: top=$top bottom=$bottom", top.height, bottom.height)
        assertTrue("Mode rows must stack with >= 8dp vertical gap: top=$top bottom=$bottom", bottom.top >= top.bottom + 8.dp)

        val topLayout = layoutFor(first, firstLabel)
        assertEquals(1, topLayout.lineCount)
        assertTrue(!topLayout.isLineEllipsized(0))
        val bottomLayout = layoutFor(second, secondLabel)
        assertEquals(1, bottomLayout.lineCount)
        assertTrue(!bottomLayout.isLineEllipsized(0))

        compose.onNodeWithTag(first).performClick()
        compose.onNodeWithTag("mode_menu").assertDoesNotExist()
    }

    private fun layoutFor(tag: String, text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(results)) }
        val layout = results.single()
        assertEquals(text, layout.layoutInput.text.text)
        assertEquals(LineBreak.WordBreak.Phrase, layout.layoutInput.style.lineBreak.wordBreak)
        return layout
    }

    @Test
    fun auxConnectionOrderTipUsesKoreanPhraseWrapAtLargeFont() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                EvExhaustTheme {
                    Box(Modifier.requiredSize(360.dp, 640.dp)) {
                        EvExhaustDashboardScreen(
                            state = RiderDashboardUiState(samsungGuideExpanded = true),
                            actions = DashboardActions(),
                        )
                    }
                }
            }
        }

        val auxTip = "연결 순서 팁: USB-C AUX 젠더는 3.5mm 케이블을 젠더에 먼저 꽂은 뒤 휴대폰에 연결해야 소리가 정상 출력됩니다."
        val guideTip = "USB-C AUX 젠더 사용 시에는 3.5mm 케이블을 젠더에 먼저 꽂은 뒤 휴대폰에 연결해야 소리가 정상 출력됩니다."
        compose.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        compose.onNodeWithTag("r05_ride_tab").performClick()
        compose.onNodeWithText("고급 설정").performScrollTo().performClick()

        val tipResults = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(DashboardTestTags.AUX_CONNECTION_ORDER_TIP, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(tipResults)) }
        val tipLayout = tipResults.single()
        assertEquals(auxTip, tipLayout.layoutInput.text.text)
        assertEquals(LineBreak.WordBreak.Phrase, tipLayout.layoutInput.style.lineBreak.wordBreak)
        val tipLastLine = auxTip.substring(tipLayout.getLineStart(tipLayout.lineCount - 1))
        assertTrue("AUX tip last line: $tipLastLine", tipLastLine.endsWith("출력됩니다."))
        for (line in 0 until tipLayout.lineCount) {
            val start = tipLayout.getLineStart(line)
            val end = tipLayout.getLineEnd(line, visibleEnd = true)
            val segment = auxTip.substring(start, end).trim()
            assertTrue("AUX tip line $line too short: '$segment'", segment.length >= 2)
            assertTrue(
                "AUX tip line $line mid-word break: '$segment'",
                start == 0 || auxTip[start - 1].isWhitespace() || auxTip[start - 1] == '-',
            )
        }

        val guideLayout = layoutFor(DashboardTestTags.SAMSUNG_GUIDE_CONTENT, guideTip)
        val guideLastLine = guideTip.substring(guideLayout.getLineStart(guideLayout.lineCount - 1))
        assertTrue("Samsung guide AUX tip last line: $guideLastLine", guideLastLine.endsWith("출력됩니다."))
        for (line in 0 until guideLayout.lineCount) {
            val start = guideLayout.getLineStart(line)
            val end = guideLayout.getLineEnd(line, visibleEnd = true)
            val segment = guideTip.substring(start, end).trim()
            assertTrue("Samsung guide AUX tip line $line too short: '$segment'", segment.length >= 2)
            assertTrue(
                "Samsung guide AUX tip line $line mid-word break: '$segment'",
                start == 0 || guideTip[start - 1].isWhitespace() || guideTip[start - 1] == '-',
            )
        }
    }

    @Test
    fun settingsOmoCreditCardUsesKoreanPhraseWrapAtLargeFont() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                EvExhaustTheme {
                    Box(Modifier.requiredSize(360.dp, 640.dp)) {
                        EvExhaustDashboardScreen(
                            state = RiderDashboardUiState(),
                            actions = DashboardActions(),
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        val soundCreditBounds = compose.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        fun assertCreditPhraseWrap() {
            val sectionLayout = layoutFor(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD, OMO_CREDIT_SECTION_LABEL)
            assertTrue("Section label lines=${sectionLayout.lineCount}", sectionLayout.lineCount in 1..2)
            assertTrue(!sectionLayout.isLineEllipsized(sectionLayout.lineCount - 1))

            val subtitleLayout = layoutFor(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD, OMO_CREDIT_SUBTITLE)
            assertTrue("Subtitle lines=${subtitleLayout.lineCount}", subtitleLayout.lineCount in 1..2)
            assertTrue(!subtitleLayout.isLineEllipsized(subtitleLayout.lineCount - 1))
            val subtitleLastLine = OMO_CREDIT_SUBTITLE.substring(subtitleLayout.getLineStart(subtitleLayout.lineCount - 1))
            assertTrue("Subtitle last line: $subtitleLastLine", subtitleLastLine.endsWith("제작"))
        }

        assertCreditPhraseWrap()

        compose.onNodeWithTag("r05_ride_tab").performClick()
        compose.onNodeWithTag(DashboardTestTags.AUDIO_ROUTING_CARD).assertDoesNotExist()
        val rideCreditBounds = compose.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals("Fixed credit should stay anchored across tabs", soundCreditBounds, rideCreditBounds)
        assertCreditPhraseWrap()
    }
}
