package com.example.fishingforecast.logic

import com.example.fishingforecast.data.Place
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * Sun and moon positions worked out on the phone (no internet needed): the sun from Meeus ch. 25 and the moon
 * from the main terms of Meeus ch. 47, good to a minute or two for rise/set times. Rise, set and transit times
 * are found by stepping through the local day and watching the altitude above the horizon.
 */
object Astro {

    private const val RAD = Math.PI / 180.0
    private const val STEP_MINUTES = 10

    // ---- Time ----

    fun julianDay(epochMillis: Long): Double = epochMillis / 86_400_000.0 + 2_440_587.5

    private fun centuries(jd: Double) = (jd - 2_451_545.0) / 36_525.0

    private fun norm360(x: Double): Double = ((x % 360.0) + 360.0) % 360.0

    // ---- Sun ----

    /** Apparent ecliptic longitude of the sun, degrees. */
    fun sunLongitude(jd: Double): Double {
        val t = centuries(jd)
        val l0 = 280.46646 + 36000.76983 * t
        val m = (357.52911 + 35999.05029 * t) * RAD
        val c = (1.914602 - 0.004817 * t) * sin(m) + 0.019993 * sin(2 * m) + 0.000289 * sin(3 * m)
        val omega = (125.04 - 1934.136 * t) * RAD
        return norm360(l0 + c - 0.00569 - 0.00478 * sin(omega))
    }

    private fun obliquity(jd: Double): Double = 23.439291 - 0.0130042 * centuries(jd)

    // ---- Moon (Meeus ch. 47, main terms) ----

    // D, M, M', F, coefficient (1e-6 degrees) for longitude
    private val LON_TERMS = arrayOf(
        intArrayOf(0, 0, 1, 0, 6288774), intArrayOf(2, 0, -1, 0, 1274027), intArrayOf(2, 0, 0, 0, 658314),
        intArrayOf(0, 0, 2, 0, 213618), intArrayOf(0, 1, 0, 0, -185116), intArrayOf(0, 0, 0, 2, -114332),
        intArrayOf(2, 0, -2, 0, 58793), intArrayOf(2, -1, -1, 0, 57066), intArrayOf(2, 0, 1, 0, 53322),
        intArrayOf(2, -1, 0, 0, 45758), intArrayOf(0, 1, -1, 0, -40923), intArrayOf(1, 0, 0, 0, -34720),
        intArrayOf(0, 1, 1, 0, -30383), intArrayOf(2, 0, 0, -2, 15327), intArrayOf(0, 0, 1, 2, -12528),
        intArrayOf(0, 0, 1, -2, 10980), intArrayOf(4, 0, -1, 0, 10675), intArrayOf(0, 0, 3, 0, 10034),
        intArrayOf(4, 0, -2, 0, 8548), intArrayOf(2, 1, -1, 0, -7888), intArrayOf(2, 1, 0, 0, -6766),
        intArrayOf(1, 0, -1, 0, -5163), intArrayOf(1, 1, 0, 0, 4987), intArrayOf(2, -1, 1, 0, 4036),
        intArrayOf(2, 0, 2, 0, 3994), intArrayOf(4, 0, 0, 0, 3861), intArrayOf(2, 0, -3, 0, 3665),
        intArrayOf(0, 1, -2, 0, -2689), intArrayOf(2, 0, -1, 2, -2602), intArrayOf(2, -1, -2, 0, 2390),
        intArrayOf(1, 0, 1, 0, -2348), intArrayOf(2, -2, 0, 0, 2236), intArrayOf(0, 1, 2, 0, -2120),
        intArrayOf(0, 2, 0, 0, -2069), intArrayOf(2, -2, -1, 0, 2048)
    )

    // D, M, M', F, coefficient (1e-6 degrees) for latitude
    private val LAT_TERMS = arrayOf(
        intArrayOf(0, 0, 0, 1, 5128122), intArrayOf(0, 0, 1, 1, 280602), intArrayOf(0, 0, 1, -1, 277693),
        intArrayOf(2, 0, 0, -1, 173237), intArrayOf(2, 0, -1, 1, 55413), intArrayOf(2, 0, -1, -1, 46271),
        intArrayOf(2, 0, 0, 1, 32573), intArrayOf(0, 0, 2, 1, 17198), intArrayOf(2, 0, 1, -1, 9266),
        intArrayOf(0, 0, 2, -1, 8822), intArrayOf(2, -1, 0, -1, 8216), intArrayOf(2, 0, -2, -1, 4324),
        intArrayOf(2, 0, 1, 1, 4200), intArrayOf(2, 1, 0, -1, -3359), intArrayOf(2, -1, -1, 1, 2463),
        intArrayOf(2, -1, 0, 1, 2211), intArrayOf(2, -1, -1, -1, 2065), intArrayOf(0, 1, -1, -1, -1870),
        intArrayOf(4, 0, -1, -1, 1828), intArrayOf(0, 1, 0, 1, -1794), intArrayOf(0, 0, 0, 3, -1749),
        intArrayOf(0, 1, -1, 1, -1565), intArrayOf(1, 0, 0, 1, -1491), intArrayOf(0, 1, 1, 1, -1475),
        intArrayOf(0, 1, 1, -1, -1410), intArrayOf(0, 1, 0, -1, -1344), intArrayOf(1, 0, 0, -1, -1335),
        intArrayOf(0, 0, 3, 1, 1107), intArrayOf(4, 0, 0, -1, 1021), intArrayOf(4, 0, -1, 1, 833)
    )

