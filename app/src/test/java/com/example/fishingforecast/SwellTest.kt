package com.example.fishingforecast

import com.example.fishingforecast.data.*
import com.example.fishingforecast.logic.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SwellTest {
    /** A real Open-Meteo marine response for Port Albert (14-20 Dec 2026). */
    private val json: String = javaClass.classLoader!!.getResource("marine_port_albert.json")!!.readText()
    private val d14 = LocalDate.of(2026, 12, 14)
    private val d16 = LocalDate.of(2026, 12, 16)

    @Test fun parsesTheRealResponse() {
        val pts = MarineParser.parse(json)
        assertEquals(168, pts.size)
        assertEquals(LocalDateTime.of(2026, 12, 14, 0, 0), pts.first().time)
        assertEquals(0.40, pts.first().heightM, 1e-9)
        assertEquals(5.25, pts.first().periodS!!, 1e-9)
        assertEquals(161.0, pts.first().dirDeg!!, 1e-9)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 0), pts.last().time)
        assertEquals(0.36, pts.last().heightM, 1e-9)
    }

    @Test fun skipsHoursWithNoHeightAndSurvivesBadJson() {
        val j = """{"hourly":{"time":["2026-12-14T00:00","2026-12-14T01:00","2026-12-14T02:00"],
            "wave_height":[null,0.5,0.6],"wave_period":[null,5.0,null],"wave_direction":[null,null,200]}}"""
        val pts = MarineParser.parse(j)
        assertEquals(2, pts.size)
        assertNull(pts[0].dirDeg)
        assertEquals(5.0, pts[0].periodS!!, 1e-9)
        assertNull(pts[1].periodS)
        assertEquals(200.0, pts[1].dirDeg!!, 1e-9)
        assertTrue(MarineParser.parse("""{"hourly":{}}""").isEmpty())
        assertTrue(MarineParser.parse("""{"hourly":{"time":["2026-12-14T00:00"]}}""").isEmpty())
        assertTrue(runCatching { MarineParser.parse("not json") }.isFailure) // buildForecast catches this
    }

    private fun swellDay(date: LocalDate, heightM: Double, dir: Double = 200.0): DayForecast = DayForecast(
        date = date, tempMin = 14.0, tempMax = 22.0, rainChance = 5, rainMinMm = 0.0, rainMaxMm = 0.0,
        points = (0 until 8).map { WindPoint(date.atTime(it * 3, 0), 5.0, null, 0.0, 5) },
        swell = (0 until 24).map { SwellPoint(date.atTime(it, 0), heightM, 7.0, dir) }
    )

    @Test fun summaryUsesDaylightAndFindsThePeak() {
        val day = DayForecast(
            date = d14, sunrise = java.time.LocalTime.of(5, 50), sunset = java.time.LocalTime.of(20, 30),
            swell = MarineParser.parse(json).filter { it.time.toLocalDate() == d14 }
        )
        val s = Swell.summary(day)!!
        assertEquals(0.72, s.peakM, 1e-9)            // 14:00
        assertEquals(3.95, s.peakPeriodS!!, 1e-9)
        assertEquals("WSW", s.dir)                   // waves came from about 240 degrees
        assertTrue(s.avgM in 0.5..0.7)
        // The night hours (midnight to 5am) are not in the average.
        assertTrue(Swell.daylight(day).none { it.time.hour < 5 })
        assertNull(Swell.summary(DayForecast(date = d14)))
    }

    @Test fun buildForecastAttachesSwellByDate() {
        val today = d14
        val bom = """{"data":[{"date":"2026-12-14T00:00:00Z","temp_max":24,"temp_min":13,"rain":{"chance":10,"amount":{"min":0,"max":0}},"short_text":"Sunny"},
            {"date":"2026-12-15T00:00:00Z","temp_max":24,"temp_min":13,"rain":{"chance":10,"amount":{"min":0,"max":0}},"short_text":"Sunny"},
            {"date":"2026-12-16T00:00:00Z","temp_max":24,"temp_min":13,"rain":{"chance":10,"amount":{"min":0,"max":0}},"short_text":"Sunny"}]}"""
        val f = buildForecast(RawForecast(bomDaily = bom, marine = json, fetchedAtMillis = 1), today)!!
        assertEquals(24, f.days[0].swell.size)
        assertTrue(f.days.all { day -> day.swell.all { it.time.toLocalDate() == day.date } })
        // No wave data, or garbage: the forecast still builds, with no swell.
        assertTrue(buildForecast(RawForecast(bomDaily = bom, fetchedAtMillis = 1), today)!!.days.all { it.swell.isEmpty() })
        assertTrue(buildForecast(RawForecast(bomDaily = bom, marine = "nope", fetchedAtMillis = 1), today)!!.days.all { it.swell.isEmpty() })
    }

    @Test fun bigSwellCapsABoatDayAtPortAlbertAndIsExplained() {
        val calm = FishingScore.score(swellDay(d16, 0.5), FishingMode.BOAT, null, Spots.PORT_ALBERT)
        val rough = FishingScore.score(swellDay(d16, 2.0), FishingMode.BOAT, null, Spots.PORT_ALBERT)
        val danger = FishingScore.score(swellDay(d16, 3.0), FishingMode.BOAT, null, Spots.PORT_ALBERT)
        assertTrue("calm ${calm.score}", calm.score > 55)
        assertTrue(calm.warnings.none { it.contains("swell", ignoreCase = true) })
        assertTrue(rough.score <= 55)
        assertTrue(rough.warnings.any { it.contains("Swell up to 2.0 m") && it.contains("bar") })
        assertTrue(danger.score <= 25)
        assertTrue(danger.warnings.any { it.startsWith("Dangerous swell") })
        assertTrue(calm.reasons.any { it.startsWith("Waves offshore 0.5 m on average") && it.contains("from SSW") })
    }

    @Test fun swellEasesTheScoreBeforeItReachesTheRoughLimit() {
        val a = FishingScore.score(swellDay(d16, 0.5), FishingMode.BOAT, null, Spots.PORT_ALBERT).score
        val b = FishingScore.score(swellDay(d16, 1.2), FishingMode.BOAT, null, Spots.PORT_ALBERT).score
        assertTrue("a $a b $b", b < a)
        assertTrue(b >= a - 10)
    }

    @Test fun landFishingAndPortlandAreNotScoredOnSwell() {
        val big = swellDay(d16, 3.0)
        val none = big.copy(swell = emptyList())
        assertEquals(
            FishingScore.score(none, FishingMode.LAND, null, Spots.PORT_ALBERT).score,
            FishingScore.score(big, FishingMode.LAND, null, Spots.PORT_ALBERT).score
        )
        val portland = FishingScore.score(big, FishingMode.BOAT, null, Spots.PORTLAND)
        assertEquals(FishingScore.score(none, FishingMode.BOAT, null, Spots.PORTLAND).score, portland.score)
        assertTrue(portland.warnings.none { it.contains("swell", ignoreCase = true) })
        assertTrue(portland.reasons.any { it.startsWith("Waves offshore 3.0 m") })
        assertNull(Spots.PORTLAND.swellRoughM)
        assertNotNull(Spots.PORT_ALBERT.swellRoughM)
    }

    @Test fun noWaveDataLeavesTheScoreAlone() {
        val day = swellDay(d16, 0.5).copy(swell = emptyList())
        val s = FishingScore.score(day, FishingMode.BOAT, null, Spots.PORT_ALBERT)
        assertTrue(s.reasons.none { it.startsWith("Waves") })
    }

    @Test fun graphData() {
        val day = DayForecast(date = d14, swell = MarineParser.parse(json).filter { it.time.toLocalDate() == d14 })
        val dots = Charts.swellDots(day)
        assertEquals(24, dots.size)
        assertEquals(0f, dots.first().frac, 0f)
        assertEquals(12 / 24f, dots[12].frac, 1e-6f)
        assertEquals("WSW", dots[12].dir)
        assertEquals(2.0, Charts.swellScaleM(dots), 1e-9)                    // calm day: at least 2 m
        assertEquals(3.0, Charts.swellScaleM(dots, listOf(1.5, 2.5)), 1e-9)  // limit lines must fit
        assertTrue(Charts.swellDots(DayForecast(date = d14)).isEmpty())
    }

    @Test fun urlsAskForTheSpotsOwnWaves() {
        val u = Urls.forPoint(Spots.PORTLAND.lat, Spots.PORTLAND.lon)
        assertTrue(u.marine.startsWith("https://marine-api.open-meteo.com/v1/marine"))
        assertTrue(u.marine.contains("latitude=-38.34") && u.marine.contains("longitude=141.6"))
        assertTrue(u.marine.contains("wave_height,wave_direction,wave_period"))
        assertTrue(Urls.marine.contains("latitude=-38.7"))
    }

    @Test fun refreshSavesWavesAndSurvivesTheyFailing() {
        val saved = mutableListOf<RawForecast>()
        val cache = object : ForecastCache {
            override fun load(): RawForecast? = null
            override fun save(raw: RawForecast) { saved += raw }
        }
        val om = """{"daily":{"time":["2026-12-14"],"temperature_2m_max":[22],"temperature_2m_min":[12],"precipitation_sum":[0],
            "precipitation_probability_max":[5],"weather_code":[0]},"hourly":{"time":["2026-12-14T00:00"],"wind_speed_10m":[8]}}"""
        val ok = ForecastRepository({ url ->
            when {
                url.contains("marine-api") -> json
                url.contains("open-meteo") -> om
                else -> throw java.io.IOException("bom down")
            }
        }, cache, now = { 1L }).refresh()
        assertNotNull(saved.last().marine)
        assertNotNull(ok)
        val failing = ForecastRepository({ url ->
            if (url.contains("marine-api")) throw java.io.IOException("no") else if (url.contains("open-meteo")) om else throw java.io.IOException("bom down")
        }, cache, now = { 1L }).refresh()
        assertNull(saved.last().marine)
        assertTrue(failing.days.all { it.swell.isEmpty() })
    }
}
