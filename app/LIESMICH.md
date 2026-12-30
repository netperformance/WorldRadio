# WorldRadio App

Android App (ab Android 8), geschrieben in Kotlin mit Compose und Media3.

* Öffnen: Android Studio, dann „Open“ und diesen Ordner wählen.
* Bauen: `gradlew assembleRelease`, Ergebnis in `build/outputs/apk/release`
* Testen: `gradlew testDebugUnitTest`, Bilder aller Screens landen in `build/bilder`

Zum Signieren liegt neben diesem Ordner `keystore/keystore.properties` mit `storeFile`, `storePassword`,
`keyAlias` und `keyPassword`. Der Ordner `keystore` wird von Git ignoriert und gehört nie ins Repository.
Ohne ihn baut die App trotzdem, die Release-APK ist dann nur unsigniert.

| Datei | Inhalt |
|---|---|
| `Radio.kt` | Wiedergabe, Vorladen, Ausfälle, Einschlaftimer |
| `SongTitle.kt` | Trennt Liedtitel von Sendernamen |
| `RadioService.kt` | Hintergrund und Sperrbildschirm |
| `Leveler.kt` | Lautstärke angleichen |
| `Catalog.kt`, `Update.kt` | Senderliste, Weltkarte, Aktualisierung über GitHub |
| `Import.kt` | Eigene Senderlisten importieren (WorldRadio-Format, M3U) |
| `Store.kt` | Playlisten, Lieder, Einstellungen |
| `ui/` | alle Screens |

`src/main/assets/senderliste.bin` ist die Ausgabe von `sender_packen.py`, nur umbenannt.
Karte: Natural Earth (gemeinfrei). Schrift: Figtree (SIL Open Font License).

## Lizenz

© 2026 Aaron Kreis (aaron.de). Apache License 2.0, siehe `LICENSE` und `NOTICE` im Hauptordner.
Fremde Bestandteile: `THIRD_PARTY_NOTICES.md`. Die App zeigt alles unter Einstellungen, „Lizenzen“.