    /** Ecliptic longitude and latitude of the moon, degrees. */
    fun moonEcliptic(jd: Double): Pair<Double, Double> {
        val t = centuries(jd)
        val lp = norm360(218.3164477 + 481267.88123421 * t)
        val d = norm360(297.8501921 + 445267.1114034 * t) * RAD
        val m = norm360(357.5291092 + 35999.0502909 * t) * RAD
        val mp = norm360(134.9633964 + 477198.8675055 * t) * RAD
        val f = norm360(93.2720950 + 483202.0175233 * t) * RAD
        val e = 1 - 0.002516 * t - 0.0000074 * t * t
        val a1 = norm360(119.75 + 131.849 * t) * RAD
        val a2 = norm360(53.09 + 479264.290 * t) * RAD
        val a3 = norm360(313.45 + 481266.484 * t) * RAD

        fun eFactor(mult: Int) = when (abs(mult)) { 1 -> e; 2 -> e * e; else -> 1.0 }

        var sl = 0.0
        for (r in LON_TERMS) sl += r[4] * eFactor(r[1]) * sin(r[0] * d + r[1] * m + r[2] * mp + r[3] * f)
        sl += 3958 * sin(a1) + 1962 * sin(lp * RAD - f) + 318 * sin(a2)

        var sb = 0.0
        for (r in LAT_TERMS) sb += r[4] * eFactor(r[1]) * sin(r[0] * d + r[1] * m + r[2] * mp + r[3] * f)
        sb += -2235 * sin(lp * RAD) + 382 * sin(a3) + 175 * sin(a1 - f) + 175 * sin(a1 + f) +
            127 * sin(lp * RAD - mp) - 115 * sin(lp * RAD + mp)

        return norm360(lp + sl / 1e6) to sb / 1e6
    }

    // ---- Coordinates and altitude ----

    private fun toEquatorial(lonDeg: Double, latDeg: Double, jd: Double): Pair<Double, Double> {
        val eps = obliquity(jd) * RAD
        val l = lonDeg * RAD
        val b = latDeg * RAD
        val ra = atan2(sin(l) * cos(eps) - tan(b) * sin(eps), cos(l))
        val dec = asin(sin(b) * cos(eps) + cos(b) * sin(eps) * sin(l))
        return norm360(ra / RAD) to dec / RAD
    }

    private fun altitude(raDeg: Double, decDeg: Double, jd: Double, latDeg: Double, lonDeg: Double): Double {
        val t = centuries(jd)
        val gmst = norm360(280.46061837 + 360.98564736629 * (jd - 2_451_545.0) + 0.000387933 * t * t - t * t * t / 38_710_000.0)
        val ha = (gmst + lonDeg - raDeg) * RAD
        val lat = latDeg * RAD
        val dec = decDeg * RAD
        return asin(sin(lat) * sin(dec) + cos(lat) * cos(dec) * cos(ha)) / RAD
    }

    private fun sunAltitude(jd: Double, lat: Double, lon: Double): Double {
        val (ra, dec) = toEquatorial(sunLongitude(jd), 0.0, jd)
        return altitude(ra, dec, jd, lat, lon)
    }

    private fun moonAltitude(jd: Double, lat: Double, lon: Double): Double {
        val (l, b) = moonEcliptic(jd)
        val (ra, dec) = toEquatorial(l, b, jd)
        return altitude(ra, dec, jd, lat, lon)
    }

    // ---- Events in one local day ----

    data class Events(
        val rise: LocalTime?,
        val set: LocalTime?,
        val transit: LocalTime?,
        val antiTransit: LocalTime?
    )

    private fun scan(
        date: LocalDate, zone: ZoneId, horizon: Double, altitudeAt: (Double) -> Double
    ): Events {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val stepMs = STEP_MINUTES * 60_000L
        val times = generateSequence(start) { it + stepMs }.takeWhile { it <= end }.toList()
        val alt = times.map { altitudeAt(julianDay(it)) }

        fun local(ms: Double): LocalTime =
            Instant.ofEpochMilli(ms.toLong()).atZone(zone).toLocalTime()

        var rise: LocalTime? = null
        var set: LocalTime? = null
        var transit: LocalTime? = null
        var anti: LocalTime? = null
        for (i in 1 until times.size) {
            val a0 = alt[i - 1] - horizon
            val a1 = alt[i] - horizon
            val crossing = times[i - 1] + (stepMs * (abs(a0) / (abs(a0) + abs(a1)))).toLong()
            if (a0 < 0 && a1 >= 0 && rise == null) rise = local(crossing.toDouble())
            if (a0 >= 0 && a1 < 0 && set == null) set = local(crossing.toDouble())
        }
        for (i in 1 until times.size - 1) {
            val y0 = alt[i - 1]; val y1 = alt[i]; val y2 = alt[i + 1]
            val denom = y0 - 2 * y1 + y2
            // Parabola through three points gives the turning point to better than a step.
            val offset = if (denom == 0.0) 0.0 else 0.5 * (y0 - y2) / denom
            val at = times[i] + (offset * stepMs).toLong()
            if (y1 > y0 && y1 >= y2 && transit == null) transit = local(at.toDouble())
            if (y1 < y0 && y1 <= y2 && anti == null) anti = local(at.toDouble())
        }
        return Events(rise, set, transit, anti)
    }

