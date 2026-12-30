package de.worldradio.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.worldradio.app.CountrySearch
import de.worldradio.app.Mercator
import de.worldradio.app.Now
import de.worldradio.app.R
import de.worldradio.app.Saved
import de.worldradio.app.Station
import de.worldradio.app.Visible
import de.worldradio.app.isDance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.NumberFormat
import java.util.Locale

@Composable fun locale(): Locale = LocalConfiguration.current.locales[0]
@Composable fun num(n: Int): String { val l = locale(); return remember(l) { NumberFormat.getIntegerInstance(l) }.format(n) }
@Composable fun nStations(n: Int) = pluralStringResource(R.plurals.n_stations, n, num(n))
@Composable fun countryName(cc: String): String { val l = locale(); val none = stringResource(R.string.no_country); return remember(cc, l) { nameOf(cc, l) } ?: none }
fun nameOf(cc: String, l: Locale): String? = if (cc.length != 2) null else Locale("", cc).getDisplayCountry(l).takeIf { it.isNotBlank() } ?: cc

private val GENRES = mapOf("classical" to "Klassik", "classical music" to "Klassik", "news" to "Nachrichten", "sports" to "Sport", "sport" to "Sport",
    "talk" to "Gespräche", "news talk" to "Nachrichten", "christian" to "Christlich", "religious" to "Religiös", "local radio" to "Lokalsender", "local" to "Lokal",
    "local news" to "Lokalnachrichten", "public radio" to "Öffentlicher Sender", "community radio" to "Bürgerradio", "variety" to "Gemischt", "hits" to "Hits",
    "1960s" to "60er", "1970s" to "70er", "1980s" to "80er", "1990s" to "90er", "2000s" to "2000er", "2010s" to "2010er", "80s" to "80er", "90s" to "90er", "70s" to "70er", "60s" to "60er",
    "culture" to "Kultur", "children" to "Kinder", "islamic" to "Islamisch", "folk" to "Folk", "traditional" to "Traditionell", "information" to "Information", "comedy" to "Comedy",
    "christmas" to "Weihnachten", "soundtrack" to "Filmmusik", "video games" to "Videospiele", "old time radio" to "Hörspiele", "african" to "Afrikanisch",
    "caribbean" to "Karibisch", "turkish" to "Türkisch", "world" to "Weltmusik", "electronic" to "Elektronisch")

@Composable fun genre(s: Station): String? = s.genres.firstOrNull()?.let { g ->
    (if (locale().language == "de") GENRES[g.lowercase()] else null) ?: g.replaceFirstChar { it.uppercase() } }
val QUALITY = listOf(R.string.q0, R.string.q1, R.string.q2, R.string.q3, R.string.q4)

@Composable fun soundText(s: Station): String = stringResource(QUALITY[s.quality]) +
    listOfNotNull(s.codec.ifEmpty { null }, if (s.bitrate > 0) "${s.bitrate} kbps" else null).joinToString(", ").let { if (it.isEmpty()) "" else " ($it)" }

/** Dezenter Hinweis an einem ausgefallenen Sender. Er bleibt antippbar, vielleicht geht er schon wieder. */
@Composable
fun Unreachable() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    Icon(Ic.Warn, 15.dp, C.muted); T(stringResource(R.string.unreachable), 15, color = C.muted, lines = 1)
}

@Composable
fun StationRow(s: Station, now: Now, sub: String, onPlay: () -> Unit, onOpen: () -> Unit, actions: @Composable () -> Unit) {
    val radio = LocalApp.current.radio
    val active = now.station?.url == s.url
    Row(Modifier.fillMaxWidth().background(if (active) C.soft else C.card).heightIn(min = 64.dp).padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayDot(active && now.on, active, s.name) { if (active) radio.toggle() else onPlay() }
        Column(Modifier.weight(1f).press(null, onOpen).padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
            T(s.name, 18, bold = true, lines = 1)
            if (s.url in now.down && !(active && now.on)) Unreachable() else T(sub, 15, color = C.muted, lines = 1)
        }
        actions()
    }
}

