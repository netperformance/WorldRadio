package de.worldradio.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import de.worldradio.app.ui.Nav
import de.worldradio.app.ui.Overlay
import de.worldradio.app.ui.Root
import de.worldradio.app.ui.Screen
import de.worldradio.app.ui.Camera
import de.worldradio.app.ui.markers
import de.worldradio.app.ui.place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [35], qualifiers = "de-rDE-w390dp-h844dp-xhdpi")
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: App = ApplicationProvider.getApplicationContext()
    private val nav = Nav()

    private fun ready(started: Boolean = true, list: Boolean = false, change: (Saved) -> Saved = { it }) {
        waitFor { app.catalog.value != null && app.map.value != null && app.visible.value.stations.isNotEmpty() }
        app.store.edit { change(it.copy(started = started)) }
        assertTrue(nav.asList); nav.asList = list
        rule.setContent { Root(app, nav) }
        rule.waitForIdle()
    }

    private fun waitFor(ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!ok()) { check(System.currentTimeMillis() < end) { "Zeit abgelaufen" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
    }

    private fun shot(name: String) {
        // Suche und Kartenpunkte entstehen im Hintergrund
        repeat(6) { rule.waitForIdle(); Thread.sleep(80); shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(100) }
        rule.waitForIdle()
        val dir = File(System.getProperty("bilder")!!).apply { mkdirs() }
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(image)) }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun de(n: Int) = app.visible.value.byCountry["DE"]!![n]

    @Test fun weg_karte_liste_land_sender_ausblenden_und_zurueck() {
        ready(list = true) // so beginnt die App
        shot("02_liste")
        rule.onNodeWithText("Afghanistan").assertExists(); assertFalse(nav.canGoBack)
        fun x(t: String) = rule.onNodeWithText(t).fetchSemanticsNode().boundsInRoot.left
        assertTrue(x("Liste") < x("Karte"))
        rule.onNodeWithText("Karte").performClick(); assertFalse(nav.asList); shot("01_karte")
        rule.runOnIdle { nav.back() }; assertTrue(nav.asList) // Zurück führt von der Karte zur Liste
        rule.onNodeWithText("Karte").performClick(); rule.onNodeWithText("Liste").performClick(); shot("02_liste")
        rule.onNodeWithText("Afghanistan").performClick()
        shot("03_land")
        val s = app.visible.value.byCountry["AF"]!!.first { it.name == "Afghan Aykhanum Radio" }
        rule.onNodeWithContentDescription("${s.name}, Ausblenden").performClick()
        shot("04_frage")
        assertTrue(app.store.now.hidden.isEmpty()) // erst nach der Bestätigung
        rule.onNodeWithText("Ausblenden").performClick()
        waitFor { app.visible.value.byCountry["AF"]!!.none { it.url == s.url } }
        shot("05_rueckgaengig")
        rule.onNodeWithText("Rückgängig").performClick()
        waitFor { app.visible.value.byCountry["AF"]!!.any { it.url == s.url } }
        // Tipp auf den Namen zeigt nur Infos und startet nichts
        rule.onNodeWithText(s.name).performClick()
        shot("06_info")
        assertNull(app.radio.now.value.station)
        nav.closeOver(); nav.back()
        rule.onNode(hasSetTextAction()).performTextInput("bra")
        shot("07_suche")
        rule.onNodeWithText("Brasilien").assertExists()
        // Aarons Fall: App auf Deutsch, Land auf Englisch gesucht
        rule.onNode(hasSetTextAction()).performTextReplacement("cuba"); shot("08_suche_cuba")
        rule.onNodeWithText("Kuba").performClick(); assertEquals(Screen.Land("CU"), nav.stack.last())
    }

    @Test fun player_und_blaetter() {
        ready { it.copy(songs = listOf(Song("Nordwind", "Radio Elbstrand", System.currentTimeMillis()))) }
        val list = listOf(de(10), de(500), de(900))
        app.store.toggle(0, list[0]); app.store.addPlaylist("Zum Tanzen", list[1])
        app.radio.play(list[0], list)
        nav.player = true
        shot("10_player")
        rule.onNodeWithText("Lautstärke").assertDoesNotExist() // nur noch in den Einstellungen, für alle Sender
        rule.onAllNodesWithText("Playlisten").onLast().performClick() // öffnet die eigenen Sender, die Wiedergabe läuft weiter
        rule.waitForIdle(); assertFalse(nav.player); assertEquals(Screen.Lists, nav.stack.last()); assertTrue(app.radio.now.value.on)
        rule.onNodeWithText("Favoriten").assertExists(); nav.player = true
        app.radio.setTimer(30)
        shot("11_player_timer")
        nav.over(Overlay.Timer); shot("12_timer"); nav.closeOver()
        nav.over(Overlay.AddTo(list[0])); shot("14_aufnehmen"); nav.closeOver()
        app.radio.report(); shot("15_ausfall")
        app.radio.dismissFailure(); nav.tab(Screen.Lists); shot("16_playlisten")
        nav.open(Screen.OneList(1)); shot("17_playlist")
        nav.tab(Screen.Songs); shot("18_lieder")
        nav.tab(Screen.Home); nav.open(Screen.Trip); shot("19_reise")
        app.radio.next(); assertEquals(list[1].url, app.radio.now.value.station!!.url)
        app.radio.previous(); app.radio.previous(); assertEquals(list[2].url, app.radio.now.value.station!!.url)
        app.radio.pause()
    }

    @Test fun einstellungen_und_sprache() {
        ready { it.copy(hidden = listOf(de(3), de(4))) }
        nav.tab(Screen.Settings); shot("20_einstellungen")
        rule.onNodeWithText("English").performClick()
        shot("21_settings_en")
        rule.onAllNodesWithText("Settings").onFirst().assertExists()
        nav.asList = true; nav.tab(Screen.Home); shot("22_countries_en")
        rule.onNodeWithText("Afghanistan").assertExists()
        nav.tab(Screen.Settings)
        rule.onNodeWithText("Deutsch").performClick()
        rule.onNodeWithText("Dunkel").performScrollTo().performClick(); shot("23_dunkel")
        nav.asList = false; nav.tab(Screen.Home); shot("24_karte_dunkel")
        app.store.edit { it.copy(look = 0) }
        nav.tab(Screen.Quality); shot("25_qualitaet")
        rule.onNodeWithText("Unbekannt").performClick()
        waitFor { app.visible.value.stations.none { it.quality == 0 } }
        nav.tab(Screen.Hidden); shot("26_ausgeblendet")
        nav.tab(Screen.ListSettings); shot("27_senderliste")
    }

    @Test fun lizenz_steht_in_den_einstellungen() {
        ready(); nav.tab(Screen.Settings)
        rule.onNodeWithText("Lizenzen").performScrollTo(); shot("40_einstellungen_unten")
        rule.onNodeWithText("Lizenzen").performClick(); shot("41_lizenzen")
        rule.onNodeWithText("Copyright 2026 Aaron Kreis (aaron.de)").assertExists()
        rule.onNodeWithText("Lizenztexte lesen").performClick(); shot("42_lizenztext")
        val icon = rule.activity.getDrawable(R.mipmap.ic_launcher)!!
        val image = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 432, 432); icon.draw(Canvas(image))
        File(System.getProperty("bilder")!!, "43_icon.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun erster_start() { ready(started = false, list = true); shot("30_start") }

    @Test fun karte_mit_orten_teilt_sich_beim_hineinzoomen() {
        ready()
        val m = app.map.value!!; val g = m.byCode["DE"]!!
        val germany = app.visible.value.byCountry["DE"]!!
        assertEquals(germany.size, markers(m, app.visible.value, 2000f, false).single { it.cc == "DE" }.count)
        nav.camera.x = g.x; nav.camera.y = g.y; nav.camera.zoom = 9000f; shot("31_karte_orte")
        nav.camera.zoom = 120_000f; shot("32_karte_nah")
        nav.picked = markers(m, app.visible.value, 200_000f, true).first { it.single != null }; shot("33_karte_sender")
    }

    /** Aarons Fall: ganz nah in Südafrika, ein Sender läuft, seine Karte ist offen, dann auf das Schild "ohne Ort" tippen. */
    @Test fun schild_ohne_ort_fuehrt_zur_liste() {
        ready()
        val m = app.map.value!!; val land = m.byCode["ZA"]!!
        val all = app.visible.value.byCountry["ZA"]!!; val rest = all.filter { !it.hasPlace }
        val near = all.first { it.hasPlace }
        nav.camera.x = land.x; nav.camera.y = land.y; nav.camera.zoom = Camera.MAX
        nav.focused = near.url; app.radio.play(near, all)
        val open = markers(m, app.visible.value, 200_000f, true).first { it.single != null }
        for (kind in listOf("ruhig", "wackelig", "doppelt")) {
            nav.camera.x = land.x; nav.camera.y = land.y; nav.camera.zoom = Camera.MAX
            nav.picked = open; shot("34_ohne_ort_$kind")
            rule.onNodeWithContentDescription("Karte").performTouchInput {
                when (kind) {
                    "ruhig" -> click(center)
                    "wackelig" -> { down(center); advanceEventTime(60); moveBy(androidx.compose.ui.geometry.Offset(6f, 5f)); advanceEventTime(60); up() }
                    else -> doubleClick(center)
                }
            }
            shot("35_nach_dem_tippen_$kind")
            assertEquals("$kind: Karte des Landes ist offen", "ZA" to rest.size, nav.picked?.let { it.cc to it.count })
        }
        rule.onNodeWithText("Als Liste").performClick(); shot("36_liste_ohne_ort")
        rule.onAllNodesWithText("Südafrika").onFirst().assertExists()
        rule.onNodeWithText(rest.first().name).assertExists()
        app.radio.pause()
    }

    /** Aarons Fall: Mehrere Sender am selben Ort, weiter zoomen geht nicht. Ein Tipp muss sie zum Abspielen zeigen. */
    @Test fun sender_am_selben_ort_sind_auf_der_karte_abspielbar() {
        ready()
        val m = app.map.value!!
        fun settle() { shot("44_kreis"); rule.mainClock.advanceTimeBy(700); rule.waitForIdle() }
        val three = markers(m, app.visible.value, Camera.MAX, true).first { it.cc == null && it.count == 3 && it.stuck && it.stations.map { s -> s.name }.toSet().size == 3 }
        assertTrue(three.atEnd(10_000f)) // schon von weitem, ohne erst ganz hineinzuzoomen
        nav.camera.x = three.x; nav.camera.y = three.y; nav.camera.zoom = Camera.MAX; settle()
        rule.onNodeWithContentDescription("Karte").performTouchInput { click(center) }; settle(); shot("45_kreis_offen")
        assertEquals(three.stations.map { it.url }.toSet(), nav.picked!!.stations.map { it.url }.toSet())
        assertNull(app.radio.now.value.station) // der Tipp auf den Kreis startet nichts
        for (s in three.stations) {
            rule.onNodeWithContentDescription(rule.activity.getString(R.string.play) + ", " + s.name).performClick(); settle()
            assertEquals(s.url, app.radio.now.value.station!!.url); assertTrue(nav.picked != null)
        }
        shot("46_kreis_spielt")
        app.store.hide(three.stations[0]); settle()
        rule.onNodeWithText("2 Sender").assertExists()
        app.radio.pause()
    }

    /** Aarons Fall: Der laufende Sender hat keinen Ort. Dann ist das Schild rot und nirgends ein roter Punkt. */
    @Test fun sender_ohne_ort_faerbt_das_schild_statt_eines_punktes() {
        ready()
        val all = app.visible.value.byCountry["AO"]!!; val s = all.first { !it.hasPlace }; val m = app.map.value!!.byCode["AO"]!!
        fun red(name: String): List<Pair<Int, Int>> {
            shot(name)
            val i = android.graphics.BitmapFactory.decodeFile(File(System.getProperty("bilder")!!, "$name.png").path)
            return (0 until i.width step 4).flatMap { x -> (380 until 1000 step 4).map { y -> x to y } }.filter { (x, y) -> i.getPixel(x, y).let { p -> android.graphics.Color.red(p) > 180 && android.graphics.Color.green(p) < 80 } }
        }
        app.radio.play(s, all); shot("50")
        for ((name, zoom) in listOf("50_schild" to 9_000f, "51_landeskreis" to 3_000f)) {
            nav.camera.x = m.x; nav.camera.y = m.y; nav.camera.zoom = zoom
            val r = red(name); assertTrue("$name rot", r.isNotEmpty())
            val high = r.maxOf { it.second } - r.minOf { it.second }
            assertTrue("$name: nur eine rote Stelle, $high hoch", high < 110)
        }
        nav.player = true; shot("52_player_ohne_ort")
        val near = all.first { it.hasPlace }
        app.radio.play(near, all); shot("53_player_mit_ort")
        // Erst läuft ein Sender mit Ort, dann per Pfeil einer ohne: Am alten Ort darf nichts Rotes bleiben.
        for (player in listOf(false, true)) {
            nav.player = player; nav.camera.zoom = 9_000f; nav.camera.own = true
            app.radio.play(near, listOf(near, s)); shot("54_vorher_$player")
            rule.onAllNodesWithContentDescription("Nächster Sender", substring = true).onLast().performClick()
            assertEquals(s.url, app.radio.now.value.station!!.url); shot("55_nachher_$player")
            val i = android.graphics.BitmapFactory.decodeFile(File(System.getProperty("bilder")!!, "55_nachher_$player.png").path)
            val red = (if (player) 0..600 else 380..1000).filter { y -> (0 until i.width step 2).any { x -> i.getPixel(x, y).let { p -> android.graphics.Color.red(p) > 180 && android.graphics.Color.green(p) < 80 } } }
            assertTrue("Player $player: Schild rot", red.isNotEmpty())
            assertTrue("Player $player: nur das Schild rot, $red", red.last() - red.first() < 70)
        }
        nav.player = false; app.radio.pause()
    }

    @Test fun knoepfe_im_player_springen_nicht() = ruhig("normal", 1f)
    @Test fun knoepfe_im_player_springen_nicht_grosse_schrift() = ruhig("grosse_schrift", 1.5f)
    @Test @Config(qualifiers = "de-rDE-w360dp-h640dp-xhdpi") fun knoepfe_im_player_springen_nicht_kleines_handy() = ruhig("klein", 1f)

    /** Aarons Fall: Je nach Name und Titel war alles darüber unterschiedlich hoch, und die Knöpfe sprangen. */
    private fun ruhig(art: String, schrift: Float) {
        org.robolectric.RuntimeEnvironment.setFontScale(schrift)
        ready()
        @Suppress("UNCHECKED_CAST")
        val state = Radio::class.java.getDeclaredField("state").apply { isAccessible = true }.get(app.radio) as kotlinx.coroutines.flow.MutableStateFlow<Now>
        val names = listOf("FIP", "Radio luanda fm line", "WWW Mega Wumm Radio XXL", "Radio Nacional de Angola - Canal A und noch ein sehr langer Name dazu")
        val songs = listOf("", "Kurz - Lied", "Tempero do Céu - É de Jesus - Clipe Oficial und noch viel mehr Text dahinter")
        val list = names.mapIndexed { i, n -> Station("http://x/$i", n, "AO", if (i % 2 == 0) "Luanda" else "", genres = if (i > 1) listOf("Nachrichten und Gespräche") else emptyList()) }
        state.value = Now(list[0], on = true, sounding = true, queue = list); nav.player = true
        fun places(): List<Int> { rule.waitForIdle(); return listOf(
            rule.onAllNodesWithContentDescription("Pause").onLast(), rule.onAllNodesWithContentDescription("Voriger Sender").onLast(), rule.onAllNodesWithContentDescription("Nächster Sender").onLast(),
            rule.onAllNodesWithText("Playlisten").onLast(), rule.onAllNodesWithText("Zufall").onLast()).flatMap { it.fetchSemanticsNode().boundsInRoot.let { b -> listOf(b.top.toInt(), b.bottom.toInt()) } } }
        val first = places()
        assertTrue("alles auf dem Bildschirm: $first", first.last() <= rule.activity.window.decorView.height)
        for ((i, s) in list.withIndex()) for ((j, song) in songs.withIndex()) for (sounding in listOf(true, false)) {
            state.value = Now(s, on = true, sounding = sounding, song = song, queue = list)
            assertEquals("${s.name} / $song / $sounding", first, places())
            if (sounding && (i to j) in listOf(0 to 0, 1 to 2, 3 to 0, 3 to 2)) shot("60_${art}_$i$j")
        }
    }

    /** Kein Kreis darf eine Sackgasse sein: Bei größter Vergrößerung zeigt jeder seine Sender. */
    @Test fun kein_kreis_ist_eine_sackgasse() {
        ready()
        val all = markers(app.map.value!!, app.visible.value, Camera.MAX, true)
        assertEquals(emptyList<String>(), all.filter { it.single == null && !it.atEnd(Camera.MAX) }.map { "${it.cc} ${it.count}" })
        assertEquals(app.visible.value.stations.filter { it.hasPlace || app.map.value!!.byCode[it.cc] != null }.size, all.sumOf { it.count })
    }

    @Test fun karte_springt_beim_wechsel_zum_sender_und_zeigt_alle_punkte() {
        ready()
        val m = app.map.value!!
        val list = listOf("DE", "ZA", "JP").map { cc -> app.visible.value.byCountry[cc]!!.first { it.hasPlace } } +
            app.visible.value.byCountry["BR"]!!.first { !it.hasPlace }
        fun centred(c: Camera, s: de.worldradio.app.Station) = m.place(s)!!.let { kotlin.math.abs(it.x - c.x) < 1e-4 && kotlin.math.abs(it.y - c.y) < 1e-4 }
        fun settle() { rule.waitForIdle(); rule.mainClock.advanceTimeBy(700); rule.waitForIdle() }
        app.radio.play(list[0], list); settle()
        assertTrue(centred(nav.camera, list[0]))
        nav.picked = markers(m, app.visible.value, 200_000f, true).first { it.single != null }
        rule.onNodeWithContentDescription("Nächster Sender").performClick(); settle()
        assertTrue(centred(nav.camera, list[1])); assertEquals(list[1], nav.picked?.single); shot("37_sprung")
        nav.camera.zoom = 1500f; nav.camera.own = true // selbst gewählte Vergrößerung bleibt
        app.radio.next(); settle()
        assertTrue(centred(nav.camera, list[2])); assertEquals(1500f, nav.camera.zoom, 1f)
        nav.player = true; shot("38_player_punkte")
        app.radio.next(); shot("39_player_ohne_ort")
        app.radio.pause()
    }
}
