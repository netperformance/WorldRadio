package de.worldradio.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import de.worldradio.app.BuildConfig
import de.worldradio.app.ImportResult
import de.worldradio.app.Now
import de.worldradio.app.OwnLists
import de.worldradio.app.R
import de.worldradio.app.Radio
import de.worldradio.app.Saved
import de.worldradio.app.Station
import de.worldradio.app.UpdateResult
import de.worldradio.app.Updater
import kotlinx.coroutines.launch
import java.util.Date

@Composable
fun StartScreen() {
    val app = LocalApp.current; val nav = LocalNav.current
    val map by app.map.collectAsState(); val catalog by app.catalog.collectAsState(); val visible by app.visible.collectAsState()
    fun go() = app.store.edit { it.copy(started = true) }
    Column(Modifier.fillMaxSize()) {
        MapView(map, remember { Camera(0.53f, 0.33f, 1100f) }, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card).navigationBarsPadding().padding(20.dp, 30.dp, 20.dp, 20.dp)) {
            T(stringResource(R.string.start_title), 38, bold = true)
            T(stringResource(R.string.start_text, num(catalog?.stations?.size ?: 0)), 18, Modifier.padding(top = 12.dp, bottom = 40.dp), color = C.muted)
            WideButton(stringResource(R.string.start_go), Modifier.fillMaxWidth(), C.red, Color.White) { go() }
            Spacer(Modifier.height(8.dp))
            WideButton(stringResource(R.string.start_random), Modifier.fillMaxWidth()) {
                go(); nav.open(Screen.Trip)
                visible.byCountry.filterKeys { it.isNotEmpty() }.values.shuffled().take(12).map { it.random() }
                    .let { r -> if (r.isNotEmpty()) app.radio.play(r.first(), r) }
            }
        }
    }
}