/** Öffnet die Auswahl der Playlisten. Ein rotes Lesezeichen zeigt, dass der Sender schon in einer steht. */
@Composable
fun ListButton(s: Station, add: Ic, prefix: String, size: Dp, bg: Color = Color.Transparent) {
    val nav = LocalNav.current; val on = s.url in LocalListed.current
    IconButton(if (on) Ic.Marked else add, prefix + stringResource(if (on) R.string.listed_label else R.string.add_title), size = size, bg = bg, fg = if (on) C.redText else C.ink) { nav.over(Overlay.AddTo(s)) }
}

@Composable
fun ListRow(s: Station, now: Now, queue: List<Station>, withCountry: Boolean = false) {
    val nav = LocalNav.current; val radio = LocalApp.current.radio
    val sub = listOfNotNull(if (withCountry) countryName(s.cc) else null, genre(s), stringResource(QUALITY[s.quality])).joinToString(" · ")
    StationRow(s, now, sub, { radio.play(s, queue) }, { nav.over(Overlay.Info(s, queue)) }) {
        IconButton(Ic.Hide, s.name + ", " + stringResource(R.string.hide), size = 44.dp, icon = 22.dp, fg = C.muted) { nav.over(Overlay.HideAsk(s)) }
        ListButton(s, Ic.Plus, s.name + ", ", 44.dp)
    }
}

/** Hält den laufenden Sender in einer Senderliste im Blick. [before]: Einträge über dem ersten Sender. [rows] null: Die Suche läuft noch. */
@Composable
fun FollowPlaying(list: LazyListState, rows: List<Station>?, now: Now, before: Int = 0, atOpen: Boolean = true, onMove: (Int) -> Unit = {}) {
    val url = now.station?.url.orEmpty()
    Follow(list, url, remember(rows, url, before) { rows?.indexOfFirst { it.url == url }?.let { if (it < 0) it else before + it } }, atOpen, onMove)
}

/**
 * Wechselt, was läuft ([url]), scrollt die Liste so weit mit, dass der Eintrag [index] ganz zu sehen ist, egal ob per Pfeil, im Player,
 * auf dem Sperrbildschirm oder nach einem Ausfall. Ist er schon zu sehen oder scrollt der Nutzer gerade selbst, bleibt alles stehen.
 * [atOpen]: auch beim ersten Öffnen dorthin, so wie die Karte. Beim Zurückkommen nur, wenn inzwischen etwas anderes läuft.
 */
