#!/usr/bin/env python3
"""Macht aus senderliste.json die kleine gepackte Datei fuer die App.

Aufruf:   python sender_packen.py [Ordner mit senderliste.json] [Zieldatei]
Ergebnis: senderliste.tsv.gz (ohne Angabe im selben Ordner)

Erste Zeile: WR1, Stand, Anzahl. Danach ein Sender je Zeile:
Adresse, Name, Landescode, Region, Breite, Laenge, Genres, Format, Bitrate, Stufe, weitere Adressen desselben Senders

Sender, die nur aus webradiodb stammen (GPL 3.0), bleiben draussen.
Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import csv
import gzip
import json
import math
import os
import sys
from collections import Counter, defaultdict
from pathlib import Path
from urllib.parse import urlsplit

from sender_doppelt import zusammenfassen
from sender_laender import ORTE, glatt

ORTE_GENRES = Path(__file__).resolve().with_name("orte_genres.csv")
MITTEN = Path(__file__).resolve().with_name("landesmitten.txt")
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
    # Steht dieselbe Koordinate sehr oft da, ist es eine Vorgabe und kein echter Ort.
    oft = Counter((s.get("breite"), s.get("laenge")) for s in {id(s): s for s in orte.values()}.values())
    for s in orte.values():
        if s.get("breite") is not None and oft[(s["breite"], s["laenge"])] >= 150:
            s["breite"] = s["laenge"] = None
    return orte


def server(adresse):
    return ".".join((urlsplit(adresse).hostname or "").split(".")[-2:])


def mitten_entfernen(zeilen):
    """Viele Sender geben als Ort nur die Mitte des Landes oder Bundesstaats an. Das ist kein Ort, dort steht kein Studio.

    Erkannt an den ueblichen Landesmitten (landesmitten.txt) und daran, dass Sender von mindestens vier
    verschiedenen Servern auf genau demselben Punkt liegen, aber keine passende Stadt in der Naehe ist."""
    if not ORTE.exists():
        return 0
    mitten = {tuple(m.split()) for m in MITTEN.read_text(encoding="utf-8").splitlines()} if MITTEN.exists() else set()
    staedte, punkte = defaultdict(list), defaultdict(list)
    with gzip.open(ORTE, "rt", encoding="utf-8") as f:
        for zeile in f:
            t = zeile.rstrip("\n").split("\t")
            if t[0] == "O":
                b, l = float(t[3]), float(t[4])
                staedte[math.floor(b), math.floor(l)].append((b, l, int(t[5])))
    for z in zeilen:
        if z[4]:
            punkte[z[4], z[5]].append(z)

    def stadt_da(b, l):
        for i in (-1, 0, 1):
            for j in (-1, 0, 1):
                for sb, sl, einwohner in staedte.get((math.floor(b) + i, math.floor(l) + j), ()):
                    km = 111 * math.hypot(sb - b, (sl - l) * math.cos(math.radians(b)))
                    if km < 1 and einwohner >= 5_000 or km < 2 and einwohner >= 20_000 or km < 5 and einwohner >= 50_000:
                        return True
        return False

    weg = 0
    for punkt, liste in punkte.items():
        if punkt in mitten or len({server(z[0]) for z in liste}) >= 4 and not stadt_da(float(punkt[0]), float(punkt[1])):
            for z in liste:
                z[4] = z[5] = ""
            weg += len(liste)
    return weg


def staedte_ergaenzen(zeilen):
    """Heisst die Region wie eine Stadt (Berlin, Hamburg), bekommt ein Sender ohne Koordinaten die Stadtmitte.

    Viele Regionen heissen nur zufaellig wie eine Stadt (California, Virginia). Darum zaehlen nur solche,
    bei denen mindestens vier Sender mit Koordinaten zu 90 % hoechstens 25 km von der Stadt entfernt sind."""
    if not ORTE.exists():
        return 0
    stadt, weiten = {}, defaultdict(list)
    with gzip.open(ORTE, "rt", encoding="utf-8") as f:
        for zeile in f:
            t = zeile.rstrip("\n").split("\t")
            if t[0] == "O":
                k = t[1], glatt(t[2])
                stadt[k] = max(stadt.get(k, (-1,)), (int(t[5]), float(t[3]), float(t[4])))
    for z in zeilen:
        ort = stadt.get((z[2], glatt(z[3])))
        if ort and z[4]:
            b, l = float(z[4]), float(z[5])
            weiten[z[2], glatt(z[3])].append(111 * math.hypot(ort[1] - b, (ort[2] - l) * math.cos(math.radians(b))))
    sicher = {k for k, w in weiten.items() if len(w) >= 4 and sum(x < 25 for x in w) >= .9 * len(w)}
    neu = 0
    for z in zeilen:
        k = z[2], glatt(z[3])
        if not z[4] and k in sicher:
            z[4], z[5] = f"{stadt[k][1]:.3f}", f"{stadt[k][2]:.3f}"
            neu += 1
    return neu


def luecken_fuellen(zeilen):
    """Traegt Ort und Genres aus orte_genres.csv ein, aber nur, wo bisher nichts steht und das Land passt.

    Die Orte stammen aus dem Namen oder der eigenen Webseite des Senders, die Koordinaten aus GeoNames.
    Die Stadt steht auch als Region da, wenn sonst keine bekannt ist."""
    if not ORTE_GENRES.exists():
        return 0, 0
    with open(ORTE_GENRES, encoding="utf-8-sig", newline="") as f:
        neu = {z["Adresse"]: z for z in csv.DictReader(f, delimiter=";")}
    orte = genres = 0
    for z in zeilen:
        adressen = [z[0], *(w.split("\x1f")[0] for w in z[10].split("\x1e") if w)] if len(z) > 10 else [z[0]]
        funde = [neu[a] for a in adressen if a in neu and neu[a]["Landescode"] == z[2]]
        ort = next((n for n in funde if n["Breite"]), None)
        if ort and not z[4]:
            z[3], z[4], z[5] = z[3] or feld(ort["Ort"]), ort["Breite"], ort["Laenge"]
            orte += 1
        genre = next((n["Genres"] for n in funde if n["Genres"]), "")
        if genre and not z[6]:
            z[6] = genre
            genres += 1
    return orte, genres


def packen(ordner, ziel):
    with open(ordner / "senderliste.json", encoding="utf-8") as f:
        daten = json.load(f)
    orte, sender, zeilen, stufen = orte_laden(ordner), [], [], Counter()
    for s in daten["sender"]:
        if s["quellen"] == ["webradiodb"]:
            continue
        ort = orte.get(s["url"], {})
        q = stufe(s["codec"], s["bitrate"])
        stufen[q] += 1
        breite, laenge = ort.get("breite"), ort.get("laenge")
        hat_ort = breite is not None and laenge is not None
        genres = [feld(g) for g in s["genres"] if len(g) <= 30][:4]
        sender.append(s)
        zeilen.append([
            s["url"], feld(s["name"])[:160], s["landescode"], feld(ort.get("region")),
            f"{breite:.3f}" if hat_ort else "", f"{laenge:.3f}" if hat_ort else "",
            "|".join(g.replace("|", " ") for g in genres), s["codec"],
            str(s["bitrate"]) if q or s["codec"] == "FLAC" and s["bitrate"] <= 9999 else "", str(q)])
    ohne = mitten_entfernen(zeilen)
    ergaenzt = staedte_ergaenzen(zeilen)
    einzeln = len(zeilen)
    zeilen, gruende = zusammenfassen(sender, zeilen)
    neue_orte, neue_genres = luecken_fuellen(zeilen)
    kopf = f"WR1\t{daten['stand']}\t{len(zeilen)}"
    roh = "\n".join([kopf, *("\t".join(z) for z in zeilen)]).encode("utf-8")
    neu = ziel.with_name(ziel.name + ".neu")
    neu.write_bytes(gzip.compress(roh, 9, mtime=0))
    os.replace(neu, ziel)
    print(f"{ziel.name}: {len(zeilen)} Sender aus {einzeln} Adressen, {sum(bool(z[4]) for z in zeilen)} mit Ort ({ergaenzt} davon nur Stadtmitte, {ohne} Landesmitten entfernt), {ziel.stat().st_size / 1e6:.1f} MB")
    print(f"Aus {ORTE_GENRES.name}: {neue_orte} Orte und {neue_genres} Genres ergaenzt")
    print("Zusammengefasst wegen:", ", ".join(f"{g} {n}" for g, n in gruende.most_common()))
    return stufen


if __name__ == "__main__":
    ordner = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent
    packen(ordner, Path(sys.argv[2]) if len(sys.argv) > 2 else ordner / "senderliste.tsv.gz")
