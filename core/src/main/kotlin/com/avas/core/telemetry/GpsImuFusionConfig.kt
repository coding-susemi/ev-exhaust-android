package com.avas.core.telemetry

data class GpsImuFusionConfig(
    val kalmanFusionEnabled: Boolean = false,
    val overpassCoastSec: Float = DEFAULT_OVERPASS_COAST_SEC,
    val maxGpsLatencySec: Float = DEFAULT_MAX_GPS_LATENCY_SEC,
) {
    fun sanitized(): GpsImuFusionConfig {
        val cleanOverpassCoastSec =
            if (overpassCoastSec.isFinite()) {
                overpassCoastSec.coerceIn(MIN_OVERPASS_COAST_SEC, MAX_OVERPASS_COAST_SEC)
            } else {
                DEFAULT_OVERPASS_COAST_SEC
            }
        val cleanMaxGpsLatencySec =
            if (maxGpsLatencySec.isFinite()) {
                maxGpsLatencySec.coerceIn(MIN_MAX_GPS_LATENCY_SEC, MAX_MAX_GPS_LATENCY_SEC)
            } else {
                DEFAULT_MAX_GPS_LATENCY_SEC
            }
        if (
            cleanOverpassCoastSec == overpassCoastSec &&
            cleanMaxGpsLatencySec == maxGpsLatencySec
        ) {
            return this
        }
        return copy(
            overpassCoastSec = cleanOverpassCoastSec,
            maxGpsLatencySec = cleanMaxGpsLatencySec,
        )
    }

    companion object {
        const val MIN_OVERPASS_COAST_SEC = 0.5f
        const val MAX_OVERPASS_COAST_SEC = 30.0f
        const val DEFAULT_OVERPASS_COAST_SEC = 6.0f

        const val MIN_MAX_GPS_LATENCY_SEC = 0.0f
        const val MAX_MAX_GPS_LATENCY_SEC = 5.0f
        const val DEFAULT_MAX_GPS_LATENCY_SEC = 0.80f

        val LEGACY = GpsImuFusionConfig(kalmanFusionEnabled = false)
        val KALMAN_V2 = GpsImuFusionConfig(
            kalmanFusionEnabled = true,
            overpassCoastSec = DEFAULT_OVERPASS_COAST_SEC,
            maxGpsLatencySec = DEFAULT_MAX_GPS_LATENCY_SEC,
        )
    }
}