@Composable
fun PlayerScreen(saved: Saved, now: Now) {
    val app = LocalApp.current; val nav = LocalNav.current; val radio = app.radio
    val s = now.station ?: return
    val camera = nav.playerCamera
    BoxWithConstraints(Modifier.fillMaxSize().background(C.sea)) { val full = maxHeight; Column {
        // Platz für die Überschrift (15) und zwei Zeilen Titel (19), wächst mit der Schriftgröße des Handys.
        val box = with(LocalDensity.current) { 15.sp.toDp() * 1.3f + 19.sp.toDp() * 2.6f } + 25.dp
        // Auf kleinen Handys mit großer Schrift braucht der untere Teil mehr als sonst, sonst fehlt der Name des Senders.
        val need = with(LocalDensity.current) { 28.sp.toDp() * 2.3f + 18.sp.toDp() * 1.4f } + box + 100.dp + 73.dp + 56.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val low = need > full * 0.62f
        val panel = if (low) minOf(need, full - 190.dp) else full * 0.62f
        Box(Modifier.weight(1f).fillMaxWidth()) {
            FollowMap(s, camera, 0.55f, Modifier.fillMaxSize(), edgeTop = 100f, edgeBottom = 8f, tag = nav.tag)
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp, 14.dp), Arrangement.spacedBy(10.dp)) {
                IconButton(Ic.Down, stringResource(R.string.close), size = 52.dp, bg = C.card) { nav.player = false }
                Spacer(Modifier.weight(1f))
                IconButton(Ic.Hide, stringResource(R.string.hide), size = 52.dp, bg = C.card) { nav.over(Overlay.HideAsk(s)) }
                IconButton(Ic.Warn, stringResource(R.string.report), size = 52.dp, bg = C.card) { radio.report() }
            }
        }
        Column(Modifier.height(panel).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card).swipe(radio::next, radio::previous)
            .navigationBarsPadding().padding(20.dp, 24.dp, 20.dp, 10.dp)) {
            // Alles unter dem Namen hat feste Höhen. Name und Titel dürfen kurz oder lang sein, die Knöpfe bleiben stehen.
            Column(Modifier.weight(1f)) {
                T(s.name, if (s.name.length > 24 || low) 28 else 36, Modifier.weight(1f, fill = false), bold = true, lines = 2)
                T(listOfNotNull(listOfNotNull(s.region.ifEmpty { null }, countryName(s.cc)).joinToString(", "), genre(s)).joinToString(" · "), 18, Modifier.padding(top = 6.dp), color = C.muted, lines = if (low) 1 else 2)
            }
            Row(Modifier.fillMaxWidth().height(box).clip(R14).background(C.soft).padding(16.dp, 12.dp, 12.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T(stringResource(if (now.stuck) R.string.not_playing else R.string.now_playing), 15, color = C.muted)
                    T(if (now.waiting || now.stuck || now.on && !now.sounding) status(now) else now.song.ifEmpty { stringResource(R.string.no_song) }, if (now.song.isEmpty()) 16 else 19, bold = now.song.isNotEmpty(), lines = 2)
                }
                if (now.song.isNotEmpty()) {
                    val kept = saved.songs.any { it.title == now.song && it.station == s.name }
                    WideButton(stringResource(if (kept) R.string.song_saved else R.string.save_song), bg = if (kept) C.strong else C.card, fg = if (kept) C.onStrong else C.ink, height = 48.dp) { app.store.toggleSong(now.song, s.name) }
                }
            }
            Spacer(Modifier.weight(0.25f))
            val arrow = if (now.neighbour(1) == null) C.off else C.ink // nur ein Sender in der Reihe
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clip(R14).press(stringResource(R.string.prev)) { radio.previous() }.padding(vertical = 6.dp)) {
                    Icon(Ic.Left, 28.dp, arrow); T(now.neighbour(-1)?.name.orEmpty(), 15, color = C.muted, medium = true, lines = 1)
                }
                Box(Modifier.padding(horizontal = 12.dp).size(88.dp).clip(CircleShape).background(C.red).press(stringResource(if (now.on) R.string.pause else R.string.play)) { radio.toggle() }, Alignment.Center) {
                    Icon(if (now.on) Ic.Pause else Ic.Play, 40.dp, Color.White)
                }
                Column(Modifier.weight(1f).clip(R14).press(stringResource(R.string.next)) { radio.next() }.padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
                    Icon(Ic.Right, 28.dp, arrow); T(now.neighbour(1)?.name.orEmpty(), 15, color = C.muted, medium = true, lines = 1)
                }
            }
            Spacer(Modifier.weight(0.25f))
            Column {
                Line()
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    val timer = now.timerEnd > 0
                    Tool(Ic.Mark, stringResource(R.string.nav_playlists)) { nav.tab(Screen.Lists) }
                    val on = s.url in LocalListed.current
                    Tool(if (on) Ic.Marked else Ic.Add, stringResource(if (on) R.string.listed else R.string.add), if (on) C.redText else C.ink) { nav.over(Overlay.AddTo(s)) }
                    Tool(Ic.Clock, if (timer) stringResource(R.string.timer_left, now.minutesLeft) else stringResource(R.string.timer_off), if (timer) C.ink else C.off) { nav.over(Overlay.Timer) }
                    Tool(Ic.Shuffle, stringResource(R.string.random)) { nav.player = false; if (nav.stack.last() != Screen.Trip) nav.open(Screen.Trip) }
                }
            }
        }
    } }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tool(ic: Ic, text: String, color: Color = C.ink, onClick: () -> Unit) =
    Column(Modifier.weight(1f).heightIn(min = 64.dp).clip(R14).press(null, onClick), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(ic, 26.dp, color); T(text, 14, color = color, medium = true, lines = 1)
    }

// ---- Playlisten und Lieder

