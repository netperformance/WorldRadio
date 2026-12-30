#!/usr/bin/env python3
"""Fasst Eintraege zusammen, die derselbe Sender sind, nur mit anderer Adresse oder Tonqualitaet.

sender_packen.py ruft das bei jeder neuen Senderliste auf. Im Zweifel bleiben Eintraege getrennt.
Zusammengelegt wird nur innerhalb eines Landes und nur mit einem Beleg:
  - dieselbe Adresse, nur mit anderem Format, anderer Bitrate oder anderen Zusaetzen, oder
  - derselbe Name und dazu dieselbe Webseite, dasselbe Logo, derselbe eigene Server oder ein eindeutiger Name in den Adressen.
Dagegen sprechen verschiedene Orte oder Regionen und verschiedene Programme auf demselben Server.

Einzelne Faelle stehen in gleiche_sender.csv: Adresse;Adresse;ja oder nein. Das hat Vorrang.
Braucht nur Python ab 3.10, keine Zusatzpakete.
"""
import math
import re
from collections import Counter, defaultdict
from difflib import SequenceMatcher
from itertools import combinations
from pathlib import Path
from urllib.parse import unquote, urlsplit

from sender_laender import glatt

VON_HAND = Path(__file__).resolve().with_name("gleiche_sender.csv")
KLEINES_LAND = 100  # In einem Land mit so wenigen Sendern heissen nicht zwei verschiedene gleich.
# Hier stehen viele verschiedene Sender, auch gleichnamige aus verschiedenen Staedten.
PORTALE = {"iheart.com", "audacy.com", "radio.com", "tunein.com", "radio.net", "radio.de", "radio.fr", "radio.garden", "onlineradiobox.com",
           "facebook.com", "fb.com", "instagram.com", "twitter.com", "x.com", "youtube.com", "google.com", "googleusercontent.com", "gstatic.com",
           "wikipedia.org", "wikimedia.org", "phonostar.de", "mytuner-radio.com", "streema.com", "radioguide.fm", "blogspot.com", "wordpress.com",
           "wixsite.com", "github.io", "radio-browser.info", "ui-avatars.com", "live365.com", "zeno.fm", "laut.fm", "streamtheworld.com",
           "apple.com", "spotify.com", "linktr.ee", "radioplayer.co.uk", "radioking.com", "airtime.pro", "caster.fm", "listen2myradio.com",
           "amazonaws.com", "cloudfront.net", "akamaized.net", "cumulusmedia.com", "townsquaremedia.com", "play.google.com", "vtuner.com"}
ZWEITE = {"co", "com", "org", "net", "ac", "gov", "gob", "gov", "edu", "or", "ne", "go", "in"}
FORMAT = re.compile(r"^(mp3|mp2|aac|aacp|he|heaac|lc|ogg|opus|flac|hls|hq|lq|hd|sd|hi|lo|hifi|high|low|mid|medium|best|good|stereo|mono|\d{1,3}k?(bps|kbps|kbit)?|"
                    r"stream\d?|streams|live\d?|listen|playlist|master|index|icecast|shoutcast|radio|audio|play|player|proxy|public|main|m3u8?|pls|asx|xspf|livx|mp|"
                    r"chunklist|web|webradio|radiobrowser|direct|http|https|er|app|sc|cdn|edge|raw|v\d|hi?res|lossless|q\d[a-z]?)$")
IM_NAMEN = re.compile(r"[\[(]?\b(\d{2,3}\s?k(bps|bit/?s?|b/s)?|mp3|aac\+?|aacp|ogg|opus|flac|hls|\d{2,3}\s?kbit/s)(?=\W|$)[\])]?", re.I)


def domain(adresse):
    teile = (urlsplit(adresse if "//" in adresse else "//" + adresse).hostname or "").removeprefix("www.").split(".")
    if all(t.isdigit() for t in teile):
        return ".".join(teile)
    return ".".join(teile[-3:] if len(teile) > 2 and teile[-2] in ZWEITE and len(teile[-1]) == 2 else teile[-2:])


def ohne_format(name):
    return IM_NAMEN.sub(" ", name)


def fest(text):
    return "".join(re.findall(r"\w+", glatt(text).replace("+", " plus "))).replace("_", "")


