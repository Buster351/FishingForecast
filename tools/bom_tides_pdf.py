#!/usr/bin/env python3
"""Convert BOM's yearly tide table PDFs (IDO59001_<year>_VIC_TP010.pdf, Port Welshpool Pier) to the app's CSV.

Usage: bom_tides_pdf.py 2026.pdf 2027.pdf > tides_port_welshpool.csv     (needs: pip install pdfplumber)
Works for any BOM Victorian tide table, e.g. Portland (VIC_TP011) -> tides_portland.csv.

The PDFs list local times and heights but don't say which are highs and which are lows, so that is worked out
from the heights (a high is higher than the tides either side of it). The script checks the result: times must
run forward, neighbouring tides must be 15 minutes to 18 hours apart (Portland has long once-a-day stretches) and alternate high/low, and each day-number block must
hold the expected number of days. It stops with an error if anything looks wrong.

Output: one line per tide: UTC time, H or L, height in metres above chart datum.
"""
import re
import sys
from collections import defaultdict
from datetime import date, datetime, timedelta, timezone
from zoneinfo import ZoneInfo

import pdfplumber

MELB = ZoneInfo("Australia/Melbourne")
MONTHS = {m: i + 1 for i, m in enumerate("JANUARY FEBRUARY MARCH APRIL MAY JUNE JULY AUGUST SEPTEMBER OCTOBER NOVEMBER DECEMBER".split())}
TIME_RE = re.compile(r"^\d{4}$")
HEIGHT_RE = re.compile(r"^\d\.\d\d$")


