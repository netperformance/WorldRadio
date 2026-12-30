package de.worldradio.app.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import de.worldradio.app.MapCut
import de.worldradio.app.R
import de.worldradio.app.Spots
import de.worldradio.app.Station
import de.worldradio.app.Visible
import de.worldradio.app.WorldMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Ausschnitt der Karte. [zoom] ist die Breite der ganzen Welt in dp, x und y liegen zwischen 0 und 1. */
class Camera(x: Float = 0.53f, y: Float = 0.33f, zoom: Float = 2200f) {
    var x by mutableFloatStateOf(x)
    var y by mutableFloatStateOf(y)
    var zoom by mutableFloatStateOf(zoom)
    /** Der Nutzer hat selbst gezoomt. Dann behält die Karte seine Vergrößerung, wenn der Sender wechselt. */
    var own = false
    private var flight: Job? = null

    /** Setzt die Markierung des Senders in die Mitte. */
    fun focus(scope: CoroutineScope, map: WorldMap, s: Station) {
        val at = map.place(s) ?: run { if (!own) fly(scope, 0.53f, 0.38f, 700f); return }
        val near = hypot(at.x - x, at.y - y) * zoom < 150f
        // Wer durch Tippen auf Kreise tief hineingeraten ist, sieht beim nächsten Ort wieder die Umgebung.
        val z = if (own || near && zoom >= DETAIL) zoom else if (Spots.of(s) != null) zoom.coerceIn(9_000f, 30_000f) else zoom.coerceIn(9_000f, 30_000f)
        // Von weitem ist der Kreis des Landes rot, nicht der Ort.
        val to = if (z < DETAIL) map.byCode[s.cc]?.let { Offset(it.x, it.y) } ?: at else at
        fly(scope, to.x, to.y, z)
    }

    fun zoomBy(scope: CoroutineScope, factor: Float) { own = true; fly(scope, x, y, zoom * factor) }

    fun move(dx: Float, dy: Float) {
        flight?.cancel()
        x = (x + dx).coerceIn(0f, 1f); y = (y + dy).coerceIn(0.05f, 0.85f)
    }

    fun fly(scope: CoroutineScope, tx: Float, ty: Float, tz: Float) {
        flight?.cancel()
        val sx = x; val sy = y; val sz = zoom; val ez = tz.coerceIn(MIN, MAX)
        flight = scope.launch {
            Animatable(0f).animateTo(1f, tween(450)) {
                x = sx + (tx - sx) * value; y = sy + (ty - sy) * value
                zoom = exp(ln(sz) + (ln(ez) - ln(sz)) * value)
            }
        }
    }

    companion object {
        const val MIN = 500f
        const val MAX = 400_000f
        const val DETAIL = 8200f // ab hier einzelne Orte statt Länder
    }
}

/** Sender in einem Feld dieser Breite (dp) werden zu einem Kreis. */
private const val CELL = 52f

/** Kreis mit Zahl oder, bei genau einem Sender mit Ort, ein Punkt. Sender ohne Ort ([noPlace]) sind ein Schild mit Text. */
class Marker(val x: Float, val y: Float, val stations: List<Station>, val cc: String?, val noPlace: Boolean) {
    val count get() = stations.size
    val single get() = if (count == 1 && !noPlace && cc == null) stations[0] else null
    /** Hineinzoomen hilft nicht, weil kein Sender einen Ort hat. */
    val stuck by lazy { noPlace || cc != null && stations.all { Spots.of(it) == null } }
    /** Beim Antippen gibt es gleich eine Liste zum Abspielen: Sender ohne Ort oder alle am selben Ort. */
    val listed by lazy { stuck || cc == null && count > 1 && stations.all { it.lat == stations[0].lat && it.lon == stations[0].lon } }
    /** Radius in dp. */
    val r = if (cc == null && count == 1) 9f else max(if (count > 999) 24f else 18f, 11 + sqrt(count.toFloat()) * 0.21f)