def andere_ausgabe(a, b):
    """swr1bw und swr1rp: gleicher Anfang, anderes Kuerzel am Ende. swr1bw und swr1bw-hq sind dagegen gleich."""
    a, b = (re.sub(r"(hq|hd|sd|aacp?|mp3|high|low|hi|lo|hifi|midfi)$", "", re.sub(r"\d+k?$", "", w)) for w in (a, b))
    n = next((i for i, (p, q) in enumerate(zip(a, b)) if p != q), min(len(a), len(b)))
    return n >= 3 and 0 < len(a) - n <= 3 and 0 < len(b) - n <= 3


def aehnlich(a, b):
    return a in b or b in a or SequenceMatcher(None, a, b).ratio() >= .6


class Eintrag:
    """Alles, was zum Vergleichen gebraucht wird."""

    def __init__(self, nr, s, zeile, landnamen):
        self.nr, self.land, self.name = nr, zeile[2], zeile[1]
        self.url = s["url"]
        weiter = re.search(r"\?url=(https?(?::|%3A).+)", s["url"], re.I)  # ein Dienst reicht nur den Ton eines anderen durch
        adresse = unquote(weiter[1]) if weiter else s["url"]
        u = urlsplit(adresse)
        self.host, self.server = (u.hostname or "").removeprefix("www."), domain(adresse)
        pfad = re.sub(r"/;.*$|;$", "", unquote(u.path)).rstrip("/")
        pfad = re.sub(r"/(listen|playlist|index|master)\.(pls|m3u8?|asx|xspf)$|\.(pls|m3u8?|asx|xspf)$", "", pfad, flags=re.I)
        # Genau dieselbe Adresse, nur http statt https, eine Liste statt des Tons oder Zusaetze hinter dem Fragezeichen
        port = u.port if u.port not in (80, 443) else None
        self.adresse = (self.host, port, pfad.lower()) if (len(pfad) > 3 or port) and not re.search(r"\.(php|aspx?|cgi)", pfad) else None
        self.frage = u.query
        worte = [w for w in re.split(r"[^a-z0-9]+", glatt(pfad.lower()).lower()) if w]
        if self.server in ("laut.fm",):  # der Sender steht im Pfad oder vor der Domain
            worte = worte[:1]
        self.kanal = [w for w in worte if not FORMAT.match(w)]
        self.unter = self.host[:-len(self.server)].strip(".")
        rein = ohne_format(self.name)
        self.gleich = fest(rein) or fest(self.name)
        ohne_land = " ".join(w for w in glatt(rein).split() if w not in landnamen)
        self.kern = fest(ohne_land) or self.gleich
        # Nur der Rufname, ohne Frequenz und Zusaetze: "Radio Norte" und "Radio Norte 105.5 FM"
        rest = [w for w in re.findall(r"\w+", ohne_land) if not re.fullmatch(r"radio|fm|am|mhz|khz|online|live|the|official|\d+", w)]
        self.ruf = "".join(rest)
        self.zahlen = set(re.findall(r"\d+", ohne_land))
        self.seite = domain(s.get("homepage") or "")
        h = urlsplit(s.get("homepage") or "")
        self.seite_ganz = self.seite + h.path.rstrip("/").lower() if len(h.path) > 2 else ""
        self.logo = s.get("logo") or ""
        self.region = fest(zeile[3])
        self.ort = (float(zeile[4]), float(zeile[5])) if zeile[4] else None
        self.sprachen = {x.lower() for x in s.get("sprachen") or []}
        self.text = fest(self.host + pfad + " " + (s.get("homepage") or ""))


def landesnamen(sender):
    """Landesname auf Deutsch aus der Liste, dazu Kuerzel und die ueblichen englischen Namen."""
    namen = defaultdict(set)
    for s in sender:
        if s["landescode"]:
            namen[s["landescode"]].update(glatt(s["land"]).split())
    for zeile in ("DE deutschland germany", "AT austria osterreich", "CH switzerland schweiz suisse", "FR france frankreich", "IT italia italy", "ES espana spain",
                  "BR brasil brazil", "MX mexico", "PL polska poland", "RO romania", "GR greece hellas", "TR turkiye turkey", "RU russia", "NL nederland netherlands",
                  "BE belgium belgie belgique", "ZA africa", "KE kenya", "ZM zambia", "RW rwanda", "TZ tanzania", "UG uganda", "HR croatia hrvatska", "RS serbia srbija"):
        cc, *n = zeile.split()
        namen[cc].update(n)
    return {cc: {w for w in n if len(w) > 3} for cc, n in namen.items()}


