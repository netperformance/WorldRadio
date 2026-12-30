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
        nav.tab(Screen.Lists); shot("16_playlisten")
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
        rule.onNodeWithText("Apache License 2.0 · © 2026 Aaron Kreis (aaron.de)").assertExists(); rule.onNodeWithText("Lizenzen").performScrollTo(); shot("40_einstellungen_unten")
        rule.onNodeWithText("Lizenzen").performClick(); shot("41_lizenzen")
        rule.onNodeWithText("Copyright 2026 Aaron Kreis (aaron.de)").assertExists()
        rule.onNodeWithText("Copyright 2026 Aaron Kreis (aaron.de)").performClick()
        assertEquals("https://aaron.de", shadowOf(rule.activity.application).nextStartedActivity.dataString)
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
        val three = app.visible.value.withPlace.groupingBy { it.lat to it.lon }.eachCount().let { n -> markers(m, app.visible.value, 189_900f, true).first { it.listed && !it.noPlace && it.cc == null && it.count == 3 && n[it.stations[0].lat to it.stations[0].lon] == 3 && it.stations.map { s -> s.name }.toSet().size == 3 } }
        nav.camera.x = three.x; nav.camera.y = three.y; nav.camera.zoom = 189_900f; settle()
        rule.onNodeWithContentDescription("Karte").performTouchInput { click(center) }; settle(); shot("45_kreis_offen")
        assertEquals(three.stations.map { it.url }.toSet(), nav.picked!!.stations.map { it.url }.toSet())
        assertNull(app.radio.now.value.station) // der Tipp auf den Kreis startet nichts
        for (s in three.stations) {
            rule.onAllNodesWithContentDescription(rule.activity.getString(R.string.play) + ", " + s.name).onFirst().performScrollTo().performClick(); settle()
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
            assertTrue("$name: nur eine rote Stelle, $high hoch", high < 140)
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
            assertTrue("Player $player: nur das Schild und der Name rot, $red", red.last() - red.first() < 140)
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

    /** Kein Kreis darf eine Sackgasse sein: Jeder Tipp teilt ihn, bis jeder Sender seinen eigenen Punkt hat. Geprüft mit allen Kreisen der ganzen Welt. */
    @Test fun kein_kreis_ist_eine_sackgasse() {
        ready()
        val v = app.visible.value; val map = app.map.value!!
        class View(val all: List<de.worldradio.app.ui.Marker>) { val by = HashMap<String, de.worldradio.app.ui.Marker>().also { h -> all.forEach { m -> m.stations.forEach { s -> h[s.url] = m } } } }
        val known = HashMap<Int, View>()
        fun at(zoom: Float): View { val step = (kotlin.math.ln(zoom) / kotlin.math.ln(1.35f)).toInt(); return known.getOrPut(step) { View(markers(map, v, Math.pow(1.35, step + 0.5).toFloat(), true)) } }
        val last = at(Camera.MAX)
        for (s in v.withPlace) assertEquals(s.url, last.by[s.url]?.single?.url)
        var circles = 0
        for (zoom in listOf(7_000f, 9_000f, 23_000f, 70_000f, 150_000f, 250_000f)) {
            val now = at(zoom)
            assertEquals("bei $zoom fehlt kein Sender mit Ort", v.withPlace.size, now.all.filter { it.cc == null }.sumOf { it.count })
            for (c in now.all) if (c.cc == null && c.count > 1) {
                val (x, y, z) = c.split(zoom); val next = at(z); circles++
                assertTrue("${c.stations[0].name} (${c.count}) teilt sich bei $zoom", c.stations.map { next.by[it.url] }.distinct().size > 1)
                val out = c.stations.count { val m = next.by[it.url]!!; kotlin.math.abs(m.x - x) * z > 195 || kotlin.math.abs(m.y - y) * z > 190 }
                assertTrue("${c.stations[0].name} (${c.count}) bei $zoom: $out nicht zu sehen", out < c.count / 2)
            }
        }
        // Von weitem rücken die Kreise vor den Schildern zur Seite.
        for (zoom in listOf(9_000f, 23_000f)) at(zoom).all.let { a -> val step = Math.pow(1.35, (kotlin.math.ln(zoom) / kotlin.math.ln(1.35f)).toInt() + 0.5)
            val signs = a.filter { it.noPlace }; assertTrue("Schild für DE bei $zoom", signs.any { it.cc == "DE" })
            val under = a.count { c -> !c.noPlace && signs.any { kotlin.math.abs(it.x - c.x) * step < 60 && kotlin.math.abs(it.y - c.y) * step < 12 } }
            // Kein Kreis liegt auf einem anderen.
            val c = a.filter { !it.noPlace }.sortedBy { it.x }; var piled = 0
            for (i in c.indices) { var j = i + 1; while (j < c.size && (c[j].x - c[i].x) * step < 48) { if (kotlin.math.hypot(c[i].x - c[j].x, c[i].y - c[j].y) * step < (c[i].r + c[j].r) * 0.6f) piled++; j++ } }
            assertTrue("bei $zoom liegen $piled Kreise aufeinander", piled == 0)
            assertTrue("bei $zoom liegen $under Kreise unter Schildern", under == 0) }
        println("Kreise geprüft: $circles")
        // Die Schilder "ohne Ort" verdecken keinen Punkt.
        for (sign in last.all.filter { it.noPlace }) for (s in v.around(sign.stations[0])) last.by[s.url]?.takeIf { it.single != null }?.let { d ->
            assertFalse("${sign.cc} verdeckt ${s.name}", kotlin.math.abs(d.x - sign.x) * Camera.MAX < 60 && kotlin.math.abs(d.y - sign.y) * Camera.MAX < 17)
        }
    }

    /**
     * Aarons Regel: Entweder ein Sender ist "ohne Ort", oder man kommt bis zu seinem eigenen Punkt. Geprüft mit jedem Land und jedem Sender
     * der echten Liste, bei jeder Vergrößerung. Jeder Verstoß wird gezählt, erlaubt ist keiner.
     */
    @Test fun alle_laender_jeder_sender_ist_erreichbar() {
        ready()
        val v = app.visible.value; val map = app.map.value!!
        val bad = java.util.TreeMap<String, ArrayList<String>>()
        fun wrong(what: String, who: String) { bad.getOrPut(what) { ArrayList() } += who }
        fun shownAt(step: Int) = markers(map, v, Math.pow(1.35, step + 0.5).toFloat(), true)
        val first = (kotlin.math.ln(Camera.DETAIL) / kotlin.math.ln(1.35f)).toInt(); val end = (kotlin.math.ln(Camera.MAX) / kotlin.math.ln(1.35f)).toInt()
        val lost = v.stations.filter { it.cc.isNotEmpty() && it.cc !in map.byCode }
        for (s in lost) if (!s.hasPlace) wrong("Land fehlt auf der Karte", s.cc)
        // Von weitem: jedes Land hat einen Kreis mit all seinen Sendern, und spätestens kurz vor den Orten verdeckt ihn kein anderer.
        val far = markers(map, v, Camera.DETAIL * 0.86f, false).associateBy { it.cc }
        for ((cc, l) in v.byCountry) if (cc in map.byCode && far[cc]?.count != l.size) wrong("Länderkreis fehlt kurz vor den Orten", cc)
        for (step in first..end) {
            val all = shownAt(step); val seen = HashMap<String, Int>()
            for (m in all) for (s in m.stations) seen.merge(s.url, 1, Int::plus)
            for (s in v.stations) if (s.hasPlace || s.cc in map.byCode) { val n = seen[s.url] ?: 0
                if (n > 1) wrong("Sender steckt in zwei Markierungen", s.name)
                if (n == 0) wrong(if (step == end) "Sender fehlt bei größter Vergrößerung" else if (s.hasPlace) "Sender mit Ort fehlt" else "Schild fehlt bei Stufe $step", s.cc + " " + s.name) }
            for (m in all) {
                if (!m.noPlace && m.stations.any { !it.hasPlace }) wrong("Zahlenkreis ohne Orte, lässt sich nie auflösen", m.cc.toString())
                if (m.noPlace) map.byCode[m.cc]!!.let { c -> if (kotlin.math.hypot(m.x - c.x, m.y - c.y) * Math.pow(1.35, step + 0.5) > 185) wrong("Schild liegt außerhalb des Bildes, wenn das Land in der Mitte ist", m.cc!!) }
                if (m.noPlace && m.stations.any { it.hasPlace || it.cc != m.cc }) wrong("Falscher Sender im Schild", m.cc.toString())
            }
            if (step < end) continue
            // Größte Vergrößerung, so wie sie auf dem Bildschirm liegt: jede Markierung ist einzeln zu sehen und zu treffen.
            val grid = HashMap<Pair<Int, Int>, ArrayList<de.worldradio.app.ui.Marker>>(); val u = 200f / Camera.MAX
            for (m in all) grid.getOrPut((m.x / u).toInt() to (m.y / u).toInt()) { ArrayList() } += m
            for (m in all) {
                val who = m.cc.toString() + " " + m.stations[0].name
                if (!m.noPlace && m.single == null) wrong("Zahlenkreis bei größter Vergrößerung", who)
                val gx = (m.x / u).toInt(); val gy = (m.y / u).toInt()
                val near = (-1..1).flatMap { i -> (-1..1).flatMap { j -> grid[gx + i to gy + j].orEmpty() } }
                if (de.worldradio.app.ui.hit(near, m.x, m.y, Camera.MAX) !== m) wrong("Tipp trifft etwas anderes", who)
                for (o in near) if (o !== m && !o.noPlace && !m.noPlace && kotlin.math.hypot(o.x - m.x, o.y - m.y) * Camera.MAX < 2 * m.r + 4) wrong("Punkte liegen aufeinander", who)
                for (o in near) if (o !== m && m.noPlace && kotlin.math.abs(o.x - m.x) * Camera.MAX < 60 && kotlin.math.abs(o.y - m.y) * Camera.MAX < (if (o.noPlace) 30 else 17)) wrong("Schild verdeckt etwas", who)
                // Der Punkt liegt da, wo der Sender ist. Dicht belegte Städte brauchen etwas Platz.
                m.single?.let { s -> val off = kotlin.math.hypot(m.x - Mercator.x(s.lon!!.toDouble()), m.y - Mercator.y(s.lat!!.toDouble())) * 40_000 / 1.0; if (off > 60) wrong("Punkt mehr als 60 km vom Ort", who) }
            }
        }
        // Läuft ein Sender, darf nichts verloren gehen, und genau eine Markierung enthält ihn: ein Sender mit und einer ohne Ort je Land.
        for ((cc, l) in v.byCountry) for (s in listOfNotNull(l.firstOrNull { it.hasPlace }, l.firstOrNull { !it.hasPlace })) if (s.hasPlace || cc in map.byCode)
            for (zoom in listOf(9_000f, 346_000f)) { val n = markers(map, v, zoom, true, s).filter { m -> m.stations.any { it.url == s.url } }
                if (n.size != 1) wrong("Laufender Sender nicht genau einmal markiert", "$cc ${s.name} bei $zoom")
                else if (zoom > 300_000f && n[0].single == null && !n[0].noPlace) wrong("Laufender Sender in einem Zahlenkreis", "$cc ${s.name}") }
        val result = "Länder ${v.byCountry.keys.count { it.isNotEmpty() }}, Sender ${v.stations.size}, mit Ort ${v.withPlace.size}, ohne Land und Ort ${v.stations.count { it.cc.isEmpty() && !it.hasPlace }}, Stufen ${end - first + 1}\n" +
            bad.entries.joinToString("\n") { (k, l) -> "$k: ${l.size}, ${l.distinct().size} verschiedene, z. B. ${l.distinct().take(12)}" }
        File(System.getProperty("bilder")!!, "alle_laender.txt").writeText(result); println(result)
        assertTrue(result, bad.isEmpty())
    }

    /**
     * Aarons Fall aus Angola: Sender gewechselt, derselbe Kreis blieb rot. Schaltet per Pfeil durch ganze Länder, im Player und auf der
     * großen Karte, bei jeder Vergrößerung. Nach jedem Wechsel steht der richtige Name an genau einer roten Markierung in der Mitte.
     */
    private fun durchschalten(cc: String, player: Boolean, zoom: Float?, most: Int = 60) {
        val map = app.map.value!!; val v = app.visible.value; val all = v.byCountry[cc]!!
        // Ist das Land zu groß, dann die Sender mit den vollsten Orten zuerst, dazwischen welche ohne Ort.
        val crowd = v.withPlace.groupingBy { it.lat to it.lon }.eachCount()
        val list = if (all.size <= most) all else all.filter { it.hasPlace }.sortedByDescending { crowd[it.lat to it.lon] }.take(most * 2 / 3).let { p -> (p + all.filter { !it.hasPlace }.take(most / 3)).shuffled(java.util.Random(1)) }
        val camera = if (player) nav.playerCamera else nav.camera
        nav.player = player; nav.picked = null
        camera.own = zoom != null; camera.zoom = zoom ?: 2500f
        rule.runOnUiThread { app.radio.play(list[0], list) }
        val view = rule.activity.window.decorView; val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val density = view.width / 390f
        for (i in list.indices) {
            if (i > 0) rule.onAllNodesWithContentDescription("Nächster Sender").onLast().performClick()
            val s = list[i]; val what = "$cc ${if (player) "Player" else "Karte"} ${zoom ?: "von selbst"} ${s.name}"
            assertEquals(what, s.url, app.radio.now.value.station!!.url)
            var fault = ""
            for (attempt in 0..40) {
                rule.mainClock.advanceTimeBy(600); rule.waitForIdle(); if (attempt > 0) Thread.sleep(25)
                rule.runOnUiThread { view.draw(Canvas(image)) }
                val tag = (if (player) nav.tag else nav.homeTag)[0]
                fault = if (tag == null) "kein Name" else if (tag.name != s.name) "Name ist ${tag.name}" else if (map.place(s) != null && tag.away) "nicht im Bild"
                    else if (camera.zoom > 10_000f && tag.marker?.let { it.noPlace || it.cc == null || it.stuck } != true) "noch Länder statt Orte" else {
                    val h = (view.height * (if (player) 0.35f else 0.72f)).toInt(); val from = ((if (player) 100 else 224) * density).toInt()
                    var red = 0; var far = 0
                    for (y in from until h step 3) for (x in 0 until view.width step 3) {
                        val p = image.getPixel(x, y)
                        if (android.graphics.Color.red(p) > 190 && android.graphics.Color.green(p) in 40..70 && android.graphics.Color.blue(p) < 80) {
                            if (tag.box.inflate(4f).contains(androidx.compose.ui.geometry.Offset(x.toFloat(), y.toFloat()))) continue
                            red++
                            // Alles Rote liegt dicht über dem Namen und gehört zu einer Markierung.
                            if (y > tag.box.top + 2 || y < tag.box.top - 64 * density || kotlin.math.abs(x - tag.box.center.x) > 90 * density) far++
                        }
                    }
                    if (red < 12) "keine rote Markierung" else if (far > 0) "$far rote Stellen anderswo" else ""
                }
                if (fault.isEmpty()) break
            }
            if (fault.isNotEmpty()) File(System.getProperty("bilder")!!, "fehler_$cc.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
            assertEquals(what, "", fault)
            wechsel++
        }
        app.radio.pause()
    }
    private var wechsel = 0

    /** Jedes Land der Liste, je bis zu sechs Sender (mit und ohne Ort), auf der Karte und im Player, von selbst und ganz nah. */
    private fun alleLaender(player: Boolean, zoom: Float?) {
        ready()
        val v = app.visible.value; val map = app.map.value!!
        val all = v.byCountry.keys.filter { it in map.byCode }.sorted(); val faults = ArrayList<String>()
        for (cc in all) try { durchschalten(cc, player, zoom, 6) } catch (e: AssertionError) { faults += "$cc: ${e.message?.lines()?.first()?.take(160)}"; rule.runOnUiThread { app.radio.pause() } }
        val result = "${if (player) "Player" else "Karte"} ${zoom ?: "von selbst"}: Länder ${all.size}, Wechsel $wechsel, Fehler ${faults.size}\n" + faults.joinToString("\n")
        File(System.getProperty("bilder")!!, "alle_${player}_${zoom?.toInt() ?: "selbst"}.txt").writeText(result); println(result)
        assertTrue(result, faults.isEmpty())
    }
    /** Aarons Fall: Burundi, kein Sender hat einen Ort. Mit Plus bis zum Anschlag steht dort ein Schild, kein Zahlenkreis, und ein Tipp öffnet die Liste. */
    @Test fun burundi_ist_mit_plus_kein_zahlenkreis() {
        ready()
        val all = app.visible.value.byCountry["BI"]!!
        app.radio.play(all.first { "BUDMC" in it.name }, all); shot("70_burundi")
        repeat(12) { rule.onNodeWithContentDescription("Hineinzoomen").performClick(); rule.mainClock.advanceTimeBy(600) }
        shot("71_burundi_nah"); assertEquals(Camera.MAX, nav.camera.zoom, 1f); assertTrue(nav.homeTag[0]!!.marker!!.noPlace)
        rule.onNodeWithContentDescription("Karte").performTouchInput { click(center) }; shot("72_burundi_liste")
        assertEquals("BI" to all.size, nav.picked?.let { it.cc to it.count })
        app.radio.pause()
    }

    @Test fun alle_laender_auf_der_karte() = alleLaender(false, null)
    @Test fun alle_laender_auf_der_karte_ganz_nah() = alleLaender(false, Camera.MAX)
    @Test fun alle_laender_im_player() = alleLaender(true, null)
    @Test fun alle_laender_im_player_ganz_nah() = alleLaender(true, Camera.MAX)

    @Test fun angola_im_player_durchschalten() { ready(); for (z in listOf(null, 3_000f, 23_000f, 70_000f, Camera.MAX)) durchschalten("AO", true, z); println("Wechsel: $wechsel") }
    @Test fun angola_auf_der_karte_durchschalten() { ready(); for (z in listOf(null, 3_000f, 23_000f, Camera.MAX)) durchschalten("AO", false, z); println("Wechsel: $wechsel") }
    @Test fun andere_laender_im_player_durchschalten() { ready(); for (cc in listOf("CU", "LU", "DE", "ZA", "JP", "SM")) for (z in listOf(null, 40_000f)) durchschalten(cc, true, z, 30); println("Wechsel: $wechsel") }
    @Test fun andere_laender_auf_der_karte_durchschalten() { ready(); for (cc in listOf("US", "IS", "FR", "BR", "RO", "FJ")) for (z in listOf(null, 40_000f)) durchschalten(cc, false, z, 30); println("Wechsel: $wechsel") }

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
        assertTrue(m.byCode["JP"]!!.let { kotlin.math.abs(it.x - nav.camera.x) < 1e-4 }); assertEquals(1500f, nav.camera.zoom, 1f)
        nav.player = true; shot("38_player_punkte")
        app.radio.next(); shot("39_player_ohne_ort")
        app.radio.pause()
    }

    private fun tap(text: String) { rule.onAllNodesWithText(text).onLast().performClick(); rule.waitForIdle() }

    /** Aarons Fall: Der laufende Sender steht ganz unten in der Liste, der Pfeil spielt den nächsten. Seine Zeile muss danach ganz zu sehen sein. */
    @Test fun liste_scrollt_zum_laufenden_sender_mit() {
        val v = run { waitFor { app.visible.value.stations.isNotEmpty() }; app.visible.value }
        val ao = v.byCountry["AO"]!!; val cu = v.byCountry["CU"]!!.take(30)
        ready(list = true) { it.copy(goOn = false, playlists = listOf(Playlist(0, "", cu)), recent = ao.take(30)) }
        val height = rule.activity.window.decorView.height
        fun settle() { repeat(4) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle(); Thread.sleep(10) } }
        /** Die Zeile des laufenden Senders liegt ganz zwischen Kopf und Abspielleiste. */
        fun seen(what: String) {
            val s = app.radio.now.value.station!!
            val bar = rule.onAllNodesWithContentDescription("Nächster Sender").onLast().fetchSemanticsNode().boundsInRoot.top - 28
            // Der Knopf am Anfang der Zeile, nicht das "Pause" der Leiste.
            val row = rule.onAllNodesWithContentDescription("Pause, " + s.name).fetchSemanticsNodes().map { it.boundsInRoot }
            assertTrue("$what: ${s.name} ist zu sehen, $row, Leiste $bar", row.any { it.height > 90 && it.bottom <= bar && it.top > height * 0.1 })
        }
        fun arrow(name: String) { rule.onAllNodesWithContentDescription(name).onLast().performClick(); settle() }
        fun walk(what: String, list: List<Station>) {
            rule.runOnUiThread { app.radio.play(list[0], list) }; settle(); seen(what)
            for (n in 0..list.size) { arrow("Nächster Sender"); seen("$what vor $n") } // über das Ende hinaus zum Anfang
            for (n in 0..3) { arrow("Voriger Sender"); seen("$what zurück $n") } // und vom Anfang ans Ende
        }
        nav.open(Screen.Land("AO")); rule.waitForIdle(); walk("Land", ao); shot("90_land")
        // Im Player weitergeschaltet: Die Liste darunter ist nach dem Schließen schon an der richtigen Stelle.
        rule.runOnUiThread { app.radio.play(ao[0], ao) }; settle(); nav.player = true; rule.waitForIdle()
        repeat(25) { rule.runOnUiThread { app.radio.next() }; rule.waitForIdle() }; settle(); nav.player = false; settle(); seen("nach dem Player")
        // Selbst woanders hingescrollt: bleibt stehen, bis der Sender wechselt.
        rule.onAllNodesWithContentDescription("Pause, " + app.radio.now.value.station!!.name).onFirst().performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 90f)) }; advanceEventTime(300); up() }; settle()
        // Ausgeblendet: Der nächste Sender ist zu sehen.
        arrow("Nächster Sender"); seen("nach eigenem Scrollen"); rule.runOnUiThread { app.radio.hide(app.radio.now.value.station!!) }; settle(); waitFor { app.visible.value.byCountry["AO"]!!.size == ao.size - 1 }; settle(); seen("nach dem Ausblenden")
        // Während die Liste zu ist, läuft ein anderer Sender: Beim Zurückkommen und beim ersten Öffnen ist er zu sehen.
        val open = app.visible.value.byCountry["AO"]!!
        for (n in listOf(3, 60, 30)) { nav.tab(Screen.Songs); rule.runOnUiThread { app.radio.play(open[n], open) }; settle(); nav.tab(Screen.Home); nav.open(Screen.Land("AO")); settle(); seen("frisch geöffnet $n") }
        nav.open(Screen.Quality); settle(); rule.runOnUiThread { app.radio.play(open[2], open) }; settle(); rule.runOnIdle { nav.back() }; settle(); seen("zurückgekommen")
        // Länderliste: das Land ist markiert und geht mit, wenn der nächste Sender aus einem anderen Land kommt.
        nav.back(); settle(); val za = v.byCountry["ZA"]!![0]
        rule.runOnUiThread { app.radio.play(za, listOf(za, open[0])) }; settle(); rule.onNodeWithText("Südafrika").assertExists(); shot("95_laender")
        arrow("Nächster Sender"); rule.onNodeWithText("Angola").assertExists()
        nav.tab(Screen.Lists); nav.open(Screen.OneList(0)); rule.waitForIdle(); walk("Favoriten", cu); shot("91_favoriten")
        nav.tab(Screen.Lists); nav.open(Screen.OneList(-1)); rule.waitForIdle(); val recent = app.store.now.let { it.shown(it.recent) }; walk("Zuletzt", recent); shot("92_zuletzt")
        nav.tab(Screen.Home); nav.search = "cuba"; shot("93_suche"); val hits = v.stations.filter { it.name.contains("cuba", true) }.sortedBy { !it.name.startsWith("cuba", true) }.take(200)
        assertTrue(hits.size > 8); walk("Suche", hits.filter { h -> app.store.now.hidden.none { it.url == h.url } }); shot("93_suche"); nav.search = ""
        // Die kleine Liste auf der Karte.
        nav.asList = false; val rest = app.visible.value.byCountry["AO"]!!.filter { Spots.of(it) == null }
        nav.picked = de.worldradio.app.ui.Marker(0.55f, 0.53f, rest, "AO", true); rule.waitForIdle(); walk("Karte", rest); shot("94_karte")
        app.radio.pause()
    }

    /** Wege durch die App: Zurück führt immer dahin, wo man herkam, und nichts geht dabei verloren. */
    @Test fun zurueck_fuehrt_immer_dahin_wo_man_war() {
        ready(list = true)
        // Weit nach unten geblättert, Land geöffnet, zurück: Die Liste steht noch an derselben Stelle.
        rule.runOnIdle { kotlinx.coroutines.runBlocking { nav.countries.scrollToItem(150) } }; rule.waitForIdle()
        val at = nav.countries.firstVisibleItemIndex; assertTrue(at > 100)
        nav.open(Screen.Land("DE")); shot("70_land"); rule.runOnIdle { nav.back() }; rule.waitForIdle()
        assertEquals(at, nav.countries.firstVisibleItemIndex)
        nav.tab(Screen.Settings); rule.waitForIdle(); nav.tab(Screen.Home); rule.waitForIdle(); assertEquals(at, nav.countries.firstVisibleItemIndex)
        // Suche: zeigt die Treffer von oben, Zurück leert sie zuerst.
        nav.search = "deutsch"; shot("71_suche"); assertEquals(0, nav.countries.firstVisibleItemIndex)
        assertTrue(nav.canGoBack); rule.runOnIdle { nav.back() }; assertEquals("", nav.search); assertFalse(nav.canGoBack)
        // Vom Schild im Player zur Liste und zurück in den Player.
        val land = app.visible.value.byCountry["AO"]!!; val s = land.first { !it.hasPlace }
        app.radio.play(s, land); nav.player = true; shot("72_player")
        val tag = nav.tag[0]!!
        rule.onAllNodesWithContentDescription("Karte").onLast().performTouchInput { click(androidx.compose.ui.geometry.Offset(tag.box.center.x, tag.box.top - 30f)) }; shot("73_aus_dem_player")
        assertFalse(nav.player); assertTrue(nav.stack.last() is Screen.Group || nav.stack.last() is Screen.Land)
        rule.runOnIdle { nav.back() }; assertTrue(nav.player); assertEquals(Screen.Home, nav.stack.last())
        rule.runOnIdle { nav.back() }; assertFalse(nav.player); assertFalse(nav.canGoBack)
        app.radio.pause()
    }

    @Test fun ausblenden_wirkt_ueberall() {
        ready { it.copy(recent = emptyList(), goOn = false) }
        val all = app.visible.value.byCountry["CU"]!!.take(3)
        all.forEach { app.store.toggle(0, it) }
        app.radio.play(all[0], all); app.radio.pause(); nav.player = true; shot("74_player_pause")
        rule.onAllNodesWithContentDescription("Ausblenden").onLast().performClick(); tap("Ausblenden"); shot("75_ausgeblendet_im_player")
        assertEquals(all[1].url, app.radio.now.value.station!!.url); assertFalse("In der Pause beginnt nichts zu spielen", app.radio.now.value.on)
        rule.onNodeWithText("Rückgängig").assertExists() // auch im Player zu sehen
        nav.player = false; nav.tab(Screen.Lists); shot("76_playlisten"); nav.open(Screen.OneList(0)); shot("77_favoriten")
        rule.onNodeWithText("2 Sender").assertExists()
        // Hoch rückt vor den vorigen sichtbaren Sender.
        app.store.hide(all[1]); app.store.unhide(all[0]); app.store.moveUp(0, all[2])
        assertEquals(listOf(all[2], all[0], all[1]).map { it.url }, app.store.now.favorites.stations.map { it.url })
        nav.tab(Screen.Lists); nav.open(Screen.OneList(-1)); rule.waitForIdle()
        app.store.hide(all[0]); app.store.hide(all[2]); shot("78_zuletzt_leer")
        // Der letzte Sender der Reihe ausgeblendet: Der Player schließt sich, statt einen verschwundenen Sender zu zeigen.
        all.forEach { app.store.unhide(it) }; app.radio.play(all[0], listOf(all[0])); nav.player = true; rule.waitForIdle()
        app.radio.hide(all[0]); rule.waitForIdle(); assertNull(app.radio.now.value.station); assertFalse(nav.player); shot("79_nichts_laeuft")
    }

    @Test fun playlist_auf_der_karte_ist_ganz_zu_sehen_und_der_name_fuehrt_zurueck() {
        ready { it.copy(goOn = false) }
        val cu = app.visible.value.byCountry["CU"]!!; val nz = app.visible.value.byCountry["NZ"]!!
        cu.take(3).forEach { app.store.toggle(0, it) }; rule.waitForIdle()
        rule.onNodeWithText("Favoriten").performClick(); shot("80_favoriten_kuba"); rule.mainClock.advanceTimeBy(700); shot("80_favoriten_kuba")
        val land = app.map.value!!.byCode["CU"]!!
        assertTrue(kotlin.math.abs(land.x - nav.camera.x) * nav.camera.zoom < 150); assertTrue(nav.camera.zoom > 3000)
        // Ein Sender aus einem anderen Land läuft: Der Name steht trotzdem da, obwohl die Karte nur die Playlist zeigt.
        app.radio.play(nz[0], nz); shot("81_fremder_sender"); assertEquals(nz[0].name, nav.homeTag[0]!!.name)
        // Weggeschoben: Der Name bleibt am Rand stehen, ein Tipp führt zurück.
        nav.camera.x = land.x; nav.camera.y = land.y; shot("82_weggeschoben")
        val tag = nav.homeTag[0]!!; assertTrue(tag.away)
        rule.onNodeWithContentDescription("Karte").performTouchInput { click(tag.box.center) }; shot("83_zurueck"); rule.mainClock.advanceTimeBy(700); shot("83_zurueck")
        assertFalse(nav.homeTag[0]!!.away); assertNull(nav.picked)
        app.radio.pause()
    }

    @Test fun neue_senderliste_berichtigt_auch_die_favoriten() {
        ready()
        val s = app.visible.value.byCountry["CU"]!![0]
        app.store.toggle(0, s.copy(cc = "AU", name = "Alter Name"))
        app.take(app.catalog.value!!)
        assertEquals(s, app.store.now.favorites.stations.single())
    }

    @Test fun timer_zeigt_und_behaelt_die_laufende_zeit() {
        ready(); val l = app.visible.value.byCountry["CU"]!!; app.radio.play(l[0], l)
        app.radio.setTimer(90); nav.over(Overlay.Timer); rule.waitForIdle()
        rule.onNodeWithText("Das Radio stoppt in 90 Minuten.").assertExists(); tap("15 min"); rule.onNodeWithText("Das Radio stoppt in 15 Minuten.").assertExists()
        tap("Timer starten"); assertEquals(15, app.radio.now.value.minutesLeft)
        nav.over(Overlay.Timer); rule.waitForIdle(); tap("Timer starten"); assertEquals(15, app.radio.now.value.minutesLeft)
        app.radio.setTimer(0); app.radio.pause()
    }

    /** Aarons Wunsch: Steht ein Sender in einer Playlist, zeigt jede Ansicht statt des Plus ein rotes Lesezeichen, sofort nach jeder Änderung. */
    private fun lesezeichen(art: String, look: Int) {
        val v = run { waitFor { app.visible.value.stations.isNotEmpty() }; app.visible.value }
        val ao = v.byCountry["AO"]!!; val s = ao.first { it.name.startsWith("FM Afro") }; val mark = "Schon in einer Playlist, ändern"; val plus = "In Playlist aufnehmen"
        ready(list = true) { it.copy(look = look, recent = (ao.take(5) + s).distinct(), playlists = listOf(Playlist(0, ""), Playlist(1, "Afrika"))) }
        fun row(on: Boolean, what: String) {
            rule.waitForIdle(); assertEquals(what, if (on) 1 else 0, rule.onAllNodesWithContentDescription("${s.name}, $mark").fetchSemanticsNodes().size)
            assertEquals(what, if (on) 0 else 1, rule.onAllNodesWithContentDescription("${s.name}, $plus").fetchSemanticsNodes().size)
        }
        fun everywhere(on: Boolean, step: String) {
            nav.asList = true; nav.tab(Screen.Home); nav.open(Screen.Land("AO")); app.radio.play(s, ao); app.radio.pause(); shot("96_${art}_land_$step"); row(on, "Land $step"); nav.back()
            nav.search = s.name; shot("96_${art}_suche_$step"); row(on, "Suche $step"); nav.search = ""
            nav.open(Screen.OneList(de.worldradio.app.ui.RECENT)); shot("96_${art}_zuletzt_$step"); row(on, "Zuletzt $step"); nav.back()
            nav.over(Overlay.Info(s, ao)); shot("96_${art}_info_$step"); rule.onAllNodesWithContentDescription(if (on) mark else plus).onLast().assertExists(); nav.closeOver()
            nav.asList = false; nav.picked = de.worldradio.app.ui.Marker(0.55f, 0.53f, listOf(s, ao[0]), "AO", true); shot("96_${art}_karte_$step"); row(on, "Karte $step"); nav.picked = null; nav.asList = true
            nav.player = true; shot("96_${art}_player_$step"); rule.onNodeWithText(if (on) "In Playlist" else "Hinzufügen").assertExists(); nav.player = false; rule.waitForIdle()
        }
        everywhere(false, "0ohne")
        // Über die Auswahl selbst aufnehmen, in eine eigene Playlist, nicht nur in die Favoriten.
        nav.open(Screen.Land("AO")); rule.waitForIdle()
        rule.onNodeWithContentDescription("${s.name}, $plus").performClick(); rule.waitForIdle(); tap("Afrika"); tap("Fertig"); row(true, "gleich nach dem Aufnehmen")
        everywhere(true, "1drin")
        // In zweien und aus einer entfernt: Das Zeichen bleibt, bis er in keiner mehr steht.
        app.store.toggle(0, s); app.store.toggle(1, s); nav.open(Screen.Land("AO")); row(true, "noch in den Favoriten")
        rule.onNodeWithContentDescription("${s.name}, $mark").performClick(); rule.waitForIdle(); tap("Favoriten"); tap("Fertig"); row(false, "gleich nach dem Entfernen")
        // Vor dem Zusammenfassen unter einer anderen Adresse gemerkt.
        val two = ao.firstOrNull { it.more.isNotEmpty() } ?: v.stations.first { it.more.isNotEmpty() && it.cc.isNotEmpty() }
        app.store.toggle(0, Station(two.more[0].url, "alt", two.cc)); app.take(app.catalog.value!!)
        nav.tab(Screen.Home); nav.search = two.name; shot("96_${art}_ersatz")
        assertTrue(rule.onAllNodesWithContentDescription("${two.name}, $mark").fetchSemanticsNodes().isNotEmpty()); nav.search = ""
    }
    @Test fun lesezeichen_zeigt_sender_in_playlisten_hell() = lesezeichen("hell", 0)
    @Test fun lesezeichen_zeigt_sender_in_playlisten_dunkel() = lesezeichen("dunkel", 1)

    // Jeder Bildschirm in mehreren Aufmachungen, zum Ansehen.
    @Test fun rundgang_dunkel() = rundgang("dunkel", 1f) { it.copy(look = 1) }
    @Test @Config(qualifiers = "en-rUS-w360dp-h640dp-xhdpi") fun rundgang_klein_englisch_gross() = rundgang("klein", 1.3f) { it.copy(language = "en") }
    @Test fun rundgang_hell() = rundgang("hell", 1f) { it }

    @Suppress("UNCHECKED_CAST")
    private val state get() = Radio::class.java.getDeclaredField("state").apply { isAccessible = true }.get(app.radio) as kotlinx.coroutines.flow.MutableStateFlow<Now>
    private fun down(s: Station, stuck: Boolean) { if (stuck) app.radio.pause(); state.value = state.value.copy(down = setOf(s.url), stuck = stuck) }

    /** Aarons Fall: Platina FM fällt aus. Die Ansicht bleibt, wo sie ist, und der nächste Sender läuft. */
    @Test fun ausfall_laesst_die_ansicht_stehen() {
        val dead = okhttp3.mockwebserver.MockWebServer().apply { dispatcher = object : okhttp3.mockwebserver.Dispatcher() { override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = okhttp3.mockwebserver.MockResponse().setResponseCode(500) }; start() }
        val ao = run { waitFor { app.visible.value.stations.isNotEmpty() }; app.visible.value.byCountry["AO"]!! }
        ready(list = true)
        for (view in listOf("Land", "Player", "Karte", "Playlist")) {
            // Die Liste zeigt den echten Sender, seine Adresse führt im Test ins Leere.
            val list = if (view == "Playlist") (0..30).map { ao[it].copy(url = dead.url("/$view$it").toString()) } else ao
            if (view == "Playlist") app.store.edit { it.copy(playlists = listOf(Playlist(0, "", list))) }
            nav.tab(Screen.Home); nav.asList = view != "Karte"
            when (view) { "Land" -> nav.open(Screen.Land("AO")); "Playlist" -> { nav.tab(Screen.Lists); nav.open(Screen.OneList(0)) } }
            rule.runOnUiThread { app.radio.play(list[7], list) }; rule.waitForIdle(); if (view == "Player") nav.player = true
            val before = Triple(nav.stack.toList(), nav.player, nav.asList)
            waitFor { rule.mainClock.advanceTimeBy(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)); app.radio.now.value.station!!.url != list[7].url }
            assertEquals(view, before, Triple(nav.stack.toList(), nav.player, nav.asList)); assertTrue(nav.overlays.isEmpty())
            assertTrue(view, list[7].url in app.radio.now.value.down); shot("96_ausfall_$view")
            app.radio.pause()
        }
        dead.shutdown()
    }

    private fun rundgang(art: String, schrift: Float, wie: (Saved) -> Saved) {
        org.robolectric.RuntimeEnvironment.setFontScale(schrift)
        val v = run { waitFor { app.visible.value.stations.isNotEmpty() }; app.visible.value }
        val long = v.stations.first { it.name.length > 90 && it.cc == "US" }; val cu = v.byCountry["CU"]!!
        ready(list = true) { wie(it.copy(playlists = listOf(Playlist(0, "", cu.take(4) + long), Playlist(1, "Eine Playlist mit einem wirklich langen Namen", emptyList())),
            recent = cu.take(3), hidden = listOf(cu[9], long.copy(url = "x")), songs = listOf(Song("Sehr langer Titel eines Liedes mit vielen Gästen feat. noch jemand", long.name, 1_700_000_000_000)), goOn = false)) }
        var n = 0
        fun s(name: String) = shot("R_${art}_%02d_$name".format(n++))
        s("liste"); nav.search = "xqzt"; s("nichts_gefunden"); nav.search = ""; nav.open(Screen.Land("CU")); s("land"); nav.over(Overlay.Info(long, cu)); s("info"); nav.closeOver()
        nav.over(Overlay.HideAsk(long)); s("ausblenden"); nav.closeOver(); nav.back(); nav.asList = false; s("karte"); nav.chip = 2; s("leere_playlist_auf_karte"); nav.chip = 1; s("favoriten_auf_karte"); nav.chip = 0
        app.radio.play(long, cu.take(3) + long); s("karte_mit_sender"); nav.player = true; s("player"); nav.over(Overlay.AddTo(long)); s("aufnehmen"); nav.closeOver(); nav.over(Overlay.Timer); s("timer"); nav.closeOver()
        down(long, true); s("player_ausfall"); nav.player = false; nav.tab(Screen.Home); s("karte_ausfall"); nav.asList = true; nav.open(Screen.Land("CU")); app.radio.play(cu[2], cu); down(cu[1], false); s("land_ausfall"); nav.over(Overlay.Info(cu[1], cu)); s("info_ausfall"); nav.closeOver()
        nav.tab(Screen.Lists); s("playlisten"); nav.open(Screen.OneList(0)); s("favoriten"); nav.back(); nav.open(Screen.OneList(1)); s("leere_playlist"); nav.over(Overlay.DeleteAsk(1, "Eine Playlist mit einem wirklich langen Namen")); s("loeschen"); nav.closeOver(); nav.over(Overlay.NewList); s("neue_playlist"); nav.closeOver()
        nav.tab(Screen.Songs); s("lieder"); nav.tab(Screen.Settings); s("einstellungen"); nav.open(Screen.Hidden); s("ausgeblendet"); nav.back(); nav.open(Screen.Quality); s("qualitaet"); nav.back(); nav.open(Screen.ListSettings); s("senderliste"); nav.back(); nav.open(Screen.Licenses); s("lizenzen")
        nav.tab(Screen.Home); nav.open(Screen.Trip); s("reise")
    }
}