    /** Mitte und Vergrößerung, bei der dieser Kreis sicher in mehrere zerfällt und alle seine Sender zu sehen sind. */
    fun split(zoom: Float): Triple<Float, Float, Float> {
        val at = stations.mapNotNull { Spots.of(it) }
        if (at.isEmpty()) return Triple(x, y, zoom)
        val l = at.minOf { it.x }; val r = at.maxOf { it.x }; val t = at.minOf { it.y }; val b = at.maxOf { it.y }
        val size = max(max(r - l, b - t), 1e-7f)
        return Triple((l + r) / 2, (t + b) / 2, max(minOf(zoom * 3, 340 / size), max(zoom * 1.5f, 2 * CELL / size)).coerceAtMost(Camera.MAX))
    }
}

/** Halbe Breite und Höhe eines Schildes in dp. */
private const val SIGN_W = 66f
private const val SIGN_H = 18f

/** Welche Markierung ein Tipp an dieser Stelle der Karte trifft. */
fun hit(shown: List<Marker>, x: Float, y: Float, zoom: Float): Marker? {
    fun dist(m: Marker): Float {
        val dx = abs(m.x - x) * zoom; val dy = abs(m.y - y) * zoom
        // Schilder sind breit und flach, ihre ganze Fläche zählt.
        return if (m.noPlace) hypot(max(dx - SIGN_W, 0f), max(dy - SIGN_H, 0f)) + m.r else hypot(dx, dy)
    }
    return shown.filter { dist(it) < max(it.r + 4, 24f) }.minByOrNull { dist(it) - it.r }
}

/** Legt fest, was bei dieser Vergrößerung zu sehen ist. Läuft im Hintergrund. Die Markierung mit dem Sender [playing] fällt nie weg. */
fun markers(map: WorldMap, visible: Visible, zoom: Float, places: Boolean, playing: Station? = null): List<Marker> {
    val out = ArrayList<Marker>()
    if (!places) {
        for ((cc, l) in visible.byCountry) map.byCode[cc]?.let { out += Marker(it.x, it.y, l, cc, false) }
        return spread(out, zoom, false) { it.cc == playing?.cc }
    }
    // Bei größter Vergrößerung hat jeder Sender seinen eigenen Punkt.
    if (zoom >= Camera.MAX * 0.8f) for (s in visible.withPlace) Spots.of(s)?.let { out += Marker(it.x, it.y, listOf(s), null, false) }
    else {
        val cell = CELL / zoom
        val grid = HashMap<Long, ArrayList<Station>>()
        for (s in visible.withPlace) {
            val at = Spots.of(s) ?: continue
            grid.getOrPut(floor(at.x / cell).toLong() shl 32 or floor(at.y / cell).toLong()) { ArrayList() } += s
        }
        for (l in grid.values) out += Marker(l.sumOf { Spots.of(it)!!.x.toDouble() }.div(l.size).toFloat(), l.sumOf { Spots.of(it)!!.y.toDouble() }.div(l.size).toFloat(), l, null, false)
    }
    val signs = ArrayList<Marker>()
    for ((cc, l) in visible.byCountry) {
        val c = map.byCode[cc] ?: continue
        val rest = l.filter { Spots.of(it) == null }
        // Hat kein Sender des Landes einen Ort, ist es nur von weitem ein Länderkreis. Sonst sähe er aus, als ließe er sich noch teilen.
        val sign = rest.size < l.size || zoom >= Camera.DETAIL * 0.9f
        if (rest.isNotEmpty()) (if (sign) signs else out) += Marker(c.x, c.y, rest, cc, sign)
    }
    if (zoom >= Camera.MAX * 0.8f) return out + placeSigns(out, signs, zoom, playing) // hier weichen die Schilder den Punkten aus
    val placed = placeSigns(emptyList(), signs, zoom, playing)
    return spread(out, zoom, true, placed) { m -> m.stations.any { it.url == playing?.url } } + placed
}