def gruppen(sender, zeilen):
    """Liefert Listen von Nummern, die derselbe Sender sind."""
    namen = landesnamen(sender)
    alle = [Eintrag(i, s, z, namen.get(z[2], ())) for i, (s, z) in enumerate(zip(sender, zeilen))]
    je_land = Counter(e.land for e in alle)
    seiten, server_seiten, server_namen, logos = defaultdict(set), defaultdict(set), defaultdict(set), defaultdict(set)
    seiten_server, kennungen = defaultdict(set), defaultdict(set)
    for e in alle:
        seiten[e.seite].add(e.kern)
        seiten_server[e.seite].add(e.server)
        server_namen[e.server].add(e.kern)
        if e.seite:
            server_seiten[e.server].add(e.seite)
        logos[e.logo].add(e.kern)
        for w in e.kanal:
            if len(w) >= 6:
                kennungen[w].add(e.kern)
    # Ein Verzeichnis nennt sehr viele Sender von sehr vielen Servern, eine eigene Webseite nicht.
    portal = {d for d in seiten if d in PORTALE or len(seiten[d]) > 25 and len(seiten_server[d]) > 12}
    anbieter = {d for d in server_namen if d in PORTALE or len(server_namen[d]) > 12 and len(server_seiten[d]) > 8}

    def dagegen(a, b):
        eigene = a.seite and a.seite == b.seite and len(seiten[a.seite]) <= 3
        if a.ort and b.ort and 111 * math.hypot(a.ort[0] - b.ort[0], (a.ort[1] - b.ort[1]) * math.cos(math.radians(a.ort[0]))) > 50 and not eigene:
            return True
        if a.region and b.region and a.region != b.region and not aehnlich(a.region, b.region) and not eigene:
            return True
        if a.server == b.server:
            # Zwei Programme desselben Hauses: beide Adressen nennen ein Wort, aber nicht dasselbe.
            x, y = ["".join(w for w in e.kanal if len(w) > 2 and sum(c.isdigit() for c in w) <= 2 and re.search("[aeiou]", w)) for e in (a, b)]
            if len(x) > 3 and len(y) > 3 and not aehnlich(x, y):
                return True
            # Regionalausgaben unterscheiden sich in einer Zahl oder einem kurzen Wort: p1_ab, p1_cd
            if a.kanal and b.kanal and len(a.kanal) == len(b.kanal) and a.kanal != b.kanal and a.host == b.host \
                    and all(p == q or len(p) <= 3 and len(q) <= 3 or andere_ausgabe(p, q) for p, q in zip(a.kanal, b.kanal)):
                return True
        return False

    def beleg(a, b):
        """Warum die beiden derselbe Sender sind, oder None."""
        if a.adresse and a.adresse == b.adresse and (a.frage == b.frage or not (a.frage and b.frage) or a.gleich == b.gleich):
            if a.kern == b.kern or aehnlich(a.kern, b.kern):
                return "Adresse"
        if a.kern != b.kern:
            # Nur ein Zusatz im Namen ist anders: Das reicht allein mit der eigenen Webseite, die sonst niemand nennt.
            if len(a.ruf) >= 4 and a.ruf == b.ruf and (a.zahlen <= b.zahlen or b.zahlen <= a.zahlen) and a.seite and a.seite == b.seite \
                    and a.seite not in portal and len(seiten[a.seite]) <= 3:
                return "Rufname und Webseite"
            return None
        if a.server == b.server and a.kanal and a.kanal == b.kanal and (a.server in anbieter or a.unter == b.unter or a.gleich == b.gleich) and len("".join(a.kanal)) > 3:
            return "Kanal"
        if any(w in b.kanal and len(kennungen[w]) <= 3 for w in a.kanal if len(w) >= 6):  # dieselbe Kennung bei einem zweiten Anbieter
            return "Kanal"
        if a.kern != a.gleich or b.kern != b.gleich:
            if a.gleich != b.gleich and not (a.seite and a.seite == b.seite and a.seite not in portal) and je_land[a.land] > KLEINES_LAND:
                return None
        if a.seite_ganz and a.seite_ganz == b.seite_ganz and a.seite not in ("google.com",):
            return "Webseite"
        if a.seite and a.seite == b.seite and a.seite not in portal:
            return "Webseite"
        if a.logo and a.logo == b.logo and len(logos[a.logo]) <= 3:
            return "Logo"
        if a.server == b.server and a.server not in anbieter:
            return "Server"
        # Die Webseite des einen ist der Server des anderen.
        if a.seite and a.seite == b.server and b.server not in anbieter or b.seite and b.seite == a.server and a.server not in anbieter:
            return "Server"
        wort = re.sub(r"radio|fm|^the", "", a.kern)
        # Zwei eigene, verschiedene Webseiten: vermutlich zwei Sender, die zufaellig gleich heissen.
        zwei = a.seite and b.seite and a.seite != b.seite and not {a.seite, b.seite} & (portal | anbieter)
        if len(wort) >= 8 and not zwei and wort in a.text and wort in b.text and not (a.sprachen and b.sprachen and not a.sprachen & b.sprachen):
            return "Name in beiden Adressen"
        if je_land[a.land] <= KLEINES_LAND and a.land:
            return "kleines Land"
        return None

    von_hand = {}
    if VON_HAND.exists():
        nummer = {e.url: e.nr for e in alle}
        for zeile in VON_HAND.read_text(encoding="utf-8-sig").splitlines():
            t = [x.strip() for x in zeile.split(";")]
            if len(t) >= 3 and t[0] in nummer and t[1] in nummer:
                von_hand[frozenset((nummer[t[0]], nummer[t[1]]))] = t[2].lower() == "ja"
    toepfe = defaultdict(set)
    for e in alle:
        toepfe[e.land, "n", e.kern].add(e.nr)
        toepfe[e.land, "r", e.ruf, e.seite].add(e.nr)
        if e.adresse:
            toepfe[e.land, "a", e.adresse].add(e.nr)
    rang = ["von Hand", "Adresse", "Kanal", "Webseite", "Logo", "Server", "Name in beiden Adressen", "Rufname und Webseite", "kleines Land"]
    paare = {}
    for topf in toepfe.values():
        if len(topf) > 1:
            for i, j in combinations(sorted(topf), 2):
                if (i, j) not in paare and (b := beleg(alle[i], alle[j])):
                    paare[i, j] = b
    for p, ja in von_hand.items():
        if ja:
            paare[tuple(sorted(p))] = "von Hand"
    teil = {}
    gruppe = lambda i: teil.setdefault(i, [i])
    gruende = {}
    for (i, j), b in sorted(paare.items(), key=lambda p: (rang.index(p[1]), p[0])):
        g, h = gruppe(i), gruppe(j)
        if g is h:
            continue
        streng = b not in ("Adresse", "von Hand")
        if any(von_hand.get(frozenset((x, y))) is False or streng and dagegen(alle[x], alle[y]) for x in g for y in h):
            continue
        g.extend(h)
        for x in h:
            teil[x] = g
        gruende.setdefault(id(g), []).append(b)
    fertig = {id(g): sorted(g) for g in teil.values() if len(g) > 1}
    return [(g, gruende.get(k, [])) for k, g in fertig.items()]


