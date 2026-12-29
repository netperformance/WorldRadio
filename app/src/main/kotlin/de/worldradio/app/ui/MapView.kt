package de.worldradio.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import de.worldradio.app.Country
import de.worldradio.app.MapCut
import de.worldradio.app.Mercator
import de.worldradio.app.Station
import de.worldradio.app.Visible
import de.worldradio.app.WorldMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private var flight: Job? = null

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
        const val DETAIL = 7000f // ab hier einzelne Orte statt Länder
    }
}

/** Kreis mit Zahl oder, bei genau einem Sender mit Ort, ein Punkt. */
class Marker(val x: Float, val y: Float, val stations: List<Station>, val cc: String?, val noPlace: Boolean) {
    val count get() = stations.size
    val single get() = if (count == 1 && !noPlace && cc == null) stations[0] else null
    /** Radius in dp. */
    val r = if (cc == null && count == 1 && !noPlace) 9f else max(if (count > 999) 24f else 18f, 11 + sqrt(count.toFloat()) * 0.21f)
}

/** Legt fest, was bei dieser Vergrößerung zu sehen ist. Läuft im Hintergrund. */
fun markers(map: WorldMap, visible: Visible, zoom: Float, places: Boolean): List<Marker> {
    val out = ArrayList<Marker>()
    if (!places) {
        for ((cc, l) in visible.byCountry) map.byCode[cc]?.let { out += Marker(it.x, it.y, l, cc, false) }
        return spread(out, zoom)
    }
    val cell = 52f / zoom
    val grid = HashMap<Long, ArrayList<Station>>()
    val span = zoom >= Camera.MAX / 2
    for (s in visible.withPlace) {
        val gx = floor(Mercator.x(s.lon!!.toDouble()) / cell).toLong()
        val gy = floor(Mercator.y(s.lat!!.toDouble()) / cell).toLong()
        grid.getOrPut(gx shl 32 or gy) { ArrayList() } += s
    }
    for (l in grid.values) out += Marker(
        l.sumOf { Mercator.x(it.lon!!.toDouble()) }.div(l.size).toFloat(), l.sumOf { Mercator.y(it.lat!!.toDouble()) }.div(l.size).toFloat(), l, null, false)
    for ((cc, l) in visible.byCountry) {
        val c = map.byCode[cc] ?: continue
        val rest = l.filter { !it.hasPlace }
        // Hat kein Sender des Landes einen Ort, ist es ein normaler Länderkreis.
        if (rest.isNotEmpty()) out += Marker(c.x, c.y, rest, cc, rest.size < l.size)
    }
    return if (span) out else spread(out, zoom)
}

