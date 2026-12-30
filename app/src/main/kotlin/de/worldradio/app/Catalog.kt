package de.worldradio.app

import android.content.Context
import android.graphics.Path
import kotlinx.serialization.Serializable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.ln
import kotlin.math.tan

/** Eine Adresse, unter der ein Sender zu hören ist. */
@Serializable
data class Stream(val url: String, val codec: String = "", val bitrate: Int = 0, val quality: Int = 0)

/** Ein Sender. Die Adresse ist zugleich die Kennung, auch über Aktualisierungen hinweg. */
@Serializable
data class Station(
    val url: String,
    val name: String,
    val cc: String = "",
    val region: String = "",
    val lat: Float? = null,
    val lon: Float? = null,
    val genres: List<String> = emptyList(),
    val codec: String = "",
    val bitrate: Int = 0,
    val quality: Int = 0,
    /** Weitere Adressen desselben Senders, die beste zuerst. Sie springen ein, wenn die erste ausfällt. */
    val more: List<Stream> = emptyList(),
    /** Die erste Adresse zum Abspielen, wenn es nicht [url] ist. */
    val address: String = "",
) {
    val streams get() = listOf(Stream(address.ifEmpty { url }, codec, bitrate, quality)) + more

    /** Stellt eine Adresse in einer dieser Tonqualitäten nach vorn. Null: Es gibt keine. */
    fun within(qualities: Set<Int>): Station? {
        if (quality in qualities) return this
        val first = more.firstOrNull { it.quality in qualities } ?: return null
        return copy(address = first.url, codec = first.codec, bitrate = first.bitrate, quality = first.quality, more = streams - first)
    }

    val hasPlace get() = lat != null && lon != null
}

/** [aliases]: Adressen importierter Sender, die es unter einer etwas anderen Adresse schon gibt. */
class Catalog(val date: String, val stations: List<Station>, val name: String = "", private val aliases: Map<String, Station> = emptyMap()) {
    /** Auch die weiteren Adressen führen zum Sender. So finden gemerkte Sender ihn, wenn Einträge zusammengefasst wurden. */
    val byUrl: Map<String, Station> by lazy {
        val all = HashMap<String, Station>(stations.size * 2)
        all.putAll(aliases)
        for (s in stations) for (o in s.more) all[o.url] = s
        for (s in stations) all[s.url] = s
        all
    }

    /** Wie viele Sender es in jeder Stufe der Tonqualität gibt. */
    val qualities: IntArray by lazy {
        IntArray(5).also { a -> for (s in stations) if (s.more.isEmpty()) a[s.quality]++ else s.streams.mapTo(HashSet()) { it.quality }.forEach { a[it]++ } }
    }

    /** Liest die Zeilen einer Liste. Was oft vorkommt, steht nur einmal im Speicher. */
    class Rows {
        private val genreSets = HashMap<String, List<String>>()
        private val shared = HashMap<String, String>()
        private fun share(s: String) = shared.getOrPut(s) { s }

        fun read(line: String): Station? {
            val f = line.split('\t')
            if (f.size < 10) return null
            return Station(
                url = f[0], name = f[1], cc = share(f[2]), region = share(f[3]),
                lat = f[4].toFloatOrNull(), lon = f[5].toFloatOrNull(),
                genres = genreSets.getOrPut(f[6]) { if (f[6].isEmpty()) emptyList() else f[6].split('|') },
                codec = share(f[7]), bitrate = f[8].toIntOrNull() ?: 0,
                quality = f[9].toIntOrNull() ?: 0,
                more = if (f.size < 11 || f[10].isEmpty()) emptyList() else f[10].split('\u001e').mapNotNull { o ->
                    o.split('\u001f').takeIf { it.size >= 4 }?.let { Stream(it[0], share(it[1]), it[2].toIntOrNull() ?: 0, it[3].toIntOrNull() ?: 0) }
                },
            )
        }
    }

    companion object {
        const val FILE = "senderliste.tsv.gz"
        private const val ASSET = "senderliste.bin"

        /** Format siehe sender_packen.py. */
        fun parse(input: InputStream): Catalog = GZIPInputStream(input).bufferedReader().useLines { lines ->
            val it = lines.iterator()
            val head = (if (it.hasNext()) it.next() else "").split('\t')
            if (head.size < 3 || head[0] != "WR1") throw IOException("Unbekanntes Format")
            val rows = Rows()
            val list = ArrayList<Station>((head[2].toIntOrNull() ?: 1000).coerceIn(0, OwnLists.MAX))
            while (it.hasNext()) rows.read(it.next())?.let { s -> list += s }
            if (list.isEmpty()) throw IOException("Leere Liste")
            Catalog(head[1], list, head.getOrElse(3) { "" })
        }

        /** Geladene Liste, wenn sie lesbar und nicht älter als die mitgelieferte ist. */
        fun load(context: Context): Catalog {
            val builtIn = parse(context.assets.open(ASSET))
            val file = File(context.filesDir, FILE)
            val loaded = if (file.exists()) runCatching { parse(file.inputStream()) }.getOrNull() else null
            return if (loaded != null && loaded.date >= builtIn.date) loaded else builtIn
        }
    }
}