@Composable
fun Follow(list: LazyListState, url: String, index: Int?, atOpen: Boolean, onMove: (Int) -> Unit = {}) {
    var seen by rememberSaveable { mutableStateOf(if (atOpen) "" else url) }
    var since by remember { mutableLongStateOf(0L) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(url, index) {
        if (index == null) return@LaunchedEffect
        val time = SystemClock.uptimeMillis()
        // Kurz nach dem Wechsel kann die Zeile noch verrutschen, zum Beispiel weil der vorige Sender ausgeblendet wurde.
        if (url != seen) since = time else if (time - since > 1_500) return@LaunchedEffect
        val first = seen.isEmpty()
        seen = url
        if (index < 0 || dragged) return@LaunchedEffect
        val i: Int = index
        val info = snapshotFlow { list.layoutInfo }.first { it.totalItemsCount > i && it.visibleItemsInfo.isNotEmpty() }
        val row = info.visibleItemsInfo.firstOrNull { it.index == i }
        if (row != null && row.offset >= info.viewportStartOffset && row.offset + row.size <= info.viewportEndOffset) return@LaunchedEffect
        // Eine Zeile Abstand zum Rand, damit auch der Nachbar zu sehen ist.
        val size = row?.size ?: info.visibleItemsInfo.last().size
        val above = i < list.firstVisibleItemIndex || row != null && row.offset < info.viewportStartOffset
        val offset = if (above) -size else -(info.viewportEndOffset - info.viewportStartOffset - 2 * size).coerceAtLeast(0)
        onMove(i)
        if (first) list.scrollToItem(i, offset) else list.animateScrollToItem(i, offset)
    }
}

@Composable
fun playlistName(p: de.worldradio.app.Playlist) = if (p.id == Saved.FAVORITES) stringResource(R.string.favorites) else p.name

@Composable
fun HomeScreen(saved: Saved, now: Now) {
    val app = LocalApp.current; val nav = LocalNav.current
    val visible by app.visible.collectAsState()
    val map by app.map.collectAsState()
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf<Offset?>(null) }
    var fit by remember { mutableStateOf(0) }
    val context = LocalContext.current
    val height = LocalConfiguration.current.screenHeightDp

    val chips = listOf(stringResource(R.string.all)) + saved.playlists.map { playlistName(it) } + stringResource(R.string.recent)
    val chip = nav.chip.coerceAtMost(chips.lastIndex)
    val chosen = remember(visible, chip, saved.playlists, saved.recent, saved.hidden) {
        when (chip) { 0 -> visible; chips.lastIndex -> Visible(saved.shown(saved.recent)); else -> Visible(saved.shown(saved.playlists[chip - 1].stations)) }
    }

    fun goTo(lat: Double, lon: Double) {
        me = Offset(Mercator.x(lon).toFloat(), Mercator.y(lat).toFloat())
        nav.picked = null
        nav.camera.fly(scope, me!!.x, me!!.y, 30_000f)
    }
    fun locate() {
        val at = lastPlace(context)
        if (at != null) { goTo(at.first, at.second); return }
        // Ohne Standort springt die Karte zum Land, das im Handy eingestellt ist.
        map?.byCode?.get(Locale.getDefault().country)?.let { nav.camera.fly(scope, it.x, it.y, 6_000f) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { locate() }

    // Nach der Wahl einer Playlist zeigt die Karte alle ihre Sender auf einmal.
    LaunchedEffect(fit, chosen, map) {
        val m = map
        if (fit == 0 || fit != chip || m == null) return@LaunchedEffect
        fit = 0
        val at = chosen.stations.mapNotNull { m.place(it) }
        if (at.isEmpty()) { nav.camera.fly(scope, 0.53f, 0.38f, 700f); return@LaunchedEffect }
        val l = at.minOf { it.x }; val r = at.maxOf { it.x }; val t = at.minOf { it.y }; val b = at.maxOf { it.y }
        val z = minOf(300f / maxOf(r - l, 1e-4f), height * 0.35f / maxOf(b - t, 1e-4f), 9_000f)
        nav.camera.fly(scope, (l + r) / 2, (t + b) / 2 - height * 0.05f / maxOf(z, Camera.MIN), z)
    }

    // Wechselt der Sender, springt die Karte zu ihm. Eine offene Senderkarte zeigt dann den neuen Sender.
    LaunchedEffect(now.station?.url, map, nav.asList) {
        val s = now.station; val m = map
        if (s == null || m == null || nav.asList || nav.focused == s.url) return@LaunchedEffect
        nav.focused = s.url
        // Läuft ein Sender aus der offenen Liste, bleibt die Karte stehen. Sonst läge sein Kreis unter der Liste.
        if (nav.picked?.let { it.listed && it.stations.any { o -> o.url == s.url } } == true) return@LaunchedEffect
        nav.camera.focus(scope, m, s)
        val open = nav.picked?.single
        if (open != null && open.url != s.url) nav.picked = m.place(s)?.let { Marker(it.x, it.y, listOf(s), null, false) }
    }

    Box(Modifier.fillMaxSize()) {
        if (!nav.asList) MapView(map, nav.camera, Modifier.fillMaxSize(), chosen, places = chip != 0, playing = now.station,
            selected = nav.picked?.let { it.single ?: it.cc }, me = me, label = stringResource(R.string.map), edgeTop = 224f, edgeRight = 76f, edgeBottom = if (nav.picked == null) 12f else if (nav.picked?.listed == true) height * 0.32f + 90f else 200f, tag = nav.homeTag) { m ->
            nav.picked = null
            if (m == null) return@MapView
            when {
                m.single != null -> nav.picked = m
                // Der Kreis rückt nach oben, damit die Liste ihn nicht verdeckt.
                m.listed -> {
                    nav.picked = m
                    val (x, y, z) = if (m.stuck) Triple(m.x, m.y, nav.camera.zoom) else m.split(nav.camera.zoom)
                    nav.camera.fly(scope, x, y + height * 0.14f / z, z)
                }
                m.cc != null -> { nav.picked = m; if (nav.camera.zoom < Camera.DETAIL) nav.camera.fly(scope, m.x, m.y, 9_000f) }
                else -> m.split(nav.camera.zoom).let { (x, y, z) -> nav.camera.fly(scope, x, y, z) }
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.padding(16.dp, 14.dp, 16.dp, 0.dp), Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (nav.asList) Field(nav.search, stringResource(R.string.search_all), Modifier.weight(1f)) { nav.search = it }
                    else Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(R14).background(C.card).press { nav.asList = true }.padding(horizontal = 16.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Ic.Search, 22.dp, C.muted); T(stringResource(R.string.pick_country), color = C.muted) }
                    IconButton(Ic.Shuffle, stringResource(R.string.trip), size = 52.dp, bg = C.card) { nav.open(Screen.Trip) }
                }
                Row(Modifier.fillMaxWidth().clip(R14).background(C.card).padding(4.dp)) {
                    listOf(R.string.list, R.string.map).forEachIndexed { i, t ->
                        val on = nav.asList == (i == 0)
                        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) C.strong else C.card).press { nav.asList = i == 0 }, Alignment.Center) {
                            T(stringResource(t), color = if (on) C.onStrong else C.ink, medium = true)
                        }
                    }
                }
                if (!nav.asList) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    chips.forEachIndexed { i, t ->
                        Box(Modifier.heightIn(min = 44.dp).clip(R14).background(if (i == chip) C.strong else C.card)
                            .press { nav.chip = i; nav.picked = null; if (i > 0) fit = i }.padding(horizontal = 16.dp), Alignment.Center) {
                            T(t, 16, color = if (i == chip) C.onStrong else C.ink, medium = true, lines = 1)
                        }
                    }
                }
            }
            if (!nav.asList && chip > 0 && chosen.stations.isEmpty()) T(stringResource(R.string.playlist_empty), 16, Modifier.padding(16.dp, 12.dp).clip(R14).background(C.card).padding(16.dp, 12.dp), color = C.muted)
            if (nav.asList) CountryList(visible, now)
            else {
                val group = nav.picked?.takeIf { it.single == null }
                val rows = remember(group, saved.hidden) {
                    val hidden = saved.hidden.mapTo(HashSet()) { it.url }
                    if (group?.listed == true) group.stations.filter { it.url !in hidden } else null
                }
                // Neben der Liste ist kein Platz für die Knöpfe, zoomen geht dann mit zwei Fingern.
                if (rows != null) Spacer(Modifier.weight(1f))
                else Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 14.dp), Arrangement.spacedBy(10.dp, Alignment.Bottom), Alignment.End) {
                    val at = me != null && kotlin.math.abs(nav.camera.x - me!!.x) < 1e-4 && kotlin.math.abs(nav.camera.y - me!!.y) < 1e-4
                    IconButton(Ic.Locate, stringResource(R.string.locate), bg = if (at) C.blue else C.card, fg = if (at) Color.White else C.ink, icon = 26.dp) {
                        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
                        else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    Column(Modifier.clip(R14).background(C.card)) {
                        IconButton(Ic.Plus, stringResource(R.string.zoom_in), fg = if (nav.camera.zoom < Camera.MAX * 0.99f) C.ink else C.line) { nav.camera.zoomBy(scope, 1.8f) }
                        Box(Modifier.size(48.dp, 1.dp).background(C.line))
                        IconButton(Ic.Minus, stringResource(R.string.zoom_out), fg = if (nav.camera.zoom > Camera.MIN * 1.01f) C.ink else C.line) { nav.camera.zoomBy(scope, 1 / 1.8f) }
                    }
                }
                nav.picked?.let { m ->
                    val s = m.single
                    if (s != null) StationCard(s, if (chip == 0) visible.around(s) else chosen.stations, now) else GroupCard(m, rows, chip == 0, now, (height * 0.32f).dp)
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun lastPlace(context: Context): Pair<Double, Double>? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
    val m = context.getSystemService(LocationManager::class.java) ?: return null
    return m.getProviders(true).mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }?.let { it.latitude to it.longitude }
}

