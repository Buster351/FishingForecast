package com.example.fishingforecast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fishingforecast.ForecastViewModel
import com.example.fishingforecast.data.DayForecast
import com.example.fishingforecast.data.Forecast
import com.example.fishingforecast.data.Place
import com.example.fishingforecast.logic.Charts
import com.example.fishingforecast.logic.DayScore
import com.example.fishingforecast.logic.FishingMode
import com.example.fishingforecast.logic.FishingScore
import com.example.fishingforecast.logic.Format
import com.example.fishingforecast.logic.SunMoon
import com.example.fishingforecast.logic.Spot
import com.example.fishingforecast.logic.Spots
import com.example.fishingforecast.logic.TideNotice
import com.example.fishingforecast.logic.TideTable
import com.example.fishingforecast.logic.Rating
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private data class ScoredDay(val day: DayForecast, val score: DayScore)

private fun ratingColor(r: Rating): Color = when (r) {
    Rating.EXCELLENT -> Color(0xFF2E7D32)
    Rating.GOOD -> Color(0xFF00897B)
    Rating.FAIR -> Color(0xFFF9A825)
    Rating.POOR -> Color(0xFFEF6C00)
    Rating.AVOID -> Color(0xFFC62828)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastScreen(vm: ForecastViewModel) {
    val forecast by vm.forecast.collectAsState()
    val spot by vm.spot.collectAsState()
    val mode by vm.mode.collectAsState()
    val loading by vm.loading.collectAsState()
    val message by vm.message.collectAsState()

    val today = remember(forecast) { LocalDate.now(Place.ZONE) }
    val tides = remember(spot) { vm.tidesFor(spot) }
    val scored = remember(forecast, mode, spot) {
        forecast?.days.orEmpty().map { ScoredDay(it, FishingScore.score(it, mode, tides.forDay(it.date), spot)) }
    }
    // maxByOrNull keeps the earliest day when two days tie.
    val best = scored.maxByOrNull { it.score.score }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(spot.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("5-day fishing forecast", style = MaterialTheme.typography.bodySmall)
                    }
                },
                actions = {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(end = 0.dp), strokeWidth = 2.dp)
                        Box(Modifier.width(16.dp))
                    } else {
                        IconButton(onClick = { vm.refresh() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh forecast")
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spots.ALL.forEach { sp ->
                        FilterChip(selected = spot.id == sp.id, onClick = { vm.setSpot(sp) }, label = { Text(sp.name) })
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FishingMode.values().forEach { m ->
                        FilterChip(selected = mode == m, onClick = { vm.setMode(m) }, label = { Text(m.label) })
                    }
                }
            }

            message?.let { text ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text(
                                "  $text",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            if (scored.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (loading) {
                            Text("Loading forecast...", style = MaterialTheme.typography.bodyLarge)
                        } else {
                            Text("No forecast yet.", style = MaterialTheme.typography.bodyLarge)
                            Button(onClick = { vm.refresh() }) { Text("Try again") }
                        }
                    }
                }
            } else {
                best?.let { item { BestDayCard(it, today) } }
                items(scored, key = { it.day.date.toString() }) { sd ->
                    DayCard(sd, today, mode, spot, isBest = sd === best && sd.score.score >= 35)
                }
                forecast?.let { item { Footer(it, tides, spot) } }
            }
        }
    }
}

