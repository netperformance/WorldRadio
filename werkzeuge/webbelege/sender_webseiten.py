#!/usr/bin/env python3
"""Liest von jedem Sender die eigene Startseite und merkt sich Hinweise auf das Land.

Aufruf:   python sender_webseiten.py          holt alle noch fehlenden Seiten
          python sender_webseiten.py --neu    wertet nur die vorliegenden Seiten neu aus
Ergebnis: daten/webseiten.json.gz (Hinweise je Seite, benutzt von sender_laender.py)

Es wird je Seite genau eine Anfrage gestellt, nie mehr als zwei gleichzeitig je Anbieter.
Die Streams werden nicht angefasst. Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import gzip
import html
import http.client
import ipaddress
import json
import os
import random
import re
import sqlite3
import ssl
import sys
import threading
import time
import unicodedata
import urllib.request
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import urlsplit

ORDNER = Path(__file__).resolve().parent
DATEN = ORDNER / "daten"
KENNUNG = "Mozilla/5.0 (compatible; StationCountryCheck/1.0)"
MENGE, FRIST, FAEDEN = 600_000, 25, 160
# Bilder und Verzeichnisse: Dort steht nichts, was der Sender selbst geschrieben hat
KEINE_SEITE = ("gstatic.com", "mytuner.mobi", "tunein.com", "wikimedia.org", "googleusercontent.com", "radio.net", "facebook.com",
               "instagram.com", "twitter.com", "x.com", "youtube.com", "google.com", "t.me", "iheart.com", "apple.com", "radio-browser.info",
               "streema.com", "onlineradiobox.com", "radiostationusa.fm", "liveradios.in", "akamaized.net", "cloudfront.net", "discord.gg",
               "fbcdn.net", "fbsbx.com", "twimg.com", "wixstatic.com", "ytimg.com", "imgur.com", "ibb.co", "postimg.cc", "bit.ly")
BILD = re.compile(r"\.(png|jpe?g|gif|svg|webp|ico|mp3|aac|m3u8?|pls|ogg|pdf)$", re.I)


def brauchbar(url):
    try:
        t = urlsplit(url)
        h = (t.hostname or "").lower()
        if t.scheme not in ("http", "https") or "." not in h or t.port not in (None, 80, 443, 8080):
            return False
    except ValueError:
        return False
    if h.endswith((".local", ".internal", ".lan", ".localhost")) or BILD.search(t.path):
        return False
    try:
        if not ipaddress.ip_address(h).is_global:
            return False
    except ValueError:
        pass
    return not any(h == k or h.endswith("." + k) for k in KEINE_SEITE)


class Umleitung(urllib.request.HTTPRedirectHandler):
    max_redirections = 5

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return super().redirect_request(req, fp, code, msg, headers, newurl) if brauchbar(newurl) else None


KONTEXT = ssl.create_default_context()
KONTEXT.check_hostname = False  # viele kleine Sender haben abgelaufene Zertifikate, es wird nur gelesen
KONTEXT.verify_mode = ssl.CERT_NONE
OEFFNER = urllib.request.build_opener(Umleitung, urllib.request.HTTPSHandler(context=KONTEXT))


def holen(url):
    ende = time.monotonic() + FRIST
    url = urllib.parse.quote(url.strip(), safe=":/?#[]@!$&'()*+,;=%~")
    t = urlsplit(url)
    if not t.hostname.isascii():
        url = url.replace(t.netloc, t.netloc.encode("idna").decode())
    req = urllib.request.Request(url, headers={"User-Agent": KENNUNG, "Accept": "text/html,application/xhtml+xml", "Accept-Encoding": "gzip"})
    with OEFFNER.open(req, timeout=12) as r:
        art = r.headers.get("Content-Type", "")
        if "html" not in art and "xml" not in art and art:
            return r.geturl(), None
        teile, n = [], 0
        while n < MENGE and time.monotonic() < ende and (b := r.read1(65536)):
            teile.append(b)
            n += len(b)
        roh = b"".join(teile)
        if r.headers.get("Content-Encoding") == "gzip":
            import zlib
            roh = zlib.decompressobj(31).decompress(roh, 3_000_000)
        m = re.search(rb"charset=[\"']?([\w-]+)", roh[:4000], re.I)
        satz = r.headers.get_content_charset() or (m and m[1].decode()) or "utf-8"
        try:
            return r.geturl(), roh.decode(satz, "replace")
        except LookupError:
            return r.geturl(), roh.decode("utf-8", "replace")


def anbieter(url):
    return ".".join((urlsplit(url).hostname or "").split(".")[-2:])


def sammeln(urls, db):
    """Holt die Seiten in eine kleine Datenbank. Nach einem Abbruch geht es an derselben Stelle weiter."""
    db.execute("create table if not exists seite(url text primary key, ziel text, inhalt blob, fehler text)")
    da = {u for u, in db.execute("select url from seite")}
    offen = [u for u in urls if u not in da]
    random.Random(1).shuffle(offen)
    print(f"{len(da)} Seiten liegen vor, {len(offen)} fehlen", flush=True)
    sperre, schreib, fertig, gut = defaultdict(lambda: threading.Semaphore(2)), threading.Lock(), Counter(), []
    gruppen = defaultdict(list)
    for u in offen:
        gruppen[anbieter(u)].append(u)

    def einer(u):
        try:
            ziel, text = holen(u)
            zeile = (u, ziel, gzip.compress(text.encode("utf-8", "replace"), 5) if text else None, None if text else "keine Seite")
        except (OSError, ValueError, http.client.HTTPException, EOFError, UnicodeError) as e:
            zeile = (u, None, None, f"{type(e).__name__} {getattr(e, 'code', '')}".strip())
        except Exception as e:
            zeile = (u, None, None, "! " + repr(e)[:80])
        with schreib:
            db.execute("insert or replace into seite values(?,?,?,?)", zeile)
            fertig["gut" if zeile[2] else zeile[3]] += 1
            n = sum(fertig.values())
            if n % 500 == 0:
                db.commit()
                print(n, fertig.most_common(7), flush=True)

    def reihe(us):
        for i, u in enumerate(us):
            if i:
                time.sleep(.4)
            einer(u)

    # Je Anbieter hoechstens zwei Reihen
    reihen = [us[i::2] for us in gruppen.values() for i in range(2) if us[i::2]]
    reihen.sort(key=len, reverse=True)
    with ThreadPoolExecutor(FAEDEN) as p:
        list(p.map(reihe, reihen))
    db.commit()
    print("fertig", fertig.most_common(12), flush=True)


# ---------------------------------------------------------------- Auswerten

WEG = re.compile(r"<(script|style|noscript|svg|template|select)\b.*?</\1\s*>|<!--.*?-->", re.S | re.I)
TAG = re.compile(r"<[^>]+>")
WORT = re.compile(r"[^\W\d_]{3,}")
VORWAHL = re.compile(r"(?:tel:|callto:|wa\.me/|phone=|(?<![\w+]))(?:\+|%2B|(?<=tel:)00)\s?\(?([1-9]\d{0,2})\)?[\s().\-/]*\d[\d\s().\-/]{5,14}\d", re.I)
PARKPLATZ = re.compile(r"domain (?:is |name )?(?:for sale|may be for sale|expired|parking)|buy this domain|hugedomains|sedoparking|parkingcrew|"
                       r"account (?:has been )?suspended|index of /|apache2? .{0,20}default page|welcome to nginx|just a moment\.\.\.", re.I)
WOERTER = 500


def glatt(w):
    return "".join(c for c in unicodedata.normalize("NFKD", w.casefold()) if not unicodedata.combining(c))


def hinweise(text):
    """Sprache, Region, Vorwahlen, Anschrift und die Woerter einer Seite."""
    h = {}
    if PARKPLATZ.search(text[:20000]):
        return {"leer": 1}
    m = re.search(r"<html[^>]*?\slang=[\"']?([A-Za-z]{2,3})(?:[-_]([A-Za-z]{2})\b)?", text[:5000], re.I)
    if m:
        h["lang"] = [m[1].lower(), (m[2] or "").upper()]
    m = re.search(r"og:locale[\"'][^>]*?content=[\"']([a-z]{2})[_-]([A-Z]{2})", text)
    if m:
        h["og"] = [m[1], m[2]]
    sicht = TAG.sub(" ", WEG.sub(" ", text))
    tel = {m[1] for m in VORWAHL.finditer(html.unescape(sicht))} | {m[1] for m in VORWAHL.finditer(text) if text[m.start()] in "tcwpTCWP"}
    if tel:
        h["tel"] = sorted(tel)[:12]
    adr = re.findall(r'"addressCountry"\s*:\s*(?:\{[^}]*?"name"\s*:\s*)?"([^"]{2,40})"', text)
    if adr:
        h["adr"] = sorted({html.unescape(a) for a in adr})[:4]
    meta = " ".join(re.findall(r"<(?:meta)[^>]+?(?:name|property)=[\"'](?:description|keywords|og:title|og:description|og:site_name)[\"'][^>]*?content=[\"']([^\"']{0,600})", text, re.I))
    sicht = html.unescape(meta + " " + sicht)
    # Kopf und Fuss der Seite sagen am meisten
    if len(sicht) > 24000:
        sicht = sicht[:14000] + " " + sicht[-10000:]
    h["w"] = list(dict.fromkeys(glatt(w) for w in WORT.findall(sicht) if len(w) < 25))
    if len(h["w"]) > WOERTER:
        h["w"] = h["w"][:WOERTER * 3 // 5] + h["w"][-WOERTER * 2 // 5:]
    return h


def _eine(zeile):
    url, ziel, inhalt = zeile
    try:
        return url, ziel, hinweise(gzip.decompress(inhalt).decode("utf-8", "replace"))
    except Exception as e:
        return url, ziel, {"leer": 1, "fehler": repr(e)[:60]}


def auswerten(db):
    from multiprocessing import Pool
    with Pool() as p:
        e = {u: dict(h, ziel=z) for u, z, h in p.imap_unordered(_eine, db.execute("select url, ziel, inhalt from seite where inhalt not null"), 100)}
    # Was auf den meisten Seiten eines Anbieters steht, ist sein Rahmen und nicht der Sender
    gruppen = defaultdict(list)
    for u, h in e.items():
        gruppen[anbieter(h["ziel"] or u)].append(h)
    for hs in gruppen.values():
        if len(hs) >= 8:
            for art in ("w", "tel", "adr"):
                n = Counter(w for h in hs for w in h.get(art, ()))
                for h in hs:
                    if art in h:
                        h[art] = [w for w in h[art] if n[w] <= .3 * len(hs)]
    with gzip.open(DATEN / "webseiten.json.gz", "wt", encoding="utf-8", compresslevel=5) as f:
        json.dump(e, f, ensure_ascii=False, separators=(",", ":"))
    print(len(e), "Seiten ausgewertet", sum("leer" in h for h in e.values()), "ohne Inhalt")


def seiten_liste():
    with open(DATEN / "gesammelt.json", encoding="utf-8") as f:
        return sorted({s["homepage"] for s in json.load(f)["sender"].values() if s["homepage"] and brauchbar(s["homepage"])})


if __name__ == "__main__":
    datenbank = sqlite3.connect(DATEN / "webseiten.db", check_same_thread=False)
    if "--neu" not in sys.argv:
        sammeln(seiten_liste(), datenbank)
    auswerten(datenbank)
