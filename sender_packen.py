#!/usr/bin/env python3
"""Macht aus senderliste.json die kleine gepackte Datei fuer die App.

Aufruf:   python sender_packen.py [Ordner mit senderliste.json] [Zieldatei]
Ergebnis: senderliste.tsv.gz (ohne Angabe im selben Ordner)

Erste Zeile: WR1, Stand, Anzahl. Danach ein Sender je Zeile:
Adresse, Name, Landescode, Region, Breite, Laenge, Genres, Format, Bitrate, Stufe

Sender, die nur aus webradiodb stammen (GPL 3.0), bleiben draussen.
Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import gzip
import json
import os
import sys
from collections import Counter
from pathlib import Path

EINFACH, GUT, SEHR_GUT, VERLUSTFREI, UNBEKANNT = 1, 2, 3, 4, 0


def stufe(codec, bitrate):
    c = codec.upper()
    if c == "FLAC":
        return VERLUSTFREI
    if not 8 <= bitrate <= 640:  # fehlt oder unsinnig
        return UNBEKANNT
    sparsam = c.startswith("AAC") or c in ("HLS", "OPUS", "OGG", "TS")
    if bitrate >= (128 if sparsam else 192):
        return SEHR_GUT
    return GUT if bitrate >= (64 if sparsam else 128) else EINFACH


def feld(wert):
    return " ".join(str(wert or "").split())


def orte_laden(ordner):
    """Koordinaten und Region liegen nur in der Sammlung, je Adresse."""
    datei = ordner / "daten" / "gesammelt.json"
    orte = {}
    if datei.exists():
        with open(datei, encoding="utf-8") as f:
            for s in json.load(f)["sender"].values():
                if not s.get("ort_passt", True):  # Koordinaten gehoeren zu einem anderen Land
                    s = {}
                if s.get("breite") is not None or s.get("region"):
                    for u in s["urls"]:
                        orte[u] = s
    # Steht dieselbe Koordinate sehr oft da, ist es die Landesmitte und kein echter Ort.
    oft = Counter((s.get("breite"), s.get("laenge")) for s in {id(s): s for s in orte.values()}.values())
    for s in orte.values():
        if s.get("breite") is not None and oft[(s["breite"], s["laenge"])] >= 150:
            s["breite"] = s["laenge"] = None
    return orte


def packen(ordner, ziel):
    with open(ordner / "senderliste.json", encoding="utf-8") as f:
        daten = json.load(f)
    orte, zeilen, stufen, mit_ort = orte_laden(ordner), [], Counter(), 0
    for s in daten["sender"]:
        if s["quellen"] == ["webradiodb"]:
            continue
        ort = orte.get(s["url"], {})
        q = stufe(s["codec"], s["bitrate"])
        stufen[q] += 1
        breite, laenge = ort.get("breite"), ort.get("laenge")
        hat_ort = breite is not None and laenge is not None
        mit_ort += hat_ort
        genres = [feld(g) for g in s["genres"] if len(g) <= 30][:4]
        zeilen.append("\t".join([
            s["url"], feld(s["name"])[:160], s["landescode"], feld(ort.get("region")),
            f"{breite:.3f}" if hat_ort else "", f"{laenge:.3f}" if hat_ort else "",
            "|".join(g.replace("|", " ") for g in genres), s["codec"],
            str(s["bitrate"]) if q or s["codec"] == "FLAC" and s["bitrate"] <= 9999 else "", str(q)]))
    kopf = f"WR1\t{daten['stand']}\t{len(zeilen)}"
    roh = "\n".join([kopf, *zeilen]).encode("utf-8")
    neu = ziel.with_name(ziel.name + ".neu")
    neu.write_bytes(gzip.compress(roh, 9, mtime=0))
    os.replace(neu, ziel)
    print(f"{ziel.name}: {len(zeilen)} Sender, {mit_ort} mit Ort, {ziel.stat().st_size / 1e6:.1f} MB")
    return stufen


if __name__ == "__main__":
    ordner = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent
    packen(ordner, Path(sys.argv[2]) if len(sys.argv) > 2 else ordner / "senderliste.tsv.gz")
