package com.example.fishingforecast.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.cos
import kotlin.math.sin

// ---- Small, forgiving JSON helpers: a missing, null or oddly typed field just gives null -------------

private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonObject.arr(key: String): JsonArray? = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
private fun JsonObject.str(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asString }.getOrNull() }
private fun JsonObject.dbl(key: String): Double? =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }?.takeIf { it.isFinite() }

private fun JsonArray.dblAt(i: Int): Double? =
    if (i >= size()) null else get(i)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }
        ?.takeIf { it.isFinite() }

private fun JsonArray.strAt(i: Int): String? =
    if (i >= size()) null else get(i)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asString }.getOrNull() }

private const val KMH_PER_KNOT = 1.852

// ---- BOM (api.weather.bom.gov.au) -------------------------------------------------------------------

/**
 * Parses the JSON that BOM's own website and app use. These are unofficial, undocumented feeds, so every
 * field is treated as optional.
 *
 *   .../forecasts/daily     -> { data: [ { date, temp_max, temp_min, rain{chance, amount{min,max}},
 *                                          short_text, extended_text, astronomical{sunrise_time, sunset_time} } ] }
 *   .../forecasts/3-hourly  -> { data: [ { time, rain{chance}, wind{speed_knot, speed_kilometre, direction} } ] }
 */
object BomParser {

    fun parseDaily(json: String): List<DayForecast> {
        val data = JsonParser.parseString(json).asJsonObject.arr("data") ?: return emptyList()
        val days = mutableListOf<DayForecast>()
        for (element in data) {
            val d = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val date = localDate(d.str("date")) ?: continue
            val rain = d.obj("rain")
            val amount = rain?.obj("amount")
            val astro = d.obj("astronomical")
            days += DayForecast(
                date = date,
                tempMin = d.dbl("temp_min"),
                tempMax = d.dbl("temp_max"),
                rainChance = rain?.dbl("chance")?.toInt(),
                rainMinMm = amount?.dbl("min"),
                rainMaxMm = amount?.dbl("max"),
                summary = d.str("short_text").orEmpty(),
                detail = d.str("extended_text").orEmpty(),
                sunrise = localTime(astro?.str("sunrise_time")),
                sunset = localTime(astro?.str("sunset_time"))
            )
        }
        return days.distinctBy { it.date }.sortedBy { it.date }
    }

    fun parseThreeHourly(json: String): List<WindPoint> {
        val data = JsonParser.parseString(json).asJsonObject.arr("data") ?: return emptyList()
        val points = mutableListOf<WindPoint>()
        for (element in data) {
            val p = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val start = localDateTime(p.str("time")) ?: continue
            val wind = p.obj("wind") ?: continue
            val speed = wind.dbl("speed_knot") ?: wind.dbl("speed_kilometre")?.div(KMH_PER_KNOT) ?: continue
            // Gusts are not in every response; use them when they are there.
            val gust = wind.dbl("gust_speed_knot") ?: wind.dbl("gust_speed_kilometre")?.div(KMH_PER_KNOT)
            points += WindPoint(
                start = start,
                speedKn = speed,
                gustKn = gust,
                dirDeg = compassToDegrees(wind.str("direction")),
                rainChance = p.obj("rain")?.dbl("chance")?.toInt()
            )
        }
        return points.sortedBy { it.start }
    }

    // BOM times are UTC ("2026-12-12T13:00:00Z"); the daily "date" is local midnight expressed in UTC.
    private fun localDateTime(text: String?): LocalDateTime? =
        text?.let { runCatching { Instant.parse(it).atZone(Place.ZONE).toLocalDateTime() }.getOrNull() }

    private fun localDate(text: String?): LocalDate? =
        localDateTime(text)?.toLocalDate()
            ?: text?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }

    private fun localTime(text: String?): LocalTime? = localDateTime(text)?.toLocalTime()
}

// ---- Open-Meteo marine (wave model; NOT BOM data) ---------------------------------------------------

/**
 * Parses https://marine-api.open-meteo.com/v1/marine with hourly wave_height (m), wave_period (s) and
 * wave_direction (degrees, from). Hours with no height (null, e.g. the model has nothing for that point) are skipped.
 * Times are local, because the request asks for the Australia/Melbourne timezone.
 */
