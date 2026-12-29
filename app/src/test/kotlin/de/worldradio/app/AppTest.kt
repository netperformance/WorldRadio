package de.worldradio.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import de.worldradio.app.ui.Nav
import de.worldradio.app.ui.Overlay
import de.worldradio.app.ui.Root
import de.worldradio.app.ui.Screen
import de.worldradio.app.ui.markers
import org.junit.Assert.assertEquals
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

    private fun ready(started: Boolean = true, change: (Saved) -> Saved = { it }) {
        waitFor { app.catalog.value != null && app.map.value != null && app.visible.value.stations.isNotEmpty() }
        app.store.edit { change(it.copy(started = started)) }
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
        ready()
        shot("01_karte")
        rule.onNodeWithText("Liste").performClick()
        shot("02_liste")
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
    }

    @Test fun player_und_blaetter() {
        ready { it.copy(songs = listOf(Song("Nordwind", "Radio Elbstrand", System.currentTimeMillis()))) }
        val list = listOf(de(10), de(500), de(900))
        app.store.toggle(0, list[0]); app.store.addPlaylist("Zum Tanzen", list[1])
        app.radio.play(list[0], list)
        nav.player = true
        shot("10_player")
        app.radio.setTimer(30)
        shot("11_player_timer")
        nav.over(Overlay.Timer); shot("12_timer"); nav.closeOver()
        nav.over(Overlay.Volume(list[0])); shot("13_lautstaerke")
        rule.onNodeWithText("Aus").performClick()
        assertEquals(0, app.store.now.evenOf(list[0])); assertEquals(1, app.store.now.evenOf(list[1]))
        nav.closeOver()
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

    @Test fun erster_start() { ready(started = false); shot("30_start") }

    @Test fun karte_mit_orten_teilt_sich_beim_hineinzoomen() {
        ready()
        val m = app.map.value!!; val g = m.byCode["DE"]!!
        val germany = app.visible.value.byCountry["DE"]!!
        assertEquals(germany.size, markers(m, app.visible.value, 2000f, false).single { it.cc == "DE" }.count)
        nav.camera.x = g.x; nav.camera.y = g.y; nav.camera.zoom = 9000f; shot("31_karte_orte")
        nav.camera.zoom = 120_000f; shot("32_karte_nah")
        nav.picked = markers(m, app.visible.value, 200_000f, true).first { it.single != null }; shot("33_karte_sender")
    }

}