@Composable
fun ListsScreen(saved: Saved) {
    val nav = LocalNav.current
    val colors = listOf(C.red to Color.White, Color(0xFF12303F) to Color.White, Color(0xFFBFDDE6) to Color(0xFF12303F), Color(0xFFF0E2C0) to Color(0xFF12303F))
    Page(stringResource(R.string.nav_playlists), action = { IconButton(Ic.Plus, stringResource(R.string.new_playlist), size = 52.dp, bg = C.card, icon = 26.dp) { nav.over(Overlay.NewList) } }) {
        LazyColumn(Modifier.fillMaxSize()) {
            val rows = saved.playlists + de.worldradio.app.Playlist(RECENT, "", saved.recent)
            items(rows, key = { it.id }) { p ->
                val i = rows.indexOf(p); val (bg, fg) = colors[i % colors.size]; val shown = saved.shown(p.stations)
                Row(Modifier.fillMaxWidth().press { nav.open(Screen.OneList(p.id)) }.padding(20.dp, 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).clip(R14).background(bg).then(if (C.dark) Modifier.border(1.dp, C.line, R14) else Modifier), Alignment.Center) { T(num(shown.size), 21, color = fg, bold = true) }
                    Column(Modifier.weight(1f)) {
                        T(if (p.id == RECENT) stringResource(R.string.recent_long) else playlistName(p), 19, bold = true, lines = 1)
                        T(if (p.id == RECENT) stringResource(R.string.recent_sub) else shown.take(3).joinToString { it.name }.ifEmpty { stringResource(R.string.playlist_empty) }, 15, color = C.muted, lines = 1)
                    }
                    Icon(Ic.Right, 22.dp, C.muted)
                }
                Line()
            }
        }
    }
}

const val RECENT = -1L

@Composable
fun OneListScreen(id: Long, saved: Saved, now: Now) {
    val app = LocalApp.current; val nav = LocalNav.current
    val p = saved.playlists.firstOrNull { it.id == id }
    // "Zuletzt gehört" ordnet sich nicht um, solange man hinschaut. Sonst spränge jeder angespielte Sender nach oben und die Pfeile liefen durcheinander.
    val order = remember(id) { saved.recent }
    val list = remember(id, saved.recent, saved.hidden, p) {
        saved.shown(if (id != RECENT) p?.stations.orEmpty() else saved.recent.filter { s -> order.none { it.url == s.url } } + order)
    }
    val title = if (id == RECENT) stringResource(R.string.recent_long) else p?.let { playlistName(it) }.orEmpty()
    Page(title, nStations(list.size), nav::back, action = {
        if (id > 0) IconButton(Ic.Trash, stringResource(R.string.delete_playlist), size = 52.dp, bg = C.card) { nav.over(Overlay.DeleteAsk(id, title)) }
    }) {
        val scroll = rememberLazyListState()
        FollowPlaying(scroll, list, now, if (id == RECENT) 0 else 1) // in Playlisten steht darüber der Knopf
        LazyColumn(Modifier.fillMaxSize(), scroll) {
            if (id != RECENT && list.isNotEmpty()) item {
                WideButton(stringResource(R.string.play), Modifier.padding(20.dp, 20.dp, 20.dp, 14.dp).fillMaxWidth(), C.red, Color.White) { app.radio.play(list.first(), list) }
            }
            items(list, key = { it.url }) { s ->
                if (id == RECENT) ListRow(s, now, list, true)
                else StationRow(s, now, listOfNotNull(countryName(s.cc), genre(s)).joinToString(" · "), { app.radio.play(s, list) }, { nav.over(Overlay.Info(s, list)) }) {
                    if (s != list.first()) IconButton(Ic.Up, s.name + ", " + stringResource(R.string.move_up), size = 44.dp, icon = 22.dp) { app.store.moveUp(id, s) }
                    IconButton(Ic.Close, s.name + ", " + stringResource(R.string.remove), size = 44.dp, icon = 22.dp) { app.store.toggle(id, s) }
                }
            }
            if (id != RECENT) item {
                Row(Modifier.fillMaxWidth().press { nav.tab(Screen.Home); nav.asList = true }.padding(20.dp, 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Icon(Ic.Plus, 26.dp, C.redText); T(stringResource(R.string.add_station), 17, color = C.redText, medium = true)
                }
            } else if (list.isEmpty()) item { T(stringResource(R.string.playlist_empty), 17, Modifier.padding(20.dp), color = C.muted) }
        }
    }
}

private fun open(context: Context, uri: String) = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (e: ActivityNotFoundException) { }

@Composable
fun SongsScreen(saved: Saved) {
    val store = LocalApp.current.store; val context = LocalContext.current
    Page(stringResource(R.string.songs_title), pluralStringResource(R.plurals.n_songs, saved.songs.size, num(saved.songs.size))) {
        if (saved.songs.isEmpty()) T(stringResource(R.string.songs_none), 17, Modifier.padding(20.dp), color = C.muted)
        LazyColumn(Modifier.fillMaxSize()) {
            items(saved.songs, key = { it.title + "\n" + it.station }) { x ->
                Column(Modifier.padding(20.dp, 12.dp, 12.dp, 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { T(x.title, 19, bold = true, lines = 2); T(x.station + " · " + whenText(x.time), 15, color = C.muted, lines = 1) }
                        IconButton(Ic.Close, x.title + ", " + stringResource(R.string.remove), icon = 20.dp) { store.toggleSong(x.title, x.station) }
                    }
                    Row(Modifier.padding(top = 10.dp, end = 8.dp), Arrangement.spacedBy(8.dp)) {
                        WideButton(stringResource(R.string.on_spotify), Modifier.weight(1f), height = 46.dp) { open(context, "https://open.spotify.com/search/" + Uri.encode(x.title)) }
                        WideButton(stringResource(R.string.on_youtube), Modifier.weight(1f), height = 46.dp) { open(context, "https://www.youtube.com/results?search_query=" + Uri.encode(x.title)) }
                    }
                }
                Line()
            }
        }
    }
}

/** Stand der Senderliste in der Schreibweise der gewählten Sprache. */
@Composable
fun dateText(iso: String): String = runCatching {
    java.time.LocalDate.parse(iso.take(10)).format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale())) + iso.drop(10).trim().let { if (it.isEmpty()) "" else ", $it" }
}.getOrDefault(iso)

