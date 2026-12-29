package de.worldradio.app

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Playlist(val id: Long, val name: String, val stations: List<Station> = emptyList())

@Serializable
data class Song(val title: String, val station: String, val time: Long)

@Serializable
data class Saved(
    val started: Boolean = false,
    val language: String = "", // leer: wie das Handy
    val look: Int = 0, // 0 hell, 1 dunkel, 2 wie das Handy
    val even: Int = 1, // 0 aus, 1 nicht zu laut, 2 alles gleich laut
    val evenFor: Map<String, Int> = emptyMap(),
    val preload: Boolean = true,
    val preloadMobile: Boolean = false,
    val goOn: Boolean = true,
    val fade: Boolean = true,
    val qualities: Set<Int> = setOf(0, 1, 2, 3, 4),
    val hidden: List<Station> = emptyList(),
    /** Die erste Playlist sind immer die Lieblinge, ihr Name kommt aus den Texten. */
    val playlists: List<Playlist> = listOf(Playlist(FAVORITES, "")),
    val recent: List<Station> = emptyList(),
    val songs: List<Song> = emptyList(),
    val updateEvery: Int = 1, // Tage, 0: nur manuell
    val updateWifiOnly: Boolean = true,
    val tellOutage: Boolean = false,
    val lastUpdate: Long = 0,
    val etag: String = "",
) {
    val favorites get() = playlists.first { it.id == FAVORITES }
    fun evenOf(s: Station) = evenFor[s.url] ?: even

    companion object {
        const val FAVORITES = 0L
    }
}

/** Alle eigenen Daten in einer Datei. Der Schreibvorgang ist unteilbar, ein Absturz zerstört nichts. */
class Store(context: Context, scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val file = AtomicFile(File(context.filesDir, "eigenes.json"))
    private val data = MutableStateFlow(read())
    val saved: StateFlow<Saved> = data

    init {
        @OptIn(FlowPreview::class)
        scope.launch { data.drop(1).debounce(150).collect { withContext(Dispatchers.IO) { write(it) } } }
    }

    val now get() = data.value
    fun edit(change: (Saved) -> Saved) = data.update(change)

    private fun read(): Saved = try {
        json.decodeFromString<Saved>(file.readFully().decodeToString())
    } catch (e: java.io.FileNotFoundException) {
        Saved()
    } catch (e: Exception) { // unlesbar: Kopie aufheben statt still überschreiben
        runCatching { file.baseFile.copyTo(File(file.baseFile.path + ".defekt"), overwrite = true) }
        Saved()
    }

    private fun write(s: Saved) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(s).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }

    // ---- Playlisten

    private fun Saved.change(id: Long, f: (Playlist) -> Playlist) =
        copy(playlists = playlists.map { if (it.id == id) f(it) else it })

    fun toggle(id: Long, s: Station) = edit { d ->
        d.change(id) { p ->
            if (p.stations.any { it.url == s.url }) p.copy(stations = p.stations.filter { it.url != s.url })
            else p.copy(stations = p.stations + s)
        }
    }

    fun addPlaylist(name: String, first: Station? = null) = edit { d ->
        d.copy(playlists = d.playlists + Playlist((d.playlists.maxOf { it.id }) + 1, name.trim(), listOfNotNull(first)))
    }

    fun deletePlaylist(id: Long) = edit { d -> d.copy(playlists = d.playlists.filter { it.id != id || id == Saved.FAVORITES }) }

    fun moveUp(id: Long, s: Station) = edit { d ->
        d.change(id) { p ->
            val i = p.stations.indexOfFirst { it.url == s.url }
            if (i < 1) p else p.copy(stations = p.stations.toMutableList().apply { add(i - 1, removeAt(i)) })
        }
    }

    // ---- Ausblenden, Verlauf, Lieder

    fun hide(s: Station) = edit { d -> d.copy(hidden = listOf(s) + d.hidden.filter { it.url != s.url }) }
    fun unhide(s: Station) = edit { d -> d.copy(hidden = d.hidden.filter { it.url != s.url }) }
    fun heard(s: Station) = edit { d -> d.copy(recent = (listOf(s) + d.recent.filter { it.url != s.url }).take(50)) }

    fun toggleSong(title: String, station: String) = edit { d ->
        val old = d.songs.firstOrNull { it.title == title && it.station == station }
        if (old != null) d.copy(songs = d.songs - old)
        else d.copy(songs = listOf(Song(title, station, System.currentTimeMillis())) + d.songs)
    }

    /** Eigene Stufe je Sender. Gleich der allgemeinen Stufe heißt: keine Ausnahme mehr. */
    fun setEven(s: Station, level: Int) = edit { d ->
        d.copy(evenFor = if (level == d.even) d.evenFor - s.url else d.evenFor + (s.url to level))
    }
}