/** Was nach Qualität und Ausblenden übrig bleibt. */
class Visible(val stations: List<Station>) {
    val byCountry: Map<String, List<Station>> = stations.groupBy { it.cc }
    val withPlace: List<Station> = stations.filter { Spots.of(it) != null }
    /** Je Land die Sender, deren Ort nicht bekannt ist. */
    val noPlace: Map<String, List<Station>> by lazy { byCountry.mapValues { (_, l) -> l.filter { Spots.of(it) == null } } }

    /** Die Reihe, durch die man von diesem Sender aus weiterschaltet: sein Land. */
    fun around(s: Station) = byCountry[s.cc] ?: listOf(s)

    companion object {
        val EMPTY = Visible(emptyList())
        fun of(catalog: Catalog, qualities: Set<Int>, hidden: Set<String>) =
            Visible(catalog.stations.mapNotNull { s -> if (s.url in hidden) null else s.within(qualities) })
    }
}

private val DANCE = listOf("dance", "house", "techno", "edm", "disco", "trance", "electro", "salsa", "club")

fun Station.isDance() = genres.any { g -> DANCE.any { g.contains(it, ignoreCase = true) } }

/** Web-Mercator, x und y jeweils 0..1. */
object Mercator {
    fun x(lon: Double) = (lon + 180) / 360
    fun y(lat: Double): Double {
        val b = lat.coerceIn(-85.0, 85.0)
        return (1 - ln(tan(PI / 4 + Math.toRadians(b) / 2)) / PI) / 2
    }
}

/**
 * Wo der Punkt eines Senders auf der Karte liegt. Viele Sender nennen genau denselben Ort, in Berlin über 200.
 * Sie werden dicht um den Ort herum verteilt, damit bei größter Vergrößerung jeder seinen eigenen Punkt hat.
 */
object Spots {
    /** Abstand zweier Punkte. Bei größter Vergrößerung sind das [GAP_DP] dp. */
    const val GAP_DP = 34f
    private const val GAP = GAP_DP / 400_000f

    class Spot(val x: Float, val y: Float)

    private fun key(gx: Int, gy: Int) = gx.toLong() shl 32 or (gy.toLong() and 0xffffffffL)

    @Volatile private var field = Field()

    /** Neue Senderliste: alle Punkte neu verteilen. Bis das fertig ist, gelten die alten, damit die Karte nicht stockt. */
    fun reset(stations: List<Station>) {
        val fresh = Field(); val last = HashMap<Pair<Float, Float>, Int>()
        for (s in stations) fresh.of(s, last)
        field = fresh
    }

    /** Null: Der Ort ist nicht bekannt. Gemerkte Sender, die nicht mehr in der Liste stehen, bekommen hier noch einen Platz. */
    fun of(s: Station): Spot? = if (s.hasPlace) field.let { synchronized(it) { it.of(s, null) } } else null

    private class Field {
        private val known = HashMap<String, Spot>()
        private val grid = HashMap<Long, ArrayList<Spot>>()

        fun of(s: Station, last: HashMap<Pair<Float, Float>, Int>?): Spot? = known[s.url] ?: put(s, last ?: HashMap())?.also { known[s.url] = it }

        private fun put(s: Station, last: HashMap<Pair<Float, Float>, Int>): Spot? {
            if (!s.hasPlace) return null
            val x = Mercator.x(s.lon!!.toDouble()); val y = Mercator.y(s.lat!!.toDouble())
            val place = s.lat to s.lon
            var i = last[place] ?: 0
            while (true) {
                // Goldener Winkel: füllt die Fläche gleichmäßig von innen nach außen.
                val r = GAP * 0.62 * sqrt(i.toDouble()); val a = i * 2.399963
                val px = x + r * cos(a); val py = y + r * sin(a)
                i++
                val gx = floor(px / GAP).toInt(); val gy = floor(py / GAP).toInt()
                var free = true
                for (dx in -1..1) for (dy in -1..1) grid[key(gx + dx, gy + dy)]?.forEach { if (hypot(it.x - px, it.y - py) < GAP * 0.98) free = false }
                if (!free) continue
                last[place] = i
                return Spot(px.toFloat(), py.toFloat()).also { grid.getOrPut(key(gx, gy)) { ArrayList(1) } += it }
            }
        }
    }
}