@Composable
private fun GroupCard(m: Marker, rows: List<Station>?, all: Boolean, now: Now, listHeight: Dp) {
    val nav = LocalNav.current
    val count = rows?.size ?: m.count
    val title = if (m.cc == null) nStations(count) else countryName(m.cc)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card)) {
        Row(Modifier.fillMaxWidth().padding(20.dp, 12.dp, 12.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T(title, 20, bold = true, lines = 2)
                if (m.cc != null) T(nStations(count), 16, color = C.muted)
                if (m.noPlace) T(stringResource(R.string.no_place_text), 15, color = C.muted, lines = 3)
            }
            WideButton(stringResource(R.string.as_list), height = 48.dp) {
                nav.open(if (all && m.cc != null && !m.noPlace) Screen.Land(m.cc) else Screen.Group(title, m.stations))
            }
            IconButton(Ic.Close, stringResource(R.string.close)) { nav.picked = null }
        }
        if (rows != null) key(m) {
            val list = rememberLazyListState()
            FollowPlaying(list, rows, now)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = listHeight), list) { items(rows, key = { it.url }) { ListRow(it, now, rows, m.cc == null) } }
        }
    }
}

@Composable
private fun StationCard(s: Station, queue: List<Station>, now: Now) {
    val nav = LocalNav.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card).padding(20.dp, 18.dp, 12.dp, 18.dp)) {
        StationInfo(s, queue, now) { nav.picked = null }
    }
}

