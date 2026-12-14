# Port Albert Fishing (Android)

Shows the next 5 days at Port Albert, or at Portland, Victoria (switch with the chips at the top), scores each one out of 100 for fishing, and picks the best day
and the best time of day. Switch between **Boat** and **Land / jetty** scoring with the chips at the top; the
choice is remembered. Tap a day for the details (wind through the day, reasons, moon).

## Where the data comes from
1. **BOM first.** The same JSON BOM's own website and app use (`api.weather.bom.gov.au`): the daily forecast
   (temperature, rain chance and amount, sunrise/sunset) and the 3-hourly forecast (wind speed and direction).
   Port Albert is addressed by the geohash `r307f4`.
2. **Fallback: Open-Meteo (not BOM).** Used if BOM can't be reached or returns less than 3 days, and to fill in
   wind for any day BOM's 3-hourly wind doesn't reach. The app always says which source a forecast came from.
   (Open-Meteo's BOM-model feed is currently switched off because BOM paused its open data, so the standard
   Open-Meteo forecast is used.)

The last good forecast is saved on the phone, so it still shows offline. It refreshes when you open the app if
the saved copy is over 30 minutes old, or when you tap the refresh button.

**Please note:** the BOM JSON is an unofficial, undocumented feed. BOM doesn't publish it for third-party apps,
could change or block it at any time, and its data licence says it is for personal use only and not to be
passed on. That's fine for a personal app, but don't publish this app or share the data. The code tolerates
missing or changed fields and falls back to Open-Meteo, so a BOM change shouldn't crash it.

## How the score works (`logic/Scoring.kt`)
Score = weighted wind (adjusted for direction) + rain + temperature, plus up to 6 points for big tides (from the tide table, or near new/full moon when there is none) and up to 4 for moon feeding periods at dawn or dusk, then capped
when conditions are unsafe.

| | Wind | Rain | Temperature |
|---|---|---|---|
| Boat | 55% | 30% | 15% |
| Land | 35% | 40% | 25% |

- **Wind** uses daylight hours only: 60% average + 40% peak (80% of gusts counts as peak). Boat: 10 kn or less
  is full marks, 15 kn is 70, 20 kn is 35, 25 kn is 0. Land is more tolerant (12 kn full, 30 kn is 25).
- **Wind direction (`logic/PortAlbertWind.kt`):** each wind period is scaled by how exposed Port Albert is to
  that direction. Port Albert is on the north shore, so northerlies are sheltered (flat water; a boat counts
  them about 20% lighter). The entrance from Bass Strait is to the south-west and the channel runs up to the
  town, so south and south-west wind runs straight up the channel and stands up the bar (counted about 20%
  stronger). West is moderate (long run along the inlet), east a moderate chop. Land fishing uses a smaller
  version of the same effect. Direction is ignored in light wind (under 8 kn on average).
  This is a rule of thumb from the map and Gippsland Ports' notes ("strong westerly, southerly and easterly
  winds"; wind strongly affects water level and tidal stream; severe seas on the outer bar), not an official
  rating. Edit the table in that file to match your own experience.
- **Southerly change:** if the wind starts sheltered (N/NW/NE) and later turns fresh south or south-west
  (12 kn or more), the day shows a warning with the time, so you can fish before it.