/** Schilder sind breit. Sie rücken so weit von der Landesmitte weg, dass sie keinen dieser Kreise und kein anderes Schild verdecken. */
private fun placeSigns(circles: List<Marker>, signs: List<Marker>, zoom: Float, playing: Station?): List<Marker> {
    val size = 100f / zoom
    val grid = HashMap<Long, ArrayList<Marker>>()
    fun key(x: Float, y: Float) = floor(x / size).toLong() shl 32 or floor(y / size).toLong()
    for (m in circles) grid.getOrPut(key(m.x, m.y)) { ArrayList(2) } += m
    val out = ArrayList<Marker>()
    fun free(x: Float, y: Float): Boolean {
        for (i in -1..1) for (j in -1..1) grid[key(x + i * size, y + j * size)]?.forEach { if (abs(it.x - x) * zoom < SIGN_W + it.r && abs(it.y - y) * zoom < SIGN_H + it.r + 2) return false }
        return out.none { abs(it.x - x) * zoom < 2 * SIGN_W && abs(it.y - y) * zoom < 2 * SIGN_H + 4 }
    }
    fun hot(m: Marker) = playing != null && m.cc == playing.cc && Spots.of(playing) == null
    for (m in signs.sortedByDescending { if (hot(it)) Int.MAX_VALUE else it.count }) {
        // Erst grob, dann genauer suchen. Das Schild des laufenden Senders rückt eher zur Seite,
        // im Player ist die Karte niedrig.
        fun search(fine: Int, flat: Float = 1f) = (0..5 * fine).firstNotNullOfOrNull { ring ->
            (0 until if (ring == 0) 1 else 12 * fine).map { val a = (it * 30f / fine + 90) * PI / 180; val d = ring * 34f / fine / zoom; Offset(m.x + (cos(a) * d).toFloat(), m.y + (sin(a) * d).toFloat() * flat) }.firstOrNull { free(it.x, it.y) }
        }
        val at = (if (hot(m)) search(4, 0.45f) else search(1)) ?: search(4) ?: if (hot(m)) Offset(m.x, m.y) else continue
        out += Marker(at.x, at.y, m.stations, m.cc, true)
    }
    return out
}

/**
 * Schiebt überlappende Kreise auseinander. Wo kaum Platz ist, geht bei Orten der kleinere Kreis im größeren auf ([merge]),
 * damit kein Sender verschwindet. Den Schildern [signs] weichen die Kreise aus. Bei Ländern bleiben kleine von weitem weg.
 */
