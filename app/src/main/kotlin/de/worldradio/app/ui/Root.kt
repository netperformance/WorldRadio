package de.worldradio.app.ui

import android.graphics.Color.TRANSPARENT
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.worldradio.app.App
import de.worldradio.app.Now
import de.worldradio.app.OwnList
import de.worldradio.app.R
import de.worldradio.app.Saved
import de.worldradio.app.Station
import de.worldradio.app.localeConfig
import kotlinx.coroutines.delay

sealed interface Screen {
    data object Home : Screen
    data class Land(val cc: String) : Screen
    data class Group(val title: String, val stations: List<Station>) : Screen
    data object Trip : Screen
    data object Lists : Screen
    data class OneList(val id: Long) : Screen
    data object Songs : Screen
    data object Settings : Screen
    data object ListSettings : Screen
    data object Quality : Screen
    data object Hidden : Screen
    data object Own : Screen
    data object Licenses : Screen
    data object LicenseText : Screen
}

sealed interface Overlay {
    data class Info(val s: Station, val queue: List<Station>) : Overlay
    data class AddTo(val s: Station) : Overlay
    data class HideAsk(val s: Station) : Overlay
    data class DeleteAsk(val id: Long, val name: String) : Overlay
    data class DropAsk(val list: OwnList) : Overlay
    data object Timer : Overlay
    data object NewList : Overlay
}

/** Wo man gerade ist. Überlebt das Drehen des Handys. */
class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val overlays = mutableStateListOf<Overlay>()
    var player by mutableStateOf(false)
    var undo by mutableStateOf<Station?>(null)
    // Startseite
    var asList by mutableStateOf(true) // die App beginnt mit der Liste
    var chip by mutableStateOf(0)
    var search by mutableStateOf("")
    val countries = LazyListState() // wer aus einem Land zurückkommt, steht wieder an derselben Stelle
    var byCount by mutableStateOf(false)
    val camera = Camera()
    var focused = "" // zu diesem Sender ist die Karte zuletzt gesprungen
    var picked by mutableStateOf<Marker?>(null)
    val playerCamera = Camera(0.53f, 0.33f, 2500f)
    val tripTag = arrayOfNulls<Tag>(1)
    val homeTag = arrayOfNulls<Tag>(1)
    val tag = arrayOfNulls<Tag>(1) // Namensschild auf der Karte im Player, für Tests
    var tripArea by mutableStateOf(0)

    fun tab(s: Screen) { stack.clear(); stack += s; player = false }
    fun open(s: Screen) { stack += s }
    fun over(o: Overlay) { overlays += o }
    fun closeOver() { overlays.removeLastOrNull() }
    val canGoBack get() = overlays.isNotEmpty() || player || stack.size > 1 || stack.last() != Screen.Home || !asList || search.isNotEmpty()
    private var fromPlayer: Screen? = null
    /** Öffnet eine Liste aus dem Player heraus. Zurück führt wieder in den Player. */
    fun openFromPlayer(s: Screen) { player = false; open(s); fromPlayer = s }

    fun back() {
        when {
            overlays.isNotEmpty() -> closeOver()
            player -> player = false
            stack.size > 1 -> if (stack.removeAt(stack.lastIndex) === fromPlayer) { fromPlayer = null; player = true }
            stack.last() != Screen.Home -> tab(Screen.Home)
            !asList && picked != null -> picked = null
            asList -> search = "" // erst die Suche leeren, dann die App verlassen
            else -> asList = true
        }
    }
}

val LocalApp = staticCompositionLocalOf<App> { error("App fehlt") }
/** Adressen aller Sender, die in mindestens einer Playlist stehen. */
val LocalListed = compositionLocalOf<Set<String>> { emptySet() }
val LocalNav = staticCompositionLocalOf<Nav> { error("Nav fehlt") }

private val keptNav = Nav()

