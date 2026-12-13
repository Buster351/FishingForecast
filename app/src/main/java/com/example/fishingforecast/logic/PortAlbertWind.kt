package com.example.fishingforecast.logic

import com.example.fishingforecast.data.WindPoint
import com.example.fishingforecast.data.degreesToCompass

/**
 * How exposed one fishing spot is to wind from each direction, and what to say about it.
 *
 * [table] is 0.0 = sheltered to 1.0 = fully exposed, one entry per compass point N, NNE, NE ... NNW (16 values).
 * [texts] are the four sentences for sheltered, mostly sheltered, moderate and exposed wind; `{dir}` is replaced by
 * the wind direction.
 */
class WindProfile(private val table: DoubleArray, private val texts: List<String>) {
    init {
        require(table.size == 16) { "wind table needs 16 entries" }
        require(texts.size == 4) { "wind texts need 4 entries" }
    }

    /** Exposure 0..1 for wind blowing FROM [deg]; unknown direction counts as middling. */
    fun exposure(deg: Double?): Double {
        if (deg == null) return 0.5
        val pos = (((deg % 360) + 360) % 360) / 22.5
        val lo = pos.toInt() % 16
        val hi = (lo + 1) % 16
        val t = pos - pos.toInt()
        return table[lo] * (1 - t) + table[hi] * t
    }

    /**
     * Multiplier on the wind speed that is used for scoring. A boat feels a sheltered 15 kn as about 12 and an
     * exposed 15 kn as about 18. Shore fishing cares less where the wind comes from.
     */
    fun factor(deg: Double?, mode: FishingMode): Double {
        val e = exposure(deg)
        return if (mode == FishingMode.BOAT) 0.8 + 0.4 * e else 0.9 + 0.2 * e
    }

    fun describe(avgExposure: Double, dirText: String?): String? {
        val dir = dirText ?: return null
        val text = when {
            avgExposure < 0.25 -> texts[0]
            avgExposure < 0.5 -> texts[1]
            avgExposure < 0.75 -> texts[2]
            else -> texts[3]
        }
        return text.replace("{dir}", dir)
    }

    /**
     * A shift from a sheltered wind to a fresh exposed one during the day (the classic southerly change).
     * Returns the first period it happens in, if any.
     */
    fun changeIn(points: List<WindPoint>): WindPoint? {
        val sorted = points.sortedBy { it.start }
        var sawShelter = false
        for (p in sorted) {
            val e = exposure(p.dirDeg)
            if (p.dirDeg != null && e <= 0.3) sawShelter = true
            if (sawShelter && p.dirDeg != null && e >= 0.8 && p.speedKn >= 12) return p
        }
        return null
    }
}

/**
 * How exposed Port Albert is to wind from each direction.
 *
 * Why these numbers: Port Albert is on the north shore of the inlet. Land to the north shelters it from
 * northerlies (flat water). The entrance from Bass Strait is to the south-west, between Snake and Clonmel
 * Islands, and the channel runs north-east up to the town, so southerly and south-westerly wind (and the swell
 * that comes with it) is funnelled straight up the channel and stands up on the shallow outer bar. Gippsland
 * Ports says the area gets "strong westerly, southerly and easterly winds", that wind strongly changes water
 * level and tidal stream, and that the outer bar can be severe. Westerlies have a long run along the inlet, and
 * easterlies are a moderate chop over the flats.
 *
 * This is a local rule of thumb worked out from the map and those notes, not an official rating. Edit the
 * table below if your own experience says otherwise.
 *
 * 0.0 = sheltered, 1.0 = fully exposed. Index = compass point, N, NNE, NE ... NNW.
 */
object PortAlbertWind {
    /** 0.0 = sheltered, 1.0 = fully exposed. Index = compass point, N, NNE, NE ... NNW. */
    val profile = WindProfile(
        doubleArrayOf(
            0.00, // N    - off the land, flat
            0.05, // NNE
            0.10, // NE
            0.30, // ENE
            0.45, // E    - moderate chop over the flats
            0.60, // ESE
            0.80, // SE   - swell and chop toward the entrance
            0.95, // SSE
            1.00, // S    - straight in from Bass Strait
            1.00, // SSW  - up the channel, rough bar
            0.95, // SW   - up the channel, rough bar
            0.75, // WSW
            0.55, // W    - long run along the inlet
            0.30, // WNW
            0.15, // NW   - mostly off the land
            0.05  // NNW
        ),
        listOf(
            "{dir} wind: sheltered at Port Albert, flat water",
            "{dir} wind: mostly sheltered, light chop",
            "{dir} wind: moderate chop across the inlet",
            "{dir} wind: blows up the channel from Bass Strait, chop and a rough bar"
        )
    )

    fun exposure(deg: Double?): Double = profile.exposure(deg)
    fun factor(deg: Double?, mode: FishingMode): Double = profile.factor(deg, mode)
    fun describe(avgExposure: Double, dirText: String?): String? = profile.describe(avgExposure, dirText)
    fun changeIn(points: List<WindPoint>): WindPoint? = profile.changeIn(points)
    fun compass(deg: Double?): String? = deg?.let { degreesToCompass(it) }
}
