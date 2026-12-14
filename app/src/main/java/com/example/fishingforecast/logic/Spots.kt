package com.example.fishingforecast.logic

import com.example.fishingforecast.data.Place

/**
 * A place you can fish: where it is (for the forecast, sunrise and moon), how wind affects it, and which tide
 * table to use. Add a spot here and it appears in the app.
 */
class Spot(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val wind: WindProfile,
    /** File in assets/ with the tide table (see README), or null for none. A missing file just means "no tide data". */
    val tideAsset: String?,
    /** The BOM station the tide table is for, shown in the footer. */
    val tideStation: String,
    /** Minutes later (+) or earlier (-) than the BOM station that high and low water reach this spot. */
    val tideOffsetMin: Long = 0L,
    /** Daily tide range that counts as a small (neap) and a big (spring) tide here. */
    val neapRangeM: Double,
    val springRangeM: Double,
    /** Ignore highs and lows closer than this in height (m): flat tides list tiny wiggles that mean nothing. */
    val minTideSwingM: Double = 0.0,
    /** True where a river or inlet bar is the danger (Port Albert), false for an open harbour or beach. */
    val hasBar: Boolean,
    /** Shown on a boat day when fresh wind from an exposed direction makes the water rough. */
    val roughWaterWarning: String,
    /** One line about what the tide heights mean here, or null. */
    val tideHeightsNote: String? = null,
    /**
     * Wave height (m, the day's biggest in daylight) at which a boat day is capped as rough, and as dangerous.
     * Null means the wave figures are shown but not scored, because the wave point is not representative of the spot.
     */
    val swellRoughM: Double? = null,
    val swellDangerM: Double? = null,
    /** A caveat shown at the bottom of the forecast, e.g. numbers that are only a first guess. */
    val caveat: String? = null
)

object Spots {
    val PORT_ALBERT = Spot(
        id = "port_albert",
        name = "Port Albert",
        lat = Place.LAT,
        lon = Place.LON,
        wind = PortAlbertWind.profile,
        tideAsset = "tides_port_welshpool.csv",
        tideStation = "Port Welshpool Pier",
        tideOffsetMin = TideRules.PORT_ALBERT_OFFSET_MIN,
        neapRangeM = TideRules.NEAP_RANGE_M,
        springRangeM = TideRules.SPRING_RANGE_M,
        hasBar = true,
        swellRoughM = 1.5,   // a first guess, not an official rating: set it from your own experience of the bar
        swellDangerM = 2.5,
        roughWaterWarning = "Fresh south to south-west wind: rough bar and entrance, check the tide and swell",
        tideHeightsNote = "Heights are Port Welshpool's; Port Albert's tide is a little smaller."
    )

    /**
     * Portland, on the north shore of Portland Bay. Cape Nelson and Cape Bridgewater shelter it from the south-west
     * and west, the town is behind it to the north, and the bay opens to the east and south-east, so that is where
     * the chop and swell come from. This is a first guess from the map, not an official rating: edit the table to
     * match your own experience of the ramp and the harbour mouth.
     */
    val PORTLAND = Spot(
        id = "portland",
        name = "Portland",
        lat = -38.34,
        lon = 141.60,
        wind = WindProfile(
            doubleArrayOf(
                0.00, // N    - off the land
                0.10, // NNE
                0.35, // NE   - across the bay
                0.60, // ENE
                0.85, // E    - up the bay
                1.00, // ESE
                1.00, // SE   - straight in from the open bay
                0.95, // SSE
                0.85, // S
                0.60, // SSW  - swell wraps round Cape Nelson
                0.35, // SW   - sheltered by Cape Nelson, but chop in the bay
                0.25, // WSW
                0.20, // W
                0.10, // WNW
                0.05, // NW   - off the land
                0.00  // NNW
            ),
            listOf(
                "{dir} wind: off the land, sheltered at Portland",
                "{dir} wind: mostly sheltered, light chop",
                "{dir} wind: moderate chop across Portland Bay",
                "{dir} wind: blows straight into Portland Bay, chop at the ramp and harbour mouth"
            )
        ),
        tideAsset = "tides_portland.csv",
        tideStation = "Portland",
        neapRangeM = 0.45,   // 10th and 90th percentile of Portland's daily range in BOM's 2026-2027 tables
        springRangeM = 1.0,
        minTideSwingM = 0.10,
        hasBar = false,
        roughWaterWarning = "Fresh east to south-east wind: rough in Portland Bay and at the harbour mouth, check the swell",
        caveat = "Portland's wind exposure is a first guess from the map, not an official rating. " +
            "Waves are shown for the open sea off Portland and are not scored: the harbour is much more sheltered."
    )

    val ALL: List<Spot> = listOf(PORT_ALBERT, PORTLAND)

    fun byId(id: String?): Spot = ALL.firstOrNull { it.id == id } ?: PORT_ALBERT
}
