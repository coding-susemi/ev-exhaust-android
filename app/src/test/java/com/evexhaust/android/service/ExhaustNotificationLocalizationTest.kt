package com.evexhaust.android.service

import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.ExhaustPreset
import com.evexhaust.android.R
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.session.RideMode
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExhaustNotificationLocalizationTest {
    private val app: EvExhaustApplication
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Config(sdk = [35], qualifiers = "ko")
    fun koreanLocaleResolvesAppNameAndFullKoreanNotifications() {
        assertEquals("EV배기음", app.getString(R.string.app_name))

        val factory = ExhaustNotificationFactory(app)
        factory.ensureChannel()

        val channel = app.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(ExhaustNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("EV배기음 주행 상태", channel.name.toString())
        assertEquals("EV배기음 사운드 재생 중 상태 표시 및 음소거·정지 제어", channel.description)

        val activeGps = factory.buildNotification(
            NotificationStatusSnapshot(
                mode = RideMode.GPS_RIDE,
                speedKmh = 24.5f,
                preset = ExhaustPreset.SF_EV_TURBINE,
                routeVerificationState = RouteVerificationState.VERIFIED_EXTERNAL,
                isMasterOutputEnabled = true,
            ),
        )
        assertEquals("GPS 주행 • 24.5 km/h", activeGps.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("SF EV 터빈 • 외부 출력 연결됨 • 출력 중", activeGps.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(listOf("음소거", "정지"), activeGps.actions.map { it.title.toString() })

        val mutedSim = factory.buildNotification(
            NotificationStatusSnapshot(
                mode = RideMode.SIMULATOR,
                speedKmh = 40.0f,
                preset = ExhaustPreset.SF_HYPER_ION,
                routeVerificationState = RouteVerificationState.PROBING_SILENT,
                isUserMuted = true,
            ),
        )
        assertEquals("시뮬레이터 • 40.0 km/h", mutedSim.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("하이퍼 이온 드라이브 • 출력 경로 확인 중 • 음소거됨", mutedSim.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(listOf("음소거 해제", "정지"), mutedSim.actions.map { it.title.toString() })

        val standby = factory.buildNotification(
            NotificationStatusSnapshot(
                mode = RideMode.GPS_RIDE,
                speedKmh = 0f,
                preset = ExhaustPreset.SF_HEAVY_GLIDER,
                routeVerificationState = RouteVerificationState.PROBING_SILENT,
            ),
        )
        assertEquals("헤비 글라이더 • 출력 경로 확인 중 • 대기 중", standby.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        val safetyCases = listOf(
            Triple(ExhaustPreset.SF_CYBER_PULSE, SafetyMuteReason.BT_DISCONNECTED, "사이버 펄스 • 출력 경로 차단됨 • 안전 음소거 (외부 스피커 연결 끊김)"),
            Triple(ExhaustPreset.SF_ORBITAL_WARP, SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, "오비탈 워프 • 출력 경로 차단됨 • 안전 음소거 (출력 경로 미확인)"),
            Triple(ExhaustPreset.SF_MECHA_SERVO, SafetyMuteReason.PHONE_CALL, "메카 서보 드라이브 • 출력 경로 차단됨 • 안전 음소거 (통화 감지)"),
            Triple(ExhaustPreset.SF_STEALTH_GLIDE, SafetyMuteReason.NONE, "스텔스 글라이드 • 출력 경로 차단됨 • 안전 음소거"),
        )
        for ((preset, reason, expectedText) in safetyCases) {
            val notification = factory.buildNotification(
                NotificationStatusSnapshot(
                    mode = RideMode.GPS_RIDE,
                    speedKmh = 18.0f,
                    preset = preset,
                    routeVerificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                    isSafetyMuted = true,
                    safetyMuteReason = reason,
                ),
            )
            val body = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            assertEquals(expectedText, body)
            assertFalse(body.contains("Safety muted"))
            assertFalse(body.contains(reason.name))
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en")
    fun englishLocalePreservesEvExhaustAppNameAndEnglishNotifications() {
        assertEquals("EV Exhaust", app.getString(R.string.app_name))

        val factory = ExhaustNotificationFactory(app)
        factory.ensureChannel()

        val channel = app.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(ExhaustNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("EV Exhaust Ride Status", channel.name.toString())
        assertEquals("Ongoing status and controls while EV exhaust sound is active", channel.description)

        val activeGps = factory.buildNotification(
            NotificationStatusSnapshot(
                mode = RideMode.GPS_RIDE,
                speedKmh = 24.5f,
                preset = ExhaustPreset.SF_EV_TURBINE,
                routeVerificationState = RouteVerificationState.VERIFIED_EXTERNAL,
                isMasterOutputEnabled = true,
            ),
        )
        assertEquals("GPS Ride • 24.5 km/h", activeGps.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("SF EV Turbine • External verified • Output active", activeGps.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(listOf("Mute", "Stop"), activeGps.actions.map { it.title.toString() })

        val mutedSim = factory.buildNotification(
            NotificationStatusSnapshot(
                mode = RideMode.SIMULATOR,
                speedKmh = 40.0f,
                preset = ExhaustPreset.SF_HYPER_ION,
                routeVerificationState = RouteVerificationState.PROBING_SILENT,
                isUserMuted = true,
            ),
        )
        assertEquals("Simulator • 40.0 km/h", mutedSim.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Hyper Ion Drive • Route probing • Muted", mutedSim.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(listOf("Unmute", "Stop"), mutedSim.actions.map { it.title.toString() })

        val standby = factory.buildNotification(
            NotificationStatusSnapshot(
                mode = RideMode.GPS_RIDE,
                speedKmh = 0f,
                preset = ExhaustPreset.SF_HEAVY_GLIDER,
                routeVerificationState = RouteVerificationState.PROBING_SILENT,
            ),
        )
        assertEquals("Heavy Glider • Route probing • Standby", standby.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        val safetyCases = listOf(
            Triple(ExhaustPreset.SF_CYBER_PULSE, SafetyMuteReason.BT_DISCONNECTED, "Cyber Pulse • Route blocked • Safety muted (External speaker disconnected)"),
            Triple(ExhaustPreset.SF_ORBITAL_WARP, SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, "Orbital Warp • Route blocked • Safety muted (Unverified route)"),
            Triple(ExhaustPreset.SF_MECHA_SERVO, SafetyMuteReason.PHONE_CALL, "Mecha Servo Drive • Route blocked • Safety muted (Phone call)"),
            Triple(ExhaustPreset.SF_STEALTH_GLIDE, SafetyMuteReason.NONE, "Stealth Glide • Route blocked • Safety muted"),
        )
        for ((preset, reason, expectedText) in safetyCases) {
            val notification = factory.buildNotification(
                NotificationStatusSnapshot(
                    mode = RideMode.GPS_RIDE,
                    speedKmh = 18.0f,
                    preset = preset,
                    routeVerificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                    isSafetyMuted = true,
                    safetyMuteReason = reason,
                ),
            )
            assertEquals(expectedText, notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        }
    }

    @Test
    fun valuesAndValuesKoDefineMatchingStringResourceKeys() {
        val defaultKeys = readStringKeys("src/main/res/values/strings.xml", "app/src/main/res/values/strings.xml")
        val koreanKeys = readStringKeys("src/main/res/values-ko/strings.xml", "app/src/main/res/values-ko/strings.xml")

        assertTrue(defaultKeys.isNotEmpty())
        assertEquals(defaultKeys, koreanKeys)
    }

    private fun readStringKeys(vararg candidates: String): Set<String> {
        val file = candidates.map(::File).firstOrNull { it.isFile }
            ?: error("Could not locate any of ${candidates.toList()} from ${File(".").absolutePath}")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length)
            .map { (nodes.item(it) as Element).getAttribute("name") }
            .toSet()
    }
}
