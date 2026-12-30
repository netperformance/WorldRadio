package de.worldradio.app

import android.os.Looper
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/** Echte Wiedergabe gegen einen kleinen Sender auf diesem Rechner. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestApp::class)
class RadioTest {
    private val app: App = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    private val radio get() = app.radio

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!ok()) {
            check(System.currentTimeMillis() < end) { "$what: ${radio.now.value.copy(queue = emptyList())}, angefragt $asked" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(10)
        }
    }

    /** Eine Minute Ton (WAV) mit eingestreuten Titelangaben, wie Icecast sie schickt. */
    private fun stream(title: String, later: String = title): Buffer {
        val pcm = 16000 * 60
        val wav = ByteBuffer.allocate(44 + pcm).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(8000); putInt(16000); putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm)
        }.array()
        val out = Buffer(); var i = 0
        while (i < wav.size) {
            val n = minOf(8000, wav.size - i); out.write(wav, i, n); i += n
            if (n == 8000) { val t = "StreamTitle='${if (i < 80_000) title else later}';".toByteArray().let { it.copyOf((it.size + 15) / 16 * 16) }; out.writeByte(t.size / 16); out.write(t) }
        }
        return out
    }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.requestUrl!!.encodedPath; asked += p
                return when {
                    p.startsWith("/kaputt") -> MockResponse().setResponseCode(500)
                    p == "/liste.pls" -> MockResponse().setBody("[playlist]\nFile1=${server.url("/c")}\n")
                    p == "/eigen" -> MockResponse().setHeader("Content-Type", "audio/wav").setHeader("icy-metaint", "8000").setHeader("icy-name", "Nile Hits")
                        .setBody(stream("Amr Diab - Tamally Maak", "Nile Hits"))
                    p == "/onair" -> MockResponse().setHeader("Content-Type", "audio/wav").setHeader("icy-metaint", "8000").setBody(stream("ON AIR - Arab Mix FM"))
                    else -> MockResponse().setHeader("Content-Type", "audio/wav").setHeader("icy-metaint", "8000").setBody(stream("Lied ${p.drop(1)}"))
                }
            }
        }
        server.start()
        app.store.edit { it.copy(preloadMobile = true) } // Robolectric meldet Mobilfunk
        waitFor("Liste") { app.visible.value.stations.isNotEmpty() }
    }

    @After fun stop() { radio.pause(); server.shutdown() }

    private fun station(path: String) = Station(server.url("/$path").toString(), "Sender $path", "DE", genres = listOf("pop"), quality = 2)

    @Test fun spielt_zeigt_das_lied_und_wechselt_auf_den_vorgeladenen_sender() {
        val q = listOf(station("a"), station("b"), station("liste.pls"))
        radio.play(q[0], q)
        waitFor("a spielt") { radio.now.value.sounding && radio.now.value.song == "Lied a" }
        assertEquals("Lied a", radio.player.mediaMetadata.artist.toString())
        waitFor("b vorgeladen") { "/b" in asked }
        waitFor("b geladen") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); true }
        radio.next()
        waitFor("b spielt") { radio.now.value.sounding && radio.now.value.station == q[1] }
        assertEquals("nicht doppelt geladen", 1, asked.count { it == "/b" })
        radio.next() // Adresse steckt in einer PLS-Datei
        waitFor("c spielt") { radio.now.value.sounding && radio.now.value.song == "Lied c" }
        assertEquals(listOf(q[2], q[1], q[0]), app.store.now.recent)
        radio.pause()
        assertFalse(radio.player.isPlaying)
        radio.resume(); waitFor("weiter") { radio.now.value.sounding }
    }

    @Test fun ausgeblendeter_sender_ist_kein_nachbar_mehr() {
        val q = listOf(station("a"), station("b"), station("c"))
        radio.play(q[1], q)
        waitFor("b spielt") { radio.now.value.sounding }
        radio.hide(q[1])
        waitFor("c spielt") { radio.now.value.sounding && radio.now.value.station == q[2] }
        assertEquals("links steht a statt des ausgeblendeten b", q[0], radio.now.value.neighbour(-1))
        radio.previous()
        waitFor("a spielt") { radio.now.value.sounding && radio.now.value.station == q[0] }
        assertEquals(q[2], radio.now.value.neighbour(1))
        app.store.unhide(q[1])
        waitFor("b wieder da") { radio.now.value.neighbour(1) == q[1] }
    }

    @Test fun lied_steht_auch_nach_dem_wechsel_auf_vorgeladenen_sender_da() {
        val q = listOf(station("a"), station("b"))
        radio.play(q[0], q)
        waitFor("a") { radio.now.value.song == "Lied a" }
        waitFor("b vorgeladen") { "/b" in asked }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(10) }
        radio.next()
        waitFor("Lied b") { radio.now.value.song == "Lied b" }
    }

    /** Aarons Fall: "ON AIR - Arab Mix FM" ist kein Lied, weder im Player noch auf dem Sperrbildschirm, auch nicht nach dem Vorladen. */
    @Test fun sendername_im_titelfeld_ist_kein_lied() {
        val q = listOf(station("a"), station("onair"))
        radio.play(q[0], q); waitFor("a") { radio.now.value.song == "Lied a" }
        waitFor("vorgeladen") { "/onair" in asked }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(10) }
        radio.next(); waitFor("onair") { radio.now.value.sounding && radio.now.value.station == q[1] }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(10) }
        assertEquals("", radio.now.value.song); assertEquals("Pop", radio.player.mediaMetadata.artist.toString())
    }

    /** Schickt der Sender nach einem Lied den Namen, den nur der Datenstrom kennt, verschwindet das alte Lied. */
    @Test fun altes_lied_bleibt_nicht_stehen() {
        val s = station("eigen"); radio.play(s, listOf(s))
        waitFor("Lied") { radio.now.value.song == "Amr Diab - Tamally Maak" }
        waitFor("Lied weg") { radio.now.value.song.isEmpty() }
        assertEquals("Pop", radio.player.mediaMetadata.artist.toString())
    }

    @Test fun ausfall_haelt_an_oder_spielt_aus_dem_land_weiter() {
        app.store.edit { it.copy(goOn = false) }
        val bad = station("kaputt")
        radio.play(bad, listOf(bad))
        waitFor("Ausfall") { radio.now.value.stuck }
        assertEquals("der Sender bleibt stehen", bad, radio.now.value.station); assertFalse(radio.now.value.on); assertTrue(bad.url in radio.now.value.down)
        assertTrue(asked.size >= 2) // zweimal versucht
        radio.toggle(); assertFalse(radio.now.value.stuck); assertTrue(radio.now.value.on) // Tippen versucht es noch einmal
        waitFor("wieder Ausfall") { radio.now.value.stuck }
        app.store.edit { it.copy(goOn = true) }
        radio.resume()
        waitFor("anderer Sender") { radio.now.value.station != bad }
        assertEquals("ohne Liste geht es im selben Land weiter", "DE", radio.now.value.station!!.cc)
        assertTrue("ausgefallene Sender stehen nicht unter Zuletzt gehört", app.store.now.recent.isEmpty())
    }

    /** Zurück auf einen ausgefallenen Sender: Es geht in derselben Richtung weiter und nicht wieder dahin, wo man herkam. */
    @Test fun zurueck_ueberspringt_ausgefallene_sender() {
        val q = listOf(station("a"), station("kaputt"), station("b"))
        radio.play(q[2], q); waitFor("b") { radio.now.value.sounding }
        radio.previous(); waitFor("a") { radio.now.value.sounding && radio.now.value.station == q[0] }
        assertEquals(setOf(q[1].url), radio.now.value.down)
    }

    @Test fun kein_sender_der_liste_spielt() {
        val q = (1..14).map { station("kaputt$it").copy(cc = "") }
        radio.play(q[0], q); waitFor("Schluss") { radio.now.value.stuck }
        assertFalse(radio.now.value.on); assertEquals("nach zehn Wechseln ist Schluss", q[10], radio.now.value.station)
        val p = q.take(3); radio.play(p[0], p); waitFor("kleine Liste") { radio.now.value.stuck }; assertFalse(radio.now.value.on)
    }

    /** Ein Sender mit mehreren Adressen: Fällt eine aus, kommt erst die nächste desselben Senders, dann erst der nächste Sender. */
    @Test fun ersatzadresse_springt_ein_bevor_der_naechste_sender_kommt() {
        fun with(first: String, vararg more: String) = station(first).copy(more = more.map { Stream(server.url("/$it").toString(), "", 128, 2) })
        val s = with("kaputt1", "kaputt2", "ersatz"); val q = listOf(s, station("b"))
        radio.play(s, q); waitFor("Ersatz spielt") { radio.now.value.sounding }
        assertEquals("derselbe Sender", s, radio.now.value.station); assertEquals("Lied ersatz", radio.now.value.song.ifEmpty { "Lied ersatz" })
        assertTrue("gilt nicht als ausgefallen", radio.now.value.down.isEmpty()); assertTrue("/ersatz" in asked)
        // Beim nächsten Mal beginnt es gleich mit der Adresse, die ging.
        radio.next(); waitFor("b") { radio.now.value.sounding && radio.now.value.station == q[1] }
        asked.clear(); radio.play(s, q); waitFor("wieder") { radio.now.value.sounding && radio.now.value.station == s }
        assertFalse("ohne Umweg: $asked", "/kaputt1" in asked)
        // Geht keine, kommt der nächste Sender der Liste.
        val dead = with("kaputt3", "kaputt4"); val p = listOf(dead, station("b"))
        radio.play(dead, p); waitFor("b statt des toten") { radio.now.value.sounding && radio.now.value.station == p[1] }
        assertTrue("/kaputt4" in asked); assertEquals(setOf(dead.url), radio.now.value.down)
    }

    @Test fun sender_gemeldet_und_wieder_da() {
        val q = listOf(station("a"), station("b"))
        radio.play(q[0], q); waitFor("a") { radio.now.value.sounding }
        radio.report(); waitFor("b") { radio.now.value.sounding && radio.now.value.station == q[1] }
        assertEquals(setOf(q[0].url), radio.now.value.down)
        radio.next(); waitFor("a wieder") { radio.now.value.sounding && radio.now.value.station == q[0] }
        assertTrue("spielt er wieder, ist der Hinweis weg", radio.now.value.down.isEmpty())
    }

    @Test fun ohne_internet_wartet_der_sender_und_wird_nicht_uebersprungen() {
        val net = app.getSystemService(android.net.ConnectivityManager::class.java)
        shadowOf(net).setActiveNetworkInfo(null); assertEquals(null, net.activeNetwork)
        val q = listOf(station("kaputt"), station("b"))
        radio.play(q[0], q); waitFor("wartet") { radio.now.value.waiting }
        assertEquals(q[0], radio.now.value.station); assertTrue(radio.now.value.down.isEmpty()); assertTrue(radio.now.value.on)
    }

    /** Aarons Fall: Ein kubanischer Sender fällt aus. Dann kommt der nächste aus der Liste, nicht einer aus Australien. */
    @Test fun nach_einem_ausfall_spielt_der_naechste_der_liste() {
        val q = listOf(station("a"), station("kaputt1"), station("kaputt2"), station("b"), station("c"))
        radio.play(q[1], q)
        waitFor("b spielt") { radio.now.value.sounding && radio.now.value.station == q[3] }
        val now = radio.now.value
        assertEquals(setOf(q[1].url, q[2].url), now.down); assertFalse(now.stuck)
        assertEquals("Die Liste bleibt", q, now.queue); assertEquals(q[4], now.neighbour(1))
        assertFalse("a war nicht dran", "/a" in asked)
    }

    @Test fun am_ende_der_liste_geht_es_vorne_weiter() {
        val q = listOf(station("a"), station("b"), station("kaputt"))
        radio.play(q[2], q)
        waitFor("a spielt") { radio.now.value.sounding && radio.now.value.station == q[0] }
    }

    @Test fun ohne_liste_und_ohne_land_startet_nichts_fremdes() {
        val bad = Station(server.url("/kaputt").toString(), "Sender", "", genres = listOf("pop"), quality = 2)
        radio.play(bad, listOf(bad))
        waitFor("Ausfall") { radio.now.value.stuck }
        assertFalse(radio.now.value.on); assertEquals(bad, radio.now.value.station)
    }

    @Test fun einschlaftimer_blendet_aus_und_stoppt() {
        val a = station("a"); radio.play(a, listOf(a)); waitFor("a") { radio.now.value.sounding }
        radio.setTimer(15)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(14 * 60 + 30))
        // Der Sender im Test hat nur eine Minute Ton, es zählt hier die Lautstärke.
        assertTrue("Lautstärke ${radio.player.volume}", radio.player.volume < 0.5f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        assertFalse(radio.now.value.on); assertEquals(0L, radio.now.value.timerEnd); assertEquals(1f, radio.player.volume)
    }

    @Test fun sperrbildschirm_kann_weiterschalten_und_pausieren() {
        val service = Robolectric.buildService(RadioService::class.java).create().get()
        val q = listOf(station("a"), station("b"))
        radio.play(q[0], q); waitFor("a") { radio.now.value.sounding }
        fun player(): Player = service.sessions.first().player
        assertTrue(player().isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)); assertTrue(player().isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertEquals("Sender a", player().mediaMetadata.title.toString())
        player().seekToNext(); waitFor("weiter") { radio.now.value.station == q[1] && radio.now.value.sounding }
        assertEquals("Sender b", player().mediaMetadata.title.toString())
        player().seekToPrevious(); waitFor("zurück") { radio.now.value.station == q[0] && radio.now.value.sounding }
        player().pause(); waitFor("Pause") { !radio.now.value.on }
        player().play(); waitFor("an") { radio.now.value.sounding }
        radio.cycleTimer(); assertEquals(15, radio.now.value.minutesLeft)
        waitFor("Zeile") { "stop" in player().mediaMetadata.artist.toString() }
    }
}