/** Infos mit Abspielknopf. Anschauen allein startet nichts. */
@Composable
fun StationInfo(s: Station, queue: List<Station>, now: Now, onClose: () -> Unit) {
    val nav = LocalNav.current; val radio = LocalApp.current.radio
    val active = now.station?.url == s.url
    val run = active && now.on
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            T(s.name, 25, bold = true, lines = 3)
            T(listOfNotNull(s.region.ifEmpty { null }, countryName(s.cc)).joinToString(", "), 16, Modifier.padding(top = 5.dp), color = C.muted)
            T(listOfNotNull(genre(s), stringResource(R.string.quality_is, soundText(s))).joinToString(" · "), 16, Modifier.padding(top = 3.dp), color = C.muted)
            if (s.url in now.down && !run) Unreachable()
        }
        IconButton(Ic.Close, stringResource(R.string.close), onClick = onClose)
    }
    Row(Modifier.padding(top = 16.dp, end = 8.dp), Arrangement.spacedBy(10.dp)) {
        WideButton(stringResource(if (run) R.string.pause else R.string.play), Modifier.weight(1f), C.red, Color.White, if (run) Ic.Pause else Ic.Play, bold = true) {
            if (active) radio.toggle() else radio.play(s, queue)
        }
        IconButton(Ic.Hide, stringResource(R.string.hide), size = 52.dp, bg = C.soft) { nav.over(Overlay.HideAsk(s)) }
        ListButton(s, Ic.Add, "", 52.dp, C.soft)
    }
}

private class Land(val cc: String, val name: String, val count: Int)

/** Ergebnis einer Suche, im Hintergrund ermittelt. Null: noch am Suchen. */
@Composable
private fun search(stations: List<Station>, q: String, limit: Int): List<Station>? {
    val words = q.trim()
    if (words.isEmpty()) return stations
    return produceState<List<Station>?>(null, stations, words) {
        delay(120)
        value = withContext(Dispatchers.Default) {
            stations.asSequence().filter { ensureActive(); it.name.contains(words, ignoreCase = true) }
                .sortedBy { !it.name.startsWith(words, ignoreCase = true) }.take(limit).toList()
        }
    }.value
}