- **Rough bar:** for boats, 15 kn or more from SE to SW (inside the table's exposed range) caps the day at 55
  and warns about the bar and entrance.
- **Safety caps:** boat with peak wind 25 kn or more is capped at 20, 20 kn or more at 45; land with 35 kn or
  more at 25; a day where the top of the rain range is 15 mm or more is capped at 40; no wind data caps the day at 70.
- **Sun and moon (`logic/Astro.kt`):** sunrise and sunset (BOM's own times when it supplies them), moonrise,
  moonset, moon phase and how much of it is lit are shown for every day. They are calculated on the phone, so they
  work offline, and were checked against an astronomy library for Port Albert: sun and moon rise/set within about
  3 minutes.
- **Feeding periods ("solunar"):** a *major* period is 2 hours around the moon being overhead or underfoot, a
  *minor* period is 1 hour around moonrise or moonset. If a major period overlaps dawn or dusk (the hour either
  side of sunrise or sunset) the day gets +4, a minor one +2. This is a popular rule of thumb among anglers, not
  proven science, so it is only a small nudge to the score.
- **Best time:** the calmest, driest 3-hour period in daylight, helped a little by low light and moon periods.
- Ratings: 80+ Excellent, 65+ Good, 50+ Fair, 35+ Poor, below that Avoid.

All the numbers are at the top of `Scoring.kt`; change them to suit how you fish.

## Tides (`logic/Tides.kt`, `app/src/main/assets/tides_port_welshpool.csv`)
Tide times come from BOM's tide predictions for **Port Welshpool Pier**, bundled in the app as a small CSV (one line
per high or low: UTC time, `H` or `L`, height in metres). They work offline. Gippsland Ports' tide page gives Port
Albert Pier the same times as Welshpool (Front Lead is 30 minutes earlier; change `PORT_ALBERT_OFFSET_MIN` in
`Tides.kt` if you fish there). Port Albert's tide is a little smaller than Welshpool's (2.1 m vs 2.6 m at springs),
so heights shown are Welshpool's.

What it does:
- Each day card shows the high tide times. Expand a day for two graphs on the same midnight-to-midnight scale:
  - **Tide curve** with each high and low labelled (time and Welshpool height), night shaded grey, the best time shaded
    green and a red "now" line today. The rising-tide stretches are listed under it. The curve is smoothed between
    the highs and lows with a cosine, the usual way to draw a tide from its highs and lows.
  - **Wind bars**, one per 3-hour period: height = speed, paler top = gusts, label = direction and speed. Colour is
    green / amber / orange / red at the score's wind steps (10, 15, 20 kn for a boat; 12, 20, 30 for land), after the
    same direction adjustment the score uses, so a sheltered northerly shows greener than the same speed from the south.
- **Bar warning:** in Boat mode a fresh S-SW wind warning now adds "Cross the bar on the rising tide: ...", from
  Gippsland Ports' advice that an incoming tide is always safer. Boat days also list the rising tide as a reason.
- **Best time** is helped by moving water: the 2 hours before high tide, 1 hour after it, and 1 hour either side of low.
- **Tide size** (the day's biggest high-to-low swing) replaces the moon-phase stand-in for the "bigger tides" bonus
  when tide data exists. The neap/spring range constants (`NEAP_RANGE_M`, `SPRING_RANGE_M`) are the 10th and 90th
  percentile of the daily ranges in the 2026-2027 data.
- Days with no tide data show "No tide data for this day" and score as before (moon phase), and the footer lists the
  missing dates.

**The bundled file covers 1 Jan 2026 to 31 Dec 2027** (2,821 tides), converted from BOM's yearly tables for Port
Welshpool Pier and checked against BOM's website. Days outside that range show "No tide data" and the footer says so.
To add a year when BOM publishes it (`IDO59001_<year>_VIC_TP010.pdf` on bom.gov.au/ntc/IDO59001):
1. `pip install pdfplumber`
2. `python3 tools/bom_tides_pdf.py 2026.pdf 2027.pdf 2028.pdf > app/src/main/assets/tides_port_welshpool.csv`
   (give it all the years you want, in order). The PDFs don't label highs and lows, so the script works them out from
   the heights, and it stops with an error if the times or the alternation look wrong.
3. For a week at a time instead, `tools/bom_tides_extract.py` reads a saved copy of BOM's tide web page.

BOM's conditions of use for tide predictions require its copyright acknowledgement and disclaimer to be shown with the
data, so the app prints them at the bottom of the forecast (`TideNotice` in `Tides.kt`). Keep them if you change the
footer.

Limits: these are predictions only. Wind and air pressure change the real water level at Port Albert (Gippsland
Ports says so), and the live gauge at Port Welshpool shows the difference. Check the live tide and the bar before you go.
The tide data is BOM's; see the notice above.

## Waves (`logic/Swell.kt`, `data/Parsers.kt`)

Hourly wave height, period and direction come from the Open-Meteo marine forecast (CC BY 4.0). It is a model for a
point offshore (the service moves your spot to the nearest sea grid cell), so it shows what the sea is doing out
there, not at the bar or the ramp. If the request fails the app says so and scores without waves.

Only a boat day is scored on waves, and only at spots that have limits: `swellRoughM` and `swellDangerM` in
`Spots.kt` (Port Albert 1.5 m and 2.5 m, first guesses). Above the rough limit the day is capped at 55, above the
danger limit at 25, with a gentle slide down before that. Portland has no limits, so its waves are shown, not scored.

## Places (`logic/Spots.kt`)
Port Albert and Portland are defined as spots: coordinates (for the forecast, sunrise and moon), a wind-exposure table
and its wording, the tide file and BOM station, the neap/spring tide range, whether a bar is the danger, and the
rough-water warning. Each place keeps its own saved forecast, and your choice is remembered. To add another place,
add a `Spot` to `Spots.ALL`.
- **Portland** has no bar (it is an open harbour on Portland Bay), so there is no "cross the bar on the rising tide"
  advice. Its wind table is a **first guess from the map**: sheltered from the west and south-west by Cape Nelson and
  Cape Bridgewater and from the north by the land, open to the east and south-east across the bay. Edit it to match
  your own experience of the ramp and the harbour mouth.
- **Portland tides** are bundled for 1 Jan 2026 to 31 Dec 2027 (`tides_portland.csv`, 2,546 tides from BOM's Portland
  tables, checked against a separate count of every time in the PDFs). Portland's tide is small (daily range 0.2 to
  1.2 m, against 1.0 to 2.7 m at Port Welshpool) and often only twice a day, so BOM lists many tiny "highs" and
  "lows" a centimetre or two apart. The app ignores neighbouring tides less than 10 cm apart (`minTideSwingM` in
  `Spots.kt`) so the graph and the rising-tide times mean something. Neap and spring are the 10th and 90th percentile
  of the daily range (0.45 m and 1.0 m). To extend it:
  `python3 tools/bom_tides_pdf.py 2026.pdf 2027.pdf 2028.pdf > app/src/main/assets/tides_portland.csv` using
  `IDO59001_<year>_VIC_TP011.pdf`; the script prints the neap and spring ranges to put in `Spots.kt`.

## Build
1. Open the `FishingForecast` folder in Android Studio and let Gradle sync (same toolchain as Price Compare:
   AGP 8.5.2, Kotlin 1.9.24).
2. Run on a phone or emulator (Android 8.0 or newer, needs internet).
3. APK to sideload: Build > Build Bundle(s) / APK(s) > Build APK(s).

Unit tests (parsing, source fallback, scoring, moon phase, tides, graph data): `./gradlew test`.

### Checking the build
- **Android Studio:** open this folder, let Gradle sync, run the `app` configuration. The unit tests are under
  `app/src/test` (right-click the folder, Run Tests). From a terminal: `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
- **Automatic check:** `.github/workflows/android.yml` builds the app and runs the tests on GitHub on every push. Put the
  folder in a GitHub repository (private is fine) and the Actions tab shows a green or red tick; the log has any compile
  error, and the debug APK is attached to the run.
- The logic (everything except the screens and `ForecastViewModel`) is plain Kotlin and its tests have been run; the
  Compose screens, including the tide and wind graphs, had not been compiled or seen on a device when this was written.

## Layout
- `data/` models, BOM and Open-Meteo parsers, repository (fallback + cache), network
- `logic/` scoring, tides, moon phase, text formatting (no Android code, so it's unit-tested)
- `tools/` scripts that turn BOM's tide PDFs (or a saved tide web page) into the tide CSV
- `ui/ForecastScreen.kt`, `ui/DayCharts.kt` (the tide and wind graphs), `ForecastViewModel.kt`, `MainActivity.kt`
