package de.worldradio.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import de.worldradio.app.ui.Nav
import de.worldradio.app.ui.Root
import de.worldradio.app.ui.Screen
import de.worldradio.app.ui.markers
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
import java.util.zip.GZIPOutputStream

/** Eigene Senderlisten, nur mit erfundenen Sendern. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [35], qualifiers = "de-rDE-w390dp-h844dp-xhdpi")
class ImportTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: App = ApplicationProvider.getApplicationContext()
    private val nav = Nav()

    private fun waitFor(ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 60_000
        while (!ok()) { check(System.currentTimeMillis() < end) { "Zeit abgelaufen" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
    }

    private fun start() { waitFor { app.catalog.value != null && app.map.value != null && app.visible.value.stations.isNotEmpty() }; app.store.edit { it.copy(started = true) } }

    private fun file(name: String, text: String, packed: Boolean = name.endsWith(".gz")) = File(app.cacheDir, name).apply {
        if (packed) GZIPOutputStream(outputStream()).use { it.write(text.toByteArray()) } else writeText(text)
    }

    private fun import(f: File): ImportResult {
        app.import(Uri.fromFile(f)); waitFor { !app.importing.value && app.imported.value != null }
        val all = app.catalog.value!!
        waitFor { app.visible.value.stations.size == all.stations.size - app.store.now.hidden.count { it.url in all.byUrl } }
        return app.imported.value!!
    }

    private fun shot(name: String) {
        repeat(6) { rule.waitForIdle(); Thread.sleep(80); shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(100) }
        rule.waitForIdle()
        val dir = File(System.getProperty("bilder")!!).apply { mkdirs() }
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(image)) }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun row(vararg f: Any) = (f.map { it.toString() } + List(11 - f.size) { "" }).joinToString("\t")
    private val head = "WR1\t2026-12-30\t6"

    @Test fun fremde_dateien_werden_geprueft() {
        val r = OwnLists.read(listOf("$head", row("http://a.example/1", "Eins\u0007", "DE", "", "52.5", "13.4", "pop|rock", "MP3", "128", "2"),
            row("https://a.example/1/", "Doppelt", "DE", "", "", "", "", "", "", "0"), row("ftp://a.example/2", "Kein Web", "DE", "", "", "", "", "", "", "0"),
            row("http://a.example/3", "", "ZZ", "", "NaN", "500", "", "", "-5", "9", "http://a.example/3b\u001fMP3\u001f64\u001f77"), "kaputt", "").joinToString("\n").byteInputStream())
        assertEquals(2, r.skipped); assertEquals(2, r.stations.size)
        val three = r.stations[0]; val one = r.stations[1]
        assertEquals("Eins", one.name); assertEquals(listOf("pop", "rock"), one.genres); assertTrue(one.hasPlace)
        assertEquals("a.example", three.name); assertEquals("", three.cc); assertFalse(three.hasPlace); assertEquals(0, three.quality); assertEquals(0, three.bitrate); assertEquals(0, three.more[0].quality)
    }

    @Test fun m3u_mit_laendern_und_genres() {
        val s = OwnLists.read("\uFEFF#EXTM3U\r\n#EXTINF:-1 tvg-logo=\"x,y\" group-title=\"Germany\",Radio A, Berlin\r\nhttp://a.example/a\r\n#EXTINF:-1 group-title=\"Jazz\",B\n#EXTVLCOPT:x\nhttp://a.example/b\n#EXTINF:0,C\nhttp://a.example/c\nhttp://a.example/d\n".byteInputStream()).stations.associateBy { it.url.last() }
        assertEquals("Radio A, Berlin", s['a']!!.name); assertEquals("DE", s['a']!!.cc); assertTrue(s['a']!!.genres.isEmpty())
        assertEquals("", s['b']!!.cc); assertEquals(listOf("Jazz"), s['b']!!.genres); assertEquals("C", s['c']!!.name); assertEquals("a.example", s['d']!!.name)
    }

    @Test fun name_der_datei() {
        assertEquals("neue_sender.tsv.gz", OwnLists.plainName("neue_sender (1).tsv.gz")); assertEquals("a.m3u", OwnLists.plainName("a(12).m3u")); assertEquals("Mix (3) neu.m3u", OwnLists.plainName("Mix (3) neu.m3u"))
    }

    @Test fun importieren_benutzen_ersetzen_entfernen() {
        start()
        val before = app.catalog.value!!.stations; val have = before.first { it.cc == "DE" && it.url.startsWith("http") }
        val twin = have.url.replaceBefore("://", if (have.url.startsWith("https")) "http" else "https")
        val f = file("neue_sender.tsv.gz", listOf(head,
            row("http://neu.example/berlin", "Aaa Testfunk Berlin", "DE", "Berlin", "52.5", "13.4", "rock", "MP3", "128", "2"),
            row("http://neu.example/de", "Zzz Testfunk ohne Ort", "DE", "", "", "", "", "", "", "0"),
            row("http://neu.example/frei", "Testfunk ohne Land", "", "", "", "", "", "", "", "0"),
            row(twin, "Hat er schon", "DE", "", "", "", "", "", "", "0"), "unsinn").joinToString("\n"))
        rule.setContent { Root(app, nav) }
        nav.tab(Screen.Settings); shot("I1_einstellungen"); nav.open(Screen.Own); shot("I2_leer")
        assertEquals(ImportResult.Done(3, 1, 1, false), import(f)); shot("I3_importiert")
        rule.onNodeWithText("3 Sender sind dazugekommen.", substring = true).assertExists()
        fun find(u: String) = app.visible.value.stations.single { it.url == u }
        assertEquals(before.size + 3, app.catalog.value!!.stations.size)
        assertEquals("die fast gleiche Adresse führt zum vorhandenen Sender", have.url, app.catalog.value!!.byUrl[twin]!!.url)
        val names = app.visible.value.byCountry["DE"]!!.map { it.name }
        assertEquals("nach Namen einsortiert", names.sortedWith(String.CASE_INSENSITIVE_ORDER), names)
        // Karte: der eine hat einen eigenen Punkt, der andere steckt im Schild seines Landes
        val near = markers(app.map.value!!, app.visible.value, 400_000f, true)
        assertEquals(1, near.count { it.single?.url == "http://neu.example/berlin" })
        assertTrue(near.single { it.noPlace && it.cc == "DE" }.stations.any { it.url == "http://neu.example/de" })
        // Suche, Playlist, Player
        nav.tab(Screen.Home); rule.onNode(hasSetTextAction()).performTextInput("Testfunk"); shot("I4_suche")
        for (n in listOf("Aaa Testfunk Berlin", "Zzz Testfunk ohne Ort", "Testfunk ohne Land")) rule.onNodeWithText(n).assertExists()
        nav.search = ""; nav.open(Screen.Land("")); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput("Testfunk"); shot("I5_ohne_land"); rule.onNodeWithText("Testfunk ohne Land").assertExists()
        val queue = app.visible.value.byCountry["DE"]!!; val berlin = find("http://neu.example/berlin"); val free = find("http://neu.example/frei")
        app.radio.play(berlin, queue); nav.player = true; shot("I6_player")
        rule.onAllNodesWithText("Aaa Testfunk Berlin").onFirst().assertExists()
        app.radio.next(); assertEquals(queue[queue.indexOf(berlin) + 1], app.radio.now.value.station); app.radio.previous(); assertEquals(berlin, app.radio.now.value.station); app.radio.pause()
        nav.player = false; app.store.toggle(0, berlin); app.store.hide(free); waitFor { app.visible.value.stations.none { it.url == free.url } }
        // Neustart
        assertEquals(listOf("neue_sender.tsv.gz"), OwnLists.load(app).map { it.name }); assertEquals(app.own.value[0].stations, OwnLists.load(app)[0].stations)
        // Eine Aktualisierung der Senderliste lässt die eigenen Sender stehen
        app.take(app.base.value!!); assertEquals(before.size + 3, app.catalog.value!!.stations.size)
        // Kaputte und leere Dateien ändern nichts
        assertEquals(ImportResult.Unreadable, import(file("neue_sender (1).tsv.gz", "x").apply { writeBytes(readBytes().copyOf(12)) }))
        assertEquals(ImportResult.Empty, import(file("bild.jpg", "\u0000\u0001 kein Sender")))
        assertEquals(before.size + 3, app.catalog.value!!.stations.size)
        // Neue Fassung derselben Liste
        assertEquals(ImportResult.Done(1, 0, 0, true), import(file("neue_sender (1).tsv.gz", head + "\n" + row("http://neu.example/neu", "Testfunk Neu", "FR", "", "", "", "", "", "", "0"))))
        assertEquals(1, app.own.value.size); assertNull(app.catalog.value!!.byUrl["http://neu.example/de"])
        // Entfernen
        nav.tab(Screen.Settings); nav.open(Screen.Own); rule.waitForIdle()
        rule.onNodeWithContentDescription("neue_sender.tsv.gz, Entfernen").performClick(); shot("I7_entfernen")
        rule.onNodeWithText("Entfernen").performClick()
        waitFor { app.own.value.isEmpty() && app.catalog.value!!.stations.size == before.size }
        assertEquals(before, app.catalog.value!!.stations); assertTrue(OwnLists.load(app).isEmpty())
        assertEquals("in der Playlist bleibt er", listOf(berlin), app.store.now.favorites.stations)
        assertTrue(Spots.of(berlin) != null)
    }

    @Test fun sehr_grosse_liste_bleibt_schnell() {
        start()
        val n = 300_000; val places = app.catalog.value!!.stations.filter { it.hasPlace }
        fun used(): Long { System.gc(); Thread.sleep(100); System.gc(); return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1_000_000 }
        val m0 = used()
        val f = file("gross.tsv.gz", buildString {
            append("WR1\t2026-12-30\t$n")
            for (i in 0 until n) { val p = places[i % places.size]; append('\n').append(if (i % 5 == 0) row("https://stream$i.example.com/radio/$i/stream.mp3", "Erfundener Sender Nummer $i", p.cc, p.region, p.lat!!, p.lon!!, "pop", "MP3", "128", "2")
                else row("https://stream$i.example.com/radio/$i/stream.mp3", "Erfundener Sender Nummer $i", if (i % 5 < 3) "" else p.cc, "", "", "", "rock", "MP3", "128", "2")) }
        })
        fun <T> time(what: String, most: Long, f: () -> T): T { val t = System.nanoTime(); val r = f(); val ms = (System.nanoTime() - t) / 1_000_000; println("GROSS $what: $ms ms"); assertTrue("$what dauert $ms ms", ms < most); return r }
        val r = time("Import", 40_000) { import(f) } as ImportResult.Done
        assertEquals(n, r.added); println("GROSS Speicher: ${used() - m0} MB für $n Sender")
        time("Laden", 15_000) { OwnLists.load(app) }
        val v = app.visible.value; val none = v.byCountry[""]!!; assertTrue(none.size > 100_000)
        time("Sender starten", 1_500) { app.radio.play(none[100_000], none) }
        time("100-mal weiter", 3_000) { repeat(100) { app.radio.next() } }
        assertEquals(none[100_100], app.radio.now.value.station); app.radio.pause()
        for (z in listOf(500f, 2_200f, 9_000f, 60_000f, 400_000f)) time("Karte bei $z", 8_000) { markers(app.map.value!!, v, z, z > 8_000f, none[5]) }
        rule.setContent { Root(app, nav) }
        time("Start der Anzeige", 15_000) { shot("I8_gross_laender") }
        nav.open(Screen.Land("")); time("Liste ohne Land", 15_000) { shot("I9_gross_ohne_land") }
        rule.onAllNodesWithText("Erfundener Sender Nummer", substring = true).onFirst().assertExists()
        rule.onNode(hasSetTextAction()).performTextInput("Nummer 29999"); time("Suche", 15_000) { shot("I10_gross_suche") }
        rule.onNodeWithText("Erfundener Sender Nummer 299992").assertExists()
        nav.back(); nav.asList = false; time("Karte", 15_000) { shot("I11_gross_karte") }
        app.radio.play(none[7], none); nav.player = true; time("Player", 15_000) { shot("I12_gross_player") }; app.radio.pause()
    }
}