def reihenfolge(z):
    """Beste Tonqualitaet zuerst. Verlustfrei kommt nach sehr gut, weil es unterwegs sehr viele Daten verbraucht."""
    stufe = {"3": 0, "4": 1, "2": 2, "1": 3, "0": 4}[z[9]]
    return stufe, z[7] == "HLS", "?" in z[0], not z[0].startswith("https"), -int(z[8] or 0), len(z[0]), z[0]


def zusammenfassen(sender, zeilen):
    """Ein Eintrag je Sender. Das elfte Feld nennt die uebrigen Adressen, je Adresse, Format, Bitrate und Stufe."""
    weg, je_grund = set(), Counter()
    for g, gruende in gruppen(sender, zeilen):
        z = sorted((zeilen[i] for i in g), key=reihenfolge)
        erste = zeilen[g[0]]
        namen = Counter(x[1] for x in z)
        name = min(namen, key=lambda n: (ohne_format(n) != n, n.isupper() and len(n) > 5, -namen[n], -len(n), n))
        ort = next((x for x in z if x[4]), None) or next((x for x in z if x[3]), z[0])
        genres = next((x[6] for x in z if x[6]), "")
        weitere = "\x1e".join("\x1f".join((x[0], x[7], x[8], x[9])) for x in z[1:])
        erste[:] = [z[0][0], name, z[0][2], ort[3], ort[4], ort[5], genres, *z[0][7:10], weitere]
        weg.update(g[1:])
        je_grund.update(gruende)
    return [z for i, z in enumerate(zeilen) if i not in weg], je_grund