@Composable
fun whenText(time: Long): String {
    val context = LocalContext.current
    val clock = DateFormat.getTimeFormat(context).format(Date(time))
    return when {
        DateUtils.isToday(time) -> stringResource(R.string.today, clock)
        DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS) -> stringResource(R.string.yesterday, clock)
        else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale()).format(Date(time))
    }
}

// ---- Einstellungen

@Composable
fun SettingsScreen(saved: Saved) {
    val app = LocalApp.current; val nav = LocalNav.current; val store = app.store
    val even = listOf(R.string.even0, R.string.even1, R.string.even2).map { stringResource(it) }
    Page(stringResource(R.string.nav_settings)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp, 0.dp, 20.dp, 20.dp)) {
            val phone = stringResource(R.string.like_phone)
            Heading(stringResource(R.string.language))
            val tags = listOf("de", "en", "")
            Choice(listOf("Deutsch", "English", phone), tags.indexOf(saved.language)) { i -> store.edit { it.copy(language = tags[i]) } }
            Heading(stringResource(R.string.even))
            Choice(even, saved.even) { i -> store.edit { it.copy(even = i) } }
            T(stringResource(listOf(R.string.even0s, R.string.even1s, R.string.even2s)[saved.even]), 15, Modifier.padding(top = 8.dp), color = C.muted)
            Heading(stringResource(R.string.playback))
            Toggle(stringResource(R.string.preload), stringResource(R.string.preload_s), saved.preload) { v -> store.edit { it.copy(preload = v) } }
            Toggle(stringResource(R.string.preload_m), stringResource(R.string.preload_ms), saved.preloadMobile) { v -> store.edit { it.copy(preloadMobile = v) } }
            Toggle(stringResource(R.string.go_on), stringResource(R.string.go_on_s), saved.goOn) { v -> store.edit { it.copy(goOn = v) } }
            Heading(stringResource(R.string.look))
            Choice(listOf(stringResource(R.string.light), stringResource(R.string.dark), phone), saved.look) { i -> store.edit { it.copy(look = i) } }
            Heading(stringResource(R.string.station_list))
            Link(stringResource(R.string.sound_quality), if (saved.qualities.size == 5) stringResource(R.string.quality_all)
                else saved.qualities.sortedDescending().map { stringResource(QUALITY[it]) }.joinToString(", ")) { nav.open(Screen.Quality) }
            Link(stringResource(R.string.hidden), nStations(saved.hidden.size)) { nav.open(Screen.Hidden) }
            Link(stringResource(R.string.auto_update), stringResource(when (saved.updateEvery) { 1 -> R.string.daily; 7 -> R.string.weekly; else -> R.string.manual })) { nav.open(Screen.ListSettings) }
            val own by app.own.collectAsState()
            Link(stringResource(R.string.own_lists), if (own.isEmpty()) stringResource(R.string.own_none) else nStations(own.sumOf { it.added })) { nav.open(Screen.Own) }
            Heading(stringResource(R.string.about))
            Link(stringResource(R.string.licenses), stringResource(R.string.license_sub)) { nav.open(Screen.Licenses) }
            T(stringResource(R.string.version, BuildConfig.VERSION_NAME), 15, Modifier.padding(top = 8.dp), color = C.muted)
        }
    }
}

