package com.example.fishingforecast.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Port Albert, Victoria (the coordinates BOM uses for its Port Albert forecast page). */
object Place {
    const val NAME = "Port Albert"
    const val LAT = -38.70
    const val LON = 146.69
    val ZONE: ZoneId = ZoneId.of("Australia/Melbourne")
}

val COMPASS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

fun compassToDegrees(c: String?): Double? {
    val i = COMPASS.indexOf(c?.trim()?.uppercase())
    return if (i < 0) null else i * 22.5
}

fun degreesToCompass(d: Double): String = COMPASS[(((d % 360 + 360) % 360) / 22.5 + 0.5).toInt() % 16]

/**
 * Wind (and the chance of rain) for one forecast period, in local Port Albert time.
 * BOM gives 3-hourly periods; Open-Meteo hourly data is grouped into the same 3-hour blocks.
 * [dirDeg] is the direction the wind blows FROM.
 */
data class WindPoint(
    val start: LocalDateTime,
    val speedKn: Double,
    val gustKn: Double? = null,
    val dirDeg: Double? = null,
    val rainChance: Int? = null,
    val hours: Int = 3
) {
    val end: LocalDateTime get() = start.plusHours(hours.toLong())
}

/**
 * Sea state for one hour, from a wave model (Open-Meteo marine). It is the combined wave height (sea plus swell)
 * at a point just offshore, not at the ramp or the bar. [dirDeg] is the direction the waves come FROM.
 */
data class SwellPoint(
    val time: LocalDateTime,
    val heightM: Double,
    val periodS: Double? = null,
    val dirDeg: Double? = null
)

/** One day of forecast. Anything the source did not provide is null. */
data class DayForecast(
    val date: LocalDate,
    val tempMin: Double? = null,
    val tempMax: Double? = null,
    val rainChance: Int? = null,
    val rainMinMm: Double? = null,
    val rainMaxMm: Double? = null,
    val summary: String = "",
    val detail: String = "",
    val sunrise: LocalTime? = null,
    val sunset: LocalTime? = null,
    val points: List<WindPoint> = emptyList(),
    /** Where the wind figures came from: "BOM" or "Open-Meteo". Null when there is no wind data. */
    val windSource: String? = null,
    /** Hourly wave heights for the day, or empty when the wave forecast is missing. */
    val swell: List<SwellPoint> = emptyList()
)

data class Forecast(
    val days: List<DayForecast>,
    /** "BOM" or "Open-Meteo" - where the daily forecast (rain, temperature) came from. */
    val source: String,
    val fetchedAtMillis: Long
)

/** Mean wind direction of a set of points, weighted by speed (handles the 359 -> 1 degree wrap). */
fun meanDirection(points: List<WindPoint>): Double? {
    val with = points.filter { it.dirDeg != null && it.speedKn > 0.0 }
    if (with.isEmpty()) return null
    val x = with.sumOf { it.speedKn * sin(Math.toRadians(it.dirDeg!!)) }
    val y = with.sumOf { it.speedKn * cos(Math.toRadians(it.dirDeg!!)) }
    if (x == 0.0 && y == 0.0) return null
    return (Math.toDegrees(atan2(x, y)) + 360) % 360
}
