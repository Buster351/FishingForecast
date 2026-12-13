package com.example.fishingforecast.logic

import com.example.fishingforecast.data.Place
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/** Numbers behind the tide logic, all in one place so they are easy to change. */
object TideRules {
    /**
     * Port Albert's tide times compared with Port Welshpool Pier (minutes, + = later).
     * Gippsland Ports' tide page lists Port Albert Pier at 0 h 00 min and Port Albert Front Lead at 30 min
     * earlier. Use -30 if you fish near the Front Lead.
     */
    const val PORT_ALBERT_OFFSET_MIN = 0L

    /**
     * Daily tide range (biggest high-to-low swing) at Port Welshpool that counts as a small (neap) or big (spring)
     * tide: the 10th and 90th percentile of the daily ranges in BOM's 2026-2027 predictions (1.54 m and 2.44 m,
     * rounded; the whole range is 1.0 to 2.7 m).
     */
    const val NEAP_RANGE_M = 1.5
    const val SPRING_RANGE_M = 2.45

    /** "Moving water" is the best fishing: the run-up to high tide, the top of the tide, and around low. */
    const val RUN_UP_BEFORE_HIGH_MIN = 120L
    const val AFTER_HIGH_MIN = 60L
    const val AROUND_LOW_MIN = 60L
}

/**
 * Wording BOM's conditions of use require next to tide predictions that have been modified (clauses 1(b) and 2 of the
 * conditions printed in its tide table PDFs). Keep it showing in the app.
 */
object TideNotice {
    const val COPYRIGHT = "Tide predictions: copyright Commonwealth of Australia, Bureau of Meteorology."
    const val DISCLAIMER =
        "This product is based on Bureau of Meteorology information that has subsequently been modified. " +
            "The Bureau does not necessarily support or endorse, or have any connection with, the product. " +
            "In respect of that part of the information which is sourced from the Bureau, and to the maximum extent " +
            "permitted by law: (i) The Bureau makes no representation and gives no warranty of any kind whether " +
            "express, implied, statutory or otherwise in respect to the availability, accuracy, currency, " +
            "completeness, quality or reliability of the information or that the information will be fit for any " +
            "particular purpose or will not infringe any third party Intellectual Property rights; and (ii) the " +
            "Bureau's liability for any loss, damage, cost or expense resulting from use of, or reliance on, the " +
            "information is entirely excluded."
}

/** Tide height at [minute] minutes after local midnight. */
data class TideSample(val minute: Int, val heightM: Double)

/** One high or low water. [time] is local Port Albert time (already shifted by the offset). */
data class TideEvent(val time: LocalDateTime, val high: Boolean, val heightM: Double)

/** One day's tides. Heights are Port Welshpool's (metres above chart datum); Port Albert's rise is a bit smaller. */
data class TideDay(
    val date: LocalDate,
    val events: List<TideEvent>,
    /** Biggest swing between a high and its neighbouring low, in metres. */
    val rangeM: Double,
    /** 0 = neap (small tides) to 1 = spring (big tides). */
    val sizeness: Double,
    /** Stretches of incoming (rising) tide during the day, clipped to the day. */
    val risingSpans: List<Pair<LocalDateTime, LocalDateTime>>,
    /** The tide height through the day every few minutes, for drawing the graph. Empty where the table has no neighbours. */
    val curve: List<TideSample> = emptyList()
) {
    /**
     * A small bonus (a negative cost, in the same units as the wind cost in `bestWindow`) for a period that
     * overlaps moving water: the 2 hours before high, 1 hour after it, or 1 hour either side of low.
     */
    fun movingWaterBonus(from: LocalDateTime, to: LocalDateTime): Double {
        var bonus = 0.0
        for (e in events) {
            if (e.high) {
                val a = e.time.minusMinutes(TideRules.RUN_UP_BEFORE_HIGH_MIN)
                val b = e.time.plusMinutes(TideRules.AFTER_HIGH_MIN)
                if (from < b && to > a) bonus = max(bonus, 2.5)
            } else {
                val a = e.time.minusMinutes(TideRules.AROUND_LOW_MIN)
                val b = e.time.plusMinutes(TideRules.AROUND_LOW_MIN)
                if (from < b && to > a) bonus = max(bonus, 1.0)
            }
        }
        return bonus
    }
}

/**
 * Tide predictions, read from a CSV of `utc time, H or L, height`. Predictions are for Port Welshpool Pier (BOM)
 * and shifted by [TideRules.PORT_ALBERT_OFFSET_MIN] to give Port Albert. Days outside the table are unknown and
 * return null, so the app shows no tide for them instead of a guess.
 */
