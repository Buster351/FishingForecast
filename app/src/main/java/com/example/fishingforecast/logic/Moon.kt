package com.example.fishingforecast.logic

import com.example.fishingforecast.data.Place
import java.time.LocalDate
import kotlin.math.abs

object Moon {
    /** 0.0 = new moon, 0.5 = full moon, back to 1.0 = new moon (from the real sun-moon angle). */
    fun phase(date: LocalDate): Double {
        val noon = date.atTime(12, 0).atZone(Place.ZONE).toInstant().toEpochMilli()
        return Astro.moonPhase(Astro.julianDay(noon))
    }

    /** How close the date is to a new or full moon: 1.0 right on one, 0.0 at the quarters. */
    fun springTideness(date: LocalDate): Double {
        val p = phase(date)
        val d = minOf(abs(p), abs(p - 0.5), abs(p - 1.0))   // distance in cycles, at most 0.25
        return (1.0 - d / 0.25).coerceIn(0.0, 1.0)
    }

    fun name(date: LocalDate): String = nameForPhase(phase(date))

    fun nameForPhase(p: Double): String = when {
        p < 0.03 || p >= 0.97 -> "New moon"
        p < 0.22 -> "Waxing crescent"
        p < 0.28 -> "First quarter"
        p < 0.47 -> "Waxing gibbous"
        p < 0.53 -> "Full moon"
        p < 0.72 -> "Waning gibbous"
        p < 0.78 -> "Last quarter"
        else -> "Waning crescent"
    }
}
