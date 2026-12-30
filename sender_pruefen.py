#!/usr/bin/env python3
"""Prueft die gesammelten Sender und fuehrt drei Listen. Einmal taeglich starten.

  aktiv             senderliste.json, senderliste.m3u, senderliste.csv
  nicht erreichbar  nicht_erreichbar.csv
  deaktiviert       deaktiviert.csv

Regeln
  * Ein Sender ist aktiv, wenn er wirklich Tondaten liefert.
  * Jeden Tag wird ein Siebtel der aktiven Sender geprueft, die aeltesten zuerst.
  * Bei einem Ausfall wechselt der Sender zu "nicht erreichbar". Dort wird er an
    10 verschiedenen Tagen getestet, verteilt auf rund 6 Wochen.
  * Laeuft er wieder, wird er sofort aktiv und der Zaehler beginnt bei null.
  * Nach 10 Ausfalltagen wird er deaktiviert und nur noch alle 30 Tage getestet.
  * Ein Ausfall zaehlt nur, wenn der eigene Internetanschluss in Ordnung war.

Der Stand liegt in daten/pruefstand.jsonl. Nach einem Abbruch (Strg+C) macht
der naechste Start dort weiter. Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import argparse
import asyncio
import atexit
import csv
import ipaddress
import json
import math
import os
import queue
import random
import shutil
import socket
import ssl
import sys
import threading
import time
import warnings
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import quote, urljoin, urlsplit

ORDNER = Path(__file__).resolve().parent
DATEN = ORDNER / "daten"
STAND = DATEN / "pruefstand.jsonl"
KENNUNG = "WorldRadio/1.0"
AUSFALLTAGE = 10       # nach so vielen Ausfalltagen wird ein Sender deaktiviert
ABSTAENDE = [1, 1, 2, 3, 4, 6, 7, 8, 9]  # Tage bis zum naechsten Test, zusammen 41
DEAKTIVIERT_ALLE = 30  # deaktivierte Sender alle 30 Tage testen
AKTIV_ALLE = 7         # aktive Sender einmal pro Woche testen
MINDESTENS = 4096      # so viele Tonbytes muessen ankommen
GENUG = 12000          # danach wird die Verbindung beendet
PAUSE = 30             # Sekunden Pause, wenn der Internetanschluss ueberlastet war
KLEINE_DATEI = 10_000_000  # feste Laenge darunter: Ansage oder Datei, kein Livesender


class Defekt(Exception):
    def __init__(self, grund, nochmal=False):
        super().__init__(grund)
        self.grund, self.nochmal = grund, nochmal


# ---------------------------------------------------------------- Anzeige

class Ausgabe:
    """Zeigt alles im Fenster und schreibt es auf Wunsch zusaetzlich in ein Protokoll.

    Das Fenster wird aus einem eigenen Faden beschrieben: Markiert jemand dort Text,
    haelt Windows die Ausgabe an, und die Pruefung wuerde sonst mit stehen bleiben.
    """
    encoding = "utf-8"

    def __init__(self, fenster, protokoll=None):
        self.fenster = fenster
        self.live = fenster.isatty()  # nur ein echtes Fenster bekommt die laufende Zeile
        self.datei = open(protokoll, "a", encoding="utf-8", buffering=1) if protokoll else None
        self.post = queue.Queue()
        self.faden = threading.Thread(target=self._zeigen, daemon=True)
        self.faden.start()
        atexit.register(self.schliessen)

    def _zeigen(self):
        belegt = 0  # Laenge der laufenden Zeile, die noch im Fenster steht
        while (eintrag := self.post.get()) is not None:
            art, text = eintrag
            try:
                if art == "zeile":
                    text = text[:max(10, shutil.get_terminal_size().columns - 1)]
                    self.fenster.write("\r" + text.ljust(belegt))
                    belegt = len(text)
                else:
                    if belegt:
                        self.fenster.write("\r" + " " * belegt + "\r")
                        belegt = 0
                    self.fenster.write(text)
                self.fenster.flush()
            except (OSError, ValueError):
                pass  # Fenster nicht mehr da, das Protokoll laeuft weiter

    def write(self, text):
        if self.datei:
            self.datei.write(text)
        self.post.put(("text", text))
        return len(text)

    def flush(self):
        pass

    def isatty(self):
        return self.live

    def zwischenstand(self, text):
        """Zeile fuer das Protokoll. Im Fenster steht dafuer die laufende Zeile."""
        if self.live:
            if self.datei:
                self.datei.write(text + "\n")
        else:
            self.write(text + "\n")

    def zeile(self, text):
        """Laufende Zeile im Fenster, wird immer wieder ueberschrieben."""
        if self.live:
            self.post.put(("zeile", text))

    def schliessen(self):
        self.post.put(None)
        self.faden.join(5)


def dauer(sekunden):
    minuten = math.ceil(sekunden / 60)
    return f"{minuten} Min." if minuten < 60 else f"{minuten // 60} Std. {minuten % 60} Min."


def fortschritt(versuch, fertig, gesamt, gut, vergangen, pause):
    teil = fertig / gesamt if gesamt else 1
    voll = int(teil * 20)
    text = (f"  Durchgang {versuch} [{'#' * voll}{'.' * (20 - voll)}] {int(teil * 100):3d} %  "
            f"{fertig}/{gesamt}, {gut} ok")
    if pause:
        return text + ", Pause (Internet gestoert)"
    if fertig and vergangen > 30:  # vorher ist die Schaetzung zu ungenau
        text += f", noch ca. {dauer(vergangen / fertig * (gesamt - fertig))}"
    return text


# ---------------------------------------------------------------- Tondaten erkennen

MP3_RATEN = {
    (3, 3): [0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448],
    (3, 2): [0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384],
    (3, 1): [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
    (2, 3): [0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256],
    (2, 1): [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160],
}
MP3_HZ = {3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000]}


def mpeg_rahmen(d, i):
    """Liefert (Codec, Bitrate, Laenge) eines MP3- oder AAC-Rahmens an Stelle i."""
    if i + 7 > len(d) or d[i] != 0xFF:
        return None
    if d[i + 1] & 0xF6 == 0xF0:  # AAC mit ADTS
        laenge = (d[i + 3] & 3) << 11 | d[i + 4] << 3 | d[i + 5] >> 5
        return ("AAC", 0, laenge) if laenge > 7 and (d[i + 2] >> 2) & 15 < 13 else None
    if d[i + 1] & 0xE0 != 0xE0:
        return None
    version, schicht = (d[i + 1] >> 3) & 3, (d[i + 1] >> 1) & 3
    rate, hz = d[i + 2] >> 4, (d[i + 2] >> 2) & 3
    if version == 1 or schicht == 0 or rate in (0, 15) or hz == 3:
        return None
    v = 3 if version == 3 else 2
    kbps = MP3_RATEN[(v, schicht if v == 3 or schicht == 3 else 1)][rate]
    hz, luecke = MP3_HZ[version][hz], (d[i + 2] >> 1) & 1
    if schicht == 3:
        laenge = (12000 * kbps // hz + luecke) * 4
    else:
        laenge = (72000 if schicht == 1 and v == 2 else 144000) * kbps // hz + luecke
    return ("MP3" if schicht == 1 else "MP2", kbps, laenge)


def ton_erkennen(d):
    """Erkennt den Codec an den Daten selbst. None heisst: nicht erkannt."""
    if d[:4] == b"OggS":
        kopf = d[:4096]
        for marke, codec in ((b"OpusHead", "OPUS"), (b"\x7fFLAC", "FLAC"), (b"vorbis", "OGG")):
            if marke in kopf:
                return codec, 0
        return "OGG", 0
    if d[:4] == b"fLaC":
        return "FLAC", 0
    if d[:4] == b"RIFF":
        return "WAV", 0
    if d[4:8] in (b"ftyp", b"styp", b"moof", b"sidx"):
        return "MP4", 0
    if d[:4] == b"\x30\x26\xb2\x75":
        return "WMA", 0
    if len(d) > 376 and any(d[i] == d[i + 188] == d[i + 376] == 0x47 for i in range(min(188, len(d) - 376))):
        return "TS", 0
    for i in range(min(len(d), 8000)):
        if d[i] != 0xFF:
            continue
        r = mpeg_rahmen(d, i)
        if r:
            r2 = mpeg_rahmen(d, i + r[2])
            if r2 and r2[0] == r[0]:
                return r[0], r[1]
    return None


# ---------------------------------------------------------------- Netzwerk

def tls_einstellungen():
    # Das Zertifikat wird nicht bewertet: Es geht nur darum, ob Ton ankommt.
    # Es werden keine persoenlichen Daten uebertragen.
    k = ssl.create_default_context()
    k.check_hostname = False
    k.verify_mode = ssl.CERT_NONE
    try:
        k.set_ciphers("DEFAULT@SECLEVEL=0")
        with warnings.catch_warnings():
            warnings.simplefilter("ignore")
            k.minimum_version = ssl.TLSVersion.TLSv1
    except (ssl.SSLError, ValueError):
        pass
    return k


class Pruefer:
    def __init__(self, gleichzeitig, je_server, zeit, pro_sekunde):
        self.tls = tls_einstellungen()
        self.alle = asyncio.Semaphore(gleichzeitig)
        self.je_server = defaultdict(lambda: asyncio.Semaphore(je_server))
        self.zeit = zeit
        self.dns = {}
        self.abstand, self.naechste = 1 / pro_sekunde, 0.0
        self.frei = asyncio.Event()  # geschlossen, solange der eigene Anschluss gestoert ist

    async def drosseln(self):
        """Verteilt neue Verbindungen gleichmaessig, sonst ueberlastet das den Router."""
        await self.frei.wait()
        jetzt = time.monotonic()
        self.naechste = max(self.naechste, jetzt) + self.abstand
        await asyncio.sleep(self.naechste - jetzt)

    async def adresse(self, host, port):
        if host not in self.dns:
            self.dns[host] = asyncio.ensure_future(self._aufloesen(host))
        return await asyncio.shield(self.dns[host])

    async def _aufloesen(self, host):
        try:
            name = host if ":" in host else host.encode("idna").decode()
            infos = await asyncio.get_running_loop().getaddrinfo(name, None, type=socket.SOCK_STREAM)
        except (OSError, UnicodeError):
            return None
        infos.sort(key=lambda i: i[0] != socket.AF_INET)
        # Adressen im eigenen Heimnetz werden nie aufgerufen.
        return next((i[4][0] for i in infos if ipaddress.ip_address(i[4][0].split("%")[0]).is_global), "")

    async def holen(self, url):
        """Oeffnet eine Adresse. Liefert (Status, Kopfzeilen, Leser, Schreiber, Rest)."""
        t = urlsplit(url)
        if t.scheme.lower() not in ("http", "https") or not t.hostname:
            raise Defekt("Protokoll nicht unterstuetzt")
        port = t.port or (443 if t.scheme.lower() == "https" else 80)
        ip = await self.adresse(t.hostname, port)
        if ip is None:
            raise Defekt("Servername existiert nicht", True)
        if ip == "":
            raise Defekt("Adresse im privaten Netz")
        name = t.hostname if ":" in t.hostname else t.hostname.encode("idna").decode()
        extra = {"ssl": self.tls, "server_hostname": name} if t.scheme.lower() == "https" else {}
        leser, schreiber = await asyncio.open_connection(ip, port, limit=65536, **extra)
        try:
            pfad = quote(t.path or "/", safe="/%:;=@&+$,!~*'()[]|") + ("?" + quote(t.query, safe="/%:;=@&+$,!~*'()?[]|") if t.query else "")
            host = f"[{name}]" if ":" in name else name
            if port not in (80, 443):
                host += f":{port}"
            schreiber.write(f"GET {pfad} HTTP/1.1\r\nHost: {host}\r\nUser-Agent: {KENNUNG}\r\n"
                            "Accept: */*\r\nConnection: close\r\n\r\n".encode("latin-1", "replace"))
            await schreiber.drain()
            roh = b""
            while b"\r\n\r\n" not in roh and b"\n\n" not in roh:
                if len(roh) >= 4 and not roh.startswith((b"HTTP", b"ICY")):
                    return 200, {}, leser, schreiber, roh  # sehr alte Server ohne Kopfzeilen
                stueck = await leser.read(4096)
                if not stueck:
                    raise Defekt("Server antwortet nicht", True)
                roh += stueck
                if len(roh) > 65536:
                    raise Defekt("unbrauchbare Antwort")
            trenner = b"\r\n\r\n" if b"\r\n\r\n" in roh else b"\n\n"
            kopf, rest = roh.split(trenner, 1)
            zeilen = kopf.decode("latin-1").splitlines()
            teile = zeilen[0].split()
            status = int(teile[1]) if len(teile) > 1 and teile[1].isdigit() else 0
            felder = {}
            for z in zeilen[1:]:
                k, _, w = z.partition(":")
                felder[k.strip().lower()] = w.strip()
            return status, felder, leser, schreiber, rest
        except BaseException:
            schreiber.transport.abort()
            raise

    async def lesen(self, felder, leser, rest, grenze):
        """Liest bis zur Grenze und setzt in Bloecken gesendete Antworten zusammen."""
        bloecke = "chunked" in felder.get("transfer-encoding", "").lower()
        roh, fertig = bytearray(rest), False
        ende = time.monotonic() + self.zeit

        def nutzdaten():
            if not bloecke:
                return bytes(roh)
            aus, i = bytearray(), 0
            while len(aus) < grenze:
                j = roh.find(b"\r\n", i)
                if j < 0:
                    break
                try:
                    n = int(bytes(roh[i:j]).split(b";")[0], 16)
                except ValueError:
                    break
                if n == 0:
                    break
                aus += roh[j + 2:j + 2 + n]
                i = j + 2 + n + 2
            return bytes(aus)

        while len(roh) < grenze * (1.1 if bloecke else 1) and not fertig:
            uebrig = ende - time.monotonic()
            if uebrig <= 0:
                break
            try:
                stueck = await asyncio.wait_for(leser.read(16384), uebrig)
            except asyncio.TimeoutError:
                break
            except (OSError, ssl.SSLError):
                break
            fertig = not stueck
            roh += stueck
        return nutzdaten()

    async def adresse_pruefen(self, url, tiefe=0, segment=False):
        for _ in range(7):
            await self.drosseln()
            try:
                status, felder, leser, schreiber, rest = await asyncio.wait_for(self.holen(url), self.zeit)
            except asyncio.TimeoutError:
                raise Defekt("Zeitueberschreitung", True)
            except ssl.SSLError:
                raise Defekt("Verschluesselung fehlgeschlagen", True)
            except (OSError, asyncio.IncompleteReadError):
                raise Defekt("keine Verbindung", True)
            except (ValueError, UnicodeError):
                raise Defekt("ungueltige Adresse")
            try:
                if status in (301, 302, 303, 307, 308) and felder.get("location"):
                    url = urljoin(url, felder["location"])
                    continue
                if status not in (200, 206):
                    raise Defekt(f"Fehler {status}", status in (0, 408, 420, 429) or status >= 500)
                daten = await self.lesen(felder, leser, rest, GENUG)
            finally:
                schreiber.transport.abort()
            break
        else:
            raise Defekt("zu viele Weiterleitungen")

        art = felder.get("content-type", "").lower().split(";")[0].strip()
        anfang = daten[:512].lstrip(b"\xef\xbb\xbf \r\n\t")
        klein = anfang[:200].lower()
        if (klein.startswith((b"#extm3u", b"#extinf", b"[playlist]", b"http://", b"https://", b"<asx", b"<?xml", b"<playlist"))
                or "mpegurl" in art or "scpls" in art):
            if tiefe >= 3:
                raise Defekt("Playlist verweist nur auf Playlists")
            return await self.playlist(url, daten.decode("utf-8", "replace"), tiefe)
        if klein.startswith((b"<!doctype", b"<html", b"<head", b"{")) or art.startswith("text/html"):
            raise Defekt("liefert Webseite statt Ton")
        if len(daten) < (512 if segment else MINDESTENS):
            raise Defekt("liefert keine oder zu wenig Daten", True)
        laenge = felder.get("content-length", "")
        if not segment and laenge.isdigit() and 0 < int(laenge) < KLEINE_DATEI:
            raise Defekt("nur eine kurze Datei, kein Livesender")
        ton = ton_erkennen(daten)
        if not ton:
            if art.startswith(("audio/", "video/")) or art == "application/ogg" or segment:
                ton = ("", 0)
            else:
                raise Defekt("keine Tondaten erkannt")
        if not ton[1] and felder.get("icy-br", "").split(",")[0].strip().isdigit():
            ton = (ton[0], int(felder["icy-br"].split(",")[0]))
        return ton

    async def playlist(self, basis, inhalt, tiefe):
        zeilen = [z.strip() for z in inhalt.splitlines() if z.strip()]
        if "#EXT-X-" in inhalt:  # HLS
            if "#EXT-X-STREAM-INF" in inhalt:
                ziele = [z for i, z in enumerate(zeilen) if i and zeilen[i - 1].startswith("#EXT-X-STREAM-INF")]
                if not ziele:
                    raise Defekt("leere Playlist")
                ton = await self.adresse_pruefen(urljoin(basis, ziele[0]), tiefe + 1)
            else:
                ziele = [z for z in zeilen if not z.startswith("#")]
                if not ziele:
                    raise Defekt("leere Playlist", True)
                if "#EXT-X-ENDLIST" in inhalt:
                    raise Defekt("nur eine kurze Datei, kein Livesender")
                ton = await self.adresse_pruefen(urljoin(basis, ziele[-1]), tiefe + 1, segment=True)
            return "HLS", ton[1]
        ziele = []
        for z in zeilen:
            if z.lower().startswith("file") and "=" in z:
                ziele.append(z.split("=", 1)[1].strip())
            elif z.lower().startswith(("http://", "https://")):
                ziele.append(z)
            elif "<location>" in z.lower():
                ziele.append(z[z.lower().index("<location>") + 10:].split("<")[0].strip())
            elif "<ref" in z.lower() and '"' in z:
                ziele.append(z.split('"')[1])
        letzter = Defekt("leere Playlist")
        for ziel in ziele[:3]:
            try:
                return await self.adresse_pruefen(ziel, tiefe + 1)
            except Defekt as e:
                letzter = e
        raise letzter

    async def sender_pruefen(self, key, urls, versuch):
        host = key.split(":")[0]
        # Grosse Anbieter mit vielen Unteradressen zaehlen als ein Server.
        teile = host.split(".")
        if not teile[-1].isdigit():
            host = ".".join(teile[-3 if len(teile) > 2 and len(teile[-2]) <= 3 else -2:])
        async with self.je_server[host], self.alle:
            await self.frei.wait()
            von = time.monotonic()
            grund, nochmal = "", False
            for url in urls:
                try:
                    codec, rate = await asyncio.wait_for(self.adresse_pruefen(url), self.zeit * 10)
                    return {"key": key, "ok": True, "url": url, "codec": codec, "bitrate": rate,
                            "versuch": versuch, "zeit": int(time.time())}, von
                except Defekt as e:
                    grund, nochmal = e.grund, nochmal or e.nochmal
                except asyncio.TimeoutError:
                    grund, nochmal = "Zeitueberschreitung", True
                except Exception as e:
                    grund = f"unerwarteter Fehler: {type(e).__name__}"
            return {"key": key, "ok": False, "grund": grund, "nochmal": nochmal,
                    "versuch": versuch, "zeit": int(time.time())}, von


# ---------------------------------------------------------------- Ablauf

def tag(zeit):
    return date.fromtimestamp(zeit).isoformat()


def fortschreiben(alt, r):
    """Verrechnet ein einzelnes Pruefergebnis mit dem bisherigen Stand eines Senders."""
    if "tage" in r:
        return r  # bereits verrechnete Zeile
    n = dict(alt or {"key": r["key"], "tage": 0, "url": "", "codec": "", "bitrate": 0,
                     "ok_zeit": 0, "letzter": "", "seit": "", "grund": ""})
    n["zeit"] = r["zeit"]
    n["offen"] = False
    if r["ok"]:
        n.update(tage=0, letzter="", seit="", grund="", url=r["url"], codec=r["codec"],
                 bitrate=r["bitrate"], ok_zeit=r["zeit"])
    elif r["nochmal"] and r["versuch"] == 1:
        n["offen"] = True  # zaehlt erst, wenn auch der zweite Versuch scheitert
    else:
        n["grund"] = r["grund"]
        heute = tag(r["zeit"])
        if heute != n["letzter"]:  # hoechstens ein Ausfall pro Tag
            n["tage"] += 1
            n["letzter"] = heute
            n["seit"] = n["seit"] or heute
    return n


def status(n):
    if n is None or (n["tage"] == 0 and not n["url"]):
        return "ungeprueft"
    if n["tage"] == 0:
        return "aktiv"
    return "deaktiviert" if n["tage"] >= AUSFALLTAGE else "nicht erreichbar"


def naechster_test(n):
    abstand = DEAKTIVIERT_ALLE if n["tage"] >= AUSFALLTAGE else ABSTAENDE[n["tage"] - 1]
    return (date.fromisoformat(n["letzter"]) + timedelta(days=abstand)).isoformat()


def faellig(alle, stand, alles=False):
    """Welche Sender sind heute mit dem ersten Versuch dran?"""
    heute, ergebnis, aktiv = tag(time.time()), [], []
    for k in alle:
        n = stand.get(k)
        if n is None:
            ergebnis.append(k)
        elif n["offen"]:
            continue  # wartet auf den zweiten Versuch
        elif status(n) == "aktiv":
            aktiv.append(k)
        elif naechster_test(n) <= heute or (alles and n["letzter"] != heute):
            ergebnis.append(k)
    alt = sorted((k for k in aktiv if tag(stand[k]["zeit"]) != heute), key=lambda k: stand[k]["zeit"])
    menge = len(alt) if alles else max(0, math.ceil(len(aktiv) / AKTIV_ALLE) - (len(aktiv) - len(alt)))
    return ergebnis + alt[:menge]


def stand_laden():
    stand, zeilen = {}, 0
    if STAND.exists():
        with open(STAND, encoding="utf-8") as f:
            for zeile in f:
                zeilen += 1
                try:
                    r = json.loads(zeile)
                    stand[r["key"]] = fortschreiben(stand.get(r["key"]), r)
                except (ValueError, KeyError):
                    continue  # halbe Zeile nach einem Abbruch
    return stand, zeilen


def stand_verdichten(stand):
    """Behaelt je Sender nur eine Zeile, damit die Datei nicht endlos waechst."""
    neu = STAND.with_suffix(".neu")
    with open(neu, "w", encoding="utf-8") as f:
        for n in stand.values():
            f.write(json.dumps(n, ensure_ascii=False) + "\n")
    try:
        os.replace(neu, STAND)
    except OSError as e:
        print(f"Pruefstand konnte nicht verdichtet werden ({e}), er bleibt unveraendert gueltig.")


async def leitung_ok():
    """Klappen neue Verbindungen ueberhaupt? Trennt defekte Sender von eigener Stoerung."""
    async def test(ip):
        try:
            _, w = await asyncio.wait_for(asyncio.open_connection(ip, 443), 2.5)
            w.transport.abort()
            return True
        except (OSError, asyncio.TimeoutError):
            return False
    # oeffentliche Namensserver von Cloudflare, Google und Quad9
    return sum(await asyncio.gather(*map(test, ["1.1.1.1", "8.8.8.8", "9.9.9.9"]))) >= 2


async def durchgang(offen, alle, stand, versuch, a, ende, aus):
    """Ein Ausfall zaehlt nur, wenn der eigene Anschluss waehrend der ganzen Pruefung in Ordnung war."""
    p = Pruefer(a.gleichzeitig, a.je_server, a.zeit if versuch == 1 else a.zeit * 1.5, a.pro_sekunde)
    random.shuffle(offen)

    def starten(k):
        return asyncio.ensure_future(p.sender_pruefen(k, alle[k]["urls"], versuch))

    start, gesamt, fertig, gut = time.monotonic(), len(offen), 0, 0
    aufgaben = {starten(k) for k in offen}
    wartend, gestoert, meldung, kontrolle = [], float("-inf"), 0.0, None
    anzeige = 0.0
    with open(STAND, "a", encoding="utf-8", buffering=1) as f:
        def speichern(r):
            nonlocal fertig, gut
            stand[r["key"]] = fortschreiben(stand.get(r["key"]), r)
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
            fertig += 1
            gut += r["ok"]

        try:
            while aufgaben or wartend:
                jetzt = time.monotonic()
                if jetzt > ende:
                    return False
                if kontrolle is None:
                    kontrolle = (jetzt, asyncio.ensure_future(leitung_ok()))
                if kontrolle[1].done() and jetzt - kontrolle[0] > 3:
                    gemessen, gut_so = kontrolle[0], kontrolle[1].result()
                    kontrolle = None
                    if not gut_so:
                        if p.frei.is_set():
                            p.abstand *= 1.25
                            print(f"  Internetanschluss ueberlastet, kurze Pause, danach hoechstens "
                                  f"{1 / p.abstand:.0f} Verbindungen pro Sekunde", flush=True)
                        p.frei.clear()
                        gestoert = jetzt
                    else:
                        if jetzt - gestoert > PAUSE:
                            p.frei.set()
                        rest = []
                        for r, von, bis in wartend:
                            if gestoert >= von:
                                p.dns.pop(urlsplit(alle[r["key"]]["urls"][0]).hostname, None)
                                aufgaben.add(starten(r["key"]))  # nicht aussagekraeftig, wiederholen
                            elif bis <= gemessen:
                                speichern(r)
                            else:
                                rest.append((r, von, bis))
                        wartend = rest
                if aufgaben:
                    erledigt, aufgaben = await asyncio.wait(aufgaben, timeout=0.3, return_when=asyncio.FIRST_COMPLETED)
                    for x in erledigt:
                        r, von = x.result()
                        if r["ok"] or not r["nochmal"]:
                            speichern(r)
                        else:
                            wartend.append((r, von, time.monotonic()))
                await asyncio.sleep(0.3)
                if jetzt - meldung > 20:
                    meldung = jetzt
                    aus.zwischenstand(f"  Durchgang {versuch}: {fertig}/{gesamt} geprueft, {gut} funktionieren")
                if jetzt - anzeige > 1:
                    anzeige = jetzt
                    aus.zeile(fortschritt(versuch, fertig, gesamt, gut, jetzt - start, not p.frei.is_set() and gestoert > 0))
        finally:
            for x in aufgaben:
                x.cancel()
            await asyncio.gather(*aufgaben, return_exceptions=True)
            print(f"  Durchgang {versuch}: {fertig}/{gesamt} geprueft, {gut} funktionieren, "
                  f"{fertig / (time.monotonic() - start):.0f} pro Sekunde", flush=True)
    return True


async def pruefen(alle, stand, erster, a, aus):
    schleife = asyncio.get_running_loop()
    schleife.set_default_executor(ThreadPoolExecutor(64))
    schleife.set_exception_handler(lambda *_: None)  # abgebrochene Verbindungen nicht einzeln melden
    ende = time.monotonic() + a.zeitlimit if a.zeitlimit else float("inf")
    if erster and not await durchgang(erster, alle, stand, 1, a, ende, aus):
        return False
    zweiter = [k for k in alle if k in stand and stand[k]["offen"]]
    return not zweiter or await durchgang(zweiter, alle, stand, 2, a, ende, aus)


def csv_sicher(wert):
    """Verhindert, dass Excel fremden Text als Formel ausfuehrt."""
    wert = str(wert)
    return "'" + wert if wert[:1] in "=+-@" else wert


def csv_schreiben(name, kopf, zeilen):
    with open(ORDNER / name, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(kopf)
        for z in zeilen:
            w.writerow(map(csv_sicher, z))


def listen_schreiben(alle, stand):
    print("Listen werden geschrieben ...")
    gruppen = defaultdict(list)
    for k, s in alle.items():
        gruppen[status(stand.get(k))].append((s, stand.get(k)))
    for g in gruppen.values():
        g.sort(key=lambda x: (x[0]["land"] == "", x[0]["land"].lower(), x[0]["name"].lower()))
    gut = [{"name": s["name"], "url": n["url"], "land": s["land"], "landescode": s["landescode"],
            "sprachen": s["sprachen"], "genres": s["genres"],
            "codec": n["codec"] or s["codec"], "bitrate": n["bitrate"] or s["bitrate"],
            "homepage": s["homepage"], "logo": s["logo"], "quellen": s["quellen"],
            "geprueft": datetime.fromtimestamp(n["ok_zeit"], timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}
           for s, n in gruppen["aktiv"]]
    with open(ORDNER / "senderliste.json", "w", encoding="utf-8") as f:
        f.write('{"stand": "%s", "anzahl": %d, "sender": [\n' % (datetime.now().strftime("%Y-%m-%d %H:%M"), len(gut)))
        f.write(",\n".join(json.dumps(s, ensure_ascii=False) for s in gut) + "\n]}\n")
    with open(ORDNER / "senderliste.m3u", "w", encoding="utf-8", newline="\n") as f:
        f.write("#EXTM3U\n")
        for s in gut:
            logo, land = s["logo"].replace('"', ""), s["land"].replace('"', "")
            f.write(f'#EXTINF:-1 tvg-logo="{logo}" group-title="{land or "Ohne Land"}",{s["name"]}\n{s["url"]}\n')
    csv_schreiben("senderliste.csv",
                  ["Name", "Land", "Landescode", "Sprachen", "Genres", "Codec", "Bitrate", "Adresse", "Homepage", "Quellen"],
                  ([s["name"], s["land"], s["landescode"], ", ".join(s["sprachen"]), ", ".join(s["genres"]), s["codec"],
                    s["bitrate"] or "", s["url"], s["homepage"], ", ".join(s["quellen"])] for s in gut))
    for name, gruppe in (("nicht_erreichbar.csv", "nicht erreichbar"), ("deaktiviert.csv", "deaktiviert")):
        csv_schreiben(name, ["Name", "Land", "Adresse", "Grund", "Ausfalltage", "Ausgefallen seit", "Letzter Test",
                             "Naechster Test", "Quellen"],
                      ([s["name"], s["land"], s["urls"][0], n["grund"], n["tage"], n["seit"], n["letzter"],
                        naechster_test(n), ", ".join(s["quellen"])] for s, n in gruppen[gruppe]))
    print("Datei fuer die App wird erzeugt ...")
    try:  # kleine Datei fuer die App
        import sender_packen
        sender_packen.packen(ORDNER, ORDNER / "senderliste.tsv.gz")
    except Exception as e:
        print(f"Datei fuer die App nicht erzeugt: {e}")
    print("\nStand der Listen")
    for g in ("aktiv", "nicht erreichbar", "deaktiviert", "ungeprueft"):
        print(f"  {g}: {len(gruppen[g])}")


def main():
    p = argparse.ArgumentParser(description="Radiosender pruefen und Listen schreiben")
    p.add_argument("--gleichzeitig", type=int, default=250, help="Sender gleichzeitig (Standard 250)")
    p.add_argument("--pro-sekunde", type=float, default=18, help="neue Verbindungen pro Sekunde (Standard 18)")
    p.add_argument("--je-server", type=int, default=8, help="gleichzeitig je Anbieter (Standard 8)")
    p.add_argument("--zeit", type=float, default=10, help="Wartezeit in Sekunden (Standard 10)")
    p.add_argument("--alles", action="store_true", help="heute alle Sender pruefen, die Zaehler bleiben erhalten")
    p.add_argument("--zeitlimit", type=float, default=0, help="nach so vielen Sekunden pausieren")
    p.add_argument("--nur-listen", action="store_true", help="nicht pruefen, nur die Listen aus dem Stand schreiben")
    p.add_argument("--trotzdem", action="store_true", help="Listen auch bei auffaellig vielen Ausfaellen schreiben")
    p.add_argument("--protokoll", metavar="DATEI", help="alle Meldungen zusaetzlich an diese Datei anhaengen")
    a = p.parse_args()
    aus = sys.stdout = sys.stderr = Ausgabe(sys.stdout, a.protokoll)

    sperre = socket.socket()  # verhindert zwei gleichzeitige Laeufe
    try:
        sperre.bind(("127.0.0.1", 47831))
    except OSError:
        sys.exit("Es laeuft bereits eine Pruefung.")
    quelle = DATEN / "gesammelt.json"
    if not quelle.exists():
        sys.exit("Zuerst sender_sammeln.py ausfuehren.")
    aus.zeile("Senderliste wird geladen ...")
    with open(quelle, encoding="utf-8") as f:
        alle = json.load(f)["sender"]
    stand, zeilen = stand_laden()
    if a.nur_listen:
        listen_schreiben(alle, stand)
        return
    erster = faellig(alle, stand, a.alles)
    vorher = Counter(status(stand.get(k)) for k in erster)
    print(f"{datetime.now():%Y-%m-%d %H:%M}  {len(alle)} Sender bekannt, heute faellig: {len(erster)} "
          f"({', '.join(f'{n} {g}' for g, n in vorher.items()) or 'keine'})", flush=True)
    erwartet = [k for k in erster if status(stand.get(k)) in ("aktiv", "ungeprueft")]
    try:
        import resource
        weich, hart = resource.getrlimit(resource.RLIMIT_NOFILE)
        resource.setrlimit(resource.RLIMIT_NOFILE, (min(hart, 8192), hart))
    except (ImportError, ValueError, OSError):
        pass
    try:
        fertig = asyncio.run(pruefen(alle, stand, erster, a, aus))
    except KeyboardInterrupt:
        fertig = False
    if not fertig:
        print("Pausiert. Ein neuer Start macht hier weiter.")
        sys.exit(3)
    if len(erwartet) >= 100 and not a.trotzdem:
        anteil = sum(status(stand[k]) == "aktiv" for k in erwartet) / len(erwartet)
        if anteil < 0.3:
            sys.exit(f"Nur {anteil:.0%} der erwarteten Sender funktionieren. Das deutet auf eine eigene Stoerung hin. "
                     "Die Listen bleiben unveraendert. Mit --nur-listen lassen sie sich trotzdem schreiben.")
    listen_schreiben(alle, stand)
    if zeilen > 3 * len(alle):
        stand_verdichten(stand)


if __name__ == "__main__":
    main()
