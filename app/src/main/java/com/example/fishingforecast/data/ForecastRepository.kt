package com.example.fishingforecast.data

import java.time.LocalDate

/** Fetches a URL and returns the body, or throws. Swappable so the logic can be tested without a network. */
fun interface HttpGet {
    fun get(url: String): String
}

/** The raw JSON as received, so a saved copy can be re-read after the app restarts or while offline. */
data class RawForecast(
    val bomDaily: String? = null,
    val bomHourly: String? = null,
    val openMeteo: String? = null,
    val fetchedAtMillis: Long = 0L,
    /** Open-Meteo marine (wave) JSON. */
    val marine: String? = null
)

interface ForecastCache {
    fun load(): RawForecast?
    fun save(raw: RawForecast)
}

/** The forecast addresses for one place. */
class UrlSet(lat: Double, lon: Double) {
    /** BOM addresses a place by the first 6 characters of its geohash. */
    val geohash6: String = geohash(lat, lon, 6)

    val bomDaily = "https://api.weather.bom.gov.au/v1/locations/$geohash6/forecasts/daily"
    val bomHourly = "https://api.weather.bom.gov.au/v1/locations/$geohash6/forecasts/3-hourly"

    val openMeteo = "https://api.open-meteo.com/v1/forecast" +
        "?latitude=$lat&longitude=$lon" +
        "&hourly=precipitation_probability,wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,sunrise,sunset" +
        "&wind_speed_unit=kn&timezone=Australia%2FMelbourne&forecast_days=6"

    /** Wave forecast. The service moves the point to the nearest sea grid cell, which is offshore of the spot. */
    val marine = "https://marine-api.open-meteo.com/v1/marine" +
        "?latitude=$lat&longitude=$lon" +
        "&hourly=wave_height,wave_direction,wave_period" +
        "&timezone=Australia%2FMelbourne&forecast_days=7"
}

/** Port Albert's addresses (the default), and a way to get them for any other place. */
object Urls {
    private val portAlbert = UrlSet(Place.LAT, Place.LON)
    val geohash6: String = portAlbert.geohash6
    val bomDaily = portAlbert.bomDaily
    val bomHourly = portAlbert.bomHourly
    val openMeteo = portAlbert.openMeteo
    val marine = portAlbert.marine

    fun forPoint(lat: Double, lon: Double) = UrlSet(lat, lon)
}

const val DAYS_SHOWN = 5

/**
 * Builds the 5-day forecast from raw JSON. BOM is used when it gave at least 3 usable days; otherwise
 * Open-Meteo. If BOM has no wind for a day (its 3-hourly feed is shorter than its daily one), the wind for
 * that day is filled in from Open-Meteo and marked as such.
 */
fun buildForecast(raw: RawForecast, today: LocalDate = LocalDate.now(Place.ZONE)): Forecast? {
    val base = buildDays(raw, today) ?: return null
    val swell = raw.marine?.let { runCatching { MarineParser.parse(it) }.getOrNull() }.orEmpty()
        .groupBy { it.time.toLocalDate() }
    if (swell.isEmpty()) return base
    return base.copy(days = base.days.map { it.copy(swell = swell[it.date].orEmpty()) })
}

private fun buildDays(raw: RawForecast, today: LocalDate): Forecast? {
    val bomDays = raw.bomDaily?.let { runCatching { BomParser.parseDaily(it) }.getOrNull() }.orEmpty()
        .filter { it.date >= today }
    val bomPoints = raw.bomHourly?.let { runCatching { BomParser.parseThreeHourly(it) }.getOrNull() }.orEmpty()
        .groupBy { it.start.toLocalDate() }
    val meteoDays = raw.openMeteo?.let { runCatching { OpenMeteoParser.parse(it).days }.getOrNull() }.orEmpty()
        .filter { it.date >= today }
    val meteoByDate = meteoDays.associateBy { it.date }

    if (bomDays.size >= 3) {
        val days = bomDays.take(DAYS_SHOWN).map { day ->
            val bom = bomPoints[day.date].orEmpty()
            when {
                bom.isNotEmpty() -> day.copy(points = bom, windSource = "BOM")
                meteoByDate[day.date]?.points?.isNotEmpty() == true ->
                    day.copy(points = meteoByDate.getValue(day.date).points, windSource = "Open-Meteo")
                else -> day
            }
        }
        return Forecast(days, "BOM", raw.fetchedAtMillis)
    }
    if (meteoDays.isNotEmpty()) {
        return Forecast(meteoDays.take(DAYS_SHOWN), "Open-Meteo", raw.fetchedAtMillis)
    }
    return null
}

class ForecastRepository(
    private val http: HttpGet,
    private val cache: ForecastCache,
    private val now: () -> Long = System::currentTimeMillis,
    private val urls: UrlSet = UrlSet(Place.LAT, Place.LON)
) {
    /** The saved forecast, if there is one. Shown straight away while a fresh one loads. */
    fun cached(): Forecast? = cache.load()?.let { buildForecast(it) }

    fun cachedAgeMillis(): Long? = cache.load()?.let { now() - it.fetchedAtMillis }

    /** Downloads a fresh forecast and saves it. Throws if nothing usable could be fetched. */
    fun refresh(): Forecast {
        var raw = RawForecast(fetchedAtMillis = now())
        raw = raw.copy(bomDaily = tryGet(urls.bomDaily), bomHourly = tryGet(urls.bomHourly), marine = tryGet(urls.marine))

        var forecast = buildForecast(raw)
        // Ask Open-Meteo if BOM failed, or if some day is missing its wind.
        val needsFallback = forecast == null || forecast.source != "BOM" || forecast.days.any { it.points.isEmpty() }
        if (needsFallback) {
            raw = raw.copy(openMeteo = tryGet(urls.openMeteo))
            forecast = buildForecast(raw)
        }
        if (forecast == null) throw IllegalStateException("Could not get a forecast. Check your internet connection.")
        cache.save(raw)
        return forecast
    }

    private fun tryGet(url: String): String? = runCatching { http.get(url) }.getOrNull()
}