class TideTable(
    events: List<TideEvent>,
    /** Daily range that counts as a neap (0) and a spring (1) tide at this spot. */
    private val neapRangeM: Double = TideRules.NEAP_RANGE_M,
    private val springRangeM: Double = TideRules.SPRING_RANGE_M,
    /** Highs and lows less than this far apart in height are treated as one flat stretch of tide (0 = keep all). */
    minSwingM: Double = 0.0
) {
    private val all = removeWiggles(events.distinctBy { it.time to it.high }.sortedBy { it.time }, minSwingM)

    val isEmpty: Boolean get() = all.isEmpty()
    val firstDate: LocalDate? = all.firstOrNull()?.time?.toLocalDate()
    val lastDate: LocalDate? = all.lastOrNull()?.time?.toLocalDate()

    fun covers(date: LocalDate): Boolean = firstDate != null && lastDate != null && date >= firstDate && date <= lastDate

    fun forDay(date: LocalDate): TideDay? {
        if (!covers(date)) return null
        val idx = all.indices.filter { all[it].time.toLocalDate() == date }
        if (idx.isEmpty()) return null
        val from = (idx.first() - 1).coerceAtLeast(0)
        val to = (idx.last() + 1).coerceAtMost(all.lastIndex)
        val dayStart = date.atStartOfDay()
        val dayEnd = date.plusDays(1).atStartOfDay()

        var range = 0.0
        val rising = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        for (i in from until to) {
            val a = all[i]
            val b = all[i + 1]
            range = max(range, abs(b.heightM - a.heightM))
            if (!a.high && b.high) {
                val s = if (a.time > dayStart) a.time else dayStart
                val e = if (b.time < dayEnd) b.time else dayEnd
                if (s < e) rising += s to e
            }
        }
        val size = ((range - neapRangeM) / (springRangeM - neapRangeM))
            .coerceIn(0.0, 1.0)
        return TideDay(date, idx.map { all[it] }, range, size, rising, curve(date))
    }

    /**
     * Predicted height at a moment, smoothed between the surrounding high and low with a cosine (the usual way to
     * draw a tide curve from highs and lows). Null before the first or after the last tide in the table.
     */
    fun heightAt(t: LocalDateTime): Double? {
        val r = all.binarySearch { it.time.compareTo(t) }
        if (r >= 0) return all[r].heightM
        val next = -r - 1
        if (next == 0 || next >= all.size) return null
        val a = all[next - 1]
        val b = all[next]
        val total = Duration.between(a.time, b.time).seconds.toDouble()
        if (total <= 0) return null
        val f = Duration.between(a.time, t).seconds / total
        return a.heightM + (b.heightM - a.heightM) * (1 - cos(PI * f)) / 2
    }

    /** The day's tide curve from midnight to midnight, every [stepMinutes], for the graph. */
    fun curve(date: LocalDate, stepMinutes: Int = 10): List<TideSample> {
        val start = date.atStartOfDay()
        return (0..1440 step stepMinutes).mapNotNull { m ->
            heightAt(start.plusMinutes(m.toLong()))?.let { TideSample(m, it) }
        }
    }

    companion object {
        /**
         * Parses lines like `2026-12-13T05:19:00Z,H,2.19`. Blank lines, `#` comments and lines that don't parse
         * are skipped.
         */
        fun parseCsv(
            text: String,
            offsetMinutes: Long = TideRules.PORT_ALBERT_OFFSET_MIN,
            neapRangeM: Double = TideRules.NEAP_RANGE_M,
            springRangeM: Double = TideRules.SPRING_RANGE_M,
            minSwingM: Double = 0.0
        ): TideTable {
            val events = text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .mapNotNull { line ->
                    val p = line.split(',')
                    if (p.size < 3) return@mapNotNull null
                    runCatching {
                        val kind = p[1].trim().uppercase()
                        require(kind == "H" || kind == "L")
                        val utc = Instant.parse(p[0].trim()).plusSeconds(offsetMinutes * 60)
                        TideEvent(LocalDateTime.ofInstant(utc, Place.ZONE), kind == "H", p[2].trim().toDouble())
                    }.getOrNull()
                }
                .toList()
            return TideTable(events, neapRangeM, springRangeM, minSwingM)
        }

        /**
         * BOM lists every tiny high and low, which on a flat, mostly once-a-day tide (Portland) gives "highs" and
         * "lows" a centimetre or two apart. Where two neighbouring tides differ by less than [minSwing] metres, both
         * are dropped (smallest swing first), so the remaining highs and lows still alternate and mean something.
         */
        fun removeWiggles(sorted: List<TideEvent>, minSwing: Double): List<TideEvent> {
            if (minSwing <= 0.0) return sorted
            val list = sorted.toMutableList()
            while (list.size > 1) {
                var at = -1
                var smallest = minSwing
                for (i in 0 until list.size - 1) {
                    val swing = abs(list[i + 1].heightM - list[i].heightM)
                    if (swing < smallest) { smallest = swing; at = i }
                }
                if (at < 0) break
                when {
                    at == 0 -> list.removeAt(0)                                  // at the start: drop just the first
                    at + 1 == list.lastIndex -> list.removeAt(list.lastIndex)    // at the end: drop just the last
                    else -> { list.removeAt(at + 1); list.removeAt(at) }
                }
            }
            return list
        }

        fun empty(): TideTable = TideTable(emptyList())

        /** The tide table for a spot, from its CSV text (null or unreadable text gives an empty table). */
        fun forSpot(spot: Spot, csv: String?): TideTable =
            if (csv == null) empty()
            else parseCsv(csv, spot.tideOffsetMin, spot.neapRangeM, spot.springRangeM, spot.minTideSwingM)
    }
}
