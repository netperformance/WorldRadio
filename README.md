# WorldRadio

Android app (Android 8+) that plays about 75,000 tested internet radio stations from around the world,
on a map or as a list. No account, no ads in the app. German and English.

<img src="docs/screens.png" width="800" alt="Screens of the app">

## Features
- **World map and country list** – zoom in from countries to single stations. A tap only shows details, playing needs the play button.
- **Playlists, saved songs, recently played, random trip**
- **Even volume** – loud ads and loud stations are turned down before you hear them.
- **Fast skipping** – the next station is preloaded.
- **Failures** – if a station is down, a similar one takes over.
- **Sleep timer, lock screen controls, dark mode**
- **Hide stations** you never want to see again.

## Build the app
Open the folder `app` in Android Studio, or:
```
cd app
./gradlew assembleDebug testDebugUnitTest
```
**Release signing** (optional): create `keystore/keystore.properties` (gitignored) with `storeFile`,
`storePassword`, `keyAlias` and `keyPassword`. Without it `assembleRelease` produces an unsigned APK.

## Build the station list
Python 3.10 or newer, no extra packages:
```
python sender_sammeln.py    # collect stations from open directories
python sender_pruefen.py    # test them and write the lists
```
The result `senderliste.tsv.gz` is the list the app uses (`app/src/main/assets/senderliste.bin`).

## License
© 2026 Aaron Kreis ([aaron.de](https://aaron.de)).

Licensed under the [Apache License 2.0](LICENSE). When redistributing, keep the [NOTICE](NOTICE)
file and the copyright notice. Third-party software and data: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