@Composable
private fun CountryList(visible: Visible, now: Now) {
    val nav = LocalNav.current; val l = locale(); val none = stringResource(R.string.no_country)
    val lands = remember(visible, l) {
        val order = Collator.getInstance(l)
        visible.byCountry.map { (cc, s) -> Land(cc, nameOf(cc, l) ?: none, s.size) }.sortedWith { a, b -> order.compare(a.name, b.name) }
    }
    // Namen in anderen Sprachen: Wer "Cuba" schreibt, findet auch Kuba.
    val names by produceState(emptyMap<String, Set<String>>(), lands) { value = withContext(Dispatchers.Default) { lands.associate { it.cc to CountrySearch.names(it.cc) } } }
    val q = nav.search.trim()
    val hits = if (q.isEmpty()) emptyList() else search(visible.stations, q, 200)
    val shown = remember(lands, names, q, nav.byCount) {
        val (known, unknown) = lands.partition { it.cc.isNotEmpty() }
        val all = (if (nav.byCount) known.sortedByDescending { it.count } else known) + unknown
        if (q.isEmpty()) all
        else all.mapNotNull { land -> CountrySearch.rank(q, land.name, names[land.cc].orEmpty())?.let { land to it } }.sortedBy { it.second }.map { it.first }
    }
    fun letter(n: String) = java.text.Normalizer.normalize(n.take(1), java.text.Normalizer.Form.NFD).take(1).uppercase()
    Column(Modifier.padding(top = 14.dp).fillMaxSize().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card)) {
        if (q.isEmpty()) Choice(listOf(stringResource(R.string.sort_az), stringResource(R.string.sort_count)), if (nav.byCount) 1 else 0, Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp)) { nav.byCount = it == 1 }
        LaunchedEffect(nav.countries) { snapshotFlow { nav.search.trim() to nav.byCount }.drop(1).collect { nav.countries.scrollToItem(0) } }
        // Wie auf der Karte ist das Land des laufenden Senders rot. Kommt der nächste Sender aus einem anderen Land, geht die Liste mit.
        val playing = now.station?.cc
        if (q.isEmpty()) Follow(nav.countries, playing.orEmpty(), remember(shown, playing, nav.byCount) {
            var n = 0; var at = -1
            shown.forEachIndexed { i, land ->
                if (!nav.byCount && land.cc.isNotEmpty() && (i == 0 || letter(shown[i - 1].name) != letter(land.name))) n++
                if (land.cc == playing) at = n
                n++
            }
            at
        }, false)
        // Über den Treffern stehen zwei Überschriften und die gefundenen Länder.
        if (q.isNotEmpty()) FollowPlaying(nav.countries, hits, now, shown.size + if (shown.isEmpty()) 1 else 2, false)
        LazyColumn(Modifier.fillMaxSize(), nav.countries) {
            if (q.isNotEmpty() && shown.isNotEmpty()) item { T(stringResource(R.string.countries), 16, Modifier.padding(20.dp, 14.dp, 20.dp, 2.dp), color = C.redText, bold = true) }
            shown.forEachIndexed { i, land ->
                if (q.isEmpty() && !nav.byCount && land.cc.isNotEmpty() && (i == 0 || letter(shown[i - 1].name) != letter(land.name)))
                    item(key = "#" + letter(land.name)) { T(letter(land.name), 16, Modifier.padding(20.dp, 12.dp, 20.dp, 2.dp), color = C.redText, bold = true) }
                item(key = "land" + land.cc) {
                    val on = land.cc == playing
                    Column(Modifier.background(if (on) C.soft else C.card).press { nav.open(Screen.Land(land.cc)) }) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 53.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(land.name, 18, Modifier.weight(1f), color = if (on) C.redText else C.ink, bold = on, lines = 2)
                            T(num(land.count), 16, color = C.muted)
                            Spacer(Modifier.width(8.dp)); Icon(Ic.Right, 18.dp, C.muted)
                        }
                        Line()
                    }
                }
            }
            if (hits == null) return@LazyColumn
            if (hits.isNotEmpty()) item { T(stringResource(R.string.stations), 16, Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp), color = C.redText, bold = true) }
            items(hits, key = { it.url }) { ListRow(it, now, hits, withCountry = true) }
            if (q.isNotEmpty() && hits.isEmpty() && shown.isEmpty()) item { T(stringResource(R.string.nothing), 17, Modifier.padding(20.dp), color = C.muted) }
        }
    }
}

@Composable
fun LandScreen(cc: String, now: Now) {
    val visible by LocalApp.current.visible.collectAsState()
    StationsPage(countryName(cc), visible.byCountry[cc].orEmpty(), now, false)
}

@Composable
fun GroupScreen(g: Screen.Group, now: Now) {
    val saved by LocalApp.current.store.saved.collectAsState()
    val hidden = remember(saved.hidden) { saved.hidden.mapTo(HashSet()) { it.url } }
    StationsPage(g.title, remember(g, hidden) { g.stations.filter { it.url !in hidden } }, now, true)
}

