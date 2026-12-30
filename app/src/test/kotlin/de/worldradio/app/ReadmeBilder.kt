package de.worldradio.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import de.worldradio.app.ui.Nav
import de.worldradio.app.ui.Overlay
import de.worldradio.app.ui.Root
import de.worldradio.app.ui.Screen
import de.worldradio.app.ui.markers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Zeichnet die Bilder der README aus dem echten Code: gradlew testDebugUnitTest --tests '*ReadmeBilder*' -Preadme=docs-Ordner */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [35])
class ReadmeBilder {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: App = ApplicationProvider.getApplicationContext()
    private val nav = Nav()

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-xhdpi") fun deutsch() = alle("de", "Zum Tanzen", "Sonntagmorgen", "Nordlicht - Weite See")
    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-xhdpi") fun english() = alle("en", "Dancing", "Sunday morning", "Northern Light - Open Sea")

    private fun alle(sprache: String, tanzen: String, sonntag: String, lied: String) {
        val ziel = System.getProperty("readme").orEmpty()
        assumeTrue(ziel.isNotEmpty())
        val ordner = File(ziel, "screens/$sprache").apply { mkdirs() }
        waitFor { app.catalog.value != null && app.map.value != null && app.visible.value.stations.isNotEmpty() }
        val all = app.visible.value
        fun s(land: String, name: String) = all.byCountry[land]!!.filter { it.name.startsWith(name, true) }.maxBy { (if (it.hasPlace) 100 else 0) - it.name.length }
        val folge = SENDER.map { (land, name) -> s(land, name) }
        app.store.edit { it.copy(started = true, recent = folge, songs = listOf(
            Song(lied, folge[0].name, 1_798_000_000_000), Song("Marisol - Luna Clara", folge[1].name, 1_797_990_000_000), Song("The Harbour Five - Late Train", folge[2].name, 1_797_900_000_000))) }
        folge.take(4).forEach { app.store.toggle(0, it) }
        app.store.addPlaylist(tanzen, folge[4]); app.store.addPlaylist(sonntag, folge[1])
        rule.setContent { Root(app, nav) }
        fun shot(name: String) {
            repeat(8) { rule.waitForIdle(); Thread.sleep(60); shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(150) }
            val view = rule.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { view.draw(Canvas(image)) }
            File(ordner, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        nav.asList = false; shot("1_karte")
        nav.asList = true; shot("2_laender"); nav.asList = false
        val m = app.map.value!!; val g = m.byCode["DE"]!!
        nav.camera.x = g.x; nav.camera.y = g.y; nav.camera.zoom = 9000f; shot("3_karte_nah")
        // So sieht es aus, wenn ein Sender spielt. Ohne Netz wird der Zustand gesetzt.
        @Suppress("UNCHECKED_CAST")
        val zustand = Radio::class.java.getDeclaredField("state").apply { isAccessible = true }.get(app.radio) as MutableStateFlow<Now>
        zustand.value = Now(folge[0], on = true, sounding = true, song = lied, queue = folge)
        nav.player = true; shot("4_player")
        zustand.value = zustand.value.copy(minutesLeft = 30, timerEnd = Long.MAX_VALUE / 2)
        nav.over(Overlay.Timer); shot("5_timer"); nav.closeOver()
        zustand.value = zustand.value.copy(minutesLeft = 0, timerEnd = 0)
        nav.tab(Screen.Lists); shot("6_playlisten")
        nav.tab(Screen.Songs); shot("7_lieder")
        nav.tab(Screen.Home); nav.open(Screen.Trip); shot("8_reise")
        nav.tab(Screen.Settings); shot("9_einstellungen")
        app.store.edit { it.copy(look = 1) }; nav.player = true; shot("10_player_dunkel")
    }

    private fun waitFor(ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!ok()) { check(System.currentTimeMillis() < end) { "Zeit abgelaufen" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
    }

    private companion object {
        val SENDER = listOf("DE" to "FluxFM", "FR" to "FIP", "US" to "KEXP", "CH" to "Radio Swiss Jazz", "GB" to "BBC Radio 6 Music")
    }
}