@Composable
fun Root(app: App, nav: Nav = keptNav) {
    val saved by app.store.saved.collectAsState()
    val now by app.radio.now.collectAsState()
    val system = isSystemInDarkTheme()
    val dark = saved.look == 1 || saved.look == 2 && system
    val base = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val config = remember(baseConfig, saved.language) { localeConfig(baseConfig, saved.language) }
    // Die Hülle behält die Activity im Hintergrund, ändert aber die Sprache sofort und ohne Neustart.
    val context = remember(base, config) { ContextThemeWrapper(base, 0).apply { applyOverrideConfiguration(config) } }
    (base as? ComponentActivity)?.let { a ->
        DisposableEffect(dark) {
            val style = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
            a.enableEdgeToEdge(style, style)
            onDispose { }
        }
    }
    val listed = remember(saved.playlists) { saved.playlists.flatMapTo(HashSet<String>()) { p -> p.stations.map { it.url } } }
    CompositionLocalProvider(LocalApp provides app, LocalListed provides listed, LocalNav provides nav, LocalColors provides if (dark) Dark else Light,
        LocalContext provides context, LocalConfiguration provides config, LocalResources provides context.resources) {
        BackHandler(nav.canGoBack) { nav.back() }
        Box(Modifier.fillMaxSize().background(C.sea)) {
            if (!saved.started) { StartScreen(); return@Box }
            Column(Modifier.fillMaxSize()) {
                // Jeder Bildschirm merkt sich, wie weit geblättert und was gesucht wurde, solange man zu ihm zurückkann.
                val holder = rememberSaveableStateHolder()
                val keys = nav.stack.mapIndexed { i, s -> "$i " + when (s) { is Screen.Land -> s.cc; is Screen.Group -> s.title; is Screen.OneList -> s.id; else -> s.toString() } }
                val seen = remember { HashSet<String>() }
                SideEffect { (seen - keys.toSet()).forEach { holder.removeState(it); seen -= it }; seen += keys }
                Box(Modifier.weight(1f)) { holder.SaveableStateProvider(keys.last()) {
                    when (val s = nav.stack.last()) {
                        Screen.Home -> HomeScreen(saved, now)
                        is Screen.Land -> LandScreen(s.cc, now)
                        is Screen.Group -> GroupScreen(s, now)
                        Screen.Trip -> TripScreen(now)
                        Screen.Lists -> ListsScreen(saved)
                        is Screen.OneList -> OneListScreen(s.id, saved, now)
                        Screen.Songs -> SongsScreen(saved)
                        Screen.Settings -> SettingsScreen(saved)
                        Screen.ListSettings -> ListSettingsScreen(saved)
                        Screen.Quality -> QualityScreen(saved)
                        Screen.Hidden -> HiddenScreen(saved)
                        Screen.Own -> OwnScreen()
                        Screen.Licenses -> LicensesScreen()
                        Screen.LicenseText -> LicenseTextScreen()
                    }
                } }
                if (!nav.player) nav.undo?.let { UndoBar(it) }
                if (now.station != null && nav.stack.last() != Screen.Trip) MiniPlayer(now)
                TabBar()
            }
            LaunchedEffect(now.station == null) { if (now.station == null) nav.player = false }
            if (nav.player && now.station != null) {
                PlayerScreen(saved, now)
                nav.undo?.let { Box(Modifier.align(Alignment.BottomCenter).background(C.soft).navigationBarsPadding()) { UndoBar(it) } }
            }
            nav.overlays.forEach { Overlays(it, saved, now) }
        }
    }
}

@Composable
private fun UndoBar(s: Station) {
    val nav = LocalNav.current; val store = LocalApp.current.store
    LaunchedEffect(s) { delay(6_000); nav.undo = null }
    Row(Modifier.fillMaxWidth().background(C.soft).padding(20.dp, 6.dp, 12.dp, 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        T(stringResource(R.string.hidden_now, s.name), 16, Modifier.weight(1f), lines = 2)
        WideButton(stringResource(R.string.undo), bg = C.card, bold = true, height = 48.dp) { store.unhide(s); nav.undo = null }
    }
}

/** Zweite Zeile: was gerade los ist oder welches Lied läuft. */
@Composable
fun status(now: Now): String = when {
    now.waiting -> stringResource(R.string.waiting_net)
    now.stuck -> stringResource(R.string.unreachable)
    now.on && !now.sounding -> stringResource(R.string.connecting)
    now.song.isNotEmpty() -> now.song
    else -> listOfNotNull(countryName(now.station?.cc.orEmpty()), now.station?.let { genre(it) }).joinToString(" · ")
}

/** Wischen nach links oder rechts wechselt den Sender. */
fun Modifier.swipe(onNext: () -> Unit, onPrevious: () -> Unit) = pointerInput(Unit) {
    var sum = 0f
    detectHorizontalDragGestures(onDragStart = { sum = 0f }, onDragEnd = {
        if (sum < -48.dp.toPx()) onNext() else if (sum > 48.dp.toPx()) onPrevious()
    }) { change, d -> change.consume(); sum += d }
}

@Composable
private fun MiniPlayer(now: Now) {
    val nav = LocalNav.current; val radio = LocalApp.current.radio
    val s = now.station ?: return
    Row(Modifier.fillMaxWidth().height(72.dp).background(C.bar).swipe(radio::next, radio::previous).press { nav.player = true }.padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(s.name, 18, color = Color.White, bold = true, lines = 1)
            T(status(now), 15, color = Color(0xFFBFDDE6), lines = 1)
        }
        val arrow = if (now.neighbour(1) == null) Color.White.copy(alpha = 0.35f) else Color.White // nur ein Sender in der Reihe
        IconButton(Ic.Left, stringResource(R.string.prev), size = 44.dp, fg = arrow) { radio.previous() }
        Box(Modifier.size(52.dp).clip(CircleShape).background(C.red).press(stringResource(if (now.on) R.string.pause else R.string.play)) { radio.toggle() }, Alignment.Center) {
            Icon(if (now.on) Ic.Pause else Ic.Play, 24.dp, Color.White)
        }
        IconButton(Ic.Right, stringResource(R.string.next), size = 44.dp, fg = arrow) { radio.next() }
    }
}

@Composable
private fun TabBar() {
    val nav = LocalNav.current
    Row(Modifier.fillMaxWidth().background(C.card).navigationBarsPadding().height(64.dp)) {
        listOf(Triple(Ic.Map, R.string.nav_stations, Screen.Home), Triple(Ic.Mark, R.string.nav_playlists, Screen.Lists),
            Triple(Ic.Music, R.string.nav_songs, Screen.Songs), Triple(Ic.Settings, R.string.nav_settings, Screen.Settings)).forEach { (ic, name, screen) ->
            val on = nav.stack.first() == screen
            Column(Modifier.weight(1f).fillMaxSize().press { nav.tab(screen) }, Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(ic, 24.dp, if (on) C.redText else C.ink)
                T(stringResource(name), 13, color = if (on) C.redText else C.ink, bold = on, medium = true, lines = 1)
            }
        }
    }
}