private fun spread(all: List<Marker>, zoom: Float, merge: Boolean, signs: List<Marker> = emptyList(), first: (Marker) -> Boolean): List<Marker> {
    val sorted = all.sortedByDescending { if (first(it)) Int.MAX_VALUE else it.count }
    val size = 80f / zoom
    val grid = HashMap<Long, ArrayList<Int>>()
    fun key(x: Float, y: Float) = floor(x / size).toLong() shl 32 or floor(y / size).toLong()
    val keep = ArrayList<Marker>()
    val more = HashMap<Int, ArrayList<Station>>()
    for (m in sorted) {
        var over = -1
        for (i in -1..1) for (j in -1..1) grid[key(m.x + i * size, m.y + j * size)]?.forEach { k ->
            val o = keep[k]
            if ((if (merge) o.cc == null && m.cc == null else zoom < 4500f) && hypot(o.x - m.x, o.y - m.y) * zoom < (o.r + m.r) * 0.8f) over = k
        }
        if (over < 0) { grid.getOrPut(key(m.x, m.y)) { ArrayList() } += keep.size; keep += m }
        else if (merge) more.getOrPut(over) { ArrayList() } += m.stations
    }
    for ((k, l) in more) keep[k] = keep[k].let { Marker(it.x, it.y, it.stations + l, it.cc, false) }
    val px = FloatArray(keep.size) { keep[it].x * zoom }
    val py = FloatArray(keep.size) { keep[it].y * zoom }
    val near = ArrayList<IntArray>()
    for ((k, l) in grid) for (a in l) for (i in -1..1) for (j in -1..1)
        grid[k + (i.toLong() shl 32) + j]?.forEach { b -> if (b > a) near += intArrayOf(a, b) }
    val blocked = ArrayList<IntArray>()
    for (k in signs.indices) for (i in -2..2) for (j in -1..1) grid[key(signs[k].x + i * size, signs[k].y + j * size)]?.forEach { blocked += intArrayOf(it, k) }
    repeat(30) {
        for ((a, k) in blocked) {
            val dx = px[a] - signs[k].x * zoom; val dy = py[a] - signs[k].y * zoom
            val ox = SIGN_W + keep[a].r + 1 - abs(dx); val oy = SIGN_H + keep[a].r + 1 - abs(dy)
            if (ox > 0 && oy > 0) if (oy < ox) py[a] += if (dy < 0) -oy else oy else px[a] += if (dx < 0) -ox else ox
        }
        for ((a, b) in near) {
            val dx = px[b] - px[a]; val dy = py[b] - py[a]
            val d = hypot(dx, dy).coerceAtLeast(0.1f)
            val over = keep[a].r + keep[b].r + 3 - d
            if (over > 0) {
                val q = keep[b].r / (keep[a].r + keep[b].r)
                px[a] -= dx / d * over * q; py[a] -= dy / d * over * q
                px[b] += dx / d * over * (1 - q); py[b] += dy / d * over * (1 - q)
            }
        }
    }
    if (!merge) return keep.mapIndexed { i, m -> Marker(px[i] / zoom, py[i] / zoom, m.stations, m.cc, m.noPlace) }
    // Wer jetzt noch auf einem anderen Kreis oder unter einem Schild liegt, rückt an eine freie Stelle daneben oder geht im nächsten Kreis auf.
    val done = ArrayList<Int>()
    val at = HashMap<Long, ArrayList<Int>>()
    fun cell(x: Float, y: Float) = floor(x / 80).toLong() shl 32 or floor(y / 80).toLong()
    fun close(x: Float, y: Float) = (-1..1).flatMap { i -> (-1..1).flatMap { j -> at[cell(x + i * 80, y + j * 80)].orEmpty() } }
    val edge = blocked.groupBy({ it[0] }, { signs[it[1]] })
    for (i in keep.indices) {
        fun free(x: Float, y: Float) = edge[i].orEmpty().none { abs(it.x * zoom - x) < SIGN_W + keep[i].r * 0.7f && abs(it.y * zoom - y) < SIGN_H + keep[i].r * 0.7f } &&
            close(x, y).none { hypot(px[it] - x, py[it] - y) < (keep[it].r + keep[i].r) * 0.8f }
        if (i > 0 && !free(px[i], py[i])) {
            val to = (1..4).firstNotNullOfOrNull { ring -> (0 until 12).map { val a = it * PI / 6; px[i] + (cos(a) * ring * 12).toFloat() to py[i] + (sin(a) * ring * 12).toFloat() }.firstOrNull { free(it.first, it.second) } }
            if (to != null) { px[i] = to.first; py[i] = to.second }
            else if (keep[i].cc == null) {
                val o = close(px[i], py[i]).filter { keep[it].cc == null }.minByOrNull { hypot(px[it] - px[i], py[it] - py[i]) }
                if (o != null) { keep[o] = keep[o].let { Marker(it.x, it.y, it.stations + keep[i].stations, null, false) }; continue }
            }
        }
        done += i
        at.getOrPut(cell(px[i], py[i])) { ArrayList(2) } += i
    }
    return done.map { Marker(px[it] / zoom, py[it] / zoom, keep[it].stations, keep[it].cc, keep[it].noPlace) }
}

/** Das Namensschild am laufenden Sender. [away]: Er liegt außerhalb des Bildes, ein Tipp auf das Schild führt hin. */
class Tag(val box: Rect, val away: Boolean, val name: String, val marker: Marker?)