object MarineParser {
    fun parse(json: String): List<SwellPoint> {
        val hourly = JsonParser.parseString(json).asJsonObject.obj("hourly") ?: return emptyList()
        val times = hourly.arr("time") ?: return emptyList()
        val height = hourly.arr("wave_height") ?: return emptyList()
        val period = hourly.arr("wave_period")
        val dir = hourly.arr("wave_direction")
        val out = mutableListOf<SwellPoint>()
        for (i in 0 until times.size()) {
            val t = times.strAt(i)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: continue
            val h = height.dblAt(i)?.takeIf { it >= 0.0 } ?: continue
            out += SwellPoint(t, h, period?.dblAt(i), dir?.dblAt(i))
        }
        return out.sortedBy { it.time }
    }
}

// ---- Open-Meteo (fallback; NOT BOM data) ------------------------------------------------------------

/** Result of an Open-Meteo request: day summaries plus hourly wind grouped into 3-hour blocks. */
data class OpenMeteoData(val days: List<DayForecast>)

object OpenMeteoParser {

    fun parse(json: String): OpenMeteoData {
        val root = JsonParser.parseString(json).asJsonObject
        val points = hourlyToPoints(root.obj("hourly"))
        val byDate = points.groupBy { it.start.toLocalDate() }

        val daily = root.obj("daily")
        val times = daily?.arr("time") ?: return OpenMeteoData(emptyList())
        val days = mutableListOf<DayForecast>()
        for (i in 0 until times.size()) {
            val date = times.strAt(i)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
            val rainMm = daily.arr("precipitation_sum")?.dblAt(i)
            days += DayForecast(
                date = date,
                tempMin = daily.arr("temperature_2m_min")?.dblAt(i),
                tempMax = daily.arr("temperature_2m_max")?.dblAt(i),
                rainChance = daily.arr("precipitation_probability_max")?.dblAt(i)?.toInt(),
                rainMinMm = rainMm?.let { 0.0 },
                rainMaxMm = rainMm,
                summary = weatherText(daily.arr("weather_code")?.dblAt(i)?.toInt()),
                sunrise = daily.arr("sunrise")?.strAt(i)?.let { runCatching { LocalDateTime.parse(it).toLocalTime() }.getOrNull() },
                sunset = daily.arr("sunset")?.strAt(i)?.let { runCatching { LocalDateTime.parse(it).toLocalTime() }.getOrNull() },
                points = byDate[date].orEmpty(),
                windSource = if (byDate[date].isNullOrEmpty()) null else "Open-Meteo"
            )
        }
        return OpenMeteoData(days.sortedBy { it.date })
    }

    private fun hourlyToPoints(hourly: JsonObject?): List<WindPoint> {
        val times = hourly?.arr("time") ?: return emptyList()
        val speed = hourly.arr("wind_speed_10m")
        val gust = hourly.arr("wind_gusts_10m")
        val dir = hourly.arr("wind_direction_10m")
        val rain = hourly.arr("precipitation_probability")

        class Hour(val t: LocalDateTime, val speed: Double, val gust: Double?, val dir: Double?, val rain: Double?)

        val hours = mutableListOf<Hour>()
        for (i in 0 until times.size()) {
            val t = times.strAt(i)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: continue
            val s = speed?.dblAt(i) ?: continue
            hours += Hour(t, s, gust?.dblAt(i), dir?.dblAt(i), rain?.dblAt(i))
        }
        // Group into 3-hour blocks starting at local 00, 03, 06 ... to match BOM's periods.
        return hours.groupBy { it.t.toLocalDate() to it.t.hour / 3 }.map { (key, group) ->
            val start = key.first.atTime(key.second * 3, 0)
            val withDir = group.filter { it.dir != null && it.speed > 0 }
            val dirDeg = if (withDir.isEmpty()) null else {
                val x = withDir.sumOf { it.speed * sin(Math.toRadians(it.dir!!)) }
                val y = withDir.sumOf { it.speed * cos(Math.toRadians(it.dir!!)) }
                (Math.toDegrees(Math.atan2(x, y)) + 360) % 360
            }
            WindPoint(
                start = start,
                speedKn = group.map { it.speed }.average(),
                gustKn = group.mapNotNull { it.gust }.maxOrNull(),
                dirDeg = dirDeg,
                rainChance = group.mapNotNull { it.rain }.maxOrNull()?.toInt(),
                hours = 3
            )
        }.sortedBy { it.start }
    }

    /** WMO weather codes, as used by Open-Meteo. */
    private fun weatherText(code: Int?): String = when (code) {
        null -> ""
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 80..82 -> "Showers"
        95, 96, 99 -> "Thunderstorms"
        else -> ""
    }
}
