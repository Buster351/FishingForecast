package com.example.fishingforecast.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fishingforecast.logic.BestWindow
import com.example.fishingforecast.logic.Charts
import com.example.fishingforecast.logic.FishingMode
import com.example.fishingforecast.logic.Format
import com.example.fishingforecast.logic.SwellDot
import com.example.fishingforecast.logic.TideDay
import com.example.fishingforecast.logic.WindBand
import com.example.fishingforecast.logic.WindBar
import java.time.LocalTime
import kotlin.math.roundToInt

// Both graphs run midnight to midnight on the same horizontal scale, so a tide and a wind period line up.
// Shaded grey = night, green = the app's best time to fish, red line = now (today only).

private val TideChartHeight = 190.dp
private val TidePadTop = 40.dp       // room above the highest point for its label
private val TidePadBottom = 44.dp    // room below the lowest point for its label
private val TideLabelWidth = 96.dp   // the label box; the text is centred in it and may run wider on large fonts
private val TideLabelHeight = 26.dp
private val TideLabelGap = 8.dp      // space between a high or low and its label
private val WindChartHeight = 130.dp
private val SwellChartHeight = 130.dp
private val SwellLabelWidth = 48.dp
private val SwellLabelHeight = 30.dp // strip along the top for the three-hourly labels
private val WindLabelHeight = 18.dp  // strip along the top for each bar's direction and speed

private fun bandColor(b: WindBand): Color = when (b) {
    WindBand.LIGHT -> Color(0xFF2E7D32)
    WindBand.FRESH -> Color(0xFFF9A825)
    WindBand.STRONG -> Color(0xFFEF6C00)
    WindBand.DANGEROUS -> Color(0xFFC62828)
}

private class ChartColors(
    val night: Color,
    val best: Color,
    val now: Color,
    val grid: Color
)

@Composable
private fun chartColors() = ChartColors(
    night = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
    best = Color(0xFF2E7D32).copy(alpha = 0.18f),
    now = MaterialTheme.colorScheme.error,
    grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
)

/** Night, best-time, quarter-day gridlines and the "now" line, drawn behind the data. */
private fun DrawScope.drawDayBands(
    sunrise: LocalTime?, sunset: LocalTime?, best: BestWindow?, c: ChartColors
) {
    val w = size.width
    val h = size.height
    sunrise?.let { drawRect(c.night, Offset(0f, 0f), Size(Charts.frac(it) * w, h)) }
    sunset?.let {
        val x = Charts.frac(it) * w
        drawRect(c.night, Offset(x, 0f), Size(w - x, h))
    }
    best?.let {
        val x0 = Charts.frac(it.start) * w
        // A window ending at midnight comes back as 00:00, which means the right-hand edge.
        val x1 = (if (it.end <= it.start) 1f else Charts.frac(it.end)) * w
        drawRect(c.best, Offset(x0, 0f), Size(x1 - x0, h))
    }
    for (q in 1..3) {
        val x = w * q / 4f
        drawLine(c.grid, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
    }
}

private fun DrawScope.drawNow(now: LocalTime?, c: ChartColors) {
    now?.let {
        val x = Charts.frac(it) * size.width
        drawLine(c.now, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
    }
}

/** 12am, 6am, 12pm, 6pm, 12am under a graph. */
@Composable
private fun HourAxis() {
    // No fixed height: the labels grow with the phone's font size instead of being cut off.
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp)) {
        listOf("12am" to 0f, "6am" to 0.25f, "12pm" to 0.5f, "6pm" to 0.75f, "12am" to 1f).forEach { (label, f) ->
            Text(
                label,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(BiasAlignment(f * 2f - 1f, 0f))
            )
        }
    }
}

