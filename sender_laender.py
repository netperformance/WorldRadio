#!/usr/bin/env python3
"""Ordnet jeden Sender dem richtigen Land zu.

Das Land in den offenen Verzeichnissen traegt jeder selbst ein, geprueft wird es nicht.
Darum zaehlt die Angabe hier nur als ein Hinweis von mehreren. Weitere Belege:

  Ort        Koordinaten und Region des Senders
  Adresse    Laenderendung und Anbieter von Webseite und Tonstrom, Rufzeichen
  Sprache    angegebene Sprache und Schrift des Namens
  Name       Woerter im Namen und in den Genres, Laender und Staedte
  Webseite   Text, Vorwahl und Anschrift der Startseite, dazu Wikidata, laut.fm und zeno.fm (webbelege.json.gz)

Was ein Beleg wert ist, lernt das Skript aus der ganzen Sammlung: Von allen anderen Sendern
mit demselben Merkmal zaehlt, in welchen Laendern sie stehen. Der Sender selbst zaehlt dabei
nie mit. Daraus ergibt sich auch, wie zuverlaessig die Angaben je Land sind.

  Belege stuetzen die Angabe                          Land bleibt
  Belege nennen klar ein anderes Land                 Sender kommt dorthin
  keine Belege, Angaben dieses Landes stimmen meist   Land bleibt
  sonst                                               Sender kommt unter "Ohne Landesangabe"

Laeuft in sender_sammeln.py automatisch mit. Einzeln fuer die vorhandene Sammlung:
  python sender_laender.py
Danach die Listen neu schreiben:
  python sender_pruefen.py --nur-listen

Feste Korrekturen stehen in land_korrekturen.csv, je Zeile Suchtext;Landescode. Sie haben Vorrang.
Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import csv
import gzip
import json
import math
import os
import re
import struct
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path
from urllib.parse import urlsplit

ORDNER = Path(__file__).resolve().parent
ORTE = ORDNER / "orte.tsv.gz"
WEBBELEGE = ORDNER / "webbelege.json.gz"
KARTE = ORDNER / "app" / "src" / "main" / "assets" / "karte_fein.bin"
DATEN = ORDNER / "daten"
KORREKTUREN = ORDNER / "land_korrekturen.csv"
RUNDEN = 3
# Gebiete, die in Verzeichnissen mal eigenstaendig, mal beim Mutterland stehen: kein Widerspruch
GEBIETE = {"PR": "US", "GU": "US", "VI": "US", "AS": "US", "MP": "US", "RE": "FR", "GP": "FR", "MQ": "FR",
           "GF": "FR", "YT": "FR", "NC": "FR", "PF": "FR", "PM": "FR", "WF": "FR", "HK": "CN", "MO": "CN",
           "IM": "GB", "JE": "GB", "GG": "GB", "GI": "GB", "FO": "DK", "GL": "DK", "AX": "FI", "AW": "NL",
           "CW": "NL", "BQ": "NL", "SX": "NL", "XK": "RS", "VA": "IT", "SM": "IT", "BM": "GB", "KY": "GB",
           "FK": "GB", "SH": "GB", "TC": "GB", "VG": "GB", "AI": "GB", "MS": "GB"}
LEER = {"AQ", "BV", "HM", "GS", "TF", "UM", "IO", "UN", "XX", "ZZ"}
WEITERE_NAMEN = {"uk": "GB", "england": "GB", "usa": "US", "deutschland": "DE", "osterreich": "AT", "schweiz": "CH", "suisse": "CH",
                 "andorre": "AD", "polska": "PL", "espana": "ES", "italia": "IT", "brasil": "BR", "belgique": "BE", "belgie": "BE",
                 "turkiye": "TR", "hellas": "GR", "hrvatska": "HR", "srbija": "RS", "romania": "RO", "rossiya": "RU", "svg": "VC"}
# Laenderendungen, die weltweit jeder benutzt
ALLGEMEINE_ENDUNGEN = {"fm", "am", "tv", "io", "co", "me", "ws", "to", "cc", "dj", "gg", "ai", "sc", "la", "nu", "ag", "vc", "tk",
                       "ml", "ga", "cf", "gq", "st", "sh", "ac", "im", "is", "it.com", "pw", "ms", "gl", "gs", "ly", "lc", "vg",
                       "pm", "yt", "tf", "re", "ph", "one", "md", "as", "cx", "bz", "mu", "su", "eu", "aq", "bv", "sj", "um", "mn", ""}
# Verzeichnisse und Plattformen: Ihre Adresse sagt nichts ueber das Land des einzelnen Senders
PORTALE = {"live365.com", "liveradios.in", "e-radio.gr", "radiostationusa.fm", "novawap.com", "hamropatro.com", "audioaddict.com",
           "mytuner.mobi", "gstatic.com", "zeno.fm", "radio.net", "radio.de", "tunein.com", "streema.com", "radioguide.fm", "allradio.net"}
ZWEITE_EBENE = {"co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "gouv", "mil", "info", "in", "web", "nom"}
FUELLWOERTER = {"radio", "fm", "the", "am", "mp3", "aac", "hd", "live", "online", "stream", "web", "station", "kbps",
                "hq", "hls", "flac", "ogg", "opus", "music", "aac+", "128", "192", "320", "64", "256"}


# ---------------------------------------------------------------- Weltkarte

class Karte:
    """Welches Land liegt an einer Koordinate? Nutzt die Kartendatei der App."""

    def __init__(self, datei=KARTE):
        self.laender = []
        if not datei.exists():
            return
        d, i = datei.read_bytes(), 4
        for _ in range(struct.unpack_from(">i", d)[0]):
            code = d[i:i + 2].decode()
            ringe_zahl = struct.unpack_from(">i", d, i + 11)[0]
            i += 15
            for _ in range(ringe_zahl):
                n = struct.unpack_from(">i", d, i)[0]
                w = struct.unpack_from(f">{2 * n}H", d, i + 4)
                i += 4 + 4 * n
                x, y = w[::2], w[1::2]
                self.laender.append((code, min(x), max(x), min(y), max(y), x, y))
        self.bekannt = {}

    @staticmethod
    def _drin(px, py, x, y):
        innen, j = False, len(x) - 1
        for i in range(len(x)):
            if (y[i] > py) != (y[j] > py) and px < (x[j] - x[i]) * (py - y[i]) / (y[j] - y[i]) + x[i]:
                innen = not innen
            j = i
        return innen

    def land(self, breite, laenge):
        if breite is None or laenge is None or not -84 < breite < 84:
            return ""
        punkt = (breite, laenge)
        if punkt not in self.bekannt:
            treffer = self._suchen(breite, laenge)
            if not treffer:  # knapp vor der Kueste: Die Karte ist vereinfacht
                nah = {self._suchen(breite + p, laenge + q) for p in (-.15, 0, .15) for q in (-.15, 0, .15)} - {""}
                treffer = nah.pop() if len(nah) == 1 else ""
            self.bekannt[punkt] = treffer
        return self.bekannt[punkt]

    def _suchen(self, breite, laenge):
        px = (laenge + 180) / 360 * 65535
        py = (1 - math.log(math.tan(math.pi / 4 + math.radians(breite) / 2)) / math.pi) / 2 * 65535
        zahl = Counter(c for c, a, b, e, f, x, y in self.laender
                       if a <= px <= b and e <= py <= f and self._drin(px, py, x, y))
        treffer = [c for c, n in zahl.items() if n % 2]
        return treffer[0] if len(treffer) == 1 and treffer[0].isalpha() else ""


class Orte:
    """Namen und Lage von Laendern und Staedten (GeoNames, CC BY 4.0)."""

    def __init__(self, datei=ORTE):
        self.endung, self.namen, self.netz = {}, defaultdict(Counter), defaultdict(list)
        with gzip.open(datei, "rt", encoding="utf-8") as f:
            for zeile in f:
                t = zeile.rstrip("\n").split("\t")
                name = glatt(t[2])
                if t[0] == "L":
                    self.endung["gb" if t[1] == "GB" else t[3]] = t[1]
                    self.namen[name][t[1]] += 10 ** 9
                    continue
                b, l, n = float(t[3]), float(t[4]), int(t[5])
                if len(name) > 3:
                    self.namen[name][t[1]] += n
                self.netz[int(b), int(l)].append((b, l, t[1]))
        self.endung["uk"] = "GB"
        for name, code in WEITERE_NAMEN.items():
            self.namen[name] = Counter({code: 10 ** 9})
        for e in ALLGEMEINE_ENDUNGEN:
            self.endung.pop(e, None)

    def land(self, name):
        """Land zu einem Namen, wenn er eindeutig genug ist (nach Einwohnern)."""
        n = self.namen.get(name)
        if n:
            code, zahl = n.most_common(1)[0]
            if zahl >= .7 * sum(n.values()):
                return code
        return ""

    def nahe(self, breite, laenge):
        """Laender mit einer Stadt im Umkreis von 5 km, dazu das Land der naechsten Stadt bis 40 km."""
        nah, beste = set(), (40, "")
        for i in (-1, 0, 1):
            for j in (-1, 0, 1):
                for b, l, code in self.netz.get((int(breite) + i, int(laenge) + j), ()):
                    weit = 111 * math.hypot(b - breite, (l - laenge) * math.cos(math.radians(b)))
                    beste = min(beste, (weit, code))
                    if weit < 5:
                        nah.add(code)
        return nah, beste[1]


class Webbelege:
    """Was die Webseiten der Sender, zeno.fm, laut.fm und Wikidata ueber das Land sagen (Stand 30.12.2026, optional)."""

    def __init__(self, datei=WEBBELEGE):
        d = {}
        if datei.exists():
            with gzip.open(datei, "rt", encoding="utf-8") as f:
                d = json.load(f)
        self.seiten, self.wiki, self.zeno, self.lautfm = (d.get(x, {}) for x in ("seiten", "wiki", "zeno", "lautfm"))

    @staticmethod
    def kurz(url):
        try:
            t = urlsplit(url.lower())
            return (t.hostname or "").removeprefix("www.") + t.path.rstrip("/")
        except ValueError:
            return ""

    def zu(self, s):
        """Liefert (belegte Laender je Quelle, Wahrscheinlichkeit je Land aus dem Text der Seite, Koordinaten)."""
        seite, laender, ort = self.seiten.get(s["homepage"], {}), {}, None
        if seite.get("t"):
            laender["tel"] = seite["t"]
        if seite.get("a"):
            laender["adr"] = [seite["a"]]
        for u in [s["homepage"], *s["urls"]]:
            k = self.kurz(u)
            if k and k in self.wiki:
                laender["wiki"] = [self.wiki[k]]
            m = re.search(r"zeno\.fm/(radio/[^/?#]+|\w{10,})", u)
            if m and m[1] in self.zeno:
                laender["zeno"] = [self.zeno[m[1]]]
            m = re.match(r"https?://([\w-]+)\.stream\.laut\.fm", u) or re.match(r"https?://(?:www\.|stream\.)?laut\.fm/([\w-]+)", u)
            if m and m[1].lower() in self.lautfm:
                ort = self.lautfm[m[1].lower()]
        return laender, seite.get("p", {}), ort


# ---------------------------------------------------------------- Merkmale

def glatt(wert):
    wert = unicodedata.normalize("NFKD", str(wert or "").casefold())
    return "".join(c for c in wert if not unicodedata.combining(c)).strip(" ;,'\"")


def domain(host):
    """Eigene Adresse des Anbieters: radio.co.uk statt co.uk."""
    t = host.lower().strip(".").split(".")
    if len(t) < 2 or t[-1].isdigit():
        return host
    return ".".join(t[-3:] if len(t) > 2 and len(t[-1]) == 2 and t[-2] in ZWEITE_EBENE else t[-2:])


def hostname(url):
    try:
        return (urlsplit(url).hostname or "").lower()
    except ValueError:
        return ""


def schrift(name):
    zahl = Counter()
    for c in name:
        if c.isalpha() and ord(c) > 0x24F:
            zahl[unicodedata.name(c, "?").split()[0]] += 1
    return zahl.most_common(1)[0][0] if zahl else ""


RUFZEICHEN = re.compile(r"\b([KW][A-Z]{2,3}|C[BFHIJK][A-Z]{2}|X[EH][A-Z]{2,4}|[2-8][A-Z]{2,3}|D[WXYZ][A-Z]{2})(?:[-_ ]?(?:FM|AM|HD\d?|LP))?\b")


def endungen(host, orte):
    e = host.rsplit(".", 1)[-1]
    return ["t:" + e] + (["e:" + orte.endung[e]] if e in orte.endung else [])


def merkmale(s, karte, orte, web=None):
    """Belege in Gruppen. Merkmale einer Gruppe haengen zusammen, darum zaehlt je Gruppe nur eine Stimme."""
    g = defaultdict(list)
    b, l = s.get("breite"), s.get("laenge")
    belegt, _, ort = web.zu(s) if web else ({}, {}, None)
    if ort:  # laut.fm kennt den Ort seiner Sender selbst
        b, l = ort[:2]
    for quelle, laender in belegt.items():
        g["kontakt"].append("q:" + quelle + ":" + "|".join(laender))
    if b is not None and l is not None:
        flaeche = karte.land(b, l)
        nah, stadt = orte.nahe(b, l)
        if ort and (flaeche or stadt):
            g["kontakt"].append("q:laut:" + (flaeche or stadt))
        # Kleine Laender wie Monaco oder Inseln fehlen auf der Karte. Nahe der Grenze sind mehrere moeglich.
        g["ort"] += ["k:" + land for land in sorted(nah | {flaeche or stadt} - {""})]
    region = glatt(s.get("region"))
    if len(region) > 1:
        g["ort"].append("r:" + region)
        for t in re.split(r"[,/()]| - ", region):
            t = t.strip()
            if t != region and len(t) > 2:
                g["ort"].append("r:" + t)
            if orte.land(t):
                g["ort"].append("o:" + orte.land(t))
    hosts = {hostname(u) for u in s["urls"]} - {""}
    web = hostname(s["homepage"])
    for h in hosts:
        g["strom"] += ["d:" + domain(h), "h:" + h]
        if not h[-1].isdigit():
            g["strom"] += endungen(h, orte)
    if web and web not in hosts:
        g["web"] += ["d:" + domain(web), "h:" + web, *endungen(web, orte)]
    for l in s["sprachen"]:
        # IPRD leitet die Sprache aus dem Landescode ab (af = Afghanistan wird "Afrikaans"). Das ist kein Beleg.
        if "IPRD" in s["quellen"] and l[:1].isupper():
            continue
        l = glatt(l)
        if len(l) > 1 and not l.isdigit():
            g["sprache"].append("l:" + l)
    schr = schrift(s["name"])
    if schr:
        g["sprache"].append("s:" + schr)
    name = glatt(s["name"])
    w = [x for x in re.findall(r"[^\W_]+", name) if x not in FUELLWOERTER and (len(x) > 2 or ord(x[0]) > 0x2FF)]
    g["name"] += ["n:" + name] + ["w:" + x for x in w] + ["p:" + a + " " + b for a, b in zip(w, w[1:])]
    woerter = re.findall(r"[^\W_]+", name)
    for n in (3, 2, 1):
        for i in range(len(woerter) - n + 1):
            o = orte.land(" ".join(woerter[i:i + n]))
            if o:
                g["name"].append("o:" + o)
    for x in s["genres"][:25]:
        x = glatt(x)
        if len(x) > 2:
            g["genre"].append("w:" + x if " " not in x else "p:" + x if x.count(" ") == 1 else "g:" + x)
    pfad = " ".join(urlsplit(u).path for u in s["urls"][:2])
    ruf = {m.group(1) for m in RUFZEICHEN.finditer(s["name"])} | {m.group(1) for m in RUFZEICHEN.finditer(pfad)}
    for r in ruf:
        art = r[0] if r[0] in "KWCXD" else "Z"
        g["ruf"].append(f"c:{art}{len(r)}")
    return {k: list(dict.fromkeys(v)) for k, v in g.items()}


# ---------------------------------------------------------------- Lernen und entscheiden

# Gewicht je Gruppe: (staerkster Beleg, Durchschnitt aller Belege). Ermittelt an 25.000 Sendern, deren
# Koordinaten das angegebene Land bestaetigen, und zwar ohne Koordinaten, Region und Angabe zu benutzen.
GEWICHTE = {"strom": (.52, .19), "web": (.42, .35), "sprache": (.56, .55), "name": (.49, .04),
            "genre": (.26, .39), "ruf": (.30, .30), "ort": (.80, .20), "kontakt": (.80, .10)}
SEITE = .55      # Gewicht des Textes der Webseite
EIGEN = {"ort", "sprache", "ruf", "kontakt"}  # in den uebrigen Gruppen gilt ein Merkmal gemeinsam
HART = {"web", "sprache", "name", "ort", "ruf", "kontakt"}  # ohne Anbieter und Genre, die sagen wenig ueber das Land
GESCHWISTER = ("d:", "h:", "n:")  # gleiche Adresse oder gleicher Name: oft vom selben Eintrager, also mit demselben Fehler
VORWISSEN = {"k": 100, "o": 15, "e": 30}  # Koordinate, Ortsname, Laenderendung gelten auch bei wenigen Sendern
GLATT = 3        # so viele gedachte Sender daempfen seltene Merkmale
ANDERE = 200     # Laender, fuer die gar kein Beleg spricht
BEHALTEN = .80   # ab dieser Sicherheit bleibt die Angabe stehen
VERSCHIEBEN = .93  # ab dieser Sicherheit kommt ein Sender in ein anderes Land
SICHER = .97     # nur solche Sender dienen in der naechsten Runde als Vorbild


# Was eine Quelle zaehlt, die ein Land ausdruecklich nennt
STIMMEN = {"ort": 1, "tel": 1, "adr": 1, "wiki": 1.5, "zeno": 1, "laut": 1.5, "web": 1, "strom": .5, "name": .5, "ruf": .5}


def verwandt(a, b):
    return a == b or GEBIETE.get(a, a) == GEBIETE.get(b, b)


class Zuordnung:
    def __init__(self, alle, karte=None, orte=None, web=None):
        karte, orte, web = karte or Karte(), orte or Orte(), web or Webbelege()
        self.angabe = {k: s.get("land_angabe", s["landescode"]) for k, s in alle.items()}
        self.merkmale = {k: merkmale(s, karte, orte, web) for k, s in alle.items()}
        self.seite = {k: p for k, s in alle.items() if (p := web.zu(s)[1])}
        self.vorbild = {k: c for k, c in self.angabe.items() if c}
        for runde in range(RUNDEN):
            self._zaehlen()
            self.hart = {k: self.verteilung(k, True) for k in alle}
            self.belegt = {k: self.verteilung(k) for k in alle}
            self._treue_messen()
            self.ergebnis = {k: self._bewerten(k) for k in alle}
            self.vorbild = {k: c for k, (c, p, _) in self.ergebnis.items() if c and p >= SICHER and (
                c != self.angabe[k] or self.treue[c] > .9 or self.hart[k].get(c, 0) > .5)}

    def _zaehlen(self):
        menge = Counter(self.vorbild.values())
        gesamt = sum(menge.values())
        teiler = sum(math.sqrt(n / gesamt) for n in menge.values())
        self.grund = {c: math.sqrt(n / gesamt) / teiler for c, n in menge.items()}
        self.zahl = defaultdict(Counter)
        for k, c in self.vorbild.items():
            for g, fs in self.merkmale[k].items():
                for f in fs:
                    self.zahl[g if g in EIGEN else "", f][c] += 1
        for (g, f), n in self.zahl.items():
            if f[0] in VORWISSEN and f[1] == ":" and (g or f[0] == "e") and f[2:] in self.grund:
                n[f[2:]] += VORWISSEN[f[0]]
            elif f[:2] == "q:":
                laender = [c for c in f.split(":")[2].split("|") if c in self.grund]
                for c in laender:
                    n[c] += 60 // len(laender)
        # Vorsprung je Land vor einem Land ohne jeden Beleg, dazu die Aussagekraft des Merkmals
        self.punkte = {}
        for f, n in self.zahl.items():
            p = {c: math.log(v / (GLATT * self.grund[c]) + 1) for c, v in n.items() if v > 0}
            self.punkte[f] = p, max(p.values()) - math.log((sum(n.values()) + GLATT) / GLATT)

    def verteilung(self, k, hart=False):
        """Wahrscheinlichkeit je Land allein aus den Belegen. Der Sender selbst ist herausgerechnet."""
        selbst, wert = self.vorbild.get(k), defaultdict(float)
        if self.angabe[k]:
            wert[self.angabe[k]] = 0.0
        for g, fs in self.merkmale[k].items():
            if hart and g not in HART:
                continue
            stimmen = []
            for f in fs:
                if hart and f.startswith(GESCHWISTER):
                    continue
                f = (g if g in EIGEN else "", f)
                n = self.zahl.get(f)
                if not n or len(n) == 1 and n.get(selbst) == 1:
                    continue
                stimmen.append((*self.punkte[f], n))
            if not stimmen:
                continue
            stark, mittel = GEWICHTE[g]
            erste = max(range(len(stimmen)), key=lambda i: stimmen[i][1])
            for i, (punkte, _, n) in enumerate(stimmen):
                gewicht = mittel / len(stimmen) + (stark if i == erste else 0)
                for c, x in punkte.items():
                    if c == selbst:
                        x = math.log((n[c] - 1) / (GLATT * self.grund[c]) + 1)
                    wert[c] += gewicht * x
        for c, p in self.seite.get(k, {}).items():
            if c in self.grund:
                wert[c] += SEITE * math.log(1 + p / .004)
        hoch = max([*wert.values(), 0.0])
        roh = {c: math.exp(v - hoch) for c, v in wert.items()}
        teiler = sum(roh.values()) + math.exp(-hoch) * max(1, ANDERE - len(roh))
        return {c: v / teiler for c, v in roh.items() if v / teiler > 1e-9 or c == self.angabe[k]}

    def _treue_messen(self):
        """Wie oft stimmt die Angabe je Land? Gezaehlt nur, wo harte Belege klar dafuer oder dagegen sprechen."""
        gut, schlecht = Counter(), Counter()
        for k, a in self.angabe.items():
            if a:
                nah = sum(v for c, v in self.hart[k].items() if verwandt(c, a))
                gut[a] += nah > .5
                schlecht[a] += nah < .03 and max(self.hart[k].values(), default=0) > .95
        self.treue = {a: min(.995, (gut[a] + 6) / (gut[a] + schlecht[a] + 6.2)) for a in set(self.angabe.values()) if a}

    def _bewerten(self, k):
        p, a = self.belegt[k], self.angabe[k]
        if a:
            r = self.treue[a]
            faktor = r / (1 - r) * (ANDERE - 1)
            teiler = sum(v * (faktor if c == a else 1) for c, v in p.items()) + max(0, 1 - sum(p.values()))
            p = {c: v * (faktor if c == a else 1) / teiler for c, v in p.items()}
        if not p:
            return "", 0.0, {}
        c = max(p, key=p.get)
        return c, p[c], p

    def direkt(self, k):
        """Belege, die ein Land ausdruecklich nennen, je Quelle."""
        m, d = self.merkmale[k], defaultdict(set)
        for g, art, quelle in (("ort", "k:", "ort"), ("ort", "o:", "ort"), ("web", "e:", "web"), ("strom", "e:", "strom"), ("name", "o:", "name")):
            d[quelle] |= {f[2:] for f in m.get(g, ()) if f[:2] == art}
        if {"c:K4", "c:W4"} & set(m.get("ruf", ())):  # Rufzeichen wie KEXP oder WNYC
            d["ruf"].add("US")
        for f in m.get("kontakt", ()):
            _, quelle, laender = f.split(":")
            d[quelle] |= set(laender.split("|"))
        return d

    def _punkte(self, k, c, d):
        """Wie viele unabhaengige Quellen nennen dieses Land?"""
        n = sum(STIMMEN[q] / (2 if len(laender) > 1 and q != "ort" else 1) for q, laender in d.items() if any(verwandt(x, c) for x in laender))
        p = self.seite.get(k, {})
        text = sum(v for x, v in p.items() if verwandt(x, c))
        n += .75 if text >= .97 else .5 if text >= .8 else .25 if text >= .5 else 0
        return n + (.5 if n < 2 and self._anbieter(k, c, ("web",)) else 0)

    def entscheiden(self, k):
        """Liefert (Landescode oder leer, Sicherheit, Art)."""
        a, (c, p, alle) = self.angabe[k], self.ergebnis[k]
        d, belegt = self.direkt(k), self.belegt[k]
        nah = sum(v for x, v in alle.items() if a and verwandt(x, a))
        b = max((x for x in belegt if not a or not verwandt(x, a)), key=belegt.get, default="")
        fuer = self._punkte(k, a, d) if a else 0
        gegen = self._punkte(k, b, d) if b else 0
        vertraut = a and self.treue[a] >= .9
        # Mehrere unabhaengige Quellen nennen ein anderes Land als die Angabe: Das wiegt mehr
        if a and b and gegen - fuer >= (1.5 if vertraut else 1) and belegt[b] >= .85:
            return b, belegt[b], "verschoben"
        if a and b and not fuer and (gegen >= 1 or gegen >= .75 and not vertraut) and belegt[b] >= .97:
            return b, belegt[b], "verschoben"
        if a and not fuer and b and belegt[b] >= .99 and self.seite.get(k, {}).get(b, 0) >= .5:
            return "", p, "unklar"  # nichts spricht fuer die Angabe, die Webseite und alle uebrigen Belege fuer ein anderes Land
        if a in LEER and not fuer:  # unbewohnt: zum Spass oder aus Versehen gewaehlt
            return "", p, "unklar"
        if a and (fuer >= .5 or nah >= BEHALTEN):
            return a, max(nah, BEHALTEN), "bestaetigt"
        if c and c != a and p >= VERSCHIEBEN and (gegen >= .5 or self._anbieter(k, c)) and (not vertraut or self.hart[k].get(c, 0) >= .6 and gegen >= 1):
            return c, p, "verschoben" if a else "ergaenzt"
        if vertraut and max((v for x, v in alle.items() if not verwandt(x, a)), default=0) < .9:
            return a, nah, "ohne Gegenbeleg"
        return "", p, "unklar"

    def _anbieter(self, k, c, gruppen=("web", "strom")):
        """Sendet der Anbieter fast nur aus diesem Land?"""
        for g in gruppen:
            fs = self.merkmale[k].get(g, ())
            if any(f.startswith(("h:cdn", "h:static", "h:assets", "h:img", "h:image")) for f in fs):
                continue
            for f in fs:
                if f[2:] in PORTALE:
                    continue
                n = self.zahl.get(("", f)) if f.startswith("d:") else None
                if n and sum(n.values()) >= 5 and n[c] >= .9 * sum(n.values()):
                    return True
        return False


# ---------------------------------------------------------------- Anwenden

def korrekturen_laden():
    """Zeilen: Suchtext;Landescode. Gesucht wird in Name, Adressen und Webseite. Ohne Code: Ohne Landesangabe."""
    if not KORREKTUREN.exists():
        return []
    with open(KORREKTUREN, encoding="utf-8-sig", newline="") as f:
        return [(z[0].strip().lower(), z[1].strip().upper()) for z in csv.reader(f, delimiter=";")
                if len(z) > 1 and z[0].strip() and z[0] != "Suchtext"]


def gleicher_strom(alle, z, ergebnis):
    """Sender ohne Land: Steht derselbe Strom (Adresse ohne Anhaengsel) oder der ganze Server
    (ab vier Sendern) sonst nur in einem einzigen Land, gilt dieses. Trifft in rund 99 % der Faelle zu."""
    def stellen(s):
        for url in s["urls"]:
            u = urlsplit(url)
            if u.hostname and "cdnstream" not in u.hostname:
                yield u.hostname, 4
                if len(u.path) > 8:
                    yield u.netloc + u.path, 1
    laender = defaultdict(Counter)
    for k, s in alle.items():
        if ergebnis[k][0]:
            for stelle, _ in set(stellen(s)):
                laender[stelle][ergebnis[k][0]] += 1
    neu = {}
    for k, s in alle.items():
        if not ergebnis[k][0] and ergebnis[k][2] != "korrigiert":
            passt = {next(iter(laender[x])) for x, n in stellen(s) if len(laender[x]) == 1 and sum(laender[x].values()) >= n}
            if len(passt) == 1:
                neu[k] = passt.pop(), .95, "gleicher Server"
    ergebnis.update(neu)


def zuordnen(alle):
    """Setzt land und landescode jedes Senders neu. Die urspruengliche Angabe bleibt in land_angabe erhalten."""
    namen = defaultdict(Counter)
    for s in alle.values():
        if s["landescode"] and s["land"]:
            namen[s["landescode"]][s["land"]] += 1
    z, fest, arten, bericht = Zuordnung(alle), korrekturen_laden(), Counter(), []
    ergebnis = {}
    for k, s in alle.items():
        code, sicherheit, art = z.entscheiden(k)
        if fest:
            text = " ".join([s["name"], s["homepage"], *s["urls"]]).lower()
            for suche, c in fest:
                if suche in text:
                    code, sicherheit, art = c, 1.0, "korrigiert"
        ergebnis[k] = code, sicherheit, art
    gleicher_strom(alle, z, ergebnis)
    for k, s in alle.items():
        code, sicherheit, art = ergebnis[k]
        a = z.angabe[k]
        arten[art] += 1
        s["land_angabe"], s["landescode"] = a, code
        s["land"] = namen[code].most_common(1)[0][0] if namen.get(code) else code
        lage = {f[2:] for f in z.merkmale[k].get("ort", ()) if f[:2] == "k:"}
        s["ort_passt"] = not lage or not code or any(verwandt(x, code) for x in lage)
        # Afghanistan und "classical" waren bei Radio Browser offenbar vorausgewaehlt (54 von 70 falschen).
        # Stimmt das Land nicht, wurde auch das Genre nie gewaehlt.
        if a == "AF" and code != a and s["genres"] == ["classical"] and not re.search("klassi|classi", s["name"].lower()):
            s["genres"] = []
        if code != a:
            bericht.append([s["name"], a, code, f"{sicherheit:.2f}", art, s["urls"][0], s["homepage"]])
    with open(DATEN / "laender_geaendert.csv", "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["Name", "Angabe", "Neu", "Sicherheit", "Art", "Adresse", "Homepage"])
        for zeile in sorted(bericht, key=lambda x: (x[1], x[2], x[0].lower())):
            w.writerow(["'" + str(x) if str(x)[:1] in "=+-@" else x for x in zeile])
    print("Laender: " + ", ".join(f"{n} {art}" for art, n in arten.most_common()))
    print("  Alle Aenderungen stehen in daten/laender_geaendert.csv")


def main():
    datei = DATEN / "gesammelt.json"
    with open(datei, encoding="utf-8") as f:
        daten = json.load(f)
    zuordnen(daten["sender"])
    neu = datei.with_suffix(".neu")
    with open(neu, "w", encoding="utf-8") as f:
        json.dump(daten, f, ensure_ascii=False)
    os.replace(neu, datei)


if __name__ == "__main__":
    main()
