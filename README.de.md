<p align="center">
  <img src="docs/icon.png" width="128" alt="WorldRadio">
</p>

<h1 align="center">WorldRadio</h1>

<p align="center">
  <b>Hör die Welt – auf einer Karte.</b><br>
  66.000 Radiosender · Playlisten · gemerkte Lieder · Einschlaftimer
</p>

<p align="center">
  <a href="README.md">English</a> · <b>Deutsch</b>
</p>

<p align="center">
  <img alt="Plattform" src="https://img.shields.io/badge/Plattform-Android%208%2B-143142">
  <img alt="Sender" src="https://img.shields.io/badge/Sender-66.000%2B-c83820">
  <img alt="Lizenz" src="https://img.shields.io/badge/Lizenz-Apache--2.0-4c7a8c">
</p>

---

WorldRadio spielt Internetradio aus fast jedem Land. Zoome in die Karte oder blättere in der Liste, tippe
einen Sender an und drück auf Abspielen. Ohne Konto und ohne Werbung der App selbst.

Entwickelt von **Aaron Kreis ([aaron.de](https://aaron.de))**.

### Download
Die neueste APK liegt unter [Releases](https://github.com/netperformance/WorldRadio/releases) (≈ 12 MB),
siehe [Installation](#installation).

<p align="center">
  <img src="docs/screens/de/2_laender.png" width="230" alt="Länder">
  <img src="docs/screens/de/1_karte.png" width="230" alt="Weltkarte">
  <img src="docs/screens/de/4_player.png" width="230" alt="Player">
</p>

## Inhalt
- [Funktionen](#funktionen)
- [Screenshots](#screenshots)
- [Datenschutz](#datenschutz)
- [Woher die Sender kommen](#woher-die-sender-kommen)
- [Voraussetzungen](#voraussetzungen)
- [Installation](#installation)
- [Eigene Listen importieren](#eigene-listen-importieren)
- [Selbst bauen](#selbst-bauen)
- [Senderliste erstellen](#senderliste-erstellen)
- [Aufbau des Projekts](#aufbau-des-projekts)
- [Lizenz](#lizenz)

## Funktionen
- **Weltkarte und Länderliste** – vom Land bis zum einzelnen Sender hineinzoomen. Ein Tipp zeigt nur Infos, abgespielt wird erst mit dem Knopf.
- **Playlisten** – Favoriten und beliebig viele eigene Listen.
- **Eigene Senderlisten importieren** – als M3U oder im WorldRadio-Format, siehe [Eigene Listen importieren](#eigene-listen-importieren).
- **Gemerkte Lieder** – den laufenden Titel merken und später bei Spotify oder YouTube suchen.
- **Lautstärke angleichen** – laute Sender und laute Werbung werden leiser. Auf Wunsch ist alles gleich laut.
- **Schnell durchzappen** – der nächste Sender wird vorgeladen.
- **Spielt weiter** – fällt ein Sender aus, übernimmt der nächste aus der Liste.
- **Zufallsreise** – von Land zu Land, durch die ganze Welt, durch Europa oder nur mit Tanzmusik.
- **Einschlaftimer** – blendet langsam aus.
- **Sender ausblenden**, die du nie wieder sehen willst, und die Tonqualität auswählen.
- **Bedienung auf dem Sperrbildschirm, dunkles Aussehen, Deutsch und Englisch.**

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screens/de/2_laender.png" width="220" alt="Länder"><br><b>Länder</b><br>A bis Z oder nach Anzahl</td>
    <td align="center"><img src="docs/screens/de/1_karte.png" width="220" alt="Weltkarte"><br><b>Weltkarte</b><br>Sender je Land</td>
    <td align="center"><img src="docs/screens/de/8_reise.png" width="220" alt="Zufallsreise"><br><b>Zufallsreise</b><br>Die Welt entdecken</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screens/de/4_player.png" width="220" alt="Player"><br><b>Player</b><br>Die Karte folgt dem Sender</td>
    <td align="center"><img src="docs/screens/de/10_player_dunkel.png" width="220" alt="Dunkel"><br><b>Dunkel</b><br>Oder wie das Handy</td>
    <td align="center"><img src="docs/screens/de/5_timer.png" width="220" alt="Einschlaftimer"><br><b>Einschlaftimer</b><br>15 bis 120 Minuten</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screens/de/6_playlisten.png" width="220" alt="Playlisten"><br><b>Playlisten</b><br>Deine eigenen Sender</td>
    <td align="center"><img src="docs/screens/de/7_lieder.png" width="220" alt="Gemerkte Lieder"><br><b>Gemerkte Lieder</b><br>Später wiederfinden</td>
    <td align="center"><img src="docs/screens/de/9_einstellungen.png" width="220" alt="Einstellungen"><br><b>Einstellungen</b><br>Lautstärke, Aussehen, Sprache</td>
  </tr>
</table>

*Die Bilder entstehen aus dem Code der App. Die Liedtitel sind erfunden (`ReadmeBilder`).*

## Datenschutz
- **Kein Konto, keine Auswertung, keine Werbung der App.** Sender können eigene Werbung ausstrahlen.
- **Playlisten, Lieder und Einstellungen bleiben auf dem Handy.**
- **Importierte Listen bleiben auf dem Handy** und sind auch von der Cloud-Sicherung des Handys ausgenommen.
- **Verbindungen:** Die App verbindet sich direkt mit dem gespielten und dem vorgeladenen nächsten Sender. Diese sehen deine IP-Adresse, wie bei jedem Webradio.
  Die Senderliste wird aus den Releases dieses Projekts aktualisiert.
- **Der Standort** ist freiwillig und dient nur dazu, die Karte beim Tipp auf den Zielknopf auszurichten.

## Woher die Sender kommen
Die Liste entsteht aus offenen Verzeichnissen: [Radio Browser](https://www.radio-browser.info),
[IPRD](https://github.com/iprd-org/iprd), [recommended-radio-streams](https://github.com/deroverda/recommended-radio-streams)
und dem [Icecast Directory](https://dir.xiph.org). Jeder Stream wird geprüft, bevor er in die Liste kommt.

In den Verzeichnissen steht oft das falsche Land. WorldRadio vergleicht jede Angabe deshalb mit weiteren Belegen:
Adresse, Text, Vorwahl und Anschrift der Webseite, Sprache, Koordinaten, Ortsnamen, verwandte Sender und Wikidata. Klar falsche Angaben werden korrigiert.
Sender ohne belegbares Land stehen unter „Ohne Landesangabe“. Das ist sehr zuverlässig, aber nicht fehlerfrei.

## Voraussetzungen
| | |
|---|---|
| Android | 8.0 oder neuer (API 26+) |
| Speicher | ≈ 12 MB Download |
| Internet | WLAN oder Mobilfunk, 1 Stunde mit 128 kbit/s braucht ≈ 58 MB |

## Installation
1. `WorldRadio-<Version>.apk` unter [Releases](https://github.com/netperformance/WorldRadio/releases) herunterladen.
2. Auf dem Handy öffnen und die Installation aus dieser Quelle erlauben.
3. WorldRadio starten und ein Land auswählen, oder dich von der Zufallsreise überraschen lassen.

Neue Versionen lassen sich über die alte installieren, Playlisten und Einstellungen bleiben erhalten.

## Eigene Listen importieren
Du hast eine eigene Senderliste? Kopiere die Datei aufs Handy und dann in WorldRadio:

1. **Einstellungen › Eigene Listen** öffnen.
2. **Liste importieren** antippen und die Datei auswählen.

Die Sender verhalten sich danach wie alle anderen: Länderliste, Karte, Suche, Playlisten, Player und Zufallsreise.

- **Formate:** M3U-Listen und WorldRadio-Listen (`.tsv.gz`, siehe [Senderliste erstellen](#senderliste-erstellen)).
- **Nichts doppelt:** Sender, deren Adresse die App schon kennt, werden übersprungen.
- **Aktualisieren:** Eine Liste mit demselben Dateinamen ersetzt die vorige.
- **Entfernen:** Den Papierkorb neben der Liste antippen. Sender in deinen Playlisten bleiben dort stehen.
- **Kein Land angegeben?** Solche Sender stehen unter „Ohne Landesangabe“ und in der Suche, aber nicht auf der Karte oder in der Zufallsreise. In M3U-Dateien liest
  die App das Land aus `tvg-country="DE"` oder aus einem `group-title`, der ein Ländername ist. Jeder andere `group-title` gilt als Genre.
- **Grenze:** zusammen 500.000 importierte Sender.

Importierte Sender werden nicht geprüft. Ob sie spielen, hängt von deiner Liste ab.

## Selbst bauen
Nötig sind JDK 17 oder neuer und das Android SDK. Den Ordner `app` in Android Studio öffnen, oder:
```bash
cd app
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

**Signieren** (freiwillig): `keystore/keystore.properties` anlegen (wird von Git ignoriert)
```properties
storeFile=worldradio.jks
storePassword=…
keyAlias=…
keyPassword=…
```
Ohne diese Datei erzeugt `assembleRelease` eine unsignierte APK.

**Screenshots:** `./gradlew testDebugUnitTest --tests '*ReadmeBilder*' -Preadme=../docs`

## Senderliste erstellen
Python 3.10 oder neuer, ohne Zusatzpakete:
```bash
python sender_sammeln.py     # Sender sammeln und ihre Länder prüfen
python sender_pruefen.py     # Streams testen und die Listen schreiben
```
Das Ergebnis `senderliste.tsv.gz` ist die Liste der App (`app/src/main/assets/senderliste.bin`).
Jedes geänderte Land steht in `daten/laender_geaendert.csv`. Eigene Korrekturen kommen in
`land_korrekturen.csv` (Suchtext;Landescode) und haben immer Vorrang.

`sender_doppelt.py` fasst Einträge zusammen, die derselbe Sender sind. Die übrigen Adressen springen ein, wenn eine ausfällt.
Einzelne Fälle stehen in `gleiche_sender.csv` (Adresse;Adresse;ja oder nein).

## Aufbau des Projekts
```
app/src/main/kotlin/de/worldradio/app/
  Radio.kt, RadioService.kt   Wiedergabe, Vorladen, Ausfälle, Sperrbildschirm
  Leveler.kt                  Lautstärke angleichen
  Catalog.kt, Update.kt       Senderliste und ihre Aktualisierung
  Import.kt                   Eigene Senderlisten
  Store.kt                    Playlisten, Lieder, Einstellungen
  ui/                         Oberfläche mit Jetpack Compose und die Karte
sender_*.py                   Sender sammeln, zuordnen, prüfen und packen
orte.tsv.gz                   Ortsnamen (GeoNames)
orte_genres.csv               Orte und Genres, die in den Quellen fehlen
landesmitten.txt              Mittelpunkte der Länder, gelten nie als Ort
webbelege.json.gz             Hinweise auf das Land aus Webseiten der Sender, Wikidata, laut.fm und zeno.fm
docs/                         Icon und Bilder
```

## Lizenz
© 2026 Aaron Kreis ([aaron.de](https://aaron.de)).

Steht unter der [Apache License 2.0](LICENSE). Bei Weitergabe müssen die Datei [NOTICE](NOTICE)
und der Copyright-Hinweis erhalten bleiben.

Fremde Software und Daten: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
