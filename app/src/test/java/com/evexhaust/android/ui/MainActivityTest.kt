package com.evexhaust.android.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SpeakerProfile
import com.evexhaust.android.MainActivity
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.sensors.AndroidBleCscAdapter
import com.evexhaust.android.sensors.BleCscDeviceCandidate
import com.evexhaust.android.sensors.BleCscScanner
import com.evexhaust.android.storage.ExhaustPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: Application
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var container: EvExhaustAppContainer
    private val wheel = BleCscDeviceCandidate("AA:BB:CC:DD:EE:01", "Wheel", -51)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val prefsFile = File(tempFolder.newFolder("activity_prefs"), "prefs.preferences_pb")
        val repository = ExhaustPreferencesRepository(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) { prefsFile },
        )
        container = EvExhaustAppContainer.createDefault(
            context = app,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                tickDispatcher = Dispatchers.Unconfined,
                preferencesRepository = repository,
                bleCscAdapter = AndroidBleCscAdapter(app, scannerFactory = {
                    object : BleCscScanner {
                        override fun startScan(
                            serviceUuid: UUID,
                            onCandidate: (BleCscDeviceCandidate) -> Unit,
                            onFailure: (Int) -> Unit,
                        ): Boolean {
                            onCandidate(wheel)
                            return true
                        }

                        override fun stopScan() = Unit
                    }
                }),
            ),
        )
        EvExhaustApplication.installContainerForTesting(container)
    }

    @After
    fun tearDown() {
        EvExhaustApplication.installContainerForTesting(null)
        container.close()
        dataStoreScope.cancel()
    }

    @Test
    fun settingsPersistV2SoundSensorWheelAndRemoteAndApplyLive() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use {
            with(DashboardTestTags) {
                fun tap(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().performClick()
                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                tap(SETTINGS_ROW_SOUND_ENGINE)
                composeRule.onNodeWithTag(shiftFeelTag(ShiftFeelMode.SPORTY)).assertIsSelected()
                for (mode in ShiftFeelMode.entries) {
                    tap(shiftFeelTag(mode)).assertIsSelected()
                    val settings = container.telemetry.value.audioSettings
                    assertEquals(mode, settings.toLiveSnapshot(container.telemetry.value.motionTelemetry, true).shiftFeelMode)
                    assertEquals(mode, settings.toSilencedSnapshot().shiftFeelMode)
                }
                tap(VIRTUAL_SHIFT_SWITCH).assertIsOff()
                composeRule.onNodeWithTag(shiftFeelTag(ShiftFeelMode.HARD)).assertDoesNotExist()
                tap(VIRTUAL_SHIFT_SWITCH).assertIsOn()
                composeRule.onNodeWithTag(shiftFeelTag(ShiftFeelMode.HARD)).assertIsSelected()
                tap(VIRTUAL_SHIFT_SWITCH).assertIsOff()
                composeRule.onNodeWithTag(IGNITION_CEREMONY_SWITCH).assertDoesNotExist()
                composeRule.onNodeWithTag(SPEAKER_PROFILE_SELECTOR).assertDoesNotExist()
                composeRule.onNodeWithText("세부 조정").performScrollTo().performClick()
                tap(IGNITION_CEREMONY_SWITCH).assertIsOff()
                tap(speakerProfileTag(SpeakerProfile.CAR_AUDIO)).assertIsSelected()
                composeRule.onNodeWithTag(SETTINGS_BACK_BUTTON).performClick()
                tap(SETTINGS_ROW_RIDE_BLE)
                tap(BLE_CSC_SWITCH).assertIsOn()
                tap(BLE_SCAN_BUTTON)
                composeRule.onNodeWithTag(BLE_CONNECTION_STATUS).assertTextContains("스캔 중")
                tap(BLE_STOP_SCAN_BUTTON)
                assertFalse(container.bleCscAdapter.isScanning)
                tap(BLE_SCAN_BUTTON)
                tap(bleCandidateTag(wheel.address))
                composeRule.onNodeWithTag(BLE_SAVED_DEVICE).assertTextContains("Wheel")
                assertFalse(container.bleCscAdapter.isScanning)
                composeRule.onNodeWithTag(WHEEL_FIELD).assertDoesNotExist()
                composeRule.onNodeWithTag(SCOOTER_PANEL_TOGGLE)
                    .performScrollTo()
                    .assertTextContains("바퀴 둘레")
                    .performClick()
                composeRule.onNodeWithTag(WHEEL_FIELD).performScrollTo().performTextReplacement("850")
                tap(WHEEL_APPLY)
                tap(handlebarRemoteTag(HandlebarRemoteMode.OFF)).assertIsSelected()
                val saved = runBlocking { container.preferencesRepository.preferences.first() }
                assertFalse(saved.virtualShiftEnabled)
                assertEquals(ShiftFeelMode.HARD, saved.shiftFeelMode)
                assertFalse(saved.ignitionCeremonyEnabled)
                assertEquals(SpeakerProfile.CAR_AUDIO, saved.speakerProfile)
                assertTrue(saved.bleCscEnabled)
                assertEquals(wheel.address, saved.bleCscDeviceAddress)
                assertEquals(wheel.name, saved.bleCscDeviceName)
                assertEquals(850, saved.wheelCircumferenceMm)
                assertEquals(HandlebarRemoteMode.OFF, saved.handlebarRemoteMode)
                assertEquals(HandlebarRemoteMode.OFF, container.handlebarRemoteMode.value)
                val live = container.telemetry.value.audioSettings
                assertTrue(live.speakerProfileEnabled && live.chassisResonanceEnabled)
                assertFalse(live.virtualShiftEnabled)
                assertFalse(live.ignitionCeremonyEnabled)
                assertEquals(saved.speakerProfile, live.speakerProfile)
                assertEquals(saved.bleCscDeviceAddress, live.bleCscDeviceAddress)
                assertEquals(850, live.wheelCircumferenceMm)
                tap(BLE_DISCONNECT_BUTTON)
                composeRule.onNodeWithTag(BLE_SAVED_DEVICE).assertDoesNotExist()
                assertNull(runBlocking { container.preferencesRepository.preferences.first() }.bleCscDeviceAddress)
            }
        }
    }

    @Test
    fun nearbyDeviceDenialStaysInlineAndGrantOnResumeEnablesScan() {
        verifyBleRequestAndDenial(
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
            "근처 기기",
        )
    }

    @Test
    @Config(sdk = [30])
    fun android11BleLauncherRequestsOnlyFineLocation() {
        verifyBleRequestAndDenial(listOf(Manifest.permission.ACCESS_FINE_LOCATION), "위치")
    }

    private fun verifyBleRequestAndDenial(permissions: List<String>, permissionLabel: String) {
        shadowOf(app).denyPermissions(*permissions.toTypedArray())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            with(DashboardTestTags) {
                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                composeRule.onNodeWithTag(SETTINGS_ROW_RIDE_BLE).performScrollTo().performClick()
                composeRule.onNodeWithTag(BLE_CSC_SWITCH).performScrollTo().performClick()
                composeRule.onNodeWithTag(BLE_PERMISSION_REQUEST_BUTTON).performScrollTo().performClick()
                scenario.onActivity { activity ->
                    val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
                    assertEquals(permissions, request.requestedPermissions.toList())
                    assertTrue(activity.activityResultRegistry.dispatchResult(
                        request.requestCode,
                        permissions.associateWith { false },
                    ))
                }
                composeRule.onNodeWithTag(BLE_CONNECTION_STATUS).performScrollTo().assertIsDisplayed()
                    .assertTextContains("권한 거부됨")
                composeRule.onNodeWithTag(BLE_PERMISSION_BANNER).performScrollTo().assertIsDisplayed()
                    .assertTextContains("센서 연결에 $permissionLabel 권한이 필요해요.")
                composeRule.onNodeWithTag(BLE_SCAN_BUTTON).assertDoesNotExist()
                scenario.moveToState(Lifecycle.State.STARTED)
                shadowOf(app).grantPermissions(*permissions.toTypedArray())
                scenario.moveToState(Lifecycle.State.RESUMED)
                composeRule.onNodeWithTag(BLE_PERMISSION_BANNER).assertDoesNotExist()
                composeRule.onNodeWithTag(BLE_SCAN_BUTTON).performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test
    fun mainActivityRendersDashboardAndLaunchesSoundSettingsIntent() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.TELEMETRY_HERO_CARD).assertIsDisplayed()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
            composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
            composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING)
                .performScrollTo()
                .performClick()

            composeRule.onNodeWithTag(DashboardTestTags.OPEN_SOUND_SETTINGS_BUTTON)
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()

            scenario.onActivity { activity ->
                val startedIntent: Intent? = shadowOf(activity).nextStartedActivity
                assertNotNull(startedIntent)
                assertEquals(Settings.ACTION_SOUND_SETTINGS, startedIntent?.action)
            }
        }
    }

    @Test
    fun mainActivityRefreshesExternalOutputChipsOnLaunchAndResumeBeforeStart() {
        val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val initialBt = createTestAudioDevice(41, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Cardo Packtalk")
        val addedBle = createTestAudioDevice(42, AudioDeviceInfo.TYPE_BLE_SPEAKER, "BLE Moto")
        shadowOf(audioManager).setOutputDevices(listOf(initialBt))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
            composeRule.onNodeWithTag(DashboardTestTags.outputDeviceChipTag(41))
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithTag(DashboardTestTags.outputDeviceChipTag(42))
                .assertDoesNotExist()

            scenario.moveToState(Lifecycle.State.STARTED)
            shadowOf(audioManager).setOutputDevices(listOf(initialBt, addedBle))
            scenario.moveToState(Lifecycle.State.RESUMED)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(DashboardTestTags.outputDeviceChipTag(42))
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun mainActivityDismissesGpsPermissionBannerOnPermissionGrantAndSimulatorOptIn() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER)
                .performScrollTo()
                .assertIsDisplayed()

            composeRule.onNodeWithTag(DashboardTestTags.BANNER_SWITCH_SIMULATOR_BUTTON)
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER).assertDoesNotExist()

            composeRule.onNodeWithTag("mode_selector")
                .performScrollTo()
                .assertTextContains("시뮬레이터")
                .performClick()
            composeRule.onNodeWithTag("mode_menu").assertIsDisplayed()
            composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertIsSelected()
            composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
                .performScrollTo()
                .assertTextContains("GPS 실주행")
                .assertTextContains("GPS")
                .performClick()
            composeRule.onNodeWithTag("mode_menu").assertDoesNotExist()
            composeRule.onNodeWithTag("mode_selector")
                .performScrollTo()
                .assertTextContains("GPS 실주행")
            composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER)
                .performScrollTo()
                .assertIsDisplayed()

            scenario.moveToState(Lifecycle.State.STARTED)
            shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            scenario.moveToState(Lifecycle.State.RESUMED)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER).assertDoesNotExist()
        }
    }

    @Test
    fun mainActivityUsbHeadsetEnabledByDefaultAndToggleControlsExternalOutputChip() {
        val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val usbHeadset = createTestAudioDevice(45, AudioDeviceInfo.TYPE_USB_HEADSET, "USB-C AUX")
        shadowOf(audioManager).setOutputDevices(listOf(usbHeadset))

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
            composeRule.onNodeWithTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
                .performScrollTo()
                .assertIsOn()
            composeRule.onNodeWithTag(DashboardTestTags.outputDeviceChipTag(45))
                .performScrollTo()
                .assertIsDisplayed()

            composeRule.onNodeWithTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
                .performScrollTo()
                .assertIsOff()
            composeRule.onNodeWithTag(DashboardTestTags.outputDeviceChipTag(45)).assertDoesNotExist()

            composeRule.onNodeWithTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
                .performScrollTo()
                .assertIsOn()
            composeRule.onNodeWithTag(DashboardTestTags.outputDeviceChipTag(45))
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun clusterModeToggleAppliesSensorLandscapeAndKeepScreenOnAndRestoresOnExit() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            var initialOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            scenario.onActivity { activity ->
                initialOrientation = activity.requestedOrientation
                val hasKeepOn = (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
                assertFalse("Keep screen on must be off in portrait general mode", hasKeepOn)
            }

            composeRule.onNodeWithTag(DashboardTestTags.CLUSTER_MODE_BUTTON).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.LANDSCAPE_CLUSTER_SCREEN).assertIsDisplayed()

            scenario.onActivity { activity ->
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
                val hasKeepOn = (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
                assertTrue("Keep screen on must be active in landscape cluster mode", hasKeepOn)
            }

            composeRule.onNodeWithTag(DashboardTestTags.GENERAL_MODE_BUTTON).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.TELEMETRY_HERO_CARD).assertIsDisplayed()

            scenario.onActivity { activity ->
                assertEquals(initialOrientation, activity.requestedOrientation)
                val hasKeepOn = (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
                assertFalse("Keep screen on must be cleared after returning to general mode", hasKeepOn)
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h800dp-xhdpi")
    fun virtualShiftToggleSyncsAcrossMainSettingsLandscapeAndPersistsRestart() {
        with(DashboardTestTags) {
            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH)
                    .assertIsDisplayed()
                    .assertIsOn()
                    .performClick()
                composeRule.waitForIdle()

                composeRule.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).assertIsOff()
                assertFalse(container.telemetry.value.audioSettings.virtualShiftEnabled)
                assertFalse(runBlocking { container.preferencesRepository.preferences.first() }.virtualShiftEnabled)

                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
                composeRule.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE)
                    .performScrollTo()
                    .assertTextContains("직결", substring = true)
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(VIRTUAL_SHIFT_SWITCH)
                    .performScrollTo()
                    .assertIsOff()
                    .assertTextContains("기어 변속 (e-Shift)")
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).assertIsOn()
                composeRule.onNodeWithTag(CLOSE_SETTINGS).performClick()
                composeRule.waitForIdle()

                composeRule.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).assertIsOn()
                assertTrue(container.telemetry.value.audioSettings.virtualShiftEnabled)

                composeRule.onNodeWithTag(CLUSTER_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH)
                    .assertIsDisplayed()
                    .assertIsOn()
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH).assertIsOff()
                composeRule.onNodeWithTag(GEAR_READOUT, useUnmergedTree = true).assertTextContains("직결")
                assertFalse(container.telemetry.value.audioSettings.virtualShiftEnabled)
                assertFalse(runBlocking { container.preferencesRepository.preferences.first() }.virtualShiftEnabled)

                composeRule.onNodeWithTag(GENERAL_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).assertIsOff()
            }

            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).assertIsDisplayed().assertIsOff()
                assertFalse(container.telemetry.value.audioSettings.virtualShiftEnabled)

                composeRule.onNodeWithTag(CLUSTER_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH).assertIsDisplayed().assertIsOff()
                composeRule.onNodeWithTag(GEAR_READOUT, useUnmergedTree = true).assertTextContains("직결")

                composeRule.onNodeWithTag(GENERAL_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).performScrollTo().performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(VIRTUAL_SHIFT_SWITCH).performScrollTo().assertIsOff()
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h800dp-xhdpi")
    fun throttleResponseToggleSyncsAcrossMainSettingsLandscapeAndPersistsRestart() {
        with(DashboardTestTags) {
            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH)
                    .assertIsDisplayed()
                    .assertIsOn()
                    .performClick()
                composeRule.waitForIdle()

                composeRule.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).assertIsOff()
                composeRule.onNodeWithTag(THROTTLE_VERTICAL_METER).assertTextContains("OFF")
                assertFalse(container.telemetry.value.audioSettings.throttleResponseEnabled)
                assertFalse(runBlocking { container.preferencesRepository.preferences.first() }.throttleResponseEnabled)

                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
                composeRule.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE)
                    .performScrollTo()
                    .assertTextContains("스로틀 OFF", substring = true)
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(THROTTLE_RESPONSE_SWITCH)
                    .performScrollTo()
                    .assertIsOff()
                    .assertTextContains("스로틀 반응")
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).assertIsOn()
                composeRule.onNodeWithTag(CLOSE_SETTINGS).performClick()
                composeRule.waitForIdle()

                composeRule.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).assertIsOn()
                assertTrue(container.telemetry.value.audioSettings.throttleResponseEnabled)

                composeRule.onNodeWithTag(CLUSTER_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH)
                    .assertIsDisplayed()
                    .assertIsOn()
                    .performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH).assertIsOff()
                composeRule.onNodeWithTag(THROTTLE_VERTICAL_METER).assertTextContains("OFF")
                assertFalse(container.telemetry.value.audioSettings.throttleResponseEnabled)
                assertFalse(runBlocking { container.preferencesRepository.preferences.first() }.throttleResponseEnabled)

                composeRule.onNodeWithTag(GENERAL_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).assertIsOff()
            }

            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).assertIsDisplayed().assertIsOff()
                composeRule.onNodeWithTag(THROTTLE_VERTICAL_METER).assertTextContains("OFF")
                assertFalse(container.telemetry.value.audioSettings.throttleResponseEnabled)

                composeRule.onNodeWithTag(CLUSTER_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH).assertIsDisplayed().assertIsOff()
                composeRule.onNodeWithTag(THROTTLE_VERTICAL_METER).assertTextContains("OFF")

                composeRule.onNodeWithTag(GENERAL_MODE_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(SETTINGS_ROW_SOUND_ENGINE).performScrollTo().performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag(THROTTLE_RESPONSE_SWITCH).performScrollTo().assertIsOff()
            }
        }
    }
}
