package com.example.fishingforecast

import com.example.fishingforecast.data.DayForecast
import com.example.fishingforecast.data.WindPoint
import com.example.fishingforecast.logic.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class TideTest {

    // BOM predictions for Port Welshpool Pier, UTC. Local time is AEDT (UTC+11).
    private val csv = """
        # utc_time,kind,height_m
        2026-12-12T18:16:00Z,H,2.53
        2026-12-12T23:58:00Z,L,1.21
        2026-12-13T05:19:00Z,H,2.19
        2026-12-13T11:52:00Z,L,0.48
        2026-12-13T18:53:00Z,H,2.54
        2026-12-14T00:39:00Z,L,1.14
        2026-12-14T06:05:00Z,H,2.20
        2026-12-14T12:30:00Z,L,0.52
        2026-12-14T19:25:00Z,H,2.54
    """.trimIndent()

    private val d13 = LocalDate.of(2026, 12, 13)

    @Test fun parsesEventsIntoLocalTime() {
        val day = TideTable.parseCsv(csv).forDay(d13)!!
        assertEquals(4, day.events.size)
        assertEquals("High 5:16am (2.5 m)", Format.tide(day.events[0]))
        assertEquals("Low 10:58am (1.2 m)", Format.tide(day.events[1]))
        assertEquals("High 4:19pm (2.2 m)", Format.tide(day.events[2]))
        assertEquals("Low 10:52pm (0.5 m)", Format.tide(day.events[3]))
        assertEquals("5:16am, 4:19pm", Format.tideTimes(day.events, high = true))
    }

    @Test fun offsetShiftsTheTimes() {
        val day = TideTable.parseCsv(csv, offsetMinutes = -30).forDay(d13)!!
        assertEquals("High 4:46am (2.5 m)", Format.tide(day.events[0]))
    }

    @Test fun daysOutsideTheTableAreUnknown() {
        val t = TideTable.parseCsv(csv)
        assertNull(t.forDay(LocalDate.of(2026, 12, 12)))
        assertNull(t.forDay(LocalDate.of(2026, 12, 20)))
        assertTrue(t.covers(d13))
        assertFalse(t.covers(LocalDate.of(2026, 12, 20)))
        assertTrue(TideTable.empty().isEmpty)
        assertNull(TideTable.empty().forDay(d13))
    }

    @Test fun skipsBadLines() {
        val t = TideTable.parseCsv("garbage\n2026-12-13T05:19:00Z,X,2.1\n2026-12-13T05:19:00Z,H,abc\n\n2026-12-13T05:19:00Z,H,2.19\n2026-12-13T05:19:00Z,H,2.19")
        assertEquals(1, t.forDay(d13)!!.events.size)
    }

    @Test fun risingTideSpansAreLowToHighClippedToTheDay() {
        val day = TideTable.parseCsv(csv).forDay(d13)!!
        // Low 10:58am -> High 4:19pm, and the low at 10:52pm rising through midnight.
        assertEquals("10:58am - 4:19pm, 10:52pm - 12:00am", Format.spans(day.risingSpans))
    }

    @Test fun rangeAndSizeComeFromTheBiggestSwing() {
        val day = TideTable.parseCsv(csv).forDay(d13)!!
        assertEquals(2.06, day.rangeM, 0.001) // 0.48 -> 2.54
        assertTrue(day.sizeness > 0.4 && day.sizeness < 0.6)
    }

    private fun windyDay(knots: Double, dir: Double, date: LocalDate = d13) = DayForecast(
        date = date, tempMin = 14.0, tempMax = 22.0, rainChance = 5, rainMinMm = 0.0, rainMaxMm = 0.0,
        points = (0 until 8).map { WindPoint(date.atTime(it * 3, 0), knots, null, dir, 5) }
    )

    @Test fun roughBarWarningAdvisesTheRisingTide() {
        val tide = TideTable.parseCsv(csv).forDay(d13)
        val s = FishingScore.score(windyDay(16.0, 225.0), FishingMode.BOAT, tide)
        assertTrue(s.warnings.any { it.contains("Cross the bar on the rising tide: 10:58am - 4:19pm") })
        assertSame(tide, s.tide)
        // Land fishing has no bar warning, and a day without tide data has no tide advice.
        assertTrue(FishingScore.score(windyDay(16.0, 225.0), FishingMode.LAND, tide).warnings.none { it.contains("bar") })
        val none = FishingScore.score(windyDay(16.0, 225.0), FishingMode.BOAT)
        assertNull(none.tide)
        assertTrue(none.warnings.none { it.contains("rising tide") })
    }

    @Test fun boatReasonsMentionTheRisingTideOnlyWithTideData() {
        val tide = TideTable.parseCsv(csv).forDay(d13)
        assertTrue(FishingScore.score(windyDay(6.0, 0.0), FishingMode.BOAT, tide).reasons.any { it.startsWith("Rising tide") })
        assertTrue(FishingScore.score(windyDay(6.0, 0.0), FishingMode.BOAT).reasons.none { it.startsWith("Rising tide") })
    }

    @Test fun bestWindowFavoursMovingWater() {
        val tide = TideTable.parseCsv(csv).forDay(d13)!! // highs 5:16am and 4:19pm, lows 10:58am and 10:52pm
        // Identical wind: the run-up to the 4:19pm high (2:19pm - 5:19pm) beats the hours around the 10:58am low.
        val pts = listOf(
            WindPoint(d13.atTime(9, 0), 8.0, dirDeg = 0.0, rainChance = 0),
            WindPoint(d13.atTime(15, 0), 8.0, dirDeg = 0.0, rainChance = 0)
        )
        assertEquals(15, FishingScore.bestWindow(pts, FishingMode.BOAT, null, tide)!!.start.hour)
        // Without tide data it just takes the first of equals.
        assertEquals(9, FishingScore.bestWindow(pts, FishingMode.BOAT)!!.start.hour)
        // A clearly calmer period still wins over moving water.
        val calmer = listOf(pts[0].copy(speedKn = 4.0), pts[1])
        assertEquals(9, FishingScore.bestWindow(calmer, FishingMode.BOAT, null, tide)!!.start.hour)
    }

    @Test fun realTideTimesReplaceTheMoonStandIn() {
        val bigTide = TideDay(d13, emptyList(), 2.4, 1.0, emptyList())
        val smallTide = bigTide.copy(rangeM = 1.7, sizeness = 0.0)
        val big = FishingScore.score(windyDay(6.0, 0.0), FishingMode.BOAT, bigTide)
        val small = FishingScore.score(windyDay(6.0, 0.0), FishingMode.BOAT, smallTide)
        assertTrue(big.score >= small.score)
        assertTrue(big.reasons.any { it.startsWith("Big tides") })
        assertTrue(small.reasons.none { it.startsWith("Big tides") })
    }

    @Test fun noticeCarriesBomAcknowledgementAndDisclaimer() {
        assertTrue(TideNotice.COPYRIGHT.contains("Commonwealth of Australia"))
        assertTrue(TideNotice.COPYRIGHT.contains("Bureau of Meteorology"))
        assertTrue(TideNotice.DISCLAIMER.startsWith("This product is based on Bureau of Meteorology information"))
        assertTrue(TideNotice.DISCLAIMER.endsWith("is entirely excluded."))
    }

    @Test fun bundledTideFileParsesAndCoversTheWeek() {
        val f = File("src/main/assets/tides_port_welshpool.csv")
        assertTrue("run the tests from the app module: ${f.absolutePath}", f.exists())
        val t = TideTable.parseCsv(f.readText())
        assertFalse(t.isEmpty)
        // Every day of 2026 and 2027 has 3-4 tides, alternating high and low, a few hours apart.
        var d = LocalDate.of(2026, 1, 1)
        while (d <= LocalDate.of(2027, 12, 31)) {
            val day = t.forDay(d)
            assertNotNull("tide for $d", day)
            assertTrue("$d has ${day!!.events.size} tides", day.events.size in 3..4)
            assertTrue("$d alternates", day.events.zipWithNext().all { (a, b) -> a.high != b.high })
            d = d.plusDays(1)
        }
        assertFalse(t.covers(LocalDate.of(2028, 1, 1)))
    }

    @Test fun bundledTidesMatchBomsWebsiteForTheWeekOf13Dec2026() {
        // Read off BOM's Port Welshpool Pier page on 13 Dec 2026.
        val t = TideTable.parseCsv(File("src/main/assets/tides_port_welshpool.csv").readText())
        val day = t.forDay(LocalDate.of(2026, 12, 13))!!
        assertEquals(
            listOf("High 5:16am (2.5 m)", "Low 10:58am (1.2 m)", "High 4:19pm (2.2 m)", "Low 10:52pm (0.5 m)"),
            day.events.map { Format.tide(it) }
        )
        // Clocks go back on 4 Apr 2027 (UTC+11 to +10): still four ordered tides that day.
        assertEquals(4, t.forDay(LocalDate.of(2027, 4, 4))!!.events.size)
    }

    // ---- Graphs ----

    @Test fun tideCurvePassesThroughTheTidesAndRisesBetweenLowAndHigh() {
        val t = TideTable.parseCsv(csv)
        // Exactly at a tide the curve equals the prediction.
        assertEquals(1.21, t.heightAt(d13.atTime(10, 58))!!, 0.001)
        assertEquals(2.19, t.heightAt(d13.atTime(16, 19))!!, 0.001)
        // Halfway between the low (10:58) and the high (16:19) is halfway in height.
        assertEquals((1.21 + 2.19) / 2, t.heightAt(d13.atTime(13, 38, 30))!!, 0.01)
        // It never leaves the range of the two tides it sits between, and only rises from the low to the high.
        val rise = t.forDay(d13)!!.curve.filter { it.minute in 660..970 }
        assertTrue(rise.all { it.heightM in 1.21..2.19 })
        assertTrue(rise.zipWithNext().all { (a, b) -> b.heightM >= a.heightM })
    }

    @Test fun curveIsOmittedWhereTheTableHasNoNeighbours() {
        val t = TideTable.parseCsv(csv)
        assertNull(t.heightAt(d13.atTime(3, 0)))                      // before the first tide in the table
        assertNull(t.heightAt(LocalDate.of(2026, 12, 15).atTime(7, 0))) // after the last (6:25am)
        val day13 = t.forDay(d13)!!.curve
        assertEquals(320, day13.first().minute) // 5:20am, the first sample after the first tide
        val day14 = t.forDay(LocalDate.of(2026, 12, 14))!!.curve
        assertEquals(145, day14.size)           // midnight to midnight every 10 minutes
        assertEquals(0, day14.first().minute)
        assertEquals(1440, day14.last().minute)
    }

    @Test fun windBarsFollowThePeriodsAndColourByExposure() {
        val d = LocalDate.of(2026, 12, 16)
        val day = DayForecast(
            date = d,
            points = listOf(
                WindPoint(d.atTime(6, 0), 12.0, gustKn = 20.0, dirDeg = 0.0),   // N: sheltered, counts about 20% lighter
                WindPoint(d.atTime(9, 0), 12.0, gustKn = 12.0, dirDeg = 180.0), // S: counts stronger
                WindPoint(d.atTime(21, 0), 6.0, dirDeg = null)
            )
        )
        val bars = Charts.windBars(day, FishingMode.BOAT)
        assertEquals(3, bars.size)
        assertEquals(0.25f, bars[0].startFrac, 0.0001f)
        assertEquals(0.375f, bars[0].endFrac, 0.0001f)
        assertEquals("N", bars[0].dir)
        assertEquals(20.0, bars[0].gustKn!!, 0.001)
        assertNull(bars[1].gustKn)   // a gust no higher than the wind isn't drawn
        assertNull(bars[2].dir)
        assertEquals(1.0f, bars[2].endFrac, 0.0001f) // 9pm-midnight ends at the right edge
        assertEquals(WindBand.LIGHT, bars[0].band)   // 12 kn x 0.8 = 9.6
        assertEquals(WindBand.FRESH, bars[1].band)   // 12 kn x 1.2 = 14.4
    }

    @Test fun windScaleGrowsWithGusts() {
        assertEquals(25.0, Charts.windScaleKn(emptyList()), 0.0)
        val bar = WindBar(0f, 0.1f, 20.0, 31.0, "S", WindBand.STRONG)
        assertEquals(35.0, Charts.windScaleKn(listOf(bar)), 0.0)
    }

    @Test fun clockFractions() {
        assertEquals(0.5f, Charts.frac(java.time.LocalTime.of(12, 0)), 0.0001f)
        assertEquals(0f, Charts.frac(d13.atTime(1, 0).minusDays(1), d13), 0f)
        assertEquals(1f, Charts.frac(d13.plusDays(1).atTime(0, 0), d13), 0f)
    }

    // ---- Wiggle filter (flat tides like Portland's) ----

    private fun ev(h: Int, high: Boolean, m: Double) = TideEvent(d13.atTime(h, 0), high, m)

    @Test fun smallWigglesAreDroppedInPairsKeepingHighLowAlternation() {
        val events = listOf(
            ev(1, true, 1.00), ev(4, false, 0.30), ev(8, true, 0.36), ev(9, false, 0.34), ev(12, true, 0.90), ev(18, false, 0.20)
        )
        // The 0.36 high and 0.34 low are 2 cm apart: both go. What's left still alternates.
        val out = TideTable.removeWiggles(events, 0.10)
        assertEquals(listOf(1, 4, 12, 18), out.map { it.time.hour })
        assertTrue(out.zipWithNext().all { (a, b) -> a.high != b.high })
        // No threshold (Port Albert) keeps everything.
        assertEquals(events, TideTable.removeWiggles(events, 0.0))
    }

    @Test fun wigglesAtTheEdgesDropOnlyTheEdgeTide() {
        val start = listOf(ev(1, true, 0.50), ev(3, false, 0.48), ev(9, true, 1.00))
        assertEquals(listOf(3, 9), TideTable.removeWiggles(start, 0.10).map { it.time.hour })
        val end = listOf(ev(1, true, 1.00), ev(9, false, 0.30), ev(12, true, 0.33))
        assertEquals(listOf(1, 9), TideTable.removeWiggles(end, 0.10).map { it.time.hour })
    }

    @Test fun tableAppliesTheFilterWhenAsked() {
        val csv = """
            2026-12-12T13:00:00Z,H,1.00
            2026-12-12T16:00:00Z,L,0.30
            2026-12-12T20:00:00Z,H,0.36
            2026-12-12T21:00:00Z,L,0.34
            2026-12-13T00:00:00Z,H,0.90
            2026-12-13T06:00:00Z,L,0.20
        """.trimIndent()
        assertEquals(6, TideTable.parseCsv(csv).forDay(d13)!!.events.size) // all kept by default
        val filtered = TideTable.parseCsv(csv, minSwingM = 0.10).forDay(d13)!!
        assertEquals(
            listOf("High 12:00am (1.0 m)", "Low 3:00am (0.3 m)", "High 11:00am (0.9 m)", "Low 5:00pm (0.2 m)"),
            filtered.events.map { Format.tide(it) }
        )
    }
}
