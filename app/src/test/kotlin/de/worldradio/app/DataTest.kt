package de.worldradio.app

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Ohne WorkManager, der sich je Prozess nur einmal einrichten lässt. */
class TestApp : App() {
    override fun scheduleUpdates(days: Int, wifiOnly: Boolean) = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestApp::class)
class DataTest {
    private val app: App = ApplicationProvider.getApplicationContext()

    private fun waitFor(ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!ok()) { check(System.currentTimeMillis() < end) { "Zeit abgelaufen" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
    }

    private fun de(n: Int) = app.visible.value.byCountry["DE"]!![n]

    @Test fun liste_ist_vollstaendig_lesbar() {
        waitFor { app.catalog.value != null }
        val c = app.catalog.value!!
        assertTrue(c.stations.size > 70_000); assertTrue(c.stations.count { it.hasPlace } > 10_000)
        assertEquals(c.stations.size, c.byUrl.size)
        waitFor { app.map.value != null }
        val missing = c.stations.map { it.cc }.toSet() - app.map.value!!.byCode.keys
        assertEquals(setOf("", "UN"), missing) // ohne Land gibt es keinen Kreis, nur die Liste
    }

    @Test fun eigene_daten_ueberleben_den_neustart() {
        waitFor { app.catalog.value != null && app.visible.value.stations.isNotEmpty() }
        val a = de(1); val b = de(2)
        app.store.toggle(0, a); app.store.toggle(0, b); app.store.moveUp(0, b); app.store.hide(a)
        app.store.edit { it.copy(language = "en", qualities = setOf(3, 4)) }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); Thread.sleep(20) }
        val again = Store(app, app.scope).now
        assertEquals(listOf(b, a), again.favorites.stations)
        assertEquals(listOf(a), again.hidden); assertEquals("en", again.language); assertEquals(setOf(3, 4), again.qualities)
    }

    @Test fun neue_liste_wird_geladen_und_kaputte_abgelehnt() = runBlocking {
        waitFor { app.catalog.value != null }
        val before = app.catalog.value!!.stations.size
        var body = app.assets.open("senderliste.bin").readBytes(); var code = 200
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setHeader("ETag", "\"a\"").apply {
                if (code == 200 && request.getHeader("If-None-Match") != "\"a\"") setBody(Buffer().write(body))
                else setResponseCode(if (code == 200) 304 else code)
            }
        }
        val url = server.url("/").toString()
        suspend fun run() = withContext(Dispatchers.IO) { Updater.run(app, url) }
        body = body.copyOf(1000); assertEquals(UpdateResult.FAILED, run())
        assertEquals(before, app.catalog.value!!.stations.size)
        code = 404; assertEquals(UpdateResult.MISSING, run())
        code = 200; body = app.assets.open("senderliste.bin").readBytes()
        assertEquals(UpdateResult.OK, run()); assertEquals("\"a\"", app.store.now.etag)
        assertEquals(UpdateResult.OK, run()) // 304
        server.shutdown()
    }

    @Test fun adresse_aus_wiedergabelisten() {
        assertEquals("http://a.b:80/x", Radio.firstAddress("[playlist]\nFile1=http://a.b:80/x\nTitle1=Y"))
        assertEquals("https://a.b/c?d=1&e=2", Radio.firstAddress("<track><location>https://a.b/c?d=1&amp;e=2</location></track>"))
        assertTrue(Radio.isPlaylistFile("http://a/b.PLS?x=1")); assertTrue(!Radio.isPlaylistFile("http://a/b.m3u8"))
    }

    @Test fun aehnliche_sender_passen() {
        waitFor { app.visible.value.stations.isNotEmpty() }
        val s = app.visible.value.byCountry["DE"]!!.first { "jazz" in it.genres }
        val l = similar(s, app.visible.value, 6)
        assertEquals(6, l.size); assertTrue(l.all { it.url != s.url && it.genres.any { g -> g in s.genres } })
    }
}
