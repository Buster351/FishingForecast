package com.example.fishingforecast.logic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

object Format {
    fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }

    fun dateLabel(date: LocalDate): String =
        "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"

    /** 6am, 12pm, 9pm. A 24:00 end (midnight) shows as 12am. */
    fun hour(t: LocalTime): String {
        val h = t.hour
        val suffix = if (h < 12) "am" else "pm"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12$suffix"
    }

    /** 6:02am, 8:09pm. */
    fun clock(t: LocalTime?): String {
        if (t == null) return "none"
        val h = t.hour
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:%02d%s".format(t.minute, if (h < 12) "am" else "pm")
    }

    fun period(p: SolunarPeriod): String =
        "${p.kind.label} ${clock(p.start.toLocalTime())} - ${clock(p.end.toLocalTime())}"

    fun percent(fraction: Double): String = "${(fraction * 100).roundToInt()}%"

    fun window(w: BestWindow): String = "${hour(w.start)} - ${hour(w.end)}"

    fun wind(score: DayScore): String {
        val avg = score.windAvgKn ?: return "No wind data"
        val peak = score.windPeakKn
        val dir = score.windDir?.let { "$it " } ?: ""
        return if (peak != null && peak.roundToInt() > avg.roundToInt())
            "$dir${avg.roundToInt()}-${peak.roundToInt()} kn" else "$dir${avg.roundToInt()} kn"
    }

    fun rain(chance: Int?, minMm: Double?, maxMm: Double?): String {
        val c = chance?.let { "$it%" } ?: "?"
        val mm = when {
            maxMm == null -> ""
            maxMm < 0.1 -> ""
            else -> " · ${(minMm ?: 0.0).roundToInt()}-${maxMm.roundToInt()} mm"
        }
        return c + mm
    }

    fun temp(min: Double?, max: Double?): String = when {
        max == null -> "-"
        min == null -> "${max.roundToInt()}°"
        else -> "${min.roundToInt()}-${max.roundToInt()}°"
    }

    /** 2.1 m */
    fun metres(m: Double): String = String.format(Locale.ENGLISH, "%.1f m", m)

    /** "High 5:16am (2.5 m)". */
    fun tide(e: TideEvent): String = "${if (e.high) "High" else "Low"} ${clock(e.time.toLocalTime())} (${metres(e.heightM)})"

    /** "5:16am, 4:19pm" for the highs (or lows) of a day. */
    fun tideTimes(events: List<TideEvent>, high: Boolean): String =
        events.filter { it.high == high }.joinToString(", ") { clock(it.time.toLocalTime()) }.ifEmpty { "-" }

    /** "10:58am - 4:19pm, ..." */
    fun spans(spans: List<Pair<LocalDateTime, LocalDateTime>>): String =
        spans.joinToString(", ") { (a, b) -> "${clock(a.toLocalTime())} - ${clock(b.toLocalTime())}" }
}