@Composable
private fun Link(title: String, sub: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().press(null, onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(title, 17, bold = true); T(sub, 15, color = C.muted, lines = 2) }
        Icon(Ic.Right, 22.dp, C.muted)
    }

@Composable
fun ListSettingsScreen(saved: Saved) {
    val app = LocalApp.current; val nav = LocalNav.current; val store = app.store
    val catalog by app.base.collectAsState() // nur diese Liste wird aktualisiert, die eigenen nicht
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<UpdateResult?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> store.edit { it.copy(tellOutage = ok) } }
    Page(stringResource(R.string.station_list), onBack = nav::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.soft).padding(18.dp)) {
                T(num(catalog?.stations?.size ?: 0), 34, bold = true)
                T(stringResource(R.string.working), 17)
                T(stringResource(R.string.as_of, dateText(catalog?.date.orEmpty())), 15, Modifier.padding(top = 6.dp), color = C.muted)
                result?.let { T(stringResource(when (it) { UpdateResult.OK -> R.string.update_ok; UpdateResult.MISSING -> R.string.update_missing; UpdateResult.FAILED -> R.string.update_failed }), 15, Modifier.padding(top = 6.dp), bold = true) }
                WideButton(stringResource(if (busy) R.string.updating else R.string.update_now), Modifier.fillMaxWidth().padding(top = 14.dp), C.strong, C.onStrong) {
                    if (!busy) { busy = true; app.scope.launch { result = Updater.run(app); busy = false } }
                }
            }
            Heading(stringResource(R.string.fetch))
            val days = listOf(1, 7, 0)
            Choice(listOf(stringResource(R.string.daily), stringResource(R.string.weekly), stringResource(R.string.manual)), days.indexOf(saved.updateEvery)) { i -> store.edit { it.copy(updateEvery = days[i]) } }
            Spacer(Modifier.height(10.dp))
            Toggle(stringResource(R.string.wifi), stringResource(R.string.wifi_s), saved.updateWifiOnly) { v -> store.edit { it.copy(updateWifiOnly = v) } }
            Toggle(stringResource(R.string.outage), stringResource(R.string.outage_s), saved.tellOutage) { v ->
                if (v && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else store.edit { it.copy(tellOutage = v) }
            }
            T(stringResource(R.string.list_note), 15, Modifier.padding(top = 10.dp), color = C.muted)
        }
    }
}

