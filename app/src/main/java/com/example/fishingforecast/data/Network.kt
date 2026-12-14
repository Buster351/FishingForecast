package com.example.fishingforecast.data

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

class UrlConnectionHttp : HttpGet {
    override fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "FishingForecast/1.0 (personal use)")
            val code = conn.responseCode
            if (code != 200) throw java.io.IOException("HTTP $code from $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}

/** Keeps the last downloaded forecast in the app's private preferences. */
class PrefsForecastCache(context: Context, spotId: String = "port_albert") : ForecastCache {
    // Port Albert keeps the original file name so an update doesn't lose its saved forecast.
    private val prefs = context.getSharedPreferences(
        if (spotId == "port_albert") "forecast_cache" else "forecast_cache_$spotId",
        Context.MODE_PRIVATE
    )

    override fun load(): RawForecast? {
        val fetched = prefs.getLong("fetchedAt", 0L)
        if (fetched == 0L) return null
        return RawForecast(
            bomDaily = prefs.getString("bomDaily", null),
            bomHourly = prefs.getString("bomHourly", null),
            openMeteo = prefs.getString("openMeteo", null),
            fetchedAtMillis = fetched,
            marine = prefs.getString("marine", null)
        )
    }

    override fun save(raw: RawForecast) {
        prefs.edit()
            .putString("bomDaily", raw.bomDaily)
            .putString("bomHourly", raw.bomHourly)
            .putString("openMeteo", raw.openMeteo)
            .putString("marine", raw.marine)
            .putLong("fetchedAt", raw.fetchedAtMillis)
            .apply()
    }
}
