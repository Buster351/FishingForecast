package com.example.fishingforecast

import com.example.fishingforecast.data.*
import com.example.fishingforecast.logic.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class SpotsTest {
    private val d = LocalDate.of(2026, 12, 16)

    private fun day(knots: Double, dir: Double) = DayForecast(
        date = d, tempMin = 14.0, tempMax = 22.0, rainChance = 5, rainMinMm = 0.0, rainMaxMm = 0.0,
        points = (0 until 8).map { WindPoint(d.atTime(it * 3, 0), knots, null, dir, 5) }
    )

    @Test fun spotsAreListedAndLookedUpById() {
        assertEquals(listOf("port_albert", "portland"), Spots.ALL.map { it.id })
        assertSame(Spots.PORTLAND, Spots.byId("portland"))
        assertSame(Spots.PORT_ALBERT, Spots.byId("nowhere"))
        assertSame(Spots.PORT_ALBERT, Spots.byId(null))
    }

    @Test fun portlandIsShelteredFromTheWestAndOpenToTheEast() {
        val w = Spots.PORTLAND.wind
        assertEquals(0.0, w.exposure(0.0), 0.001)          // N: off the land
        assertEquals(1.0, w.exposure(112.5), 0.001)        // ESE: straight into the bay
        assertTrue(w.exposure(270.0) < 0.3)                // W: sheltered by the capes
        assertTrue(w.exposure(225.0) < PortAlbertWind.exposure(225.0)) // SW is rough at Port Albert, not at Portland
        assertTrue(w.exposure(112.5) > PortAlbertWind.exposure(112.5))
    }

    @Test fun sameWindScoresDifferentlyAtEachSpot() {
        val sw = day(14.0, 225.0)
        val albert = FishingScore.score(sw, FishingMode.BOAT, null, Spots.PORT_ALBERT).score
        val portland = FishingScore.score(sw, FishingMode.BOAT, null, Spots.PORTLAND).score
        assertTrue("albert $albert portland $portland", portland > albert)
        val ese = day(14.0, 112.5)
        assertTrue(
            FishingScore.score(ese, FishingMode.BOAT, null, Spots.PORTLAND).score <
                FishingScore.score(ese, FishingMode.BOAT, null, Spots.PORT_ALBERT).score
        )
    }

    @Test fun roughWaterWarningIsPerSpotAndPortlandHasNoBar() {
        val eseFresh = FishingScore.score(day(16.0, 112.5), FishingMode.BOAT, null, Spots.PORTLAND)
        assertTrue(eseFresh.score <= 55)
        assertTrue(eseFresh.warnings.any { it.contains("Portland Bay") })
        assertTrue(eseFresh.warnings.none { it.contains("bar", ignoreCase = true) })
        // South-west 16 kn is the rough-bar case at Port Albert but not at Portland.
        val sw = day(16.0, 225.0)
        assertTrue(FishingScore.score(sw, FishingMode.BOAT, null, Spots.PORT_ALBERT).warnings.any { it.contains("bar") })
        assertTrue(FishingScore.score(sw, FishingMode.BOAT, null, Spots.PORTLAND).warnings.none { it.contains("rough", true) })
    }

    @Test fun barAdviceAndRisingTideReasonOnlyWhereThereIsABar() {
        val csv = """
            2026-12-15T13:00:00Z,L,0.40
            2026-12-15T19:00:00Z,H,1.00
            2026-12-16T01:00:00Z,L,0.40
            2026-12-16T07:00:00Z,H,1.00
            2026-12-16T13:00:00Z,L,0.40
            2026-12-16T19:00:00Z,H,1.00
        """.trimIndent()
        val tide = TideTable.parseCsv(csv).forDay(d)
        val portland = FishingScore.score(day(16.0, 112.5), FishingMode.BOAT, tide, Spots.PORTLAND)
        assertTrue(portland.warnings.none { it.contains("rising tide") })
        assertTrue(portland.reasons.none { it.startsWith("Rising tide") })
        val albert = FishingScore.score(day(6.0, 0.0), FishingMode.BOAT, tide, Spots.PORT_ALBERT)
        assertTrue(albert.reasons.any { it.startsWith("Rising tide") })
    }

    @Test fun forecastAddressesFollowThePlace() {
        val portland = Urls.forPoint(Spots.PORTLAND.lat, Spots.PORTLAND.lon)
        assertEquals(6, portland.geohash6.length)
        assertNotEquals(Urls.geohash6, portland.geohash6)
        assertTrue(portland.bomDaily.contains("/locations/${portland.geohash6}/"))
        assertTrue(portland.openMeteo.contains("latitude=-38.34"))
        assertTrue(portland.openMeteo.contains("longitude=141.6"))
        // The repository asks for the place's own addresses.
        val asked = mutableListOf<String>()
        val cache = object : ForecastCache {
            override fun load(): RawForecast? = null
            override fun save(raw: RawForecast) {}
        }
        runCatching { ForecastRepository({ asked += it; throw java.io.IOException("x") }, cache, urls = portland).refresh() }
        assertTrue(asked.contains(portland.bomDaily))
        assertTrue(asked.none { it == Urls.bomDaily })
    }

    @Test fun sunriseFollowsTheLocation() {
        val albert = SunMoonCalc.forDay(d, lat = Spots.PORT_ALBERT.lat, lon = Spots.PORT_ALBERT.lon).sunrise!!
        val portland = SunMoonCalc.forDay(d, lat = Spots.PORTLAND.lat, lon = Spots.PORTLAND.lon).sunrise!!
        // About 5 degrees further west is about 20 minutes later.
        val diff = java.time.Duration.between(albert, portland).toMinutes()
        assertTrue("diff $diff", diff in 15..25)
    }

    @Test fun tideTablePerSpotUsesItsOwnSizeRange() {
        assertTrue(TideTable.forSpot(Spots.PORTLAND, null).isEmpty)
        val csv = listOf("2026-12-15T13:00:00Z,L,0.40", "2026-12-15T19:00:00Z,H,1.15", "2026-12-16T01:00:00Z,L,0.40")
            .joinToString("\n")
        // A 0.75 m swing is a middling tide at Portland but only a neap at Port Albert.
        val p = TideTable.forSpot(Spots.PORTLAND, csv).forDay(d)!!
        val expected = (0.75 - Spots.PORTLAND.neapRangeM) / (Spots.PORTLAND.springRangeM - Spots.PORTLAND.neapRangeM)
        assertEquals(expected, p.sizeness, 0.001)
        assertTrue(p.sizeness > 0.4 && p.sizeness < 0.7)
        assertEquals(0.0, TideTable.forSpot(Spots.PORT_ALBERT, csv).forDay(d)!!.sizeness, 0.001)
    }

    @Test fun portlandTideFileCoversTwoYearsAndIsTidy() {
        val f = File("src/main/assets/tides_portland.csv")
        assertTrue("run the tests from the app module: ${f.absolutePath}", f.exists())
        val t = TideTable.forSpot(Spots.PORTLAND, f.readText())
        var date = LocalDate.of(2026, 1, 1)
        var days = 0
        while (date <= LocalDate.of(2027, 12, 31)) {
            val day = t.forDay(date)
            assertNotNull("tide for $date", day)
            assertTrue("$date has ${day!!.events.size} tides", day.events.size in 1..4)
            assertTrue("$date alternates", day.events.zipWithNext().all { (a, b) -> a.high != b.high })
            // After ignoring wiggles, neighbouring tides are at least 10 cm apart (no pointless rising/falling stretches).
            assertTrue("$date swings", day.events.zipWithNext().all { (a, b) -> Math.abs(a.heightM - b.heightM) >= 0.1 })
            assertTrue("$date has a curve", day.curve.size >= 2)
            days++
            date = date.plusDays(1)
        }
        assertEquals(730, days)
        // Portland's tides are small: nothing like Port Welshpool's 2.5 m.
        assertTrue(t.forDay(LocalDate.of(2026, 12, 13))!!.rangeM < 1.3)
    }
}
