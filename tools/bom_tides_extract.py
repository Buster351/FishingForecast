#!/usr/bin/env python3
"""Extract high/low tides from a saved BOM tide page (Port Welshpool Pier) into CSV.

Usage: bom_tides_extract.py saved_page.html > out.csv
Output: one line per tide: UTC ISO time, H or L, height in metres (chart datum).
"""
import re, sys

def extract(html):
    rows = []
    for m in re.finditer(
        r'<th[^>]*class="instance (high|low)-tide"[^>]*>.*?'
        r'<td data-time-utc="([^"]+)"[^>]*>.*?</td>.*?'
        r'<td class="height[^"]*">\s*([0-9.]+)\s*m',
        html, flags=re.S):
        kind = 'H' if m.group(1) == 'high' else 'L'
        rows.append((m.group(2), kind, m.group(3)))
    return sorted(set(rows))

if __name__ == '__main__':
    html = open(sys.argv[1], encoding='utf8', errors='replace').read()
    print('# utc_time,kind,height_m  (Port Welshpool Pier, BOM, metres above chart datum)')
    for t, k, h in extract(html):
        print(f'{t},{k},{h}')