/** Schiebt überlappende Kreise auseinander und lässt kleine weg, die kaum Platz hätten. */
private fun spread(all: List<Marker>, zoom: Float): List<Marker> {
    val sorted = all.sortedByDescending { it.count }
    val size = 80f / zoom
    val grid = HashMap<Long, ArrayList<Int>>()
    fun key(x: Float, y: Float) = floor(x / size).toLong() shl 32 or floor(y / size).toLong()
    val keep = ArrayList<Marker>()
    for (m in sorted) {
        var free = true
        for (i in -1..1) for (j in -1..1) grid[key(m.x + i * size, m.y + j * size)]?.forEach { k ->
            val o = keep[k]
            if (hypot(o.x - m.x, o.y - m.y) * zoom < (o.r + m.r) * 0.8f) free = false
        }
        if (free) { grid.getOrPut(key(m.x, m.y)) { ArrayList() } += keep.size; keep += m }
    }
    val px = FloatArray(keep.size) { keep[it].x * zoom }
    val py = FloatArray(keep.size) { keep[it].y * zoom }
    val near = ArrayList<IntArray>()
    for ((k, l) in grid) for (a in l) for (i in -1..1) for (j in -1..1)
        grid[k + (i.toLong() shl 32) + j]?.forEach { b -> if (b > a) near += intArrayOf(a, b) }
    repeat(30) {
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
    return keep.mapIndexed { i, m -> Marker(px[i] / zoom, py[i] / zoom, m.stations, m.cc, m.noPlace) }
}

@Composable
fun MapView(
    map: WorldMap?, camera: Camera, modifier: Modifier = Modifier, visible: Visible? = null, places: Boolean = false,
    playing: Station? = null, selected: Any? = null, me: Offset? = null, label: String = "", focusY: Float = 0.5f, onTap: (Marker?) -> Unit = {},
) {
    val c = C
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(256)
    val locale = LocalConfiguration.current.locales[0]
    var shown by remember { mutableStateOf<List<Marker>>(emptyList()) }
    val tap by rememberUpdatedState(onTap)
    val cut = remember(map) { arrayOfNulls<MapCut>(1) }
    // Nur bei merklich anderer Vergrößerung neu bündeln, nicht bei jedem Bild.
    val step = (ln(camera.zoom) / ln(1.35f)).toInt()
    val detail = places || camera.zoom >= Camera.DETAIL
    LaunchedEffect(map, visible, step, detail) {
        shown = if (map == null || visible == null) emptyList()
        else withContext(Dispatchers.Default) { markers(map, visible, 1.35f.pow(step + 0.5f), detail) }
    }
    Canvas(modifier.semantics { contentDescription = label }
        .pointerInput(camera) {
            detectTransformGestures { at, pan, factor, _ ->
                val old = camera.zoom
                val z = (old * factor).coerceIn(Camera.MIN, Camera.MAX)
                val ox = at.x - size.width / 2; val oy = at.y - size.height * focusY
                // Der Punkt unter den Fingern bleibt liegen.
                camera.move(ox / (old * density) - (ox + pan.x) / (z * density), oy / (old * density) - (oy + pan.y) / (z * density))
                camera.zoom = z
            }
        }
        .pointerInput(camera) {
            detectTapGestures(onDoubleTap = { camera.fly(scope, camera.x, camera.y, camera.zoom * 2.2f) }) { at ->
                val w = camera.zoom * density
                fun dist(m: Marker) = hypot(size.width / 2 + (m.x - camera.x) * w - at.x, size.height * focusY + (m.y - camera.y) * w - at.y) / density
                tap(shown.filter { dist(it) < max(it.r + 4, 24f) }.minByOrNull { dist(it) - it.r })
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
        for (m in shown) {
            val at = Offset(left + m.x * w, top + m.y * w)
            val r = m.r * density
            if (at.x < -r || at.x > size.width + r || at.y < -r || at.y > size.height + r) continue
            val s = m.single
            val chosen = if (s != null) s.url == (selected as? Station)?.url else m.cc != null && m.cc == selected
            val fill = when { s == null && chosen -> c.red; m.noPlace -> c.brown; else -> if (c.dark) Color(0xFF4D7E93) else c.bar }
            if (s != null && chosen) { drawCircle(c.ink, r + 7 * density, at); drawCircle(Color.White, r + 4 * density, at) }
            drawCircle(Color.White, r + 2 * density, at)
            drawCircle(fill, r, at)
            if (s == null) {
                val t = measurer.measure(String.format(locale, "%,d", m.count), TextStyle(Color.White, 13.sp, FontWeight.Bold, fontFamily = Figtree), maxLines = 1)
                drawText(t, topLeft = Offset(at.x - t.size.width / 2, at.y - t.size.height / 2))
            }
        }
        val p = playing
        if (p != null) {
            val home: Country? = map?.byCode?.get(p.cc)
            val at = when {
                p.hasPlace -> Offset(Mercator.x(p.lon!!.toDouble()).toFloat(), Mercator.y(p.lat!!.toDouble()).toFloat())
                visible == null && home != null -> Offset(home.x, home.y) // im Player reicht das Land
                else -> null
            }?.let { Offset(left + it.x * w, top + it.y * w) }
            if (at != null) { drawCircle(Color.White, 15 * density, at); drawCircle(c.red, 12 * density, at) }
        }
    }
}

fun WorldMap.place(s: Station): Offset? =
    if (s.hasPlace) Offset(Mercator.x(s.lon!!.toDouble()).toFloat(), Mercator.y(s.lat!!.toDouble()).toFloat())
    else byCode[s.cc]?.let { Offset(it.x, it.y) }