@Composable
fun QualityScreen(saved: Saved) {
    val app = LocalApp.current; val nav = LocalNav.current
    val catalog by app.catalog.collectAsState(); val visible by app.visible.collectAsState()
    val counts = catalog?.qualities ?: IntArray(5)
    val subs = listOf(R.string.q0s, R.string.q1s, R.string.q2s, R.string.q3s, R.string.q4s)
    Page(stringResource(R.string.sound_quality), onBack = nav::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            T(stringResource(R.string.quality_text), 16, Modifier.padding(bottom = 8.dp), color = C.muted)
            for (q in listOf(4, 3, 2, 1, 0)) {
                val on = q in saved.qualities
                // Eine Stufe bleibt immer an, sonst wäre alles leer.
                Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { v -> app.store.edit { d -> val n = if (v) d.qualities + q else d.qualities - q; if (n.isEmpty()) d else d.copy(qualities = n) } }.padding(vertical = 14.dp),
                    Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    CheckBox(on)
                    Column(Modifier.weight(1f)) { T(stringResource(QUALITY[q]), 18, bold = true); T(stringResource(subs[q]), 15, color = C.muted) }
                    T(num(counts[q]), 16)
                }
                Line()
            }
            T(stringResource(R.string.quality_keep), 15, Modifier.padding(vertical = 14.dp), color = C.muted)
            WideButton(nStations(visible.stations.size), Modifier.fillMaxWidth(), C.red, Color.White) { nav.tab(Screen.Home) }
        }
    }
}

@Composable
fun HiddenScreen(saved: Saved) {
    val store = LocalApp.current.store; val nav = LocalNav.current
    Page(stringResource(R.string.hidden), nStations(saved.hidden.size), nav::back) {
        LazyColumn(Modifier.fillMaxSize()) {
            item { T(stringResource(if (saved.hidden.isEmpty()) R.string.hidden_none else R.string.hidden_text), 16, Modifier.padding(20.dp, 20.dp, 20.dp, 8.dp), color = C.muted) }
            items(saved.hidden, key = { it.url }) { s ->
                Row(Modifier.fillMaxWidth().padding(20.dp, 14.dp, 16.dp, 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T(s.name, 18, bold = true, lines = 1); T(listOfNotNull(countryName(s.cc), genre(s)).joinToString(" · "), 15, color = C.muted, lines = 1) }
                    WideButton(stringResource(R.string.unhide), height = 48.dp) { store.unhide(s) }
                }
                Line()
            }
        }
    }
}

/** Eigene Senderlisten vom Handy importieren und wieder entfernen. */
@Composable
fun OwnScreen() {
    val app = LocalApp.current; val nav = LocalNav.current
    val lists by app.own.collectAsState(); val busy by app.importing.collectAsState(); val result by app.imported.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) app.import(uri) }
    Page(stringResource(R.string.own_lists), onBack = nav::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            T(stringResource(R.string.own_text), 16, color = C.muted)
            WideButton(stringResource(if (busy) R.string.own_busy else R.string.own_import), Modifier.fillMaxWidth().padding(top = 16.dp), if (busy) C.soft else C.red, if (busy) C.ink else Color.White) {
                if (!busy) try { pick.launch(arrayOf("*/*")) } catch (e: ActivityNotFoundException) { }
            }
            result?.let { r ->
                T(when (r) {
                    is ImportResult.Done -> listOfNotNull(
                        pluralStringResource(R.plurals.own_added, r.added, num(r.added)),
                        if (r.known > 0) stringResource(R.string.own_known, num(r.known)) else null,
                        if (r.skipped > 0) stringResource(R.string.own_skipped, num(r.skipped)) else null,
                        if (r.replaced) stringResource(R.string.own_replaced) else null).joinToString(" ")
                    ImportResult.Empty -> stringResource(R.string.own_empty)
                    ImportResult.Unreadable -> stringResource(R.string.own_unreadable)
                    ImportResult.TooBig -> stringResource(R.string.own_too_big, num(OwnLists.MAX))
                }, 16, Modifier.padding(top = 14.dp), bold = true)
            }
            Spacer(Modifier.height(14.dp))
            lists.forEach { l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T(l.name, 18, bold = true, lines = 2); T(if (l.broken) stringResource(R.string.own_unreadable) else nStations(l.added), 15, color = C.muted) }
                    IconButton(Ic.Trash, l.name + ", " + stringResource(R.string.remove), icon = 22.dp) { if (!busy) nav.over(Overlay.DropAsk(l)) }
                }
                Line()
            }
            T(stringResource(R.string.own_formats), 15, Modifier.padding(top = 14.dp), color = C.muted)
        }
    }
}