/** Eine Linie rund um eine Fläche, abwechselnd x und y zwischen 0 und 1. */
class Ring(val p: FloatArray) {
    val left: Float; val top: Float; val right: Float; val bottom: Float

    init {
        var l = 1f; var t = 1f; var r = 0f; var b = 0f
        for (i in p.indices step 2) {
            l = minOf(l, p[i]); r = maxOf(r, p[i]); t = minOf(t, p[i + 1]); b = maxOf(b, p[i + 1])
        }
        left = l; top = t; right = r; bottom = b
    }
}

class Country(val cc: String, val europe: Boolean, val x: Float, val y: Float, val rings: List<Ring>)

/**
 * Der gerade gebrauchte Ausschnitt als fertiger Pfad. Alles außerhalb wird abgeschnitten, sonst
 * müsste das Handy beim Hineinzoomen riesige Flächen zeichnen. Der Pfad ist in dp und liegt um die Mitte.
 */
class MapCut(countries: List<Country>, val cx: Float, val cy: Float, private val w: Float, private val h: Float, val zoom: Float, val fine: Boolean) {
    val path = Path().apply { fillType = Path.FillType.EVEN_ODD }

    init {
        val l = cx - w; val r = cx + w; val t = cy - h; val b = cy + h
        for (c in countries) for (g in c.rings) {
            if (g.right < l || g.left > r || g.bottom < t || g.top > b) continue
            var p = g.p; var n = p.size
            if (g.left < l || g.right > r || g.top < t || g.bottom > b) {
                for (side in 0..3) {
                    val out = FloatArray(n * 2 + 4)
                    n = cut(p, n, out, side / 2, if (side == 0) l else if (side == 1) r else if (side == 2) t else b, side % 2 == 0)
                    p = out
                    if (n < 6) break
                }
                if (n < 6) continue
            }
            path.moveTo((p[0] - cx) * zoom, (p[1] - cy) * zoom)
            for (i in 2 until n step 2) path.lineTo((p[i] - cx) * zoom, (p[i + 1] - cy) * zoom)
            path.close()
        }
    }

    /** Passt der Pfad noch zu diesem Blick? */
    fun covers(x: Float, y: Float, halfW: Float, halfH: Float, z: Float, wantFine: Boolean) = fine == wantFine && z < zoom * 2 && z > zoom / 2 &&
        x - halfW >= cx - w && x + halfW <= cx + w && y - halfH >= cy - h && y + halfH <= cy + h

    /** Schneidet an einer Seite ab (Sutherland-Hodgman). Gibt die neue Länge zurück. */
    private fun cut(p: FloatArray, n: Int, out: FloatArray, axis: Int, at: Float, keepAbove: Boolean): Int {
        var o = 0
        var px = p[n - 2]; var py = p[n - 1]
        for (i in 0 until n step 2) {
            val x = p[i]; val y = p[i + 1]
            val a = if (axis == 0) px else py; val b = if (axis == 0) x else y
            val aIn = (a >= at) == keepAbove; val bIn = (b >= at) == keepAbove
            if (aIn != bIn) {
                val f = (at - a) / (b - a)
                out[o++] = px + (x - px) * f; out[o++] = py + (y - py) * f
            }
            if (bIn) { out[o++] = x; out[o++] = y }
            px = x; py = y
        }
        return o
    }
}

class WorldMap(val coarse: List<Country>, val fine: List<Country>) {
    val byCode: Map<String, Country> = fine.associateBy { it.cc }
    val europe: Set<String> = fine.filter { it.europe }.mapTo(HashSet()) { it.cc }

    companion object {
        fun load(context: Context) = WorldMap(read(context, "karte_grob.bin"), read(context, "karte_fein.bin"))

        private fun read(context: Context, name: String): List<Country> =
            DataInputStream(context.assets.open(name).buffered()).use { d ->
                List(d.readInt()) {
                    val cc = String(byteArrayOf(d.readByte(), d.readByte()), Charsets.US_ASCII)
                    val europe = d.readUnsignedByte() == 1
                    val x = d.readFloat(); val y = d.readFloat()
                    val rings = List(d.readInt()) { Ring(FloatArray(d.readInt() * 2) { d.readUnsignedShort() / 65535f }) }
                    Country(cc, europe, x, y, rings)
                }
            }
    }
}
