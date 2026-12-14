package com.example.fishingforecast.logic

import com.example.fishingforecast.data.DayForecast
import com.example.fishingforecast.data.degreesToCompass
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** How a wind period looks on the graph: light (good) to dangerous. */
enum class WindBand { LIGHT, FRESH, STRONG, DANGEROUS }

/** One bar of the wind graph. [startFrac] and [endFrac] are the fraction of the day (0 = midnight, 1 = next midnight). */
data class WindBar(
    val startFrac: Float,
    val endFrac: Float,
    val speedKn: Double,
    val gustKn: Double?,
    val dir: String?,
    val band: WindBand
)

/** One hour of the wave graph. [frac] is the fraction of the day (0 = midnight). */
data class SwellDot(val frac: Float, val hour: Int, val heightM: Double, val periodS: Double?, val dir: String?)

/** The numbers behind the tide and wind graphs, kept out of the drawing code so they can be tested. */
object Charts {
    const val MINUTES_PER_DAY = 1440f

    fun frac(t: LocalTime): Float = (t.hour * 60 + t.minute) / MINUTES_PER_DAY

    /** Position of [dt] within [date]'s day: 0 before it, 1 after it. */
    fun frac(dt: LocalDateTime, date: LocalDate): Float = when {
        dt.toLocalDate() < date -> 0f
        dt.toLocalDate() > date -> 1f
        else -> frac(dt.toLocalTime())
    }

    /** Speeds (kn) where the graph changes from light to fresh to strong to dangerous: the score's wind steps. */
    fun windLimits(mode: FishingMode): Triple<Double, Double, Double> =
        if (mode == FishingMode.BOAT) Triple(10.0, 15.0, 20.0) else Triple(12.0, 20.0, 30.0)

    /**
     * Colour band for a wind period. Speed is first scaled by how exposed Port Albert is to that direction, the same
     * as the score, so a sheltered northerly shows greener than the same speed from the south. The limits are the
     * boat score's 10, 15 and 20 kn (12, 20 and 30 kn for land fishing).
     */
    fun windBand(
        speedKn: Double,
        dirDeg: Double?,
        mode: FishingMode,
        wind: WindProfile = PortAlbertWind.profile
    ): WindBand {
        val effective = speedKn * wind.factor(dirDeg, mode)
        val (light, fresh, strong) = windLimits(mode)
        return when {
            effective <= light -> WindBand.LIGHT
            effective <= fresh -> WindBand.FRESH
            effective <= strong -> WindBand.STRONG
            else -> WindBand.DANGEROUS
        }
    }

    /** One bar per wind period that starts on the day. */
    fun windBars(day: DayForecast, mode: FishingMode, wind: WindProfile = PortAlbertWind.profile): List<WindBar> =
        day.points.filter { it.start.toLocalDate() == day.date }.sortedBy { it.start }.map { p ->
            WindBar(
                startFrac = frac(p.start, day.date),
                endFrac = frac(p.end, day.date),
                speedKn = p.speedKn,
                gustKn = p.gustKn?.takeIf { it > p.speedKn },
                dir = p.dirDeg?.let { degreesToCompass(it) },
                band = windBand(p.speedKn, p.dirDeg, mode, wind)
            )
        }

    fun swellDots(day: DayForecast): List<SwellDot> =
        day.swell.filter { it.time.toLocalDate() == day.date }.sortedBy { it.time }.map {
            SwellDot(frac(it.time.toLocalTime()), it.time.hour, it.heightM, it.periodS, it.dirDeg?.let { d -> degreesToCompass(d) })
        }

    /** Top of the wave graph's scale (m): at least 2 m, in half-metre steps, higher when the waves need it. */
    fun swellScaleM(dots: List<SwellDot>, extraLimits: List<Double> = emptyList()): Double {
        val top = maxOf(dots.maxOfOrNull { it.heightM } ?: 0.0, extraLimits.maxOrNull() ?: 0.0)
        return maxOf(2.0, Math.ceil((top + 0.25) * 2.0) / 2.0)
    }

    /** Top of the wind graph's scale: at least 25 kn, higher when the wind or gusts need it. */
    fun windScaleKn(bars: List<WindBar>): Double {
        val top = bars.maxOfOrNull { maxOf(it.speedKn, it.gustKn ?: 0.0) } ?: 0.0
        return maxOf(25.0, Math.ceil((top + 2) / 5.0) * 5.0)
    }
}
