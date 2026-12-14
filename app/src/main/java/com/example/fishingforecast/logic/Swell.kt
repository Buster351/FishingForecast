package com.example.fishingforecast.logic

import com.example.fishingforecast.data.DayForecast
import com.example.fishingforecast.data.SwellPoint
import com.example.fishingforecast.data.degreesToCompass
import java.time.LocalTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The day's waves in daylight: average and biggest height, the period and direction at the biggest. */
data class SwellSummary(
    val avgM: Double,
    val peakM: Double,
    val peakPeriodS: Double?,
    /** Where the waves come from, as a compass point, or null when the model gave no direction. */
    val dir: String?
)

/**
 * Sea state from the wave model. The figures are for a point offshore, so they show what the sea is doing out
 * there and are not a prediction for the bar or the ramp. The score only uses them when the spot has limits for
 * them (see Spot.swellRoughM).
 */
object Swell {
    private const val DEFAULT_SUNRISE_HOUR = 6
    private const val DEFAULT_SUNSET_HOUR = 19

    /** The hours that overlap daylight, or the whole day if none do. */
    fun daylight(day: DayForecast): List<SwellPoint> {
        val rise = day.date.atTime(day.sunrise ?: LocalTime.of(DEFAULT_SUNRISE_HOUR, 0))
        val set = day.date.atTime(day.sunset ?: LocalTime.of(DEFAULT_SUNSET_HOUR, 0))
        val inDay = day.swell.filter { it.time.toLocalDate() == day.date }
        return inDay.filter { it.time.plusHours(1) > rise && it.time < set }.ifEmpty { inDay }
    }

    fun summary(day: DayForecast): SwellSummary? {
        val pts = daylight(day)
        if (pts.isEmpty()) return null
        val peak = pts.maxByOrNull { it.heightM }!!
        val withDir = pts.filter { it.dirDeg != null && it.heightM > 0.0 }
        val dir = if (withDir.isEmpty()) null else {
            val x = withDir.sumOf { it.heightM * sin(Math.toRadians(it.dirDeg!!)) }
            val y = withDir.sumOf { it.heightM * cos(Math.toRadians(it.dirDeg!!)) }
            degreesToCompass((Math.toDegrees(atan2(x, y)) + 360) % 360)
        }
        return SwellSummary(pts.map { it.heightM }.average(), peak.heightM, peak.periodS, dir)
    }
}
