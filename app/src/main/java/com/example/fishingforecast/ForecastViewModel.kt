package com.example.fishingforecast

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.fishingforecast.data.Forecast
import com.example.fishingforecast.data.ForecastRepository
import com.example.fishingforecast.data.PrefsForecastCache
import com.example.fishingforecast.data.UrlConnectionHttp
import com.example.fishingforecast.data.Urls
import com.example.fishingforecast.logic.FishingMode
import com.example.fishingforecast.logic.Spot
import com.example.fishingforecast.logic.Spots
import com.example.fishingforecast.logic.TideTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ForecastViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val repos = HashMap<String, ForecastRepository>()
    private val tideTables = HashMap<String, TideTable>()

    /** Each spot has its own saved forecast and forecast addresses. */
    private fun repoFor(spot: Spot): ForecastRepository = repos.getOrPut(spot.id) {
        ForecastRepository(
            UrlConnectionHttp(),
            PrefsForecastCache(getApplication(), spot.id),
            urls = Urls.forPoint(spot.lat, spot.lon)
        )
    }

    /** The spot's tide table from assets/, or an empty one if it has none yet (see README). */
    fun tidesFor(spot: Spot): TideTable = tideTables.getOrPut(spot.id) {
        val csv = spot.tideAsset?.let { name ->
            runCatching { getApplication<Application>().assets.open(name).bufferedReader().use { it.readText() } }.getOrNull()
        }
        TideTable.forSpot(spot, csv)
    }

    private val _spot = MutableStateFlow(Spots.byId(prefs.getString("spot", null)))
    val spot: StateFlow<Spot> = _spot

    private val _forecast = MutableStateFlow<Forecast?>(repoFor(_spot.value).cached())
    val forecast: StateFlow<Forecast?> = _forecast

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    /** A problem to show above the forecast (the saved forecast is still shown if there is one). */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val _mode = MutableStateFlow(
        runCatching { FishingMode.valueOf(prefs.getString("mode", null).orEmpty()) }.getOrDefault(FishingMode.BOAT)
    )
    val mode: StateFlow<FishingMode> = _mode

    private var job: Job? = null

    fun setMode(mode: FishingMode) {
        _mode.value = mode
        prefs.edit().putString("mode", mode.name).apply()
    }

    /** Switches place: shows that place's saved forecast straight away, then refreshes it if it is old. */
    fun setSpot(spot: Spot) {
        if (spot.id == _spot.value.id) return
        job?.cancel()
        _loading.value = false
        _message.value = null
        _spot.value = spot
        prefs.edit().putString("spot", spot.id).apply()
        _forecast.value = repoFor(spot).cached()
        refresh(force = false)
    }

    /** [force] = false only refreshes when the saved forecast is more than 30 minutes old. */
    fun refresh(force: Boolean = true) {
        if (_loading.value) return
        val spot = _spot.value
        val repo = repoFor(spot)
        val age = repo.cachedAgeMillis()
        if (!force && age != null && age < STALE_AFTER_MS && _forecast.value != null) return
        job = viewModelScope.launch {
            _loading.value = true
            _message.value = null
            try {
                val fresh = withContext(Dispatchers.IO) { repo.refresh() }
                if (_spot.value.id == spot.id) _forecast.value = fresh
            } catch (e: Exception) {
                if (_spot.value.id == spot.id) {
                    _message.value = if (_forecast.value != null) "Couldn't refresh, so this is the saved forecast."
                    else e.message ?: "Couldn't get the forecast."
                }
            }
            if (_spot.value.id == spot.id) _loading.value = false
        }
    }

    private companion object {
        const val STALE_AFTER_MS = 30 * 60 * 1000L
    }
}
