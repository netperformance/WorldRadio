<p align="center">
  <img src="docs/icon.png" width="128" alt="WorldRadio">
</p>

<h1 align="center">WorldRadio</h1>

<p align="center">
  <b>Listen to the world – on a map.</b><br>
  66,000 tested radio stations · playlists · saved songs · sleep timer
</p>

<p align="center">
  <b>English</b> · <a href="README.de.md">Deutsch</a>
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208%2B-143142">
  <img alt="Stations" src="https://img.shields.io/badge/stations-66%2C000%2B-c83820">
  <img alt="License" src="https://img.shields.io/badge/license-Apache--2.0-4c7a8c">
</p>

---

WorldRadio plays internet radio from almost every country. Zoom into the map or browse the list, tap a
station and press play. No account, and no ads from the app itself.

Created by **Aaron Kreis ([aaron.de](https://aaron.de))**.

### Download
Get the latest APK from the [Releases](https://github.com/netperformance/WorldRadio/releases) page (≈ 12 MB)
and see [Installation](#installation).

<p align="center">
  <img src="docs/screens/en/1_karte.png" width="230" alt="World map">
  <img src="docs/screens/en/4_player.png" width="230" alt="Player">
  <img src="docs/screens/en/6_playlisten.png" width="230" alt="Playlists">
</p>

## Contents
- [Features](#features)
- [Screenshots](#screenshots)
- [Privacy](#privacy)
- [Where the stations come from](#where-the-stations-come-from)
- [Requirements](#requirements)
- [Installation](#installation)
- [Building from source](#building-from-source)
- [Building the station list](#building-the-station-list)
- [Project structure](#project-structure)
- [License](#license)

## Features
- **World map and country list** – zoom in from countries to single stations. A tap only shows details; playing needs the play button.
- **Playlists** – favourites plus as many lists of your own as you like.
- **Saved songs** – keep the title that is playing and look it up on Spotify or YouTube later.
- **Even volume** – loud stations and loud ads are turned down. Optionally everything plays equally loud.
- **Fast skipping** – the next station is loaded in advance.
- **Keeps playing** – if a station fails, the next one in the list takes over.
- **Random trip** – travel from country to country, worldwide, through Europe or with dance music only.
- **Sleep timer** – fades out softly.
- **Hide stations** you never want to see again, and choose the minimum sound quality.
- **Lock screen controls, dark mode, German and English.**

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screens/en/1_karte.png" width="220" alt="World map"><br><b>World map</b><br>Stations per country</td>
    <td align="center"><img src="docs/screens/en/3_karte_nah.png" width="220" alt="Zoomed in"><br><b>Zoomed in</b><br>Down to single stations</td>
    <td align="center"><img src="docs/screens/en/2_laender.png" width="220" alt="Countries"><br><b>Countries</b><br>A to Z or most stations</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screens/en/4_player.png" width="220" alt="Player"><br><b>Player</b><br>Map follows the station</td>
    <td align="center"><img src="docs/screens/en/10_player_dunkel.png" width="220" alt="Dark mode"><br><b>Dark mode</b><br>Or like your phone</td>
    <td align="center"><img src="docs/screens/en/5_timer.png" width="220" alt="Sleep timer"><br><b>Sleep timer</b><br>15 to 120 minutes</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screens/en/6_playlisten.png" width="220" alt="Playlists"><br><b>Playlists</b><br>Your own stations</td>
    <td align="center"><img src="docs/screens/en/7_lieder.png" width="220" alt="Saved songs"><br><b>Saved songs</b><br>Find them again</td>
    <td align="center"><img src="docs/screens/en/8_reise.png" width="220" alt="Random trip"><br><b>Random trip</b><br>Discover the world</td>
  </tr>
</table>

*The screenshots are rendered from the app's code. Song titles are made up (`ReadmeBilder`).*

## Privacy
- **No account, no analytics, no ads from the app.** Stations may broadcast their own ads.
- **Playlists, songs and settings stay on the phone.**
- **Connections:** the app connects directly to the station you play and to the preloaded next one, so they see your IP address, as with any web radio.
  The station list is updated from this repository's releases.
- **Location** is optional and only used to centre the map when you tap the target button.

## Where the stations come from
The list is built from open directories: [Radio Browser](https://www.radio-browser.info),
[IPRD](https://github.com/iprd-org/iprd), [recommended-radio-streams](https://github.com/deroverda/recommended-radio-streams)
and the [Icecast Directory](https://dir.xiph.org). Every stream is tested before it gets into the list.

Directories often name the wrong country. WorldRadio therefore compares each claim with other evidence: address,
the text, phone code and imprint of the station's website, language, coordinates, place names, related stations and Wikidata. Clearly wrong claims are corrected, and stations
that cannot be placed go to “No country given”. This is very reliable, but not perfect.

## Requirements
| | |
|---|---|
| Android | 8.0 or newer (API 26+) |
| Storage | ≈ 12 MB download |
| Internet | Wi-Fi or mobile data, 1 hour at 128 kbit/s uses ≈ 58 MB |

## Installation
1. Download `WorldRadio-<version>.apk` from the [Releases](https://github.com/netperformance/WorldRadio/releases) page.
2. Open it on your phone and allow installing from this source when asked.
3. Start WorldRadio and pick a country, or let the random trip surprise you.

New versions can be installed over the old one; playlists and settings are kept.

## Building from source
JDK 17 or newer and the Android SDK are required. Open the folder `app` in Android Studio, or:
```bash
cd app
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

**Release signing** (optional): create `keystore/keystore.properties` (gitignored)
```properties
storeFile=worldradio.jks
storePassword=…
keyAlias=…
keyPassword=…
```
Without it `assembleRelease` produces an unsigned APK.

**Screenshots:** `./gradlew testDebugUnitTest --tests '*ReadmeBilder*' -Preadme=../docs`

## Building the station list
Python 3.10 or newer, no extra packages:
```bash
python sender_sammeln.py     # collect stations and check their countries
python sender_pruefen.py     # test the streams and write the lists
```
The result `senderliste.tsv.gz` is the list the app uses (`app/src/main/assets/senderliste.bin`).
Every changed country is listed in `daten/laender_geaendert.csv`. Your own corrections go into
`land_korrekturen.csv` (search text;country code) and always win.

`sender_doppelt.py` merges entries that are the same station. The other addresses step in when one fails.
Single cases go into `gleiche_sender.csv` (address;address;ja or nein, meaning yes or no).

## Project structure
```
app/src/main/kotlin/de/worldradio/app/
  Radio.kt, RadioService.kt   playback, preloading, failures, lock screen
  Leveler.kt                  even volume
  Catalog.kt, Update.kt       station list and its updates
  Store.kt                    playlists, songs, settings
  ui/                         Jetpack Compose screens and the map
sender_*.py                   collect, place, test and pack the stations
orte.tsv.gz                   place names (GeoNames)
landesmitten.txt              centre points of countries, never shown as a place
webbelege.json.gz             country evidence from station websites, Wikidata, laut.fm and zeno.fm
docs/                         icon and screenshots
```

## License
© 2026 Aaron Kreis ([aaron.de](https://aaron.de)).

Licensed under the [Apache License 2.0](LICENSE). When redistributing, keep the [NOTICE](NOTICE)
file and the copyright notice.

Third-party software and data: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
