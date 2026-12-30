#!/usr/bin/env python3
"""Macht aus den Daten von GeoNames (geonames.org, CC BY 4.0) die kleine Datei orte.tsv.gz.

Quelle ist das Paket geonamescache. Aufruf: python orte_packen.py Ordner/geonamescache/data orte.tsv.gz
Zeilen: L Landescode Name Endung  und danach  O Landescode Name Breite Laenge Einwohner
"""
import gzip
import json
import sys
from pathlib import Path

quelle, ziel = Path(sys.argv[1]), Path(sys.argv[2])
laender = json.loads((quelle / "countries.json").read_text(encoding="utf-8"))
orte = json.loads((quelle / "cities500.json").read_text(encoding="utf-8")).values()
zeilen = [f"L\t{c}\t{l['name']}\t{l['tld'].strip('.')}" for c, l in sorted(laender.items())]
for o in sorted(orte, key=lambda o: (o["countrycode"], -o["population"], o["name"])):
    klein = int(laender.get(o["countrycode"], {}).get("population") or 0) < 3_000_000
    if o["population"] >= (500 if klein else 5000):
        zeilen.append(f"O\t{o['countrycode']}\t{o['name']}\t{o['latitude']:.2f}\t{o['longitude']:.2f}\t{o['population']}")
ziel.write_bytes(gzip.compress("\n".join(zeilen).encode("utf-8"), 9, mtime=0))
print(len(zeilen), "Zeilen,", ziel.stat().st_size, "Bytes")
