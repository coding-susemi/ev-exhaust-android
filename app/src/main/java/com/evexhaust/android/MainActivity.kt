package com.evexhaust.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.ui.DashboardActions
import com.evexhaust.android.ui.EvExhaustDashboardScreen
import com.evexhaust.android.ui.EvExhaustTheme
import com.evexhaust.android.ui.EvExhaustViewModel

class MainActivity : ComponentActivity() {
    private val container: EvExhaustAppContainer
        get() = EvExhaustApplication.container(this)

    private val viewModel: EvExhaustViewModel by viewModels {
        EvExhaustViewModel.Factory(container)
    }

    private var savedNonClusterOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var clusterWindowModeApplied: Boolean = false

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        syncPermissionState()
    }

    private val blePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        // On Android 10/11 BLE and GPS share the fine location grant.
        syncPermissionState(bleResult = result)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindActivityHooks()
        syncPermissionState()

        setContent {
            val shellState by viewModel.slowShellState.collectAsStateWithLifecycle()
            val telemetryState = viewModel.telemetrySlice.collectAsStateWithLifecycle()
            val actions = remember(viewModel) { buildDashboardActions() }
            LaunchedEffect(shellState.isClusterMode) {
                applyClusterWindowMode(shellState.isClusterMode)
            }
            DisposableEffect(Unit) {
                onDispose {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            EvExhaustTheme(
                accentPreset = shellState.activeAccentPreset,
            ) {
                EvExhaustDashboardScreen(
                    state = shellState,
                    telemetryState = telemetryState,
                    actions = actions,
                    showIntro = savedInstanceState == null,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        bindActivityHooks()
        syncPermissionState()
        viewModel.onRefreshOutputDevices()
    }

    override fun onStop() {
        viewModel.onStopBleScan()
        super.onStop()
    }

    override fun onDestroy() {
        applyClusterWindowMode(false)
        viewModel.attachServiceStarter(null)
        viewModel.attachSoundSettingsOpener(null)
        super.onDestroy()
    }

    private fun applyClusterWindowMode(enabled: Boolean) {
        if (enabled) {
            if (!clusterWindowModeApplied) {
                if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                    savedNonClusterOrientation = requestedOrientation
                }
                clusterWindowModeApplied = true
            }
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            if (clusterWindowModeApplied) {
                requestedOrientation = savedNonClusterOrientation
                clusterWindowModeApplied = false
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun bindActivityHooks() {
        viewModel.attachServiceStarter { mode ->
            container.foregroundServiceGate.start(this, mode)
        }
        viewModel.attachSoundSettingsOpener(::openSoundSettings)
    }

    private fun buildDashboardActions(): DashboardActions = DashboardActions(
        onToggleStartStop = viewModel::onToggleStartStop,
        onRequestGpsPermission = ::requestRuntimePermissions,
        onRequestNotificationPermission = ::requestNotificationPermission,
        onSelectMode = viewModel::onSelectMode,
        onSimulatorSpeedChange = viewModel::onSimulatorSpeedChange,
        onSimulatorTakeoffPulse = viewModel::onSimulatorTakeoffPulse,
        onSimulatorTunnelToggle = viewModel::onSimulatorTunnelToggle,
        onTogglePhoneSpeakerPreview = viewModel::onTogglePhoneSpeakerPreview,
        onToggleAllowUsbHeadset = viewModel::onToggleAllowUsbHeadset,
        onSelectPreset = viewModel::onSelectPreset,
        onToggleVolumeMode = viewModel::onToggleVolumeMode,
        onVolumeChange = viewModel::onVolumeChange,
        onHighSpeedTaperChange = viewModel::onHighSpeedTaperChange,
        onPeakSpeedChange = viewModel::onPeakSpeedChange,
        onSoundResponseCurveChange = viewModel::onSoundResponseCurveChange,
        onVolumeFollowsPeakSpeedChange = viewModel::onVolumeFollowsPeakSpeedChange,
        onToggleMute = viewModel::onToggleMute,
        onRequestResume = viewModel::onRequestResume,
        onSelectOutputDevice = viewModel::onSelectOutputDevice,
        onOpenSoundSettings = viewModel::onOpenSoundSettings,
        onToggleSamsungGuide = viewModel::onToggleSamsungGuide,
        onSwitchToSimulatorFromBanner = viewModel::onSwitchToSimulatorFromBanner,
        onSelectAccentPreset = viewModel::onSelectAccentPreset,
        onToggleSimulatorPanel = viewModel::onToggleSimulatorPanel,
        onToggleIdleEngineSound = viewModel::onToggleIdleEngineSound,
        onOutputBoostMultiplierChange = viewModel::onOutputBoostMultiplierChange,
        onOutdoorMaxLoudnessEnabledChange = viewModel::onOutdoorMaxLoudnessEnabledChange,
        onVirtualShiftEnabledChange = viewModel::onVirtualShiftEnabledChange,
        onThrottleResponseEnabledChange = viewModel::onThrottleResponseEnabledChange,
        onShiftFeelModeChange = viewModel::onShiftFeelModeChange,
        onIgnitionCeremonyEnabledChange = viewModel::onIgnitionCeremonyEnabledChange,
        onSpeakerProfileChange = viewModel::onSpeakerProfileChange,
        onBleCscEnabledChange = viewModel::onBleCscEnabledChange,
        onRequestBlePermission = {
            blePermissionsLauncher.launch(container.bleCscAdapter.requiredPermissions().toTypedArray())
        },
        onStartBleScan = viewModel::onStartBleScan,
        onStopBleScan = viewModel::onStopBleScan,
        onSelectBleDevice = viewModel::onSelectBleDevice,
        onDisconnectBleDevice = viewModel::onDisconnectBleDevice,
        onWheelCircumferenceMmChange = viewModel::onWheelCircumferenceMmChange,
        onHandlebarRemoteModeChange = viewModel::onHandlebarRemoteModeChange,
        onEnterClusterMode = viewModel::onEnterClusterMode,
        onExitClusterMode = viewModel::onExitClusterMode,
    )

    private fun requestRuntimePermissions() {
        val permissions = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionsLauncher.launch(permissions.toTypedArray())
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionsLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        } else {
            syncPermissionState()
        }
    }

    private fun syncPermissionState(bleResult: Map<String, Boolean>? = null) {
        val adapter = container.bleCscAdapter
        val hasBle = if (bleResult == null) adapter.hasRequiredPermissions()
        else adapter.requiredPermissions().all { bleResult[it] == true }
        viewModel.onBlePermissionUpdated(granted = hasBle, denied = bleResult != null && !hasBle)
        val hasGps = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val requiresNotification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val hasNotification = !requiresNotification || ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionsUpdated(
            gpsGranted = hasGps,
            notificationGranted = hasNotification,
            requiresNotificationPermission = requiresNotification,
        )
    }

    private fun openSoundSettings() {
        val intent = Intent(Settings.ACTION_SOUND_SETTINGS)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                // Device provides neither sound settings nor general settings activity.
            }
        }
    }
}