/** Muss zu THIRD_PARTY_NOTICES.md passen. */
private class Part(val name: String, val author: String, val license: String?, val url: String, val licenseId: Int = 0)

private val PARTS = listOf(
    Part("Jetpack Compose, AndroidX", "The Android Open Source Project", "Apache-2.0", "https://developer.android.com/jetpack"),
    Part("Media3 / ExoPlayer", "The Android Open Source Project", "Apache-2.0", "https://github.com/androidx/media"),
    Part("Kotlin, kotlinx.coroutines, kotlinx.serialization", "JetBrains", "Apache-2.0", "https://kotlinlang.org"),
    Part("Guava, JSpecify", "Google, The JSpecify Authors", "Apache-2.0", "https://github.com/google/guava"),
    Part("Figtree", "The Figtree Project Authors", "SIL OFL 1.1", "https://github.com/erikdkennedy/figtree"),
    Part("Natural Earth", "Natural Earth contributors", null, "https://www.naturalearthdata.com", R.string.public_domain),
    Part("GeoNames", "GeoNames", "CC BY 4.0", "https://www.geonames.org"),
    Part("Radio Browser", "Radio Browser community", null, "https://www.radio-browser.info", R.string.open_data),
    Part("IPRD", "IPRD Contributors", "MIT", "https://github.com/iprd-org/iprd"),
    Part("recommended-radio-streams", "deroverda", "CC0 1.0", "https://github.com/deroverda/recommended-radio-streams"),
    Part("Icecast Directory", "Xiph.Org", null, "https://dir.xiph.org", R.string.open_data),
)

@Composable
fun LicensesScreen() {
    val nav = LocalNav.current; val context = LocalContext.current
    Page(stringResource(R.string.licenses), onBack = nav::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Link(stringResource(R.string.license_copy), "https://aaron.de") { open(context, "https://aaron.de") }
            T(stringResource(R.string.license_text), 16, Modifier.padding(top = 6.dp, bottom = 16.dp), color = C.muted)
            WideButton(stringResource(R.string.license_read), Modifier.fillMaxWidth()) { nav.open(Screen.LicenseText) }
            Heading(stringResource(R.string.license_parts))
            PARTS.forEach { p -> Link(p.name, p.author + " · " + (p.license ?: stringResource(p.licenseId))) { open(context, p.url) } }
        }
    }
}

@Composable
fun LicenseTextScreen() {
    val nav = LocalNav.current; val context = LocalContext.current
    // Leerzeilen trennen Absätze, einfache Umbrüche stammen nur vom Format der Textdatei.
    val parts = remember { context.assets.open("lizenzen.txt").bufferedReader().readText().split(Regex("\\n\\s*\\n")).map { it.trim().replace(Regex("\\s*\\n\\s*"), " ") }.filter { it.isNotEmpty() } }
    Page(stringResource(R.string.licenses), onBack = nav::back) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            item { Spacer(Modifier.height(14.dp)) }
            items(parts) { T(it, 15, Modifier.padding(vertical = 6.dp)) }
            item { Spacer(Modifier.height(14.dp)) }
        }
    }
}

// ---- Blätter und Fragen

