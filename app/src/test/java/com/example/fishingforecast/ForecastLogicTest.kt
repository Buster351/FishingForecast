package com.example.fishingforecast

import com.example.fishingforecast.data.*
import com.example.fishingforecast.logic.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ForecastLogicTest {

    private val today = LocalDate.of(2026, 12, 12)

    // Local midnight in Melbourne (AEDT, UTC+11) is 13:00 UTC the day before.
    private fun bomDailyJson(days: Int = 7, rainChance: Int = 10): String {
        val items = (0 until days).joinToString(",") { i ->
            val d = today.plusDays(i.toLong())
            val utc = d.minusDays(1).toString() + "T13:00:00Z"
            """{"date":"$utc","temp_max":${22 + i},"temp_min":14,
               "rain":{"chance":$rainChance,"amount":{"min":0,"max":${if (i == 0) "null" else "1"},"units":"mm"}},
               "short_text":"Mostly sunny.","extended_text":"Sunny. Light winds.",
               "astronomical":{"sunrise_time":"${d.minusDays(1)}T19:00:00Z","sunset_time":"${d}T09:00:00Z"}}"""
        }
        return """{"metadata":{"forecast_region":"East Gippsland"},"data":[$items]}"""
    }

    // One 3-hourly entry per period for the given local dates, all with the same wind.
    private fun bomHourlyJson(dates: List<LocalDate>, knots: Double, dir: String): String {
        val items = dates.flatMap { d ->
            (0 until 8).map { p ->
                val local = d.atTime(p * 3, 0)
                val utc = local.minusHours(11)
                """{"time":"${utc}:00Z","rain":{"chance":10},
                    "wind":{"speed_knot":$knots,"speed_kilometre":${knots * 1.852},"direction":"$dir"}}"""
            }
        }.joinToString(",")
        return """{"metadata":{},"data":[$items]}"""
    }

    private fun openMeteoJson(): String {
        val dates = (0 until 6).map { today.plusDays(it.toLong()) }
        val times = dates.flatMap { d -> (0 until 24).map { "\"${d}T%02d:00\"".format(it) } }.joinToString(",")
        val n = dates.size * 24
        fun rep(v: String) = List(n) { v }.joinToString(",")
        return """{"hourly":{"time":[$times],"wind_speed_10m":[${rep("9.0")}],"wind_gusts_10m":[${rep("14.0")}],
              "wind_direction_10m":[${rep("0")}],"precipitation_probability":[${rep("20")}]},
              "daily":{"time":[${dates.joinToString(",") { "\"$it\"" }}],
              "weather_code":[${rep3(6, "1")}],"temperature_2m_max":[${rep3(6, "21.5")}],"temperature_2m_min":[${rep3(6, "13")}],
              "precipitation_sum":[${rep3(6, "0.4")}],"precipitation_probability_max":[${rep3(6, "30")}],
              "sunrise":[${dates.joinToString(",") { "\"${it}T06:00\"" }}],"sunset":[${dates.joinToString(",") { "\"${it}T20:00\"" }}]}}"""
    }

    private fun rep3(n: Int, v: String) = List(n) { v }.joinToString(",")

    // ---- Geohash / Moon ----

    @Test fun geohashMatchesKnownValue() {
        assertEquals("u4pruydqqvj", geohash(57.64911, 10.40744, 11))
        assertEquals(6, Urls.geohash6.length)
        println("Port Albert geohash6 = ${Urls.geohash6}")
    }

    @Test fun moonPhasesMatchReferenceDates() {
        // Reference (PyEphem): new moon 9 Dec 2026, first quarter 17 Dec, full moon 24 Dec.
        assertTrue(Moon.springTideness(LocalDate.of(2026, 12, 9)) > 0.9)
        assertTrue(Moon.springTideness(LocalDate.of(2026, 12, 24)) > 0.9)
        assertTrue(Moon.springTideness(LocalDate.of(2026, 12, 17)) < 0.1)
        assertEquals("Full moon", Moon.name(LocalDate.of(2026, 12, 24)))
        assertEquals("First quarter", Moon.name(LocalDate.of(2026, 12, 17)))
    }

    // ---- Sun and moon times, checked against PyEphem (Port Albert, local time, minutes) ----

    private fun mins(t: java.time.LocalTime?) = t?.let { it.hour * 60 + it.minute }
    private fun assertNear(expected: String?, actual: java.time.LocalTime?, tol: Int = 4, what: String = "") {
        if (expected == null) { assertNull("$what expected none, got $actual", actual); return }
        val (h, m) = expected.split(":").map { it.toInt() }
        assertNotNull("$what missing", actual)
        assertTrue("$what expected $expected got $actual", abs(h * 60 + m - mins(actual)!!) <= tol)
    }
    private fun abs(x: Int) = if (x < 0) -x else x

    // date, sunrise, sunset, moonrise, moonset, transit, antitransit (local), illumination % (geocentric)
    private val reference = listOf(
        listOf("2026-12-12", "05:41", "20:32", "07:56", "23:08", "15:36", "03:12", "7.9"),
        listOf("2026-12-13", "05:41", "20:32", "08:57", "23:38", "16:22", "03:59", "13.7"),
        listOf("2026-12-14", "05:41", "20:33", "09:58", null, "17:06", "04:44", "20.8"),
        listOf("2026-12-16", "05:42", "20:34", "11:59", "00:28", "18:30", "06:09", "38.3"),
        listOf("2026-12-24", "05:45", "20:39", "21:12", "05:13", "00:40", "13:14", "99.9"),
        listOf("2027-01-05", "05:54", "20:41", "03:10", "18:56", "11:01", "23:27", "7.1"),
        listOf("2027-06-21", "07:30", "16:58", "18:49", "09:10", "01:33", "13:57", "96.2")
    )

    @Test fun sunAndMoonTimesMatchReference() {
        for (r in reference) {
            val date = LocalDate.parse(r[0]!!)
            val sun = Astro.sunEvents(date)
            val moon = Astro.moonEvents(date)
            assertNear(r[1], sun.rise, 2, "$date sunrise")
            assertNear(r[2], sun.set, 2, "$date sunset")
            assertNear(r[3], moon.rise, 3, "$date moonrise")
            assertNear(r[4], moon.set, 3, "$date moonset")
            assertNear(r[5], moon.transit, 6, "$date moon transit")
            assertNear(r[6], moon.antiTransit, 6, "$date moon antitransit")
            val noon = date.atTime(12, 0).atZone(Place.ZONE).toInstant().toEpochMilli()
            assertEquals(r[7]!!.toDouble(), Astro.moonIllumination(Astro.julianDay(noon)) * 100, 2.0)
        }
    }

    @Test fun forecastSunTimesAreKeptWhenGiven() {
        val sm = SunMoonCalc.forDay(LocalDate.of(2026, 12, 12), java.time.LocalTime.of(6, 0), java.time.LocalTime.of(20, 0))
        assertEquals(java.time.LocalTime.of(6, 0), sm.sunrise)
        assertEquals(java.time.LocalTime.of(20, 0), sm.sunset)
        assertEquals(4, sm.periods.size)                        // 2 major + 2 minor
        assertEquals(2, sm.periods.count { it.kind == PeriodKind.MAJOR })
    }

    @Test fun missingSunTimesAreCalculated() {
        val sm = SunMoonCalc.forDay(LocalDate.of(2026, 12, 12))
        assertNear("05:41", sm.sunrise, 3, "sunrise")
        assertNear("20:32", sm.sunset, 3, "sunset")
    }

    @Test fun moonPeriodAtDawnOrDuskGivesBonus() {
        // 24 Dec 2026: moonrise 21:12 (a minor period) falls inside the hour after sunset (20:39).
        assertTrue(FishingScore.solunarBonus(SunMoonCalc.forDay(LocalDate.of(2026, 12, 24))) >= 2)
        // 14 Dec: moon antitransit 04:44 gives a major period (03:44-05:44) that overlaps sunrise (05:41).
        assertEquals(4, FishingScore.solunarBonus(SunMoonCalc.forDay(LocalDate.of(2026, 12, 14))))
        // Periods in the middle of the day and night give nothing.
        val d = LocalDate.of(2026, 12, 20)
        val none = SunMoon(
            d, java.time.LocalTime.of(5, 42), java.time.LocalTime.of(20, 35), null, null, 0.5, "x",
            listOf(
                SolunarPeriod(PeriodKind.MAJOR, d.atTime(11, 0), d.atTime(13, 0)),
                SolunarPeriod(PeriodKind.MINOR, d.atTime(1, 0), d.atTime(2, 0))
            )
        )
        assertEquals(0, FishingScore.solunarBonus(none))
    }

    @Test fun majorPeriodOverlappingDuskGivesFullBonus() {
        val d = LocalDate.of(2026, 12, 20)
        val sm = SunMoon(
            d, java.time.LocalTime.of(5, 42), java.time.LocalTime.of(20, 35), null, null, 0.5, "x",
            listOf(SolunarPeriod(PeriodKind.MAJOR, d.atTime(19, 30), d.atTime(21, 30)))
        )
        assertEquals(4, FishingScore.solunarBonus(sm))
    }

    @Test fun bestWindowFavoursLowLightAndMoonPeriods() {
        val d = LocalDate.of(2026, 12, 20)
        val pts = listOf(
            WindPoint(d.atTime(9, 0), 8.0, dirDeg = 0.0, rainChance = 0),
            WindPoint(d.atTime(18, 0), 9.0, dirDeg = 0.0, rainChance = 0)       // dusk, slightly windier
        )
        val sm = SunMoon(
            d, java.time.LocalTime.of(5, 42), java.time.LocalTime.of(20, 35), null, null, 0.5, "x",
            listOf(SolunarPeriod(PeriodKind.MAJOR, d.atTime(19, 0), d.atTime(21, 0)))
        )
        assertEquals(9, FishingScore.bestWindow(pts, FishingMode.BOAT)!!.start.hour)            // no sun/moon info
        assertEquals(18, FishingScore.bestWindow(pts, FishingMode.BOAT, sm)!!.start.hour)       // dusk + major period
    }

    // ---- Parsing ----

    @Test fun bomDailyDatesAreLocalDays() {
        val days = BomParser.parseDaily(bomDailyJson())
        assertEquals(7, days.size)
        assertEquals(today, days.first().date)
        assertEquals(22.0, days.first().tempMax!!, 0.001)
        assertNull(days.first().rainMaxMm)                // "max": null is fine
        assertEquals(1.0, days[1].rainMaxMm!!, 0.001)
        assertEquals(6, days.first().sunrise!!.hour)      // 19:00Z = 06:00 local
        assertEquals(20, days.first().sunset!!.hour)
    }

    @Test fun bomThreeHourlyConvertsToLocalTime() {
        val p = BomParser.parseThreeHourly(bomHourlyJson(listOf(today), 12.0, "SW"))
        assertEquals(8, p.size)
        assertEquals(LocalDateTime.of(2026, 12, 12, 0, 0), p.first().start)
        assertEquals(12.0, p.first().speedKn, 0.001)
        assertEquals(225.0, p.first().dirDeg!!, 0.001)
    }

    @Test fun bomThreeHourlyFallsBackToKmh() {
        val json = """{"data":[{"time":"2026-12-12T01:00:00Z","wind":{"speed_kilometre":18.52,"direction":"N"}}]}"""
        assertEquals(10.0, BomParser.parseThreeHourly(json).single().speedKn, 0.001)
    }

    @Test fun parsersTolerateGarbage() {
        assertTrue(BomParser.parseDaily("""{"data":[{"nothing":1},null,5]}""").isEmpty())
        assertTrue(BomParser.parseThreeHourly("""{"data":[{"time":"bad"}]}""").isEmpty())
        assertTrue(OpenMeteoParser.parse("{}").days.isEmpty())
    }

    @Test fun openMeteoGroupsHoursIntoThreeHourBlocks() {
        val days = OpenMeteoParser.parse(openMeteoJson()).days
        assertEquals(6, days.size)
        assertEquals(8, days.first().points.size)
        assertEquals(9.0, days.first().points.first().speedKn, 0.001)
        assertEquals(14.0, days.first().points.first().gustKn!!, 0.001)
        assertEquals("Mostly clear", days.first().summary)
        assertEquals(30, days.first().rainChance)
    }

    // ---- Combining sources ----

    @Test fun usesBomWhenAvailable() {
        val raw = RawForecast(
            bomDaily = bomDailyJson(),
            bomHourly = bomHourlyJson((0 until 5).map { today.plusDays(it.toLong()) }, 8.0, "N"),
            fetchedAtMillis = 1
        )
        val f = buildForecast(raw, today)!!
        assertEquals("BOM", f.source)
        assertEquals(5, f.days.size)
        assertTrue(f.days.all { it.windSource == "BOM" && it.points.isNotEmpty() })
    }

    @Test fun fillsMissingWindFromOpenMeteo() {
        val raw = RawForecast(
            bomDaily = bomDailyJson(),
            bomHourly = bomHourlyJson((0 until 2).map { today.plusDays(it.toLong()) }, 8.0, "N"),
            openMeteo = openMeteoJson(),
            fetchedAtMillis = 1
        )
        val f = buildForecast(raw, today)!!
        assertEquals("BOM", f.source)
        assertEquals(listOf("BOM", "BOM", "Open-Meteo", "Open-Meteo", "Open-Meteo"), f.days.map { it.windSource })
    }

    @Test fun fallsBackToOpenMeteoWhenBomIsMissing() {
        val f = buildForecast(RawForecast(bomDaily = "not json", openMeteo = openMeteoJson(), fetchedAtMillis = 1), today)!!
        assertEquals("Open-Meteo", f.source)
        assertEquals(5, f.days.size)
    }

    @Test fun nothingUsableGivesNull() {
        assertNull(buildForecast(RawForecast(bomDaily = "{}", fetchedAtMillis = 1), today))
    }

    @Test fun pastDaysAreDropped() {
        val f = buildForecast(RawForecast(bomDaily = bomDailyJson(), fetchedAtMillis = 1), today.plusDays(2))!!
        assertEquals(today.plusDays(2), f.days.first().date)
        assertEquals(5, f.days.size)
    }

    // ---- Repository ----

    private class MemoryCache : ForecastCache {
        var saved: RawForecast? = null
        override fun load() = saved
        override fun save(raw: RawForecast) { saved = raw }
    }

    @Test fun refreshFallsBackAndSaves() {
        val cache = MemoryCache()
        val urls = mutableListOf<String>()
        val repo = ForecastRepository({ url ->
            urls += url
            if (url.contains("open-meteo") && !url.contains("marine-api")) openMeteoJson() else throw java.io.IOException("blocked")
        }, cache, now = { 1000L })
        val f = repo.refresh()
        assertEquals("Open-Meteo", f.source)
        assertNotNull(cache.saved?.openMeteo)
        // BOM daily, BOM 3-hourly, the wave forecast, then the Open-Meteo fallback.
        assertEquals(4, urls.size)
    }

    @Test fun refreshSkipsOpenMeteoWhenBomHasEverything() {
        val cache = MemoryCache()
        val dates = (0 until 7).map { LocalDate.now(Place.ZONE).plusDays(it.toLong()) }
        val repo = ForecastRepository({ url ->
            when {
                url.endsWith("/daily") -> bomDailyJsonFrom(dates)
                url.endsWith("/3-hourly") -> bomHourlyJson(dates, 7.0, "NW")
                url.contains("marine-api") -> throw java.io.IOException("no waves")
                else -> throw AssertionError("should not call $url")
            }
        }, cache)
        assertEquals("BOM", repo.refresh().source)
    }

    @Test(expected = IllegalStateException::class)
    fun refreshThrowsWhenEverythingFails() {
        ForecastRepository({ throw java.io.IOException("offline") }, MemoryCache()).refresh()
    }

    private fun bomDailyJsonFrom(dates: List<LocalDate>): String {
        val items = dates.joinToString(",") { d ->
            """{"date":"${d.minusDays(1)}T13:00:00Z","temp_max":22,"temp_min":14,"rain":{"chance":10,"amount":{"min":0,"max":1}}}"""
        }
        return """{"data":[$items]}"""
    }

    // ---- Scoring ----

    private fun day(
        knots: Double, dir: Double? = 0.0, rain: Int = 5, mm: Double = 0.0, max: Double = 22.0,
        gust: Double? = null, date: LocalDate = LocalDate.of(2026, 12, 16)
    ) = DayForecast(
        date = date, tempMin = 14.0, tempMax = max,
        rainChance = rain, rainMinMm = 0.0, rainMaxMm = mm,
        points = (0 until 8).map { WindPoint(date.atTime(it * 3, 0), knots, gust, dir, rain) }
    )

    @Test fun calmDryMildDayIsExcellentForBoat() {
        val s = FishingScore.score(day(6.0), FishingMode.BOAT)
        assertTrue("score ${s.score}", s.score >= 90)
        assertEquals(Rating.EXCELLENT, s.rating)
        assertTrue(s.warnings.isEmpty())
    }

    @Test fun strongWindIsCappedForBoatButNotLand() {
        val boat = FishingScore.score(day(27.0), FishingMode.BOAT)
        val land = FishingScore.score(day(27.0), FishingMode.LAND)
        assertTrue("boat ${boat.score}", boat.score <= 20)
        assertTrue(boat.warnings.any { it.contains("small boat") })
        assertTrue("land ${land.score} should beat boat ${boat.score}", land.score > boat.score + 20)
    }

    @Test fun southerlyIsWorseThanNortherlyForBoat() {
        val north = FishingScore.score(day(14.0, dir = 0.0), FishingMode.BOAT)
        val south = FishingScore.score(day(14.0, dir = 180.0), FishingMode.BOAT)
        assertTrue(south.score < north.score)
    }

    @Test fun rainLowersScoreAndHeavyRainCaps() {
        val dry = FishingScore.score(day(6.0), FishingMode.LAND)
        val wet = FishingScore.score(day(6.0, rain = 90, mm = 20.0), FishingMode.LAND)
        assertTrue(wet.score < dry.score - 30)
        assertTrue(wet.score <= 40)
    }

    @Test fun missingWindIsCappedAndWarned() {
        val s = FishingScore.score(day(6.0).copy(points = emptyList()), FishingMode.BOAT)
        assertTrue(s.score <= 70)
        assertTrue(s.warnings.any { it.contains("No wind forecast") })
        assertNull(s.windAvgKn)
    }

    @Test fun scoreStaysInRange() {
        for (kn in listOf(0.0, 5.0, 12.0, 30.0, 60.0)) for (mode in FishingMode.values()) {
            val s = FishingScore.score(day(kn, rain = 100, mm = 50.0, max = 45.0), mode).score
            assertTrue(s in 0..100)
        }
    }

    @Test fun bestWindowPicksCalmestPeriod() {
        val pts = listOf(
            WindPoint(LocalDateTime.of(2026, 12, 16, 6, 0), 15.0, rainChance = 10),
            WindPoint(LocalDateTime.of(2026, 12, 16, 9, 0), 6.0, rainChance = 10),
            WindPoint(LocalDateTime.of(2026, 12, 16, 12, 0), 12.0, rainChance = 10)
        )
        val w = FishingScore.bestWindow(pts)!!
        assertEquals(9, w.start.hour)
        assertEquals("9am - 12pm", Format.window(w))
    }

    @Test fun bestDayIsTheCalmOne() {
        val days = listOf(day(22.0), day(8.0, date = LocalDate.of(2026, 12, 17)), day(16.0))
        val scores = days.map { FishingScore.score(it, FishingMode.BOAT).score }
        assertEquals(1, scores.indexOf(scores.max()))
    }

    @Test fun formatting() {
        assertEquals("12am", Format.hour(java.time.LocalTime.MIDNIGHT))
        assertEquals("12pm", Format.hour(java.time.LocalTime.NOON))
        assertEquals("Today", Format.dayLabel(today, today))
        assertEquals("Sunday", Format.dayLabel(LocalDate.of(2026, 12, 13), today.minusDays(3)))
        assertEquals("10% · 0-1 mm", Format.rain(10, 0.0, 1.0))
        assertEquals("10%", Format.rain(10, 0.0, 0.0))
    }

    // ---- Port Albert wind direction ----

    @Test fun exposureFollowsTheMap() {
        assertEquals(0.0, PortAlbertWind.exposure(0.0), 0.001)        // N sheltered
        assertEquals(1.0, PortAlbertWind.exposure(180.0), 0.001)      // S exposed
        assertEquals(1.0, PortAlbertWind.exposure(202.5), 0.001)      // SSW exposed
        assertTrue(PortAlbertWind.exposure(315.0) < 0.2)              // NW mostly sheltered
        assertEquals(0.025, PortAlbertWind.exposure(11.25), 0.001)    // halfway N-NNE
        assertEquals(0.5, PortAlbertWind.exposure(null), 0.001)
        assertTrue(PortAlbertWind.exposure(359.0) < 0.06)             // wraps round past north
    }

    @Test fun sameWindScoresBetterFromTheNorthThanTheSouth() {
        val north = FishingScore.score(day(14.0, dir = 0.0), FishingMode.BOAT)
        val nw = FishingScore.score(day(14.0, dir = 315.0), FishingMode.BOAT)
        val south = FishingScore.score(day(14.0, dir = 180.0), FishingMode.BOAT)
        assertTrue("north ${north.score} south ${south.score}", north.score >= south.score + 15)
        assertTrue(nw.score > south.score)
        assertTrue(north.reasons.any { it.contains("sheltered") })
        assertTrue(south.reasons.any { it.contains("channel") })
    }

    @Test fun landFishingCaresLessAboutDirection() {
        val boatGap = FishingScore.score(day(14.0, dir = 0.0), FishingMode.BOAT).score -
            FishingScore.score(day(14.0, dir = 180.0), FishingMode.BOAT).score
        val landGap = FishingScore.score(day(14.0, dir = 0.0), FishingMode.LAND).score -
            FishingScore.score(day(14.0, dir = 180.0), FishingMode.LAND).score
        assertTrue("boat $boatGap land $landGap", boatGap > landGap)
    }

    @Test fun freshSouthWestCapsBoatAndWarnsAboutTheBar() {
        val s = FishingScore.score(day(16.0, dir = 225.0), FishingMode.BOAT)
        assertTrue(s.score <= 55)
        assertTrue(s.warnings.any { it.contains("bar") })
        val land = FishingScore.score(day(16.0, dir = 225.0), FishingMode.LAND)
        assertTrue(land.warnings.none { it.contains("bar") })
    }

    @Test fun lightWindDirectionDoesNotMatter() {
        val north = FishingScore.score(day(4.0, dir = 0.0), FishingMode.BOAT).score
        val south = FishingScore.score(day(4.0, dir = 180.0), FishingMode.BOAT).score
        assertTrue(north - south <= 5)
        assertTrue(FishingScore.score(day(4.0, dir = 180.0), FishingMode.BOAT).warnings.isEmpty())
    }

    @Test fun detectsASouthernlyChange() {
        val d = LocalDate.of(2026, 12, 16)
        val pts = listOf(
            WindPoint(d.atTime(6, 0), 8.0, dirDeg = 0.0),
            WindPoint(d.atTime(9, 0), 8.0, dirDeg = 337.5),
            WindPoint(d.atTime(12, 0), 10.0, dirDeg = 90.0),
            WindPoint(d.atTime(15, 0), 18.0, dirDeg = 180.0)
        )
        assertEquals(15, PortAlbertWind.changeIn(pts)!!.start.hour)
        val s = FishingScore.score(day(8.0).copy(date = d, points = pts), FishingMode.BOAT)
        assertTrue(s.warnings.any { it.contains("swings S 18 kn from about 3pm") })
        // A steady southerly is not a "change".
        assertNull(PortAlbertWind.changeIn(pts.map { it.copy(dirDeg = 180.0) }))
    }

    @Test fun bestWindowPrefersShelteredWindOverSlightlyLighterExposedWind() {
        val d = LocalDate.of(2026, 12, 16)
        val pts = listOf(
            WindPoint(d.atTime(6, 0), 10.0, dirDeg = 0.0, rainChance = 0),      // N 10 -> counts as 8
            WindPoint(d.atTime(9, 0), 9.0, dirDeg = 180.0, rainChance = 0)      // S 9  -> counts as 10.8
        )
        assertEquals(6, FishingScore.bestWindow(pts, FishingMode.BOAT)!!.start.hour)
    }
}