@Composable
private fun Legend(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The tide curve for the day with each high and low labelled, and the rising tide listed under it. */
@Composable
fun TideSection(
    tide: TideDay?, sunrise: LocalTime?, sunset: LocalTime?, best: BestWindow?, now: LocalTime?, heightsNote: String?
) {
    if (tide == null) {
        Text(
            "No tide data for this day",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Tides", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (tide.curve.size >= 2) {
            TideChart(tide, sunrise, sunset, best, now)
            HourAxis()
        } else {
            // Not enough neighbouring tides to draw a curve: list them instead.
            tide.events.forEach { Text(Format.tide(it), style = MaterialTheme.typography.bodyMedium) }
        }
        if (tide.risingSpans.isNotEmpty()) {
            Text("Rising tide: ${Format.spans(tide.risingSpans)}", style = MaterialTheme.typography.bodyMedium)
        }
        Legend((heightsNote?.let { "$it " } ?: "") + "Grey = night, green = best time, red line = now.")
    }
}

@Composable
private fun TideChart(tide: TideDay, sunrise: LocalTime?, sunset: LocalTime?, best: BestWindow?, now: LocalTime?) {
    val c = chartColors()
    val line = MaterialTheme.colorScheme.primary
    val fill = line.copy(alpha = 0.15f)
    val labelColor = MaterialTheme.colorScheme.onSurface
    val curve = tide.curve
    val lo = curve.minOf { it.heightM }
    val hi = curve.maxOf { it.heightM }
    val span = (hi - lo).coerceAtLeast(0.5)
    // Height in dp from the top of the chart: highs near the top, lows near the bottom.
    fun yDp(h: Double): Dp = TidePadTop + (TideChartHeight - TidePadTop - TidePadBottom) * (1f - ((h - lo) / span).toFloat())

    BoxWithConstraints(Modifier.fillMaxWidth().height(TideChartHeight)) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            drawDayBands(sunrise, sunset, best, c)

            val path = Path()
            val area = Path()
            curve.forEachIndexed { i, s ->
                val x = s.minute / Charts.MINUTES_PER_DAY * size.width
                val y = yDp(s.heightM).toPx()
                if (i == 0) {
                    path.moveTo(x, y)
                    area.moveTo(x, size.height)
                    area.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    area.lineTo(x, y)
                }
            }
            area.lineTo(curve.last().minute / Charts.MINUTES_PER_DAY * size.width, size.height)
            area.close()
            drawPath(area, fill)
            drawPath(path, line, style = Stroke(width = 3.dp.toPx()))

            tide.events.forEach { e ->
                val x = Charts.frac(e.time.toLocalTime()) * size.width
                drawCircle(line, radius = 4.dp.toPx(), center = Offset(x, yDp(e.heightM).toPx()))
            }
            drawNow(now, c)
        }
        // A label by each high (above the point) and low (below it), kept inside the chart's edges.
        tide.events.forEach { e ->
            val fx = Charts.frac(e.time.toLocalTime())
            val y = yDp(e.heightM)
            val left = (w * fx - TideLabelWidth / 2).coerceIn(0.dp, (w - TideLabelWidth).coerceAtLeast(0.dp))
            // A high's label sits just above its dot, a low's just below, whatever the phone's font size.
            Box(
                modifier = Modifier
                    .offset(x = left, y = if (e.high) y - TideLabelGap - TideLabelHeight else y + TideLabelGap)
                    .size(TideLabelWidth, TideLabelHeight),
                contentAlignment = if (e.high) Alignment.BottomCenter else Alignment.TopCenter
            ) {
                Text(
                    "${Format.clock(e.time.toLocalTime())} ${Format.metres(e.heightM)}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = labelColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    // Not cut off when the text is wider than the box: it spreads out evenly on both sides.
                    modifier = Modifier.wrapContentSize(unbounded = true)
                )
            }
        }
    }
}

