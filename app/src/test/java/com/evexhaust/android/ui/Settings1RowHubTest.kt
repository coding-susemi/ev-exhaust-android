package com.evexhaust.android.ui

import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.evexhaust.android.audio.AudioOutputDevice
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h800dp-xhdpi")
class Settings1RowHubTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var measurer: TextMeasurer

    private fun fixtureState(notificationDenied: Boolean = false) = RiderDashboardUiState(
        selectedMode = RideMode.SIMULATOR,
        allowPhoneSpeakerPreview = true,
        audioOutputGateOpen = true,
        notificationPermissionDenied = notificationDenied,
        blePermissionGranted = true,
        bleConnectionState = BleCscConnectionState.Disconnected,
        samsungGuideExpanded = true,
        serviceLifecycleState = ServiceLifecycleState.Running(RideMode.SIMULATOR),
        preferences = ExhaustPreferences(
            preset = ExhaustPreset.SF_EV_TURBINE,
            userVolume = 0.80f,
            peakSpeedKmh = SoundPeak.DEFAULT_KMH,
            outputBoostMultiplier = 2.0f,
            shiftFeelMode = ShiftFeelMode.SPORTY,
            virtualShiftEnabled = true,
            ignitionCeremonyEnabled = true,
            speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
            accentPreset = CockpitAccentPreset.NEON_GREEN,
            bleCscEnabled = true,
            wheelCircumferenceMm = 798,
        ),
        telemetry = RideUiTelemetry(
            mode = RideMode.SIMULATOR,
            isRunning = true,
            currentRpm = 2567f,
            currentGear = 4,
            isExternalRouteAllowed = true,
            isMasterOutputEnabled = true,
            motionTelemetry = MotionTelemetry.stopped().copy(
                speedKmh = 58.7f,
                speedMps = 58.7f / 3.6f,
                throttleLoad = 0.62f,
                motionState = MotionState.MOVING,
                isExhaustMotionAudible = true,
            ),
        ),
        routingState = AudioRoutingState(
            availableExternalOutputs = listOf(
                AudioOutputDevice(11, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Clip 4", true),
            ),
            routedDeviceId = 11,
            routedDeviceType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            routedDeviceName = "JBL Clip 4",
            verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
        ),
    )

    private fun mountDynamic(
        stateProvider: () -> RiderDashboardUiState,
        fontScaleProvider: () -> Float,
        actions: DashboardActions = DashboardActions(),
    ) {
        compose.setContent {
            val scale = fontScaleProvider()
            val state = stateProvider()
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, scale),
                LocalCockpitReducedMotionOverride provides true,
            ) {
                measurer = rememberTextMeasurer()
                EvExhaustTheme(accentPreset = state.activeAccentPreset) {
                    Box(Modifier.fillMaxSize().testTag("hub_root")) {
                        EvExhaustDashboardScreen(state = state, actions = actions)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun mount(state: RiderDashboardUiState = fixtureState(), fontScale: Float = 1.0f, actions: DashboardActions = DashboardActions()) {
        RuntimeEnvironment.setFontScale(fontScale)
        mountDynamic(stateProvider = { state }, fontScaleProvider = { fontScale }, actions = actions)
    }

    @Test
    fun hubNavigatesAllSixSubPagesSupportsBackHandlerAndKeepsOmoCreditAtRoot() {
        with(DashboardTestTags) {
        var bleScanStarted = 0
        var bleStopCount = 0
        mount(
            actions = DashboardActions(
                onStartBleScan = { bleScanStarted++ },
                onStopBleScan = { bleStopCount++ },
            ),
        )

        compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
        compose.onNodeWithTag(SETTINGS_HUB_LIST).assertIsDisplayed()
        compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        compose.onNodeWithTag(SOUND_ENGINE_V2_CARD).assertDoesNotExist()
        compose.onNodeWithTag(SCOOTER_CONNECTION_CARD).assertDoesNotExist()
        compose.onNodeWithTag(AUDIO_ROUTING_CARD).assertDoesNotExist()

        val pages = listOf(
            Triple(SETTINGS_ROW_SOUND_ENGINE, "사운드 엔진 · 음색", SOUND_ENGINE_V2_CARD),
            Triple(SETTINGS_ROW_OUTPUT_TUNING, "출력 · 음량 조정", "r05_boost"),
            Triple(SETTINGS_ROW_ACCENT_COLOR, "강조 컬러", ACCENT_COLOR_SELECTOR),
            Triple(SETTINGS_ROW_RIDE_BLE, "주행 · BLE 속도 센서", SCOOTER_CONNECTION_CARD),
            Triple(SETTINGS_ROW_AUDIO_ROUTING, "오디오 라우팅 · 삼성 가이드", AUDIO_ROUTING_CARD),
            Triple(SETTINGS_ROW_SIMULATOR, "시뮬레이터 · 테스트", SIMULATOR_TUNNEL_BUTTON),
        )

        pages.forEachIndexed { index, (rowTag, title, expectedDetailTag) ->
            compose.onNodeWithTag(rowTag).performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag(SETTINGS_SUBPAGE_TITLE).assertIsDisplayed().assertTextContains(title)
            compose.onNodeWithTag(expectedDetailTag).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertDoesNotExist()
            if (rowTag == SETTINGS_ROW_RIDE_BLE) {
                compose.onNodeWithTag(BLE_SCAN_BUTTON).performScrollTo().performClick()
                assertEquals(1, bleScanStarted)
            }
            if (index % 2 == 0) {
                compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
            } else {
                compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
                compose.waitForIdle()
            }
            compose.onNodeWithTag(SETTINGS_HUB_LIST).assertIsDisplayed()
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        }
        assertTrue("Leaving RIDE_BLE sub-page after scan must stop active BLE scan", bleStopCount >= 1)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(SETTINGS_HUB_LIST).assertDoesNotExist()
        compose.onNodeWithTag(COCKPIT_GAUGE_CANVAS).assertIsDisplayed()
        }
    }

    @Test
    fun hubLiveStatusSummariesReflectStateChangesAcrossAllSixRows() {
        with(DashboardTestTags) {
            var state by mutableStateOf(fixtureState())
            RuntimeEnvironment.setFontScale(1.0f)
            mountDynamic(stateProvider = { state }, fontScaleProvider = { 1.0f })

            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).assertTextContains("SF EV 터빈 · 스포티", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 60", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_ACCENT_COLOR).assertTextContains("일렉트릭 그린", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_RIDE_BLE).assertTextContains("BLE 대기", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_AUDIO_ROUTING).assertTextContains("폰 출력", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).assertTextContains("활성", substring = true)

            compose.runOnUiThread {
                state = state.copy(
                    selectedMode = RideMode.GPS_RIDE,
                    allowPhoneSpeakerPreview = false,
                    bleConnectionState = BleCscConnectionState.Connected("AA:BB:CC:DD:EE:01"),
                    preferences = state.preferences.copy(
                        preset = ExhaustPreset.SF_HYPER_ION,
                        shiftFeelMode = ShiftFeelMode.HARD,
                        userVolume = 0.45f,
                        outputBoostMultiplier = 3.5f,
                        peakSpeedKmh = 45,
                        accentPreset = CockpitAccentPreset.CYBER_BLUE,
                    ),
                )
            }
            compose.waitForIdle()

            compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).assertTextContains("하이퍼 이온 드라이브 · 하드", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("45% · 3.5× · 45", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_ACCENT_COLOR).assertTextContains("사이버 블루", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_RIDE_BLE).assertTextContains("BLE 연결됨", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_AUDIO_ROUTING).assertTextContains("외부 확인", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).assertTextContains("GPS 모드", substring = true)

            compose.runOnUiThread {
                state = state.copy(
                    selectedMode = RideMode.SIMULATOR,
                    telemetry = state.telemetry.copy(isUserMuted = true, simulatorTunnelStale = true),
                    preferences = state.preferences.copy(
                        virtualShiftEnabled = false,
                        bleCscEnabled = false,
                    ),
                )
            }
            compose.waitForIdle()

            compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).assertTextContains("하이퍼 이온 드라이브 · 직결", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("음소거 · 3.5× · 45", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_RIDE_BLE).assertTextContains("GPS 기본", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).assertTextContains("터널 끊김", substring = true)

            compose.runOnUiThread {
                state = state.copy(
                    preferences = state.preferences.copy(throttleResponseEnabled = false),
                )
            }
            compose.waitForIdle()
            compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).assertTextContains("직결 · 스로틀 OFF", substring = true)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h640dp-xhdpi")
    fun hubPreservesScrollPositionAcrossSubPageRoundTrip() {
        with(DashboardTestTags) {
        mount(state = fixtureState(notificationDenied = true), fontScale = 1.3f)
        compose.onNodeWithTag(SETTINGS_BUTTON).performClick()

        val initialSimTop = compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).getUnclippedBoundsInRoot().top
        compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
        val scrolledSimTop = compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).getUnclippedBoundsInRoot().top
        assertTrue("Expected hub to scroll down before entering sub-page: $initialSimTop -> $scrolledSimTop", scrolledSimTop < initialSimTop)

        compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).performClick()
        compose.onNodeWithTag(SIMULATOR_TUNNEL_BUTTON).assertIsDisplayed()
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()

        val restoredSimTop = compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).getUnclippedBoundsInRoot().top
        assertEquals("Hub scroll position must be restored by SaveableStateHolder", scrolledSimTop.value, restoredSimTop.value, 1.5f)
        compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        }
    }

    @Test
    fun hubRowsMeetTouchSpacingAndSingleLineKoreanFitAt360dp13x() {
        with(DashboardTestTags) {
        var scale by mutableFloatStateOf(1.0f)
        RuntimeEnvironment.setFontScale(1.0f)
        mountDynamic(stateProvider = { fixtureState() }, fontScaleProvider = { scale })
        for (targetScale in listOf(1.0f, 1.3f)) {
            compose.runOnUiThread { scale = targetScale }
            compose.waitForIdle()
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            val rowTags = listOf(
                SETTINGS_ROW_SOUND_ENGINE,
                SETTINGS_ROW_OUTPUT_TUNING,
                SETTINGS_ROW_ACCENT_COLOR,
                SETTINGS_ROW_RIDE_BLE,
                SETTINGS_ROW_AUDIO_ROUTING,
                SETTINGS_ROW_SIMULATOR,
            )
            val boxes = rowTags.map { tag ->
                val node = compose.onNodeWithTag(tag).assertIsDisplayed()
                val rect = node.getUnclippedBoundsInRoot()
                assertTrue("$tag height < 48dp at scale=$targetScale: $rect", rect.height >= 48.dp)
                assertTrue("$tag width < 48dp at scale=$targetScale: $rect", rect.width >= 48.dp)
                assertTrue("$tag side margin < 16dp at scale=$targetScale: $rect", rect.left >= 16.dp && rect.right <= 344.dp)
                val texts = compose.onAllNodes(
                    hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                    useUnmergedTree = true,
                )
                assertEquals("Expected title + status texts in $tag", 2, texts.fetchSemanticsNodes().size)
                val textBounds = mutableListOf<androidx.compose.ui.unit.DpRect>()
                for (i in 0 until 2) {
                    val layouts = mutableListOf<TextLayoutResult>()
                    texts[i].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
                    val l = layouts.single()
                    val txt = l.layoutInput.text.text
                    val fitted = measurer.measure(
                        text = l.layoutInput.text,
                        style = l.layoutInput.style,
                        constraints = Constraints.fixed(l.size.width, l.size.height),
                        overflow = l.layoutInput.overflow,
                        softWrap = l.layoutInput.softWrap,
                        maxLines = l.layoutInput.maxLines,
                        density = l.layoutInput.density,
                    )
                    assertEquals("$tag [$txt] wrapped at scale=$targetScale", 1, l.lineCount)
                    assertFalse("$tag [$txt] ellipsized at scale=$targetScale", l.isLineEllipsized(0))
                    assertFalse("$tag [$txt] visual overflow at scale=$targetScale", fitted.hasVisualOverflow)
                    assertEquals("$tag [$txt] truncated at scale=$targetScale", txt.length, l.getLineEnd(0, visibleEnd = true))
                    textBounds += texts[i].getUnclippedBoundsInRoot()
                }
                val (t0, t1) = textBounds
                val horizontalDisjoint = t0.right <= t1.left || t1.right <= t0.left
                val verticalDisjoint = t0.bottom <= t1.top || t1.bottom <= t0.top
                assertTrue("$tag title/status overlap at scale=$targetScale: $t0 vs $t1", horizontalDisjoint || verticalDisjoint)
                rect
            }
            for ((a, b) in boxes.zipWithNext()) {
                assertTrue("Adjacent hub row gap < 8dp at scale=$targetScale: ${b.top - a.bottom}", b.top - a.bottom >= 8.dp)
            }
            val creditRect = compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Credit card must fit above 800dp fold at scale=$targetScale: $creditRect", creditRect.bottom <= 800.dp)
            assertTrue("Gap above OmoCreditSettingsCard < 10dp at scale=$targetScale", creditRect.top - boxes.last().bottom >= 10.dp)
            compose.onNodeWithTag(CLOSE_SETTINGS).performClick()
        }
        }
    }

    @Test
    fun outdoorMaxLoudnessUiTogglesUpdatesHubSummaryShowsHelmetNoticeAndFitsAt360dp13x() {
        with(DashboardTestTags) {
            var state by mutableStateOf(fixtureState())
            val toggledValues = mutableListOf<Boolean>()
            RuntimeEnvironment.setFontScale(1.3f)
            mountDynamic(
                stateProvider = { state },
                fontScaleProvider = { 1.3f },
                actions = DashboardActions(
                    onOutdoorMaxLoudnessEnabledChange = { enabled ->
                        toggledValues.add(enabled)
                        state = state.copy(preferences = state.preferences.copy(outdoorMaxLoudnessEnabled = enabled))
                    },
                ),
            )

            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 60", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()

            val cardBounds = compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_CARD).assertIsDisplayed().getUnclippedBoundsInRoot()
            val switchBounds = compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_SWITCH).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Switch height must be >= 48dp: ${switchBounds.height}", switchBounds.height >= 48.dp)
            assertTrue("Card must fit within 360dp width: $cardBounds", cardBounds.left >= 0.dp && cardBounds.right <= 360.dp)
            compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_HELMET_NOTICE).assertDoesNotExist()

            compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_SWITCH).performClick()
            compose.waitForIdle()
            assertEquals(listOf(true), toggledValues)
            compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_HELMET_NOTICE).assertDoesNotExist()

            compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
            compose.waitForIdle()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 야외", substring = true)
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()

            compose.runOnUiThread {
                state = state.copy(preferences = state.preferences.copy(speakerProfile = SpeakerProfile.HEADPHONES_HELMET))
            }
            compose.waitForIdle()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 보호", substring = true)
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_HELMET_NOTICE).assertIsDisplayed()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
    fun outdoorMaxLoudnessOutputSubPageFitsCleanlyAt390dp13x() {
        val writePng = System.getenv("EV_OUTDOOR_CAPTURE_AFTER") == "1"
        val outDir = File("C:/Users/USER/orca/projects/ev-exhaust-android/artifacts/visual-qa/ev-outdoor-loudness-v1-20261224/after")
        with(DashboardTestTags) {
            var state by mutableStateOf(
                fixtureState().copy(
                    preferences = fixtureState().preferences.copy(outdoorMaxLoudnessEnabled = true),
                ),
            )
            RuntimeEnvironment.setFontScale(1.3f)
            mountDynamic(stateProvider = { state }, fontScaleProvider = { 1.3f })
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            val switchBounds = compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_SWITCH).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("390dp switch height >= 48dp", switchBounds.height >= 48.dp)
            assertTrue("390dp switch width fits viewport", switchBounds.right <= 390.dp)
            if (writePng) {
                compose.waitForIdle()
                val bmp = compose.onNodeWithTag("hub_root").captureToImage().asAndroidBitmap()
                outDir.mkdirs()
                FileOutputStream(File(outDir, "11-settings-subpage-output-outdoor-on-390dp-1.3x.png")).use { s ->
                    assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, s))
                }
            }
        }
    }

    @Test
    fun renderAndCapture10xSettingsHubAndSubPages() {
        val writePng = System.getenv("EV_SETTINGS_HUB_CAPTURE_AFTER") == "1" || System.getenv("EV_OUTDOOR_CAPTURE_AFTER") == "1"
        with(DashboardTestTags) {
        val outDir = File(
            System.getenv("EV_SETTINGS_HUB_CAPTURE_DIR")
                ?: "C:/Users/USER/orca/projects/ev-exhaust-android/artifacts/visual-qa/ev-settings-1row-hub-20261223/after",
        )
        fun snap(name: String) {
            compose.waitForIdle()
            val bmp = compose.onNodeWithTag("hub_root").captureToImage().asAndroidBitmap()
            assertEquals(720, bmp.width)
            assertEquals(1600, bmp.height)
            if (!writePng) return
            outDir.mkdirs()
            FileOutputStream(File(outDir, name)).use { s ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, s))
            }
        }

        var state by mutableStateOf(fixtureState())
        mountDynamic(
            stateProvider = { state },
            fontScaleProvider = { 1.0f },
            actions = DashboardActions(
                onVirtualShiftEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(virtualShiftEnabled = enabled))
                },
                onThrottleResponseEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(throttleResponseEnabled = enabled))
                },
            ),
        )
        snap("10-main-cockpit-untouched-1.0x.png")
        compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
        snap("01-settings-hub-1.0x.png")
        compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo()
        snap("03-settings-bottom-credit-1.0x.png")

        compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).performScrollTo().performClick()
        compose.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).assertTextContains("기어 변속 (e-Shift)")
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).assertIsOn().assertTextContains("스로틀 반응")
        snap("04-settings-subpage-sound-1.0x.png")
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).performScrollTo().performClick()
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).assertIsOff()
        snap("04e-settings-subpage-throttle-off-1.0x.png")
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
        compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).assertTextContains("스포티 · 스로틀 OFF", substring = true)
        compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        snap("01b-settings-hub-throttle-off-1.0x.png")
        compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).performScrollTo().performClick()
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).performScrollTo().performClick()
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).assertIsOn()
        compose.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).performScrollTo().performClick()
        snap("04b-settings-subpage-sound-off-1.0x.png")
        compose.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).performScrollTo().performClick()
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()

        compose.onNodeWithTag(SETTINGS_ROW_ACCENT_COLOR).performScrollTo().performClick()
        snap("06-settings-subpage-accent-1.0x.png")
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()

        compose.onNodeWithTag(SETTINGS_ROW_RIDE_BLE).performScrollTo().performClick()
        snap("07-settings-subpage-ble-1.0x.png")
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()

        compose.onNodeWithTag(SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
        snap("08-settings-subpage-routing-1.0x.png")
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()

        compose.onNodeWithTag(SETTINGS_ROW_SIMULATOR).performScrollTo().performClick()
        snap("09-settings-subpage-simulator-1.0x.png")
        }
    }

    @Test
    fun renderAndCapture13xSettingsHubAndOutputSubPage() {
        val writePng = System.getenv("EV_SETTINGS_HUB_CAPTURE_AFTER") == "1" || System.getenv("EV_OUTDOOR_CAPTURE_AFTER") == "1"
        with(DashboardTestTags) {
        val outDir = File(
            System.getenv("EV_SETTINGS_HUB_CAPTURE_DIR")
                ?: "C:/Users/USER/orca/projects/ev-exhaust-android/artifacts/visual-qa/ev-settings-1row-hub-20261223/after",
        )
        fun snap(name: String) {
            compose.waitForIdle()
            val bmp = compose.onNodeWithTag("hub_root").captureToImage().asAndroidBitmap()
            assertEquals(720, bmp.width)
            assertEquals(1600, bmp.height)
            if (!writePng) return
            outDir.mkdirs()
            FileOutputStream(File(outDir, name)).use { s ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, s))
            }
        }

        var state by mutableStateOf(fixtureState())
        RuntimeEnvironment.setFontScale(1.3f)
        mountDynamic(
            stateProvider = { state },
            fontScaleProvider = { 1.3f },
            actions = DashboardActions(
                onOutdoorMaxLoudnessEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(outdoorMaxLoudnessEnabled = enabled))
                },
                onVirtualShiftEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(virtualShiftEnabled = enabled))
                },
                onThrottleResponseEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(throttleResponseEnabled = enabled))
                },
            ),
        )
        compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
        snap("02-settings-hub-1.3x.png")
        compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).performScrollTo().performClick()
        snap("04c-settings-subpage-sound-1.3x.png")
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).performScrollTo().performClick()
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).assertIsOff()
        snap("04f-settings-subpage-throttle-off-1.3x.png")
        compose.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).performScrollTo().performClick()
        compose.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).performScrollTo().performClick()
        snap("04d-settings-subpage-sound-off-1.3x.png")
        compose.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).performScrollTo().performClick()
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
        compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
        compose.onNodeWithTag("r05_boost").performScrollTo().performClick()
        snap("05-settings-subpage-output-1.3x.png")
        compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_SWITCH).performScrollTo().performClick()
        snap("12-settings-subpage-output-outdoor-on-360dp-1.3x.png")
        compose.runOnUiThread {
            state = state.copy(preferences = state.preferences.copy(speakerProfile = SpeakerProfile.HEADPHONES_HELMET))
        }
        compose.onNodeWithTag(OUTDOOR_MAX_LOUDNESS_HELMET_NOTICE).performScrollTo()
        snap("13-settings-subpage-output-helmet-limit-360dp-1.3x.png")
        compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
        compose.runOnUiThread {
            state = state.copy(preferences = state.preferences.copy(speakerProfile = SpeakerProfile.COMPACT_EXTERNAL))
        }
        snap("14-settings-hub-outdoor-on-360dp-1.3x.png")
        }
    }

    @Test
    fun settingsHubAndHeaderRenderCyberpunkAngularChamferGeometry() = with(DashboardTestTags) {
        mount(fontScale = 1.3f)
        compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
        val closeHub = compose.onNodeWithTag(CLOSE_SETTINGS).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Hub close action must be >= 48dp: $closeHub", closeHub.width >= 48.dp && closeHub.height >= 48.dp)

        val closeBmp = compose.onNodeWithTag(CLOSE_SETTINGS).captureToImage().asAndroidBitmap()
        val bgPixel = closeBmp.getPixel(closeBmp.width - 2, 1)
        val topLeftInterior = closeBmp.getPixel(10, 10)
        val topRightChamferDiagonal = closeBmp.getPixel(closeBmp.width - 6, 6)
        val bottomLeftChamferDiagonal = closeBmp.getPixel(6, closeBmp.height - 6)
        assertEquals("Top-right 45-deg chamfer pixel (inside 8dp rounded arc) must be cut to background", bgPixel, topRightChamferDiagonal)
        assertEquals("Bottom-left 45-deg chamfer pixel (inside 8dp rounded arc) must be cut to background", bgPixel, bottomLeftChamferDiagonal)
        assertTrue("Top-left interior must be filled button surface, not background", topLeftInterior != bgPixel)

        val groupsBmp = compose.onNodeWithTag(SETTINGS_HUB_GROUPS).captureToImage().asAndroidBitmap()
        val groupBg = groupsBmp.getPixel(groupsBmp.width - 1, 0)
        val groupTopRightChamferDiagonal = groupsBmp.getPixel(groupsBmp.width - 7, 7)
        val groupTopLeftFilled = groupsBmp.getPixel(12, 12)
        assertEquals("Top-right 45-deg chamfer pixel (inside 10dp rounded arc) must be cut to background", groupBg, groupTopRightChamferDiagonal)
        assertTrue("Top-left interior of hub group card must be filled surface", groupTopLeftFilled != groupBg)

        compose.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).performScrollTo().performClick()
        val backSub = compose.onNodeWithTag(SETTINGS_BACK_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        val closeSub = compose.onNodeWithTag(CLOSE_SETTINGS).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Subpage back action must be >= 48dp: $backSub", backSub.width >= 48.dp && backSub.height >= 48.dp)
        assertTrue("Subpage close action must be >= 48dp: $closeSub", closeSub.width >= 48.dp && closeSub.height >= 48.dp)
    }

    private fun mountPeakCurveState(fontScale: Float): () -> RiderDashboardUiState {
        var state by mutableStateOf(fixtureState())
        RuntimeEnvironment.setFontScale(fontScale)
        mountDynamic(
            stateProvider = { state },
            fontScaleProvider = { fontScale },
            actions = DashboardActions(
                onPeakSpeedChange = { speed ->
                    state = state.copy(preferences = state.preferences.copy(peakSpeedKmh = speed))
                },
                onSoundResponseCurveChange = { curve ->
                    state = state.copy(preferences = state.preferences.copy(soundResponseCurve = curve))
                },
                onVolumeFollowsPeakSpeedChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(volumeFollowsPeakSpeed = enabled))
                },
            ),
        )
        return { state }
    }

    private fun saveHubCapture(captureDir: File, name: String, expectedWidth: Int? = 720, expectedHeight: Int? = 1600) {
        compose.waitForIdle()
        val bmp = compose.onNodeWithTag("hub_root").captureToImage().asAndroidBitmap()
        if (expectedWidth != null) assertEquals(expectedWidth, bmp.width)
        if (expectedHeight != null) assertEquals(expectedHeight, bmp.height)
        captureDir.mkdirs()
        FileOutputStream(File(captureDir, name)).use { s ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, s))
        }
    }

    @Test
    fun capturePeakCurveSettings10x() {
        val captureDir = System.getenv("EV_PEAK_CURVE_CAPTURE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val captureAfterStates = System.getenv("EV_PEAK_CURVE_CAPTURE_AFTER") == "1"
        with(DashboardTestTags) {
            mountPeakCurveState(fontScale = 1.0f)
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertIsDisplayed()
            saveHubCapture(captureDir, "01-settings-hub-1.0x.png")
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
            saveHubCapture(captureDir, "02-settings-hub-credit-1.0x.png")
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            compose.onNodeWithTag("r05_peak").performScrollTo().performClick()
            compose.onNodeWithTag(PEAK_FIELD).performScrollTo().assertIsDisplayed()
            saveHubCapture(captureDir, "03-output-peak-expanded-1.0x.png")
            if (captureAfterStates) {
                compose.onNodeWithTag(peakQuickPresetTag(100)).performScrollTo().performClick()
                compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.GRADUAL)).performScrollTo().performClick()
                compose.onNodeWithTag(VOLUME_FOLLOWS_PEAK_SWITCH).performScrollTo().performClick()
                saveHubCapture(captureDir, "08-output-peak-100-gradual-on-1.0x.png")
            }
        }
    }

    @Test
    fun capturePeakCurveSettings13x() {
        val captureDir = System.getenv("EV_PEAK_CURVE_CAPTURE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val captureAfterStates = System.getenv("EV_PEAK_CURVE_CAPTURE_AFTER") == "1"
        with(DashboardTestTags) {
            mountPeakCurveState(fontScale = 1.3f)
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertIsDisplayed()
            saveHubCapture(captureDir, "04-settings-hub-1.3x.png")
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
            saveHubCapture(captureDir, "05-settings-hub-credit-1.3x.png")
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            compose.onNodeWithTag("r05_peak").performScrollTo().performClick()
            compose.onNodeWithTag(PEAK_FIELD).performScrollTo().assertIsDisplayed()
            saveHubCapture(captureDir, "06-output-peak-expanded-1.3x.png")
            if (captureAfterStates) {
                compose.onNodeWithTag(peakQuickPresetTag(100)).performScrollTo().performClick()
                compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.GRADUAL)).performScrollTo().performClick()
                compose.onNodeWithTag(VOLUME_FOLLOWS_PEAK_SWITCH).performScrollTo().performClick()
                compose.onNodeWithTag(VOLUME_FOLLOWS_PEAK_SWITCH).performScrollTo()
                saveHubCapture(captureDir, "09-output-peak-100-gradual-on-1.3x.png")
                compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
                compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 100·완만", substring = true)
                saveHubCapture(captureDir, "10-settings-hub-100-gradual-1.3x.png")
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
    fun capturePeakCurveOutput390dp13x() {
        val captureDir = System.getenv("EV_PEAK_CURVE_CAPTURE_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val captureAfterStates = System.getenv("EV_PEAK_CURVE_CAPTURE_AFTER") == "1"
        with(DashboardTestTags) {
            mountPeakCurveState(fontScale = 1.3f)
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            compose.onNodeWithTag("r05_peak").performScrollTo().performClick()
            compose.onNodeWithTag(PEAK_FIELD).performScrollTo().assertIsDisplayed()
            saveHubCapture(captureDir, "07-output-peak-expanded-390dp-1.3x.png", expectedWidth = null, expectedHeight = null)
            if (captureAfterStates) {
                compose.onNodeWithTag(peakQuickPresetTag(100)).performScrollTo().performClick()
                compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.GRADUAL)).performScrollTo().performClick()
                compose.onNodeWithTag(VOLUME_FOLLOWS_PEAK_SWITCH).performScrollTo().performClick()
                saveHubCapture(captureDir, "11-output-peak-100-gradual-on-390dp-1.3x.png", expectedWidth = null, expectedHeight = null)
            }
        }
    }

    @Test
    fun peakQuickPresetsResponseCurveAndVolumeFollowsWorkAndRespect13xGeometry() {
        with(DashboardTestTags) {
            var state by mutableStateOf(fixtureState())
            RuntimeEnvironment.setFontScale(1.3f)
            mountDynamic(
                stateProvider = { state },
                fontScaleProvider = { 1.3f },
                actions = DashboardActions(
                    onPeakSpeedChange = { speed ->
                        state = state.copy(preferences = state.preferences.copy(peakSpeedKmh = speed))
                    },
                    onSoundResponseCurveChange = { curve ->
                        state = state.copy(preferences = state.preferences.copy(soundResponseCurve = curve))
                    },
                    onVolumeFollowsPeakSpeedChange = { enabled ->
                        state = state.copy(preferences = state.preferences.copy(volumeFollowsPeakSpeed = enabled))
                    },
                ),
            )
            compose.onNodeWithTag(SETTINGS_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            compose.onNodeWithTag("r05_peak").performScrollTo().performClick()

            val presetBounds = SoundPeak.QUICK_PRESETS.map { kmh ->
                compose.onNodeWithTag(peakQuickPresetTag(kmh)).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            }
            presetBounds.forEach { b ->
                assertTrue("preset height >= 48dp: $b", b.height >= 48.dp)
                assertTrue("preset right <= 360dp: $b", b.right <= 360.dp)
            }
            presetBounds.zipWithNext().forEach { (a, b) ->
                assertTrue("preset gap >= 7.5dp: ${b.left - a.right}", b.left - a.right >= 7.5.dp)
            }

            compose.onNodeWithTag(peakQuickPresetTag(100)).performClick()
            assertEquals(100, state.preferences.peakSpeedKmh)
            compose.onNodeWithTag("r05_peak").assertTextContains("100 km/h", substring = true)

            val curveBounds = SoundResponseCurve.entries.map { curve ->
                compose.onNodeWithTag(soundResponseCurveTag(curve)).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            }
            curveBounds.forEach { b ->
                assertTrue("curve height >= 48dp: $b", b.height >= 48.dp)
                assertTrue("curve right <= 360dp: $b", b.right <= 360.dp)
            }
            curveBounds.zipWithNext().forEach { (a, b) ->
                assertTrue("curve gap >= 7.5dp: ${b.left - a.right}", b.left - a.right >= 7.5.dp)
            }

            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.RESPONSIVE)).assertIsSelected()
            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.BALANCED)).performClick()
            assertEquals(SoundResponseCurve.BALANCED, state.preferences.soundResponseCurve)
            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.BALANCED)).assertIsSelected()
            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.RESPONSIVE)).assertIsNotSelected()
            compose.onNodeWithTag(SOUND_RESPONSE_CURVE_CAPTION).assertIsDisplayed()

            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.GRADUAL)).performClick()
            assertEquals(SoundResponseCurve.GRADUAL, state.preferences.soundResponseCurve)
            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.GRADUAL)).assertIsSelected()
            compose.onNodeWithTag(soundResponseCurveTag(SoundResponseCurve.BALANCED)).assertIsNotSelected()
            compose.onNodeWithTag(SOUND_RESPONSE_CURVE_CAPTION).assertIsDisplayed()

            val switchNode = compose.onNodeWithTag(VOLUME_FOLLOWS_PEAK_SWITCH).performScrollTo().assertIsDisplayed()
            val switchBounds = switchNode.getUnclippedBoundsInRoot()
            assertTrue("volume switch height >= 48dp: $switchBounds", switchBounds.height >= 48.dp)
            assertTrue("volume switch right <= 360dp: $switchBounds", switchBounds.right <= 360.dp)
            switchNode.assertIsOff().assertTextContains("25 km/h", substring = true)

            switchNode.performClick()
            assertTrue(state.preferences.volumeFollowsPeakSpeed)
            switchNode.assertIsOn().assertTextContains("100 km/h", substring = true)

            compose.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 100·완만", substring = true)
            compose.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()

            compose.runOnUiThread {
                state = state.copy(preferences = state.preferences.copy(soundResponseCurve = SoundResponseCurve.RESPONSIVE))
            }
            compose.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).assertTextContains("80% · 2.0× · 100·연동", substring = true)
        }
    }
}