@Composable
fun Overlays(o: Overlay, saved: Saved, now: Now) {
    val app = LocalApp.current; val nav = LocalNav.current; val store = app.store
    when (o) {
        is Overlay.Info -> Sheet(nav::closeOver) { StationInfo(o.s, o.queue, now, nav::closeOver) }
        is Overlay.HideAsk -> Question(stringResource(R.string.hide_q, o.s.name), stringResource(R.string.hide_text), stringResource(R.string.hide), nav::closeOver) {
            nav.overlays.clear()
            // Eine offene Liste bleibt stehen und zeigt nur noch die übrigen Sender.
            if (nav.picked?.let { m -> m.single != null || saved.shown(m.stations).none { it.url != o.s.url } } == true) nav.picked = null
            app.radio.hide(o.s); nav.undo = o.s
        }
        is Overlay.DeleteAsk -> Question(stringResource(R.string.delete_q, o.name), stringResource(R.string.delete_text), stringResource(R.string.delete), nav::closeOver) {
            nav.closeOver(); nav.tab(Screen.Lists); nav.chip = 0; store.deletePlaylist(o.id)
        }
        is Overlay.DropAsk -> Question(stringResource(R.string.own_drop_q, o.list.name), stringResource(R.string.own_drop_text), stringResource(R.string.remove), nav::closeOver) {
            nav.closeOver(); nav.picked = null; app.drop(o.list)
        }
        is Overlay.AddTo -> Sheet(nav::closeOver) {
            T(stringResource(R.string.add_title), 27, bold = true); T(o.s.name, 16, Modifier.padding(bottom = 10.dp), color = C.muted, lines = 1)
            saved.playlists.forEach { p ->
                val on = p.stations.any { it.url == o.s.url }
                Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { store.toggle(p.id, o.s) }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(playlistName(p), 18, Modifier.weight(1f), lines = 1); CheckBox(on)
                }
                Line()
            }
            // Wer einen Namen tippt und gleich auf Fertig drückt, will die Playlist auch haben.
            var name by remember { mutableStateOf("") }
            NewListRow(name, { name = it }) { store.addPlaylist(it, o.s) }
            WideButton(stringResource(R.string.done), Modifier.fillMaxWidth(), C.strong, C.onStrong) { if (name.isNotBlank()) store.addPlaylist(name, o.s); nav.closeOver() }
        }
        Overlay.NewList -> Sheet(nav::closeOver) {
            T(stringResource(R.string.new_playlist), 27, bold = true)
            var name by remember { mutableStateOf("") }
            NewListRow(name, { name = it }) { store.addPlaylist(it); nav.closeOver() }
        }
        Overlay.Timer -> Sheet(nav::closeOver) {
            var minutes by remember { mutableIntStateOf(if (now.timerEnd > 0) 0 else 30) } // 0: der laufende Timer bleibt
            T(stringResource(R.string.timer), 27, bold = true)
            T(stringResource(R.string.timer_will, if (minutes == 0) now.minutesLeft else minutes), 16, Modifier.padding(bottom = 14.dp), color = C.muted)
            Radio.TIMES.chunked(3).forEach { row ->
                Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                    row.forEach { m ->
                        val on = m == if (minutes == 0) now.minutesLeft else minutes
                        Box(Modifier.weight(1f).heightIn(min = 66.dp).clip(R14).background(if (on) C.strong else C.soft).selectable(on, role = Role.RadioButton) { minutes = m }, Alignment.Center) {
                            T(stringResource(R.string.timer_left, m), 18, color = if (on) C.onStrong else C.ink, bold = true, align = TextAlign.Center)
                        }
                    }
                }
            }
            Toggle(stringResource(R.string.fade), stringResource(R.string.fade_sub), saved.fade) { v -> store.edit { it.copy(fade = v) } }
            WideButton(stringResource(R.string.timer_start), Modifier.fillMaxWidth().padding(top = 10.dp), C.red, Color.White) { if (minutes > 0) app.radio.setTimer(minutes); nav.closeOver() }
            WideButton(stringResource(R.string.timer_none), Modifier.fillMaxWidth().padding(top = 6.dp), C.card) { app.radio.setTimer(0); nav.closeOver() }
        }
    }
}

@Composable
private fun NewListRow(name: String, onName: (String) -> Unit, onCreate: (String) -> Unit) {
    fun create() { if (name.isNotBlank()) { onCreate(name); onName("") } }
    Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(8.dp)) {
        Field(name, stringResource(R.string.new_playlist), Modifier.weight(1f), null, C.soft, ::create) { onName(it.take(60)) }
        WideButton(stringResource(R.string.create), onClick = ::create)
    }
}
