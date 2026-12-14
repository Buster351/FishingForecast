package com.example.fishingforecast.logic

import com.example.fishingforecast.data.DayForecast
import com.example.fishingforecast.data.WindPoint
import com.example.fishingforecast.data.degreesToCompass
import com.example.fishingforecast.data.meanDirection
import java.time.LocalTime
import kotlin.math.roundToInt

enum class FishingMode(val label: String) {
    BOAT("Boat"),
    LAND("Land / jetty")
}

enum class Rating(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    AVOID("Avoid")
}

data class BestWindow(val start: LocalTime, val end: LocalTime, val speedKn: Double, val rainChance: Int?)

data class DayScore(
    val score: Int,
    val rating: Rating,
    val windAvgKn: Double?,
    val windPeakKn: Double?,
    val windDir: String?,
    val bestWindow: BestWindow?,
    val sunMoon: SunMoon,
    /** Short plain-English reasons, good and bad. */
    val reasons: List<String>,
    /** Safety or data warnings worth showing prominently. */
    val warnings: List<String>,
    /** That day's tides, or null when there is no tide data for the day. */
    val tide: TideDay? = null
)

/**
 * Scores a day 0-100 for fishing at Port Albert.
 *
 * The score is a weighted mix of wind, rain and temperature, nudged up near new/full moon (bigger tides),
 * then capped when conditions are unsafe. It is a rule of thumb, not a prediction of how many fish bite.
 * All the numbers are in this one file so they are easy to change.
 */
object FishingScore {

    // x = knots (or degrees C), y = score 0-100. Linear between the points.
    private val BOAT_WIND = listOf(0.0 to 100.0, 10.0 to 100.0, 15.0 to 70.0, 20.0 to 35.0, 25.0 to 0.0)
    private val LAND_WIND = listOf(0.0 to 100.0, 12.0 to 100.0, 20.0 to 70.0, 30.0 to 25.0, 40.0 to 0.0)
    private val TEMP = listOf(6.0 to 10.0, 11.0 to 60.0, 15.0 to 100.0, 26.0 to 100.0, 32.0 to 70.0, 38.0 to 20.0, 42.0 to 0.0)

    /** Points taken off a boat day as the swell approaches the spot's rough limit. */
    private const val SWELL_PENALTY_MAX = 10.0

    private const val DEFAULT_SUNRISE_HOUR = 6
    private const val DEFAULT_SUNSET_HOUR = 19

    fun interpolate(x: Double, pts: List<Pair<Double, Double>>): Double {
        if (x <= pts.first().first) return pts.first().second
        if (x >= pts.last().first) return pts.last().second
        for (i in 1 until pts.size) {
            val (x1, y1) = pts[i]
            if (x <= x1) {
                val (x0, y0) = pts[i - 1]
                return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
            }
        }
        return pts.last().second
    }

    fun ratingFor(score: Int): Rating = when {
        score >= 80 -> Rating.EXCELLENT
        score >= 65 -> Rating.GOOD
        score >= 50 -> Rating.FAIR
        score >= 35 -> Rating.POOR
        else -> Rating.AVOID
    }

    /** The wind periods that overlap daylight, or the whole day's periods if none do. */
    fun daylightPoints(day: DayForecast): List<WindPoint> {
        val rise = day.date.atTime(day.sunrise ?: LocalTime.of(DEFAULT_SUNRISE_HOUR, 0))
        val set = day.date.atTime(day.sunset ?: LocalTime.of(DEFAULT_SUNSET_HOUR, 0))
        val inDaylight = day.points.filter { it.end > rise && it.start < set }
        return inDaylight.ifEmpty { day.points.filter { it.start.toLocalDate() == day.date } }
    }

