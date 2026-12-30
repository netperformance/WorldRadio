package de.worldradio.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Eine vom Nutzer importierte Senderliste. [added]: so viele ihrer Sender kommen in der App dazu, die übrigen gibt es dort schon.
 * [broken]: Die Datei ließ sich nicht laden, sie kann nur noch entfernt werden.
 */
class OwnList(val file: File, val name: String, val stations: List<Station>, val added: Int = 0, val broken: Boolean = false) {
    fun with(added: Int) = OwnList(file, name, stations, added, broken)
}

sealed interface ImportResult {
    data class Done(val added: Int, val known: Int, val skipped: Int, val replaced: Boolean) : ImportResult
    data object Unreadable : ImportResult
    data object Empty : ImportResult
    data object TooBig : ImportResult
}

/**
 * Eigene Senderlisten. Jede liegt geprüft und sortiert im Format von sender_packen.py auf dem Handy, im vierten Feld der Kopfzeile steht ihr Name.
 * Der Ordner ist von der Sicherung des Handys ausgenommen: Die Listen verlassen das Gerät nicht und sprengen die Grenze der Sicherung nicht.
 */
object OwnLists {
    /** Mehr Sender passen nicht sicher in den Speicher eines Handys. */
    const val MAX = 500_000

    /** Gelesene Sender und wie viele Zeilen unbrauchbar waren. */
    class Read(val stations: List<Station>, val skipped: Int)

    private fun folder(context: Context) = File(context.noBackupFilesDir, "listen").apply { mkdirs() }

    fun load(context: Context): List<OwnList> = folder(context).listFiles { f -> f.name.endsWith(".gz") }.orEmpty()
        .sortedBy { it.lastModified() }.map { f ->
            try {
                val c = f.inputStream().use { Catalog.parse(it) }
                OwnList(f, c.name.ifEmpty { f.name }, c.stations)
            } catch (e: IOException) { OwnList(f, f.name, emptyList(), broken = true)
            } catch (e: OutOfMemoryError) { OwnList(f, f.name, emptyList(), broken = true) }
        }

    /** Liest die Datei und legt sie ab. [old]: die bisherigen Listen. Eine mit demselben Namen wird ersetzt. */
    fun store(context: Context, uri: Uri, old: List<OwnList>): Pair<OwnList, Int>? {
        val name = nameOf(context, uri)
        val read = (context.contentResolver.openInputStream(uri) ?: throw IOException("Nicht lesbar")).use(::read)
        if (read.stations.isEmpty()) return null
        if (read.stations.size + old.sumOf { if (it.name == name) 0 else it.stations.size } > MAX) throw TooBigException()
        val file = old.firstOrNull { it.name == name }?.file ?: generateSequence(1) { it + 1 }.map { File(folder(context), "$it.gz") }.first { !it.exists() }
        val temp = File(file.path + ".neu")
        try {
            GZIPOutputStream(temp.outputStream()).bufferedWriter().use { w ->
                w.write("WR1\t\t${read.stations.size}\t$name")
                for (s in read.stations) { w.write("\n"); w.write(line(s)) }
            }
            if (!temp.renameTo(file)) throw IOException("Nicht gespeichert")
        } finally { temp.delete() }
        return OwnList(file, name, read.stations) to read.skipped
    }

    class TooBigException : IOException()

    private fun nameOf(context: Context, uri: Uri): String {
        val shown = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
        return plainName(shown.orEmpty())
    }

    /** Wird eine Datei noch einmal aufs Handy geladen, heißt sie "liste (1).tsv.gz". Es bleibt trotzdem dieselbe Liste. */
    fun plainName(shown: String) = clean(shown).replace(Regex(""" ?\(\d+\)(?=(\.\w+){0,2}$)"""), "").take(100).ifEmpty { "Liste" }

    private fun clean(s: String) = s.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()

    // ---- Lesen

    /** Erkennt am Inhalt, ob es eine WorldRadio-Liste (auch ungepackt) oder eine M3U-Liste ist. */
    fun read(input: InputStream): Read {
        val raw = BufferedInputStream(input).apply { mark(2) }
        val packed = raw.read() == 0x1f && raw.read() == 0x8b
        raw.reset()
        return (if (packed) GZIPInputStream(raw) else raw).bufferedReader().useLines { all ->
            val lines = all.iterator()
            val first = if (lines.hasNext()) lines.next().removePrefix("\uFEFF") else ""
            val seen = HashSet<String>()
            val out = ArrayList<Station>()
            var skipped = 0
            fun take(s: Station?) {
                if (s == null) skipped++
                else if (seen.add(key(s.url))) { if (out.size >= MAX) throw TooBigException(); out += s }
            }
            if (first.startsWith("WR1\t")) {
                val rows = Catalog.Rows()
                for (l in lines) if (l.isNotBlank()) take(rows.read(l)?.let(::checked))
            } else m3u(sequenceOf(first) + lines.asSequence(), ::take)
            out.sortWith(ORDER)
            Read(out, skipped)
        }
    }

