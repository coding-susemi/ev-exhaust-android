package com.evexhaust.android.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.evexhaust.android.MainActivity
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.storage.ExhaustPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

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
    fun mainActivityRendersDashboardAndLaunchesSoundSettingsIntent() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.TELEMETRY_HERO_CARD).assertIsDisplayed()
            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
            composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()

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

            composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
            composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
                .performScrollTo()
                .performClick()
            composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).performClick()
            composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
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
}
