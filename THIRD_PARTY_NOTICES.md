# Third-party notices

WorldRadio — Copyright 2026 Aaron Kreis (aaron.de).

"Shipped" means the component ends up inside the APK; "test" means it is only used to test.

| Component | Use | Author | License | Source |
|---|---|---|---|---|
| AndroidX, Jetpack Compose, WorkManager | shipped | The Android Open Source Project | Apache-2.0 | https://developer.android.com/jetpack |
| Media3 / ExoPlayer | shipped | The Android Open Source Project | Apache-2.0 | https://github.com/androidx/media |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | shipped | JetBrains | Apache-2.0 | https://kotlinlang.org |
| Guava, JSpecify | shipped | Google; The JSpecify Authors | Apache-2.0 | https://github.com/google/guava |
| Figtree font | shipped (`res/font/figtree.ttf`) | The Figtree Project Authors | SIL Open Font License 1.1 (see `licenses/FIGTREE_OFL.txt`) | https://github.com/erikdkennedy/figtree |
| Natural Earth country borders | shipped (`karte_*.bin`) | Natural Earth contributors | Public domain | https://www.naturalearthdata.com |
| GeoNames place names and coordinates | shipped (`senderliste.bin`, city of stations; reduced and assigned to stations), also `orte.tsv.gz` and `orte_genres.csv` in the repository | GeoNames | CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/) | https://www.geonames.org |
| Wikidata | in the repository only (`webbelege.json.gz`, country of stations) | Wikidata contributors | CC0 1.0 | https://www.wikidata.org |
| Radio Browser station data | shipped (`senderliste.bin`) | Radio Browser community | Open data | https://www.radio-browser.info |
| IPRD station data | shipped (`senderliste.bin`) | IPRD Contributors | MIT (see `licenses/IPRD_MIT.txt`) | https://github.com/iprd-org/iprd |
| recommended-radio-streams | shipped (`senderliste.bin`) | deroverda | CC0 1.0 | https://github.com/deroverda/recommended-radio-streams |
| Icecast Directory | shipped (`senderliste.bin`) | Xiph.Org | Public directory | https://dir.xiph.org |
| JUnit 4 | test | JUnit team | EPL-1.0 | https://junit.org/junit4 |
| Robolectric | test | Robolectric authors | MIT | https://robolectric.org |
| OkHttp MockWebServer | test | Square, Inc. | Apache-2.0 | https://github.com/square/okhttp |

Stations that come only from webradiodb (GPL-3.0) are left out of the app.
The radio programmes belong to the respective stations.