def parse_pdf(path):
    """Returns [(local naive datetime, height)] in listed order, for the whole year."""
    pdf = pdfplumber.open(path)
    year = None
    out = []
    seen_months = set()
    for page in pdf.pages:
        words = page.extract_words(extra_attrs=["size"])
        if not any(w["text"] in MONTHS for w in words):
            continue  # the conditions-of-use page (first in the 2026 file, last in the 2027 file)
        # Where a weekday label touches a time the two come out as one word ("FR1446"): split them.
        widths = sorted(w["x1"] - w["x0"] for w in words if TIME_RE.match(w["text"]))
        tw = widths[len(widths) // 2] if widths else 17.8
        for w in words:
            m = re.fullmatch(r"[A-Z]{2}(\d{4})", w["text"])
            if m:
                w["text"], w["x0"] = m.group(1), w["x1"] - tw
        if year is None:
            for w in words:
                if w["size"] > 20 and re.fullmatch(r"20\d\d", w["text"]):
                    year = int(w["text"])
        # The x position of each "Time" column header: 8 per page = 4 months x (days 1-15, days 16-31).
        cols = sorted(round(w["x0"]) for w in words if w["text"] == "Time" and 90 < w["top"] < 110)
        if len(cols) != 8:
            raise SystemExit(f"{path}: expected 8 time columns on a page, found {len(cols)}")
        # Months are read from the headings, not from the page order (the 2027 file starts with May).
        heads = sorted((w for w in words if w["text"] in MONTHS and 80 < w["top"] < 95), key=lambda w: w["x0"])
        if len(heads) != 4:
            raise SystemExit(f"{path}: expected 4 month headings on a page, found {len(heads)}")
        month_nums = [MONTHS[w["text"]] for w in heads]
        daynums = [w for w in words if w["size"] > 15 and w["text"].isdigit() and int(w["text"]) <= 31]

        def col_of(x):
            for i, c in enumerate(cols):
                if abs(x - c) <= 3:
                    return i
            return None

        heights = [w for w in words if HEIGHT_RE.match(w["text"])]
        for ci in range(8):
            month = month_nums[ci // 2] - 1
            seen_months.add(month)
            nums = sorted((w for w in daynums if cols[ci] - 30 < w["x1"] <= cols[ci] and w["x0"] < cols[ci]),
                          key=lambda w: w["top"])
            days = [int(w["text"]) for w in nums]
            first = 1 if ci % 2 == 0 else 16
            last_in_month = (date(year + (month == 11), (month + 1) % 12 + 1, 1) - timedelta(days=1)).day
            expected = list(range(first, (15 if ci % 2 == 0 else last_in_month) + 1))
            if days != expected:
                raise SystemExit(f"{path}: month {month + 1} column {ci % 2}: days {days} != expected {expected}")
            times = [w for w in words if TIME_RE.match(w["text"]) and abs(w["x0"] - cols[ci]) <= 3]
            for t in sorted(times, key=lambda w: w["top"]):
                h = [x for x in heights if abs(x["top"] - t["top"]) < 2 and 12 < x["x0"] - t["x0"] < 40]
                if len(h) != 1:
                    raise SystemExit(f"{path}: no single height beside time {t['text']} at y={t['top']:.0f}")
                # The day is the last day number at or above this row.
                d = [n for n in nums if n["top"] <= t["top"] + 1][-1]
                hhmm = t["text"]
                out.append((date(year, month + 1, int(d["text"])), int(hhmm[:2]), int(hhmm[2:]), float(h[0]["text"])))
    if seen_months != set(range(12)):
        raise SystemExit(f"{path}: months found {sorted(m + 1 for m in seen_months)}, expected 1-12")
    return out


def to_utc(rows):
    """Local times (standard or daylight saving as in effect) to UTC. Handles the repeated hour in April."""
    res = []
    prev = None
    for d, hh, mm, h in rows:
        if hh == 24:
            hh = 0
            d = d + timedelta(days=1)
        local = datetime(d.year, d.month, d.day, hh, mm, tzinfo=MELB)
        utc = local.astimezone(timezone.utc)
        if prev is not None and utc <= prev:  # second pass through the repeated hour when clocks go back
            utc = local.replace(fold=1).astimezone(timezone.utc)
        res.append((utc, h))
        prev = utc
    return res


def label(events):
    """events: [(utc, height)] sorted. Adds H/L from the heights and checks the sequence."""
    n = len(events)
    out = []
    for i, (t, h) in enumerate(events):
        prev_h = events[i - 1][1] if i > 0 else None
        next_h = events[i + 1][1] if i < n - 1 else None
        if prev_h is None:
            high = h > next_h
        elif next_h is None:
            high = h > prev_h
        else:
            high = h > prev_h and h > next_h
            if not high and not (h < prev_h and h < next_h):
                # equal heights: fall back to alternation
                high = not out[-1][1]
        out.append((t, high, h))
    for (t0, h0, _), (t1, h1, _) in zip(out, out[1:]):
        gap = (t1 - t0).total_seconds() / 3600
        if h0 == h1 or not (0.25 <= gap <= 18.0):
            raise SystemExit(f"Suspicious sequence at {t0.isoformat()} -> {t1.isoformat()} (gap {gap:.1f} h)")
    return out


def report_ranges(labelled):
    """Prints (to stderr) the daily tide-range limits to put in Spots.kt: the 10th and 90th percentile."""
    by_day = defaultdict(float)
    for (t0, _, h0), (t1, _, h1) in zip(labelled, labelled[1:]):
        for t in (t0, t1):
            d = t.astimezone(MELB).date()
            by_day[d] = max(by_day[d], abs(h1 - h0))
    v = sorted(by_day.values())
    pick = lambda p: v[int(p * (len(v) - 1))]
    print(f"{len(labelled)} tides over {len(v)} days. Daily range: min {v[0]:.2f} m, max {v[-1]:.2f} m.", file=sys.stderr)
    print(f"Put in Spots.kt:  neapRangeM = {pick(0.10):.2f},  springRangeM = {pick(0.90):.2f}", file=sys.stderr)


def main(paths):
    rows = []
    for p in paths:
        rows += parse_pdf(p)
    events = to_utc(rows)
    if any(b[0] <= a[0] for a, b in zip(events, events[1:])):
        raise SystemExit("Times are not strictly increasing: files out of order, or a parse problem")
    labelled = label(events)
    report_ranges(labelled)
    print("# utc_time,kind,height_m  (Port Welshpool Pier, Bureau of Meteorology tide predictions, metres above chart datum)")
    for t, high, h in labelled:
        print(f"{t.strftime('%Y-%m-%dT%H:%M:%SZ')},{'H' if high else 'L'},{h:.2f}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    main(sys.argv[1:])