@Composable
fun MapView(
    map: WorldMap?, camera: Camera, modifier: Modifier = Modifier, visible: Visible? = null, places: Boolean = false,
    playing: Station? = null, selected: Any? = null, me: Offset? = null, label: String = "", focusY: Float = 0.5f,
    /** So viele dp oben und unten sind von Knöpfen oder Karten verdeckt. Dort steht der Name des laufenden Senders nicht. */
    edgeTop: Float = 12f, edgeBottom: Float = 12f, edgeRight: Float = 8f, tag: Array<Tag?> = arrayOfNulls(1), onTap: (Marker?) -> Unit = {},
) {
    val c = C
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(256)
    val locale = LocalConfiguration.current.locales[0]
    val noPlaceText = stringResource(R.string.no_place)
    var shown by remember { mutableStateOf<List<Marker>>(emptyList()) }
    val tap by rememberUpdatedState(onTap)
    val cut = remember(map) { arrayOfNulls<MapCut>(1) }
    // Nur bei merklich anderer Vergrößerung neu bündeln, nicht bei jedem Bild.
    val step = (ln(camera.zoom) / ln(1.35f)).toInt()
    val detail = places || camera.zoom >= Camera.DETAIL
    LaunchedEffect(map, visible, step, detail, playing?.url) {
        shown = if (map == null || visible == null) emptyList()
        else withContext(Dispatchers.Default) { markers(map, visible, 1.35f.pow(step + 0.5f), detail, playing) }
    }
    // Rot heißt immer: läuft gerade. Es gibt höchstens eine rote Markierung, auch wenn der Sender in einem Kreis mit Zahl steckt.
    val hot = remember(shown, playing?.url) { if (playing == null) null else shown.firstOrNull { m -> m.stations.any { it.url == playing.url } } }
    Canvas(modifier.semantics { contentDescription = label }
        .pointerInput(camera) {
            detectTransformGestures { at, pan, factor, _ ->
                val old = camera.zoom
                val z = (old * factor).coerceIn(Camera.MIN, Camera.MAX)
                val ox = at.x - size.width / 2; val oy = at.y - size.height * focusY
                // Der Punkt unter den Fingern bleibt liegen.
                camera.move(ox / (old * density) - (ox + pan.x) / (z * density), oy / (old * density) - (oy + pan.y) / (z * density))
                camera.zoom = z
                if (factor != 1f) camera.own = true
            }
        }
        .pointerInput(camera, map, playing?.url) {
            // Kreise reagieren sofort, auch auf mehrfaches Tippen. Doppeltippen vergrößert nur auf freier Fläche.
            var before = 0L
            var opened = 0L
            detectTapGestures { at ->
                val w = camera.zoom * density
                tag[0]?.let { g -> if (g.away && g.box.contains(at) && map != null && playing != null) { camera.focus(scope, map, playing); return@detectTapGestures } }
                val hit = hit(shown, camera.x + (at.x - size.width / 2) / w, camera.y + (at.y - size.height * focusY) / w, camera.zoom)
                val time = SystemClock.uptimeMillis()
                // Der Kreis kann nach dem ersten Tipp weggerückt sein. Der zweite soll die Liste nicht gleich wieder schließen.
                if (hit == null && time - opened < 350) return@detectTapGestures
                if (hit != null) opened = time
                if (hit == null && time - before < 350) { before = 0; camera.zoomBy(scope, 2.2f) }
                else { before = if (hit == null) time else 0; tap(hit) }
            }
        }) {
        drawRect(c.sea)
        val w = camera.zoom * density
        val left = size.width / 2 - camera.x * w
        val top = size.height * focusY - camera.y * w
        if (map != null) {
            val halfW = size.width / 2 / w; val halfH = size.height * max(focusY, 1 - focusY) / w
            val fine = camera.zoom > 1800f
            var now = cut[0]
            if (now == null || !now.covers(camera.x, camera.y, halfW, halfH, camera.zoom, fine)) {
                now = MapCut(if (fine) map.fine else map.coarse, camera.x, camera.y, halfW * 2.5f, halfH * 2.5f, camera.zoom, fine)
                cut[0] = now
            }
            val u = w / now.zoom
            withTransform({ translate(left + now.cx * w, top + now.cy * w); scale(u, u, Offset.Zero) }) {
                val p = now.path.asComposePath()
                drawPath(p, c.land)
                // Zu Beginn ohne Grenzen, wie im Entwurf. Ein Strich in Landfarbe schließt feine Lücken.
                drawPath(p, if (camera.zoom > 3500f) c.border else c.land, style = Stroke(1.2f * density / u))
            }
        }
        if (me != null) {
            val at = Offset(left + me.x * w, top + me.y * w)
            drawCircle(c.blue.copy(alpha = 0.18f), 36 * density, at)
            drawCircle(Color.White, 11 * density, at)
            drawCircle(c.blue, 8 * density, at)
        }
        val plain = if (c.dark) Color(0xFF4D7E93) else c.bar
        fun draw(m: Marker) {
            val at = Offset(left + m.x * w, top + m.y * w)
            val r = m.r * density; val far = if (m.noPlace) SIGN_W * 1.5f * density else r
            if (at.x < -far || at.x > size.width + far || at.y < -far || at.y > size.height + far) return
            if (m.noPlace) {
                // Kein Kreis: Der sähe aus wie ein Haufen, der sich beim Hineinzoomen auflöst.
                val on = m === hot || m.cc == selected
                val t = measurer.measure(String.format(locale, noPlaceText, String.format(locale, "%,d", m.count)),
                    TextStyle(if (on) Color.White else c.ink, 13.sp, FontWeight.Bold, fontFamily = Figtree), maxLines = 1)
                val box = Size(t.size.width + 24 * density, t.size.height + 12 * density)
                val corner = Offset(at.x - box.width / 2, at.y - box.height / 2)
                drawRoundRect(if (m === hot) c.red else if (on) plain else c.card, corner, box, CornerRadius(10 * density))
                if (!on) drawRoundRect(c.muted, corner, box, CornerRadius(10 * density), style = Stroke(1.5f * density))
                drawText(t, topLeft = Offset(at.x - t.size.width / 2, at.y - t.size.height / 2))
                return
            }
            val s = m.single
            val chosen = if (s != null) s.url == (selected as? Station)?.url else m.cc != null && m.cc == selected
            val big = if (m === hot && s != null) 12 * density else r
            if (chosen) { drawCircle(c.ink, big + 7 * density, at); drawCircle(Color.White, big + 4 * density, at) }
            drawCircle(Color.White, big + (if (m === hot) 3 else 2) * density, at)
            drawCircle(if (m === hot) c.red else plain, big, at)
            if (s == null) {
                val t = measurer.measure(String.format(locale, "%,d", m.count), TextStyle(Color.White, 13.sp, FontWeight.Bold, fontFamily = Figtree), maxLines = 1)
                drawText(t, topLeft = Offset(at.x - t.size.width / 2, at.y - t.size.height / 2))
            }
        }
        for (m in shown) if (m !== hot) draw(m)
        hot?.let { draw(it) }
        tag[0] = null
        if (playing == null) return@Canvas
        // Steht der Sender in keinem Kreis (zum Beispiel, weil die Karte nur eine Playlist zeigt), bekommt er einen eigenen Punkt.
        val spot = map?.place(playing)
        val at = (hot?.let { Offset(it.x, it.y) } ?: spot)?.let { Offset(left + it.x * w, top + it.y * w) }
        if (hot == null && at != null && Spots.of(playing) != null) { drawCircle(Color.White, 15 * density, at); drawCircle(c.red, 12 * density, at) }
        // Der Name steht immer dabei. So ist jeder Wechsel zu sehen, auch zwischen Sendern im selben Kreis oder am selben Ort.
        val a = Rect(8 * density, edgeTop * density, size.width - 8 * density, size.height - edgeBottom * density)
        val away = at == null || at.x < 0 || at.x > size.width || at.y < a.top - 8 * density || at.y > a.bottom
        val fill = away || hot == null && Spots.of(playing) == null
        val t = measurer.measure(playing.name, TextStyle(if (fill) Color.White else c.ink, 13.sp, FontWeight.Bold, fontFamily = Figtree),
            overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (200 * density).toInt()))
        val tip = if (away && at != null) 16 * density else 0f
        val bw = t.size.width + 20 * density + tip; val bh = t.size.height + 8 * density
        val under = if (hot == null) 15f else if (hot.noPlace) SIGN_H else if (hot.single != null) 15f else hot.r + 3
        val want = at ?: Offset(size.width / 2, a.top)
        val x = (want.x - bw / 2).coerceIn(a.left, max(a.left, (if (away) size.width - edgeRight * density else a.right) - bw))
        val y = (want.y + (if (away) -bh / 2 else (under + 4) * density)).coerceIn(a.top, max(a.top, a.bottom - bh))
        drawRoundRect(if (fill) c.red else c.card, Offset(x, y), Size(bw, bh), CornerRadius(8 * density))
        drawRoundRect(if (fill) Color.White else c.red, Offset(x, y), Size(bw, bh), CornerRadius(8 * density), style = Stroke(1.5f * density))
        drawText(t, topLeft = Offset(x + 10 * density + tip, y + 4 * density))
        if (tip > 0) {
            // Kleiner Pfeil in die Richtung, in der der Sender liegt.
            val m = Offset(x + 15 * density, y + bh / 2); val angle = atan2(want.y - m.y, want.x - m.x)
            fun p(turn: Float, len: Float) = Offset(m.x + cos(angle + turn) * len * density, m.y + sin(angle + turn) * len * density)
            drawPath(Path().apply { p(0f, 7f).let { moveTo(it.x, it.y) }; p(2.4f, 6f).let { lineTo(it.x, it.y) }; p(-2.4f, 6f).let { lineTo(it.x, it.y) }; close() }, Color.White)
        }
        tag[0] = Tag(Rect(x, y, x + bw, y + bh), away && at != null, playing.name, hot)
    }
}

