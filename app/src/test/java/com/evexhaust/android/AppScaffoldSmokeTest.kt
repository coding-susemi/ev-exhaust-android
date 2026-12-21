package com.evexhaust.android

import android.content.pm.ApplicationInfo
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SynthControlSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Android manifest, packaging, and `:core` module-wiring contract smoke tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppScaffoldSmokeTest {

    @Test
    fun applicationPackageAndBackupPolicyMatchScaffoldContract() {
        val app = RuntimeEnvironment.getApplication()

        assertEquals("com.evexhaust.android", BuildConfig.APPLICATION_ID)
        assertEquals("com.evexhaust.android", app.packageName)

        val allowBackupFlag = app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP
        assertEquals(0, allowBackupFlag)
        assertEquals(36, app.applicationInfo.targetSdkVersion)
    }

    @Test
    fun coreTelemetryAndSynthContractsAreAccessibleFromAppModule() {
        val sample = SpeedSample.zero()
        val telemetry = MotionTelemetry.stopped()
        val snapshot = SynthControlSnapshot()

        assertTrue(sample.speedMps.isFinite())
        assertEquals(0f, sample.speedMps, 0f)
        assertEquals(MotionState.STOPPED_MUTED, telemetry.motionState)
        assertFalse(snapshot.isExhaustMotionAudible)
        assertFalse(snapshot.masterOutputEnabled)
    }
}
