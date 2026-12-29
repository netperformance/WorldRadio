package de.worldradio.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class LevelerTest {
    private val rate = 44100

    /** Sinuston, 1 kHz, mit [db] Spitzenpegel je Abschnitt; gibt die Pegel des Ergebnisses je 100 ms zurück. */
    private fun run(mode: Int, vararg parts: Pair<Int, Double>): Pair<List<Double>, List<Short>> {
        val l = Leveler(rate, 2).apply { this.mode = mode }
        val out = ArrayList<Short>()
        val sink: (ShortArray, Int) -> Unit = { b, n -> for (i in 0 until n) out += b[i] }
        var t = 0
        for ((seconds, db) in parts) repeat(seconds * rate) {
            val v = (sin(2 * PI * 1000 * t++ / rate) * 32767 * Math.pow(10.0, db / 20)).toInt().toShort()
            l.feed(v, sink); l.feed(v, sink)
        }
        l.drain(sink)
        assertEquals("kein Ton geht verloren", parts.sumOf { it.first } * rate * 2, out.size)
        return out.chunked(l.blockFrames * 2).map { b -> 20 * log10(sqrt(b.sumOf { (it / 32768.0) * (it / 32768.0) } / b.size) + 1e-9) } to out
    }

    @Test fun aus_laesst_den_ton_unveraendert() {
        val (_, out) = run(0, 2 to -6.0)
        out.forEachIndexed { i, s -> assertEquals((sin(2 * PI * 1000 * (i / 2) / rate) * 32767 * Math.pow(10.0, -6.0 / 20)).toInt().toShort(), s) }
    }

    @Test fun laute_werbung_wird_abgefangen_bevor_man_sie_hoert() {
        val (level, _) = run(1, 10 to -20.0, 5 to -2.0)
        val calm = level[80]
        val loudest = level.drop(100).max()
        assertTrue("ruhig $calm, Werbung höchstens $loudest", loudest - calm < 9) // ohne Regelung wären es 18 dB
        assertTrue("eingeregelt ${level[140]}", level[140] - calm < 7)
    }

    @Test fun nicht_zu_laut_laesst_leises_leise() {
        val (level, _) = run(1, 6 to -30.0)
        assertEquals(-33.0, level[50], 0.3)
    }

    @Test fun alles_gleich_laut_hebt_leises_an() {
        val (level, _) = run(2, 12 to -25.0, 12 to -8.0)
        assertTrue("leise ${level[110]}, laut ${level[230]}", kotlin.math.abs(level[110] - level[230]) < 1.5)
    }
}