/** Karte im Player und auf der Zufallsreise: alle Sender, der laufende steht in der Mitte. */
@Composable
fun FollowMap(s: Station?, camera: Camera, focusY: Float, modifier: Modifier = Modifier, edgeTop: Float = 12f, edgeBottom: Float = 12f, tag: Array<Tag?> = arrayOfNulls(1)) {
    val app = LocalApp.current; val nav = LocalNav.current
    val map by app.map.collectAsState(); val visible by app.visible.collectAsState()
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(s?.url, map) { val m = map; if (s != null && m != null) camera.focus(scope, m, s) }
    MapView(map, camera, modifier, visible, playing = s, label = stringResource(R.string.map), focusY = focusY, edgeTop = edgeTop, edgeBottom = edgeBottom, tag = tag) { m ->
        val one = m?.single
        when {
            m == null -> Unit
            one != null -> nav.over(Overlay.Info(one, visible.around(one)))
            m.stuck -> nav.openFromPlayer(if (m.noPlace) Screen.Group(nameOf(m.cc!!, locale) ?: m.cc, m.stations) else Screen.Land(m.cc!!))
            m.cc != null -> camera.fly(scope, m.x, m.y, 9_000f)
            else -> m.split(camera.zoom).let { (x, y, z) -> camera.fly(scope, x, y, z) }
        }
    }
}

/** Wo die Markierung des Senders liegt: an seinem Ort oder, wenn der nicht bekannt ist, in der Mitte des Landes. */
fun WorldMap.place(s: Station): Offset? = Spots.of(s)?.let { Offset(it.x, it.y) } ?: byCode[s.cc]?.let { Offset(it.x, it.y) }