    fun score(day: DayForecast, mode: FishingMode, tide: TideDay? = null, spot: Spot = Spots.PORT_ALBERT): DayScore {
        val wind = spot.wind
        val reasons = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val points = daylightPoints(day)
        val sunMoon = SunMoonCalc.forDay(day.date, day.sunrise, day.sunset, spot.lat, spot.lon)

        // ---- Wind ----
        // Speeds are scaled by how exposed the spot is to that direction (see WindProfile), so a
        // sheltered northerly counts for less than the same speed from the south.
        var windScore = 50.0
        var avg: Double? = null
        var peak: Double? = null
        var dirText: String? = null
        var cap = 100
        var swellPenalty = 0.0
        if (points.isNotEmpty()) {
            val a = points.map { it.speedKn }.average()
            // Gusts are higher than the average wind, so count 80% of them as the "peak".
            fun peakOf(p: WindPoint) = maxOf(p.speedKn, (p.gustKn ?: 0.0) * 0.8)
            val p = points.maxOf { peakOf(it) }
            avg = a
            peak = p

            val adjAvg = points.map { it.speedKn * wind.factor(it.dirDeg, mode) }.average()
            val adjPeak = points.maxOf { peakOf(it) * wind.factor(it.dirDeg, mode) }
            val effective = 0.6 * adjAvg + 0.4 * adjPeak
            val table = if (mode == FishingMode.BOAT) BOAT_WIND else LAND_WIND
            windScore = interpolate(effective, table)

            val dir = meanDirection(points)
            dirText = dir?.let { degreesToCompass(it) }
            val w = "${a.roundToInt()} kn" + (dirText?.let { " $it" } ?: "")
            reasons += when {
                a < 8 -> "Light wind ($w)"
                a < 15 -> "Moderate wind ($w)"
                else -> "Strong wind ($w, gusting to ${p.roundToInt()})"
            }
            // Direction only matters once there is some wind to speak of.
            if (a >= 8) {
                val avgExposure = points.sumOf { it.speedKn * wind.exposure(it.dirDeg) } /
                    points.sumOf { it.speedKn }.coerceAtLeast(0.1)
                wind.describe(avgExposure, dirText)?.let { reasons += it }
            }
            wind.changeIn(points)?.let { c ->
                val d = PortAlbertWind.compass(c.dirDeg)
                warnings += "Wind swings $d ${c.speedKn.roundToInt()} kn from about ${Format.hour(c.start.toLocalTime())}: " +
                    "fish before it"
            }
            if (mode == FishingMode.BOAT) {
                val roughBar = points.any { wind.exposure(it.dirDeg) >= 0.8 && it.speedKn >= 15 }
                if (roughBar) {
                    cap = minOf(cap, 55)
                    warnings += spot.roughWaterWarning
                    // Gippsland Ports: "an incoming tide is always safer" for crossing a bar.
                    if (spot.hasBar && tide != null && tide.risingSpans.isNotEmpty()) {
                        warnings += "Cross the bar on the rising tide: ${Format.spans(tide.risingSpans)}"
                    }
                }
                if (p >= 25) {
                    cap = minOf(cap, 20)
                    warnings += "Too windy for a small boat (up to ${p.roundToInt()} kn)"
                } else if (p >= 20) {
                    cap = minOf(cap, 45)
                    warnings += "Rough for a small boat (up to ${p.roundToInt()} kn)"
                }
            } else if (p >= 35) {
                cap = minOf(cap, 25)
                warnings += "Very windy, hard to cast (up to ${p.roundToInt()} kn)"
            }
        } else {
            cap = minOf(cap, 70)
            warnings += "No wind forecast available, so this score is a guess"
        }

        // ---- Swell ----
        // Waves from the model at a point offshore. They only change the score for a boat, and only at spots that
        // have limits (Spot.swellRoughM); everywhere else they are shown on the graph and in the reasons.
        val swell = Swell.summary(day)
        if (swell != null) {
            val period = swell.peakPeriodS?.let { " at ${it.roundToInt()} s" } ?: ""
            val from = swell.dir?.let { " from $it" } ?: ""
            reasons += "Waves offshore ${Format.metres(swell.avgM)} on average, up to ${Format.metres(swell.peakM)}$period$from"
            val rough = spot.swellRoughM
            val danger = spot.swellDangerM
            if (mode == FishingMode.BOAT && rough != null) {
                val where = if (spot.hasBar) "rough at the bar and entrance, check before crossing"
                else "rough in the bay and at the harbour mouth"
                if (danger != null && swell.peakM >= danger) {
                    cap = minOf(cap, 25)
                    warnings += "Dangerous swell (up to ${Format.metres(swell.peakM)}): $where"
                } else if (swell.peakM >= rough) {
                    cap = minOf(cap, 55)
                    warnings += "Swell up to ${Format.metres(swell.peakM)}: $where"
                }
                // A gentle slide down as the swell builds towards the rough limit.
                swellPenalty = (((swell.peakM - 0.6 * rough) / (0.4 * rough)).coerceIn(0.0, 1.0)) * SWELL_PENALTY_MAX
            }
        }

        // ---- Rain ----
        val chance = (day.rainChance ?: points.mapNotNull { it.rainChance }.maxOrNull() ?: 0).coerceIn(0, 100)
        val mm = when {
            day.rainMaxMm != null -> ((day.rainMinMm ?: 0.0) + day.rainMaxMm) / 2
            else -> 0.0
        }
        val rainScore = (100 - chance * 0.6 - minOf(40.0, mm * 4)).coerceIn(0.0, 100.0)
        reasons += when {
            chance < 20 && mm < 1 -> "Dry ($chance% chance of rain)"
            chance < 50 -> "Some chance of rain ($chance%)"
            else -> "Rain likely ($chance%" + (if (mm >= 1) ", about ${mm.roundToInt()} mm" else "") + ")"
        }
        // Judge heavy rain by the top of BOM's range, not the middle.
        val maxMm = day.rainMaxMm ?: 0.0
        if (maxMm >= 15) {
            cap = minOf(cap, 40)
            warnings += "Heavy rain possible (up to ${maxMm.roundToInt()} mm)"
        }

        // ---- Temperature ----
        val tempScore = day.tempMax?.let { interpolate(it, TEMP) } ?: 70.0
        if (day.tempMax != null) {
            val range = (day.tempMin?.let { "${it.roundToInt()}-" } ?: "") + "${day.tempMax.roundToInt()}°C"
            reasons += when {
                day.tempMax < 11 -> "Cold ($range)"
                day.tempMax > 32 -> "Hot ($range)"
                else -> "Comfortable temperature ($range)"
            }
        }

        // ---- Combine ----
        val (wWind, wRain, wTemp) = if (mode == FishingMode.BOAT) Triple(0.55, 0.30, 0.15) else Triple(0.35, 0.40, 0.25)
        var total = windScore.coerceIn(0.0, 100.0) * wWind + rainScore * wRain + tempScore * wTemp - swellPenalty

        // Real tide size when we have tide data for the day, otherwise the moon phase as a stand-in.
        val tides = tide?.sizeness ?: Moon.springTideness(day.date)
        total += 6 * tides
        if (tides >= 0.7) {
            reasons += if (tide != null) "Big tides (${Format.metres(tide.rangeM)} swing): more water movement"
            else "${sunMoon.phaseName}: bigger tides, more water movement"
        }
        if (tide != null && spot.hasBar && mode == FishingMode.BOAT && tide.risingSpans.isNotEmpty()) {
            reasons += "Rising tide ${Format.spans(tide.risingSpans)}: the safer time to cross the bar"
        }

        // Fish feed best in low light, and when the moon is overhead, underfoot, rising or setting.
        val solunar = solunarBonus(sunMoon)
        total += solunar
        if (solunar >= 4) reasons += "Moon period lines up with dawn or dusk (prime feeding time)"
        else if (solunar >= 2) reasons += "A moon feeding period falls near dawn or dusk"

        val score = minOf(total.roundToInt().coerceIn(0, 100), cap)
        return DayScore(
            score = score,
            rating = ratingFor(score),
            windAvgKn = avg,
            windPeakKn = peak,
            windDir = dirText,
            bestWindow = bestWindow(points, mode, sunMoon, tide, wind),
            sunMoon = sunMoon,
            reasons = reasons,
            warnings = warnings,
            tide = tide
        )
    }

