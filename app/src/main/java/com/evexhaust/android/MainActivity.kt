package com.evexhaust.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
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

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        syncPermissionState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindActivityHooks()
        syncPermissionState()

        setContent {
            val shellState by viewModel.slowShellState.collectAsStateWithLifecycle()
            val telemetryState = viewModel.telemetrySlice.collectAsStateWithLifecycle()
            val actions = remember(viewModel) { buildDashboardActions() }
            EvExhaustTheme(
                accentPreset = shellState.activeAccentPreset,
                accentCustomHex = shellState.activeAccentCustomHex,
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

    override fun onDestroy() {
        viewModel.attachServiceStarter(null)
        viewModel.attachSoundSettingsOpener(null)
        super.onDestroy()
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
        onToggleMute = viewModel::onToggleMute,
        onRequestResume = viewModel::onRequestResume,
        onSelectOutputDevice = viewModel::onSelectOutputDevice,
        onOpenSoundSettings = viewModel::onOpenSoundSettings,
        onToggleSamsungGuide = viewModel::onToggleSamsungGuide,
        onSwitchToSimulatorFromBanner = viewModel::onSwitchToSimulatorFromBanner,
        onSelectAccentPreset = viewModel::onSelectAccentPreset,
        onSelectAccentCustomHex = viewModel::onSelectAccentCustomHex,
        onToggleSimulatorPanel = viewModel::onToggleSimulatorPanel,
        onToggleIdleEngineSound = viewModel::onToggleIdleEngineSound,
        onOutputBoostMultiplierChange = viewModel::onOutputBoostMultiplierChange,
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

    private fun syncPermissionState() {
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