@Composable
private fun StationsPage(title: String, all: List<Station>, now: Now, withCountry: Boolean) {
    val nav = LocalNav.current; val saved by LocalApp.current.store.saved.collectAsState()
    var q by rememberSaveable(title) { mutableStateOf("") }
    val rows = search(all, q, 2000)
    Page(title, nStations(all.size), nav::back, head = {
        Field(q, stringResource(R.string.search_station), Modifier.padding(16.dp, 0.dp, 16.dp, 14.dp)) { q = it }
    }) {
        if (saved.qualities.size < 5 && !withCountry) QualityHint(saved) // Listen aus einem Kreis stehen schon fest
        // Wer oben steht, bleibt oben: Sonst verschwindet ein zurückgeholter erster Sender über dem Rand.
        val list = rememberLazyListState()
        var top by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress to list.firstVisibleItemIndex }.collect { (moving, first) -> if (moving) top = first == 0 } }
        LaunchedEffect(rows) { if (top) list.scrollToItem(0) }
        FollowPlaying(list, rows, now) { top = it <= 1 }
        LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp), list) {
            if (rows == null) return@LazyColumn
            items(rows, key = { it.url }) { ListRow(it, now, rows, withCountry) }
            if (rows.isEmpty()) item { T(stringResource(R.string.nothing), 17, Modifier.padding(20.dp), color = C.muted) }
        }
    }
}

@Composable
private fun QualityHint(saved: Saved) {
    val nav = LocalNav.current
    val names = saved.qualities.sortedDescending().map { stringResource(QUALITY[it]) }.joinToString(", ")
    Row(Modifier.fillMaxWidth().background(C.soft).press { nav.open(Screen.Quality) }.padding(20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        T(stringResource(R.string.quality_filter, names), 15, Modifier.weight(1f), lines = 2)
        T(stringResource(R.string.change), 16, color = C.redText, bold = true)
    }
}

@Composable
fun TripScreen(now: Now) {
    val app = LocalApp.current; val nav = LocalNav.current
    val visible by app.visible.collectAsState(); val map by app.map.collectAsState()
    val camera = remember { Camera(0.5f, 0.4f, 1000f) }; val scope = rememberCoroutineScope()
    val s = now.station
    fun travel() {
        val europe = map?.europe.orEmpty()
        val area = nav.tripArea
        // Erst das Land würfeln, sonst landet man fast immer in den USA.
        fun go(lands: Collection<List<Station>>) { val route = lands.shuffled().take(12).map { it.random() }; if (route.isNotEmpty()) app.radio.play(route.first(), route) }
        // Alle Genres durchzusehen dauert bei großen Listen, das darf die Anzeige nicht aufhalten.
        if (area == 2) scope.launch { go(withContext(Dispatchers.Default) { visible.stations.filter { it.isDance() }.groupBy { it.cc }.values }) }
        else go(visible.byCountry.filterKeys { if (area == 1) it in europe else it.isNotEmpty() }.values)
    }
    Column(Modifier.fillMaxSize().background(C.sea)) { Box(Modifier.weight(1f).fillMaxWidth()) {
        FollowMap(s, camera, 0.6f, Modifier.fillMaxSize(), edgeTop = 90f, edgeBottom = 8f, tag = nav.tripTag)
        Row(Modifier.statusBarsPadding().padding(16.dp, 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconButton(Ic.Left, stringResource(R.string.back), size = 52.dp, bg = C.card) { nav.back() }
            Box(Modifier.height(52.dp).clip(R14).background(C.card).padding(horizontal = 16.dp), Alignment.Center) { T(stringResource(R.string.trip), 22, bold = true) }
        }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card).padding(20.dp)) {
            if (s != null) Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).press { nav.player = true }) {
                    T(stringResource(R.string.trip_in, listOfNotNull(s.region.ifEmpty { null }, countryName(s.cc)).joinToString(", ")), 16, color = C.muted, lines = 2)
                    T(s.name, 27, bold = true, lines = 2)
                    T(status(now), 16, color = C.muted, lines = 1)
                }
                PlayDot(now.on, false, s.name, 60.dp) { app.radio.toggle() }
            }
            WideButton(stringResource(if (s == null) R.string.trip_start else R.string.trip_go), Modifier.fillMaxWidth(), C.red, Color.White, Ic.Shuffle, 64.dp, true) { travel() }
            Heading(stringResource(R.string.trip_through))
            Choice(listOf(stringResource(R.string.world), stringResource(R.string.europe), stringResource(R.string.dance)), nav.tripArea) { nav.tripArea = it }
        }
    }
}
