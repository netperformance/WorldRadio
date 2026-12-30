#!/usr/bin/env python3
"""Sammelt Radiosender aus allen offenen Projekten und fuehrt sie zusammen.

Ergebnis: daten/gesammelt.json (noch ungeprueft, Dubletten entfernt)
Das Land wird mit sender_laender.py an Belegen geprueft und berichtigt.
Danach:   python sender_pruefen.py

Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import argparse
import json
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import urlsplit

import sender_laender

ORDNER = Path(__file__).resolve().parent
DATEN = ORDNER / "daten"
KENNUNG = "WorldRadio/1.0"
GITHUB = "https://raw.githubusercontent.com"
RB_SERVER = ["de1", "de2", "fi1", "nl1", "at1"]


def laden(url, timeout=300):
    anfrage = urllib.request.Request(url, headers={"User-Agent": KENNUNG})
    with urllib.request.urlopen(anfrage, timeout=timeout) as antwort:
        return antwort.read()


def text(wert):
    """Macht aus jedem Wert einzeiligen, sauberen Text."""
    if wert is None:
        return ""
    return re.sub(r"[\x00-\x1f\x7f\s]+", " ", str(wert)).strip()


def liste(wert):
    if isinstance(wert, str):
        wert = wert.split(",")
    return [t for t in (text(w) for w in (wert or [])) if t]


def zahl(wert):
    try:
        return int(wert or 0)
    except (TypeError, ValueError):
        return 0


def ort(breite, laenge):
    """Koordinaten als Felder, unbrauchbare (leer, 0/0, ausserhalb) fallen weg."""
    try:
        b, l = round(float(breite), 4), round(float(laenge), 4)
    except (TypeError, ValueError):
        return {}
    if not (-90 <= b <= 90 and -180 <= l <= 180) or (b == 0 and l == 0):
        return {}
    return {"breite": b, "laenge": l}


def sender(name, url, **felder):
    eintrag = {"name": text(name), "url": text(url), "land": "", "landescode": "",
               "sprachen": [], "genres": [], "codec": "", "bitrate": 0,
               "homepage": "", "logo": "", "region": "", "breite": None, "laenge": None}
    eintrag.update(felder)
    return eintrag


# ---------------------------------------------------------------- Quellen

def radio_browser():
    fehler = None
    for server in RB_SERVER:
        try:
            roh = laden(f"https://{server}.api.radio-browser.info/json/stations?hidebroken=false&limit=1000000")
            daten = json.loads(roh)
            break
        except Exception as e:
            fehler = e
    else:
        raise RuntimeError(f"kein Server erreichbar ({fehler})")
    for s in daten:
        yield sender(s.get("name"), s.get("url_resolved") or s.get("url"),
                     land=text(s.get("country")), landescode=text(s.get("countrycode")).upper(),
                     sprachen=liste(s.get("language")), genres=liste(s.get("tags")),
                     codec=text(s.get("codec")).replace("UNKNOWN", ""), bitrate=zahl(s.get("bitrate")),
                     homepage=text(s.get("homepage")), logo=text(s.get("favicon")),
                     region=text(s.get("state")), **ort(s.get("geo_lat"), s.get("geo_long")))


def webradiodb():
    daten = json.loads(laden(f"{GITHUB}/jcorporation/webradiodb/HEAD/docs/db/index/webradios.min.json"))
    for s in daten.values():
        yield sender(s.get("Name"), s.get("StreamUri"), land=text(s.get("Country")),
                     sprachen=liste(s.get("Languages")), genres=liste(s.get("Genre")),
                     codec=text(s.get("Codec")), bitrate=zahl(s.get("Bitrate")),
                     homepage=text(s.get("Homepage")))


def m3u_lesen(inhalt):
    name = homepage = ""
    for zeile in inhalt.decode("utf-8-sig", "replace").splitlines():
        zeile = zeile.strip()
        if zeile.startswith("# Homepage:"):
            homepage = zeile.split(":", 1)[1].strip()
        elif zeile.startswith("#EXTINF"):
            name = zeile.split(",", 1)[1] if "," in zeile else ""
        elif zeile and not zeile.startswith("#"):
            yield sender(name, zeile, homepage=text(homepage))
            name = homepage = ""


def recommended():
    return m3u_lesen(laden(f"{GITHUB}/deroverda/recommended-radio-streams/HEAD/playlists/all-stations.m3u"))


def iprd():
    daten = json.loads(laden(f"{GITHUB}/iprd-org/iprd/HEAD/docs/site_data/metadata/catalog.json"))
    for s in daten["stations"]:
        treffer = re.match(r"streams/([a-z]{2})/", s.get("source") or "")
        for strom in s.get("streams") or []:
            yield sender(s.get("name"), strom.get("url"), land=text(s.get("country")),
                         landescode=treffer.group(1).upper() if treffer else "",
                         sprachen=liste(s.get("language")), genres=liste(s.get("genres")),
                         codec=text(strom.get("format")).replace("Unknown", ""),
                         bitrate=zahl(strom.get("bitrate")),
                         homepage=text(s.get("website")), logo=text(s.get("logo")))


def icecast():
    for s in ET.fromstring(laden("https://dir.xiph.org/yp.xml")).iter("entry"):
        yield sender(s.findtext("server_name"), s.findtext("listen_url"),
                     genres=liste((s.findtext("genre") or "").replace(" ", ",")),
                     codec=text(s.findtext("server_type")), bitrate=zahl(s.findtext("bitrate")))


def grosse_sammlung():
    return m3u_lesen(laden(f"{GITHUB}/junguler/m3u-radio-music-playlists/HEAD/---everything-checked-repo.m3u"))


# Reihenfolge = Vorrang bei Name, Land und Genre
QUELLEN = [("Radio Browser", radio_browser), ("webradiodb", webradiodb),
           ("recommended-radio-streams", recommended), ("IPRD", iprd),
           ("Icecast Directory", icecast)]


# ---------------------------------------------------------------- Zusammenfuehren

def schluessel(url):
    """Gleiche Adresse trotz http/https, Standardport oder Schraegstrich am Ende."""
    teile = urlsplit(url)
    if not teile.hostname or teile.username or teile.password:
        return None  # keine Adresse oder fremde Zugangsdaten in der Adresse
    host = teile.hostname.lower().rstrip(".")
    port = teile.port
    if port in (None, 80, 443):
        port = ""
    return f"{host}:{port}{teile.path.rstrip('/')}" + (f"?{teile.query}" if teile.query else "")


def zusammenfuehren(quellen):
    alle, zahlen = {}, {}
    for name, lesen in quellen:
        print(f"{name} ... ", end="", flush=True)
        try:
            eintraege = list(lesen())
        except Exception as e:
            print(f"FEHLER: {e}")
            zahlen[name] = None
            continue
        neu = unbrauchbar = 0
        for s in eintraege:
            try:
                key = schluessel(s["url"])
            except ValueError:
                key = None
            if not key or urlsplit(s["url"]).scheme.lower() not in ("http", "https"):
                unbrauchbar += 1
                continue
            url = s.pop("url")
            vorhanden = alle.get(key)
            if vorhanden is None:
                s["urls"], s["quellen"] = [url], [name]
                alle[key] = s
                neu += 1
                continue
            if name not in vorhanden["quellen"]:
                vorhanden["quellen"].append(name)
            if url not in vorhanden["urls"]:
                vorhanden["urls"].append(url)
            for feld, wert in s.items():
                if wert and not vorhanden[feld]:
                    vorhanden[feld] = wert
        zahlen[name] = {"gelesen": len(eintraege), "neu": neu, "unbrauchbar": unbrauchbar}
        print(f"{len(eintraege)} gelesen, {neu} neu, {unbrauchbar} ohne brauchbare Adresse")
    return alle, zahlen


def laender_angleichen(alle):
    """Ein Land soll ueberall gleich heissen, egal aus welcher Quelle."""
    name_zu_code, code_zu_name = {"united states": "US", "united kingdom": "GB", "russia": "RU"}, {}
    for s in alle.values():
        if s["land"] and s["landescode"]:
            name_zu_code.setdefault(s["land"].lower(), s["landescode"])
            code_zu_name.setdefault(s["landescode"], s["land"])
    for s in alle.values():
        code = s["landescode"] or name_zu_code.get(s["land"].lower(), "")
        s["landescode"] = code
        s["land"] = code_zu_name.get(code, s["land"])


def main():
    p = argparse.ArgumentParser(description="Radiosender aus allen Projekten sammeln")
    p.add_argument("--grosse-sammlung", action="store_true",
                   help="zusaetzlich rund 410.000 Adressen aus m3u-radio-music-playlists (keine Lizenz angegeben)")
    a = p.parse_args()
    quellen = QUELLEN + ([("m3u-radio-music-playlists", grosse_sammlung)] if a.grosse_sammlung else [])
    alle, zahlen = zusammenfuehren(quellen)
    if not zahlen.get("Radio Browser"):
        sys.exit("Radio Browser fehlt, die vorhandene Sammlung bleibt unveraendert.")
    laender_angleichen(alle)
    for s in alle.values():
        s["urls"].sort(key=lambda u: not u.lower().startswith("https"))  # verschluesselt zuerst
        s["name"] = s["name"] or urlsplit(s["urls"][0]).hostname
    # Verschwindet ein Sender aus den Quellen, bleibt er trotzdem bekannt.
    # Ueber das Ausscheiden entscheidet allein die Pruefung.
    DATEN.mkdir(exist_ok=True)
    ziel = DATEN / "gesammelt.json"
    if ziel.exists():
        with open(ziel, encoding="utf-8") as f:
            for key, s in json.load(f)["sender"].items():
                alle.setdefault(key, s)
    for s in alle.values():  # die urspruengliche Angabe zaehlt, nicht das Ergebnis vom letzten Mal
        s["landescode"] = s.pop("land_angabe", s["landescode"])
    print("Laender werden geprueft, das dauert etwa zwei Minuten ...", flush=True)
    sender_laender.zuordnen(alle)
    with open(ziel, "w", encoding="utf-8") as f:
        json.dump({"quellen": zahlen, "sender": alle}, f, ensure_ascii=False)
    print(f"\n{len(alle)} verschiedene Adressen in daten/gesammelt.json")


if __name__ == "__main__":
    main()