/** One bar per wind period: height = speed, paler top = gusts, colour = how it rates, label = direction and speed. */
@Composable
fun WindSection(
    bars: List<WindBar>,
    mode: FishingMode,
    sunrise: LocalTime?,
    sunset: LocalTime?,
    best: BestWindow?,
    now: LocalTime?,
    source: String?
) {
    if (bars.isEmpty()) {
        Text(
            "No wind forecast",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val limits = Charts.windLimits(mode)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Wind through the day", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        WindChart(bars, listOf(limits.first, limits.second, limits.third), sunrise, sunset, best, now)
        HourAxis()
        Legend(
            "Bars: wind speed in knots, paler top = gusts. Green light, amber fresh, orange strong, red dangerous " +
                "(lines at ${limits.first.roundToInt()}, ${limits.second.roundToInt()} and ${limits.third.roundToInt()} kn, " +
                "adjusted for direction). Grey = night, green shading = best time."
        )
        Legend(source?.let { "Wind from $it" } ?: "No wind forecast")
    }
}

@Composable
private fun WindChart(
    bars: List<WindBar>,
    limits: List<Double>,
    sunrise: LocalTime?,
    sunset: LocalTime?,
    best: BestWindow?,
    now: LocalTime?
) {
    val c = chartColors()
    val scale = Charts.windScaleKn(bars).toFloat()
    val labelColor = MaterialTheme.colorScheme.onSurface

    BoxWithConstraints(Modifier.fillMaxWidth().height(WindChartHeight)) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            drawDayBands(sunrise, sunset, best, c)
            val plotH = size.height - WindLabelHeight.toPx()

            limits.forEach { kn ->
                val y = size.height - plotH * (kn.toFloat() / scale)
                drawLine(c.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            val gap = 2.dp.toPx()
            bars.forEach { b ->
                val x0 = b.startFrac * size.width + gap
                val barW = ((b.endFrac - b.startFrac) * size.width - gap * 2).coerceAtLeast(1f)
                val color = bandColor(b.band)
                val speedH = plotH * (b.speedKn.toFloat() / scale).coerceIn(0f, 1f)
                drawRect(color, Offset(x0, size.height - speedH), Size(barW, speedH))
                b.gustKn?.let { g ->
                    val gustH = plotH * (g.toFloat() / scale).coerceIn(0f, 1f)
                    if (gustH > speedH) {
                        drawRect(color.copy(alpha = 0.35f), Offset(x0, size.height - gustH), Size(barW, gustH - speedH))
                    }
                }
            }
            drawNow(now, c)
        }
        bars.forEach { b ->
            Text(
                listOfNotNull(b.dir, b.speedKn.roundToInt().toString()).joinToString(" "),
                fontSize = 10.sp,
                color = labelColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .offset(x = w * b.startFrac, y = 2.dp)
                    .width(w * (b.endFrac - b.startFrac))
            )
        }
    }
}

/**
 * Wave height through the day (m) from the wave model, with a label every three hours: height, then period and
 * direction. Lines mark the spot's rough and dangerous limits when it has them.
 */
@Composable
fun SwellSection(
    dots: List<SwellDot>,
    roughM: Double?,
    dangerM: Double?,
    sunrise: LocalTime?,
    sunset: LocalTime?,
    best: BestWindow?,
    now: LocalTime?
) {
    if (dots.size < 2) return
    val limits = listOfNotNull(roughM, dangerM)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Waves offshore", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        SwellChart(dots, limits, sunrise, sunset, best, now)
        HourAxis()
        Legend(
            "Wave height in metres from a wave model at a point offshore, not at the ramp or the bar. " +
                "Labels show height, then period (seconds between waves) and where the waves come from." +
                (if (limits.isNotEmpty()) " Lines at ${limits.joinToString(" and ") { Format.metres(it) }}: rough and dangerous for a boat." else "")
        )
    }
}

@Composable
private fun SwellChart(
    dots: List<SwellDot>,
    limits: List<Double>,
    sunrise: LocalTime?,
    sunset: LocalTime?,
    best: BestWindow?,
    now: LocalTime?
) {
    val c = chartColors()
    val line = MaterialTheme.colorScheme.tertiary
    val fill = line.copy(alpha = 0.18f)
    val labelColor = MaterialTheme.colorScheme.onSurface
    val scale = Charts.swellScaleM(dots, limits).toFloat()

    BoxWithConstraints(Modifier.fillMaxWidth().height(SwellChartHeight)) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            drawDayBands(sunrise, sunset, best, c)
            val plotH = size.height - SwellLabelHeight.toPx()
            fun yOf(m: Double): Float = size.height - plotH * (m.toFloat() / scale).coerceIn(0f, 1f)

            limits.forEach { m ->
                drawLine(c.grid, Offset(0f, yOf(m)), Offset(size.width, yOf(m)), strokeWidth = 2f)
            }
            val path = Path()
            val area = Path()
            dots.forEachIndexed { i, d ->
                val x = d.frac * size.width
                val y = yOf(d.heightM)
                if (i == 0) {
                    path.moveTo(x, y)
                    area.moveTo(x, size.height)
                    area.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    area.lineTo(x, y)
                }
            }
            area.lineTo(dots.last().frac * size.width, size.height)
            area.close()
            drawPath(area, fill)
            drawPath(path, line, style = Stroke(width = 3.dp.toPx()))
            drawNow(now, c)
        }
        // A two-line label every three hours in the strip along the top.
        dots.filter { it.hour % 3 == 1 }.forEach { d ->
            val left = (w * d.frac - SwellLabelWidth / 2).coerceIn(0.dp, (w - SwellLabelWidth).coerceAtLeast(0.dp))
            Box(
                modifier = Modifier.offset(x = left, y = 0.dp).size(SwellLabelWidth, SwellLabelHeight),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    "${Format.metres(d.heightM)}\n" +
                        listOfNotNull(d.dir, d.periodS?.let { "${it.roundToInt()}s" }).joinToString(" "),
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    color = labelColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.wrapContentSize(unbounded = true)
                )
            }
        }
    }
}