@Composable
private fun ScoreBadge(score: Int, rating: Rating, size: Int = 64) {
    val color = ratingColor(rating)
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size.dp)) {
        CircularProgressIndicator(
            progress = { score / 100f },
            modifier = Modifier.size(size.dp),
            color = color,
            trackColor = color.copy(alpha = 0.18f),
            strokeWidth = (size / 9).dp
        )
        Text("$score", fontSize = (size * 0.34).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BestDayCard(sd: ScoredDay, today: LocalDate) {
    val s = sd.score
    val heading = if (s.score >= 35) "BEST DAY TO FISH" else "NO GOOD DAYS - LEAST BAD"
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                heading,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ScoreBadge(s.score, s.rating, 84)
                Column(Modifier.weight(1f)) {
                    Text(
                        Format.dayLabel(sd.day.date, today),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "${Format.dateLabel(sd.day.date)} · ${s.rating.label}",
                        style = MaterialTheme.typography.titleMedium,
                        color = ratingColor(s.rating)
                    )
                }
            }
            s.bestWindow?.let {
                Text(
                    "Best time: ${Format.window(it)} (${it.speedKn.roundToInt()} kn wind)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            s.reasons.take(3).forEach {
                Text("• $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            SunMoonLines(s.sunMoon, color = MaterialTheme.colorScheme.onPrimaryContainer)
            s.warnings.forEach { WarningLine(it) }
        }
    }
}

/** Sunrise/sunset, moon phase and rise/set, and the moon feeding periods ("solunar" times) for a day. */
@Composable
private fun SunMoonLines(sm: SunMoon, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "Sunrise ${Format.clock(sm.sunrise)} · Sunset ${Format.clock(sm.sunset)}",
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
        Text(
            "${sm.phaseName} (${Format.percent(sm.illumination)}) · rises ${Format.clock(sm.moonrise)}, sets ${Format.clock(sm.moonset)}",
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
        if (sm.periods.isNotEmpty()) {
            Text(
                "Moon feeding periods: " + sm.periods.joinToString(" · ") { Format.period(it) },
                style = MaterialTheme.typography.bodySmall,
                color = color
            )
        }
    }
}

@Composable
private fun WarningLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Default.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
        Text(
            "  $text",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun DayCard(sd: ScoredDay, today: LocalDate, mode: FishingMode, spot: Spot, isBest: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val day = sd.day
    val s = sd.score
    Card(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Format.dayLabel(day.date, today),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (isBest) {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = "Best day",
                                tint = Color(0xFFF9A825),
                                modifier = Modifier.padding(start = 6.dp).size(20.dp)
                            )
                        }
                    }
                    Text(
                        Format.dateLabel(day.date) + (if (day.summary.isNotBlank()) " · ${day.summary.trim().trimEnd('.')}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${s.score}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = ratingColor(s.rating)
                    )
                    Text(s.rating.label, style = MaterialTheme.typography.labelMedium, color = ratingColor(s.rating))
                }
            }

            LinearProgressIndicator(
                progress = { s.score / 100f },
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                color = ratingColor(s.rating),
                trackColor = ratingColor(s.rating).copy(alpha = 0.18f)
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("Wind", Format.wind(s))
                Stat("Rain", Format.rain(day.rainChance, day.rainMinMm, day.rainMaxMm))
                Stat("Temp", Format.temp(day.tempMin, day.tempMax))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("Sun", "${Format.clock(s.sunMoon.sunrise)} - ${Format.clock(s.sunMoon.sunset)}")
                Stat("Moon", "${Format.percent(s.sunMoon.illumination)} lit")
                s.tide?.let { Stat("High tide", Format.tideTimes(it.events, high = true)) }
            }

            s.warnings.forEach { WarningLine(it) }

            if (expanded) {
                val sunrise = s.sunMoon.sunrise
                val sunset = s.sunMoon.sunset
                val now = if (day.date == today) LocalTime.now(Place.ZONE) else null
                TideSection(s.tide, sunrise, sunset, s.bestWindow, now, spot.tideHeightsNote)
                SunMoonLines(s.sunMoon, color = MaterialTheme.colorScheme.onSurface)
                s.bestWindow?.let {
                    Text("Best time: ${Format.window(it)} (${it.speedKn.roundToInt()} kn wind)", fontWeight = FontWeight.Medium)
                }
                if (day.detail.isNotBlank()) {
                    Text(day.detail.trim(), style = MaterialTheme.typography.bodyMedium)
                }
                s.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }

                WindSection(Charts.windBars(day, mode, spot.wind), mode, sunrise, sunset, s.bestWindow, now, day.windSource)
                SwellSection(Charts.swellDots(day), spot.swellRoughM, spot.swellDangerM, sunrise, sunset, s.bestWindow, now)
            }

            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) "Show less" else "Show more",
                modifier = Modifier.align(Alignment.CenterHorizontally).size(20.dp),
                tint = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

private val UpdatedFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM h:mm a", Locale.ENGLISH)

@Composable
private fun Footer(forecast: Forecast, tides: TideTable, spot: Spot) {
    val updated = remember(forecast.fetchedAtMillis) {
        UpdatedFormat.format(Instant.ofEpochMilli(forecast.fetchedAtMillis).atZone(Place.ZONE))
    }
    val source = if (forecast.source == "BOM")
        "Forecast: Bureau of Meteorology (bom.gov.au)" +
            (if (forecast.days.any { it.windSource == "Open-Meteo" }) ". Wind for some days from Open-Meteo, as BOM's wind forecast doesn't reach that far." else ".")
    else
        "Forecast: Open-Meteo (not BOM), because BOM's forecast wasn't available."
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val missing = forecast.days.filter { !tides.covers(it.date) }
        if (missing.isNotEmpty()) {
            Text(
                "No tide data for ${missing.joinToString(", ") { Format.dateLabel(it.date) }}: the bundled tide table needs updating (see README).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (forecast.days.none { it.swell.isNotEmpty() }) {
            Text(
                "No wave forecast this time, so swell is not in the scores. Check the marine forecast before you go out.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            Text(
                "Waves: Open-Meteo marine forecast (open-meteo.com, CC BY 4.0), a model for a point offshore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text("Updated $updated", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Scores are a rule of thumb from wind, rain, temperature and moon, not a promise of fish. " +
                "Tides are BOM predictions for ${spot.tideStation}" +
                (if (spot.id == "port_albert") ", with Port Albert's times from Gippsland Ports. " else ". ") +
                "They don't include wind effects on water level, so check the live tide, the marine forecast and " +
                (if (spot.hasBar) "the bar" else "the swell") + " before you go out.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Start
        )
        spot.caveat?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            TideNotice.COPYRIGHT + " " + TideNotice.DISCLAIMER,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