    fun sunEvents(date: LocalDate, lat: Double = Place.LAT, lon: Double = Place.LON, zone: ZoneId = Place.ZONE): Events =
        scan(date, zone, -0.833) { sunAltitude(it, lat, lon) }

    /** Horizon of +0.125 degrees: the moon's average parallax less refraction, for its centre. */
    fun moonEvents(date: LocalDate, lat: Double = Place.LAT, lon: Double = Place.LON, zone: ZoneId = Place.ZONE): Events =
        scan(date, zone, 0.125) { moonAltitude(it, lat, lon) }

    // ---- Phase ----

    /** Moon's age as a fraction of the cycle from the true sun-moon angle: 0 = new, 0.5 = full. */
    fun moonPhase(jd: Double): Double {
        val (ml, _) = moonEcliptic(jd)
        return norm360(ml - sunLongitude(jd)) / 360.0
    }

    /** Fraction of the moon's disc lit, 0..1. */
    fun moonIllumination(jd: Double): Double {
        val (ml, mb) = moonEcliptic(jd)
        val cosPsi = cos(mb * RAD) * cos((ml - sunLongitude(jd)) * RAD)
        return (1 - cosPsi) / 2
    }
}

enum class PeriodKind(val label: String) { MAJOR("Major"), MINOR("Minor") }

/** A "solunar" feeding period: a window when the moon is overhead/underfoot (major) or rising/setting (minor). */
data class SolunarPeriod(val kind: PeriodKind, val start: LocalDateTime, val end: LocalDateTime) {
    fun overlaps(from: LocalDateTime, to: LocalDateTime) = start < to && end > from
}

data class SunMoon(
    val date: LocalDate,
    val sunrise: LocalTime?,
    val sunset: LocalTime?,
    val moonrise: LocalTime?,
    val moonset: LocalTime?,
    val illumination: Double,
    val phaseName: String,
    val periods: List<SolunarPeriod>
) {
    /** The hour either side of sunrise and sunset, when fish tend to feed. */
    fun lowLightWindows(): List<Pair<LocalDateTime, LocalDateTime>> = listOfNotNull(
        sunrise?.let { date.atTime(it).minusHours(1) to date.atTime(it).plusHours(1) },
        sunset?.let { date.atTime(it).minusHours(1) to date.atTime(it).plusHours(1) }
    )
}

object SunMoonCalc {
    private const val MAJOR_HALF_MINUTES = 60L
    private const val MINOR_HALF_MINUTES = 30L

    /** [sunrise] / [sunset] from the forecast are used when given, otherwise they are calculated. */
    fun forDay(
        date: LocalDate,
        sunrise: LocalTime? = null,
        sunset: LocalTime? = null,
        lat: Double = Place.LAT,
        lon: Double = Place.LON
    ): SunMoon {
        val sun = Astro.sunEvents(date, lat, lon)
        val moon = Astro.moonEvents(date, lat, lon)
        val noon = date.atTime(12, 0).atZone(Place.ZONE).toInstant().toEpochMilli()
        val jd = Astro.julianDay(noon)

        fun period(kind: PeriodKind, t: LocalTime?, halfMinutes: Long) = t?.let {
            val c = date.atTime(it)
            SolunarPeriod(kind, c.minusMinutes(halfMinutes), c.plusMinutes(halfMinutes))
        }
        val periods = listOfNotNull(
            period(PeriodKind.MAJOR, moon.transit, MAJOR_HALF_MINUTES),
            period(PeriodKind.MAJOR, moon.antiTransit, MAJOR_HALF_MINUTES),
            period(PeriodKind.MINOR, moon.rise, MINOR_HALF_MINUTES),
            period(PeriodKind.MINOR, moon.set, MINOR_HALF_MINUTES)
        ).sortedBy { it.start }

        return SunMoon(
            date = date,
            sunrise = sunrise ?: sun.rise,
            sunset = sunset ?: sun.set,
            moonrise = moon.rise,
            moonset = moon.set,
            illumination = Astro.moonIllumination(jd),
            phaseName = Moon.nameForPhase(Astro.moonPhase(jd)),
            periods = periods
        )
    }
}
