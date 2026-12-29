#!/usr/bin/env python3
"""Macht aus den Laendergrenzen von Natural Earth (gemeinfrei) die Kartendateien der App.

Aufruf: python karte_packen.py ne_110m_admin_0_countries.geojson ne_50m_admin_0_countries.geojson Zielordner
"""
import json
import math
import struct
import sys
from pathlib import Path

# Gebiete mit Sendern, die in Natural Earth keine eigene Flaeche haben: Laenge, Breite, Europa
EXTRA = {"BQ": (-68.3, 12.2, 0), "CX": (105.6, -10.5, 0), "GF": (-53.1, 4.0, 0), "GI": (-5.35, 36.14, 1),
         "GP": (-61.55, 16.25, 0), "MQ": (-61.0, 14.65, 0), "YT": (45.15, -12.83, 0), "RE": (55.53, -21.1, 0),
         "UM": (-162.1, 5.9, 0), "SJ": (16.0, 78.5, 1), "TV": (179.2, -8.5, 0), "TK": (-171.8, -9.2, 0),
         "CC": (96.8, -12.2, 0), "BV": (3.4, -54.4, 0),
         "AQ": (0.0, -75.0, 0)}


def merkator(l, b):
    b = max(-85.0, min(85.0, b))
    return (l + 180) / 360, (1 - math.log(math.tan(math.pi / 4 + math.radians(b) / 2)) / math.pi) / 2


def vereinfachen(p, tol):
    """Douglas-Peucker ohne Rekursion."""
    if len(p) < 5:
        return p
    behalten, stapel = {0, len(p) - 1}, [(0, len(p) - 1)]
    while stapel:
        a, b = stapel.pop()
        (x1, y1), (x2, y2) = p[a], p[b]
        l2, weit, wo = (x2 - x1) ** 2 + (y2 - y1) ** 2, 0, 0
        for i in range(a + 1, b):
            x, y = p[i]
            t = max(0, min(1, ((x - x1) * (x2 - x1) + (y - y1) * (y2 - y1)) / l2)) if l2 else 0
            d = (x - x1 - t * (x2 - x1)) ** 2 + (y - y1 - t * (y2 - y1)) ** 2
            if d > weit:
                weit, wo = d, i
        if weit > tol * tol:
            behalten.add(wo)
            stapel += [(a, wo), (wo, b)]
    return [p[i] for i in sorted(behalten)]


def packen(quelle, ziel, tol):
    laender, punkte, da = [], 0, set()
    for f in json.load(open(quelle, encoding="utf-8"))["features"]:
        e, g = f["properties"], f["geometry"]
        if e["ISO_A2_EH"] == "AQ":
            continue
        code = e["ISO_A2_EH"] if len(e["ISO_A2_EH"]) == 2 and e["ISO_A2_EH"].isalpha() else "--"
        ringe = []
        for poly in ([g["coordinates"]] if g["type"] == "Polygon" else g["coordinates"]):
            for ring in poly:
                r = vereinfachen([merkator(*p[:2]) for p in ring], tol)
                if len(r) >= 4:
                    ringe.append(r)
                    punkte += len(r)
        da.add(code)
        laender.append((code, e["CONTINENT"] == "Europe", merkator(e["LABEL_X"], e["LABEL_Y"]), ringe))
    laender += [(c, bool(eu), merkator(l, b), []) for c, (l, b, eu) in EXTRA.items() if c not in da]
    with open(ziel, "wb") as f:
        f.write(struct.pack(">i", len(laender)))
        for code, eu, (x, y), ringe in laender:
            f.write(code.encode() + struct.pack(">Bffi", eu, x, y, len(ringe)))
            for r in ringe:
                f.write(struct.pack(">i", len(r)))
                for x, y in r:
                    f.write(struct.pack(">HH", round(x * 65535), round(y * 65535)))
    print(f"{ziel.name}: {len(laender)} Laender, {punkte} Punkte, {ziel.stat().st_size} Bytes")


if __name__ == "__main__":
    ziel = Path(sys.argv[3])
    packen(sys.argv[1], ziel / "karte_grob.bin", 0.0004)
    packen(sys.argv[2], ziel / "karte_fein.bin", 0.00003)