    /** Fremde Dateien können alles enthalten. Was nicht stimmen kann, bleibt leer, ohne brauchbare Adresse fällt der Sender weg. */
    private fun checked(s: Station): Station? {
        if (!playable(s.url)) return null
        val lat = s.lat; val lon = s.lon
        val place = lat != null && lon != null && lat in -85f..85f && lon in -180f..180f && (lat != 0f || lon != 0f)
        return s.copy(
            name = clean(s.name).take(160).ifEmpty { host(s.url) }, cc = if (s.cc in COUNTRIES) s.cc else "",
            lat = if (place) lat else null, lon = if (place) lon else null,
            bitrate = s.bitrate.coerceIn(0, 9999), quality = if (s.quality in 0..4) s.quality else 0,
            more = if (s.more.isEmpty()) s.more else s.more.filter { playable(it.url) }.map { if (it.quality in 0..4) it else it.copy(quality = 0) },
        )
    }

    private fun playable(url: String) = (url.startsWith("http://", true) || url.startsWith("https://", true)) && host(url).isNotEmpty() && url.none { it <= ' ' }
    private fun host(url: String) = url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != ':' }

    private fun m3u(lines: Sequence<String>, take: (Station?) -> Unit) {
        val lands by lazy { landNames() }
        val genres = HashMap<String, List<String>>()
        var info = ""
        for (l in lines) {
            val t = l.trim()
            when {
                t.startsWith("#EXTINF", true) -> info = t
                t.isEmpty() || t.startsWith("#") -> Unit
                else -> {
                    val name = info.substring(info.lastIndexOf('"') + 1).substringAfter(',', "")
                    val group = attribute(info, "group-title")
                    val cc = attribute(info, "tvg-country").uppercase(Locale.ROOT).takeIf { it in COUNTRIES } ?: lands[CountrySearch.plain(group)] ?: ""
                    val genre = if (group.isEmpty() || group.length > 30 || CountrySearch.plain(group) in lands) emptyList() else genres.getOrPut(group) { listOf(clean(group.replace('|', ' '))) }
                    take(checked(Station(t, name, cc, genres = genre)))
                    info = ""
                }
            }
        }
    }

    private fun attribute(info: String, key: String) = info.substringAfter("$key=\"", "").substringBefore('"').trim()

    private val COUNTRIES: Set<String> = Locale.getISOCountries().toSet() + "XK"

    /** Viele Listen gruppieren nach Ländern. Nur ein Gruppenname, der genau ein Land benennt, zählt als Landesangabe. */
    private fun landNames(): Map<String, String> {
        val out = HashMap<String, String>()
        for (cc in COUNTRIES) for (l in listOf(Locale.ENGLISH, Locale.GERMAN)) out[CountrySearch.plain(Locale("", cc).getDisplayCountry(l))] = cc
        return out
    }

    private fun line(s: Station): String {
        fun f(v: String) = clean(v)
        return listOf(s.url, f(s.name), s.cc, f(s.region), s.lat?.toString().orEmpty(), s.lon?.toString().orEmpty(), f(s.genres.joinToString("|")), f(s.codec),
            s.bitrate.toString(), s.quality.toString(), s.more.joinToString("\u001e") { listOf(it.url, f(it.codec), it.bitrate, it.quality).joinToString("\u001f") }).joinToString("\t")
    }

    // ---- Zusammenführen

    /** Dieselbe Adresse, auch wenn sie einmal mit http und einmal mit https oder mit einem Schrägstrich am Ende dasteht. */
    fun key(url: String) = url.substringAfter("://").removeSuffix("/;").trimEnd('/')

    private val NAMES = Comparator<Station> { a, b -> a.name.compareTo(b.name, ignoreCase = true) }
    private val ORDER = compareBy<Station> { it.cc }.then(NAMES)

    /** Fügt die eigenen Sender in die Senderliste ein, je Land nach Namen. Was es dort schon gibt, kommt nicht noch einmal dazu. */
    fun merge(base: Catalog, own: List<OwnList>): Pair<Catalog, List<OwnList>> {
        if (own.all { it.stations.isEmpty() }) return base to own.map { it.with(0) }
        val known = HashMap<String, Station>(base.stations.size * 2)
        fun remember(s: Station) { known.putIfAbsent(key(s.url), s); for (o in s.more) known.putIfAbsent(key(o.url), s) }
        base.stations.forEach(::remember)
        val aliases = HashMap<String, Station>()
        var lands: Map<String, List<Station>> = base.stations.groupBy { it.cc }
        val counted = own.map { list ->
            val fresh = list.stations.filter { s ->
                val twin = known[key(s.url)]
                if (twin == null) remember(s) else if (twin.url != s.url) aliases[s.url] = twin
                twin == null
            }
            val new = fresh.groupBy { it.cc }
            lands = (lands.keys + new.keys).associateWith { cc -> inOrder(lands[cc].orEmpty(), new[cc].orEmpty()) }
            list.with(fresh.size)
        }
        return Catalog(base.date, lands.values.flatten(), aliases = aliases) to counted
    }

    /** Einzelne Sender der Senderliste stehen nicht genau nach dem Alphabet, deshalb wird neu sortiert statt nur eingefügt. */
    private fun inOrder(a: List<Station>, b: List<Station>) = if (b.isEmpty()) a else (a + b).sortedWith(NAMES)
}