    /**
     * Up to +4: a major moon period (overhead/underfoot) overlapping dawn or dusk is +4, a minor one +2.
     * Low light is the hour either side of sunrise and sunset.
     */
    fun solunarBonus(sm: SunMoon): Int {
        val low = sm.lowLightWindows()
        fun hits(kind: PeriodKind) = sm.periods.any { p -> p.kind == kind && low.any { (a, b) -> p.overlaps(a, b) } }
        return when {
            hits(PeriodKind.MAJOR) -> 4
            hits(PeriodKind.MINOR) -> 2
            else -> 0
        }
    }

    /**
     * The best 3-hour period of daylight: calm, dry, sheltered wind, helped by low light, moon periods and moving tide.
     * Wind from an exposed direction counts as stronger.
     */
    fun bestWindow(
        points: List<WindPoint>,
        mode: FishingMode = FishingMode.BOAT,
        sunMoon: SunMoon? = null,
        tide: TideDay? = null,
        wind: WindProfile = PortAlbertWind.profile
    ): BestWindow? {
        fun cost(p: WindPoint): Double {
            var c = p.speedKn * wind.factor(p.dirDeg, mode) + 0.12 * (p.rainChance ?: 0)
            if (sunMoon != null) {
                if (sunMoon.periods.any { it.kind == PeriodKind.MAJOR && it.overlaps(p.start, p.end) }) c -= 3.0
                else if (sunMoon.periods.any { it.kind == PeriodKind.MINOR && it.overlaps(p.start, p.end) }) c -= 1.5
                if (sunMoon.lowLightWindows().any { (a, b) -> p.start < b && p.end > a }) c -= 2.0
            }
            // Moving water (the run-up to high tide, the top, and around low) fishes best.
            if (tide != null) c -= tide.movingWaterBonus(p.start, p.end)
            return c
        }
        val best = points.minByOrNull { cost(it) } ?: return null
        return BestWindow(best.start.toLocalTime(), best.end.toLocalTime(), best.speedKn, best.rainChance)
    }
}
