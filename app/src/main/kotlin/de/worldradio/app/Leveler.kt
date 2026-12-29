package de.worldradio.app

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Gleicht die Lautheit an. Gemessen wird gehörrichtig (K-Bewertung nach ITU-R BS.1770) in Blöcken
 * von 100 ms. Der Ton läuft vier Blöcke verzögert, deshalb steht die Regelung schon richtig,
 * bevor ein lauter Sprung zu hören ist. Leiser geht schnell, lauter langsam.
 */
class Leveler(rate: Int, private val channels: Int) {
    @Volatile var mode = 1

    val blockFrames = rate / 10
    private val blockSize = blockFrames * channels
    private val ring = Array(LOOKAHEAD + 1) { ShortArray(blockSize) }
    private var head = 0 // Block, der gerade gefüllt wird
    private var filled = 0 // fertige Blöcke, die noch auf die Ausgabe warten
    private var pos = 0
    private val energy = DoubleArray(30) // 3 Sekunden
    private var blocks = 0
    private var sum = 0.0
    private var gain = 0.0 // dB am Ende des letzten ausgegebenen Blocks
    private var linear = 1.0
    private var fresh = true

    private val shelf = shelf(rate)
    private val pass = highPass(rate)
    private val z = DoubleArray(channels * 4)

    /** Nimmt Töne an und ruft [out] für jeden fertigen Block auf. */
    fun feed(sample: Short, out: (ShortArray, Int) -> Unit) {
        val ch = pos % channels
        ring[head][pos] = sample
        sum += weigh(sample / 32768.0, ch).let { it * it }
        if (++pos == blockSize) {
            pos = 0
            energy[blocks++ % energy.size] = sum / blockFrames
            sum = 0.0
            head = (head + 1) % ring.size
            if (++filled == ring.size) emit(blockSize, out)
        }
    }

    /** Gibt am Ende des Tons den Rest aus. */
    fun drain(out: (ShortArray, Int) -> Unit) {
        while (filled > 0) emit(blockSize, out)
        if (pos > 0) {
            val block = ring[head]
            for (i in 0 until pos) block[i] = (block[i] * linear).toInt().coerceIn(-32768, 32767).toShort()
            out(block, pos)
            pos = 0
        }
    }

    private fun emit(size: Int, out: (ShortArray, Int) -> Unit) {
        val at = (head - filled + 2 * ring.size) % ring.size
        val block = ring[at]
        val want = target()
        gain = if (fresh) want else gain + (want - gain).coerceIn(-DOWN, if (mode == 2) UP_STRONG else UP)
        fresh = false
        var end = 10.0.pow(gain / 20)
        // Verstärken darf nicht übersteuern, auch nicht am Anfang des nächsten Blocks.
        val peak = max(peak(block), if (filled > 1) peak(ring[(at + 1) % ring.size]) else 0)
        if (end > 1 && peak * end > 32000) {
            end = max(1.0, 32000.0 / peak)
            gain = 20 * log10(end)
        }
        val start = linear
        for (i in 0 until size) {
            val g = start + (end - start) * (i / channels) / blockFrames
            block[i] = (block[i] * g).toInt().coerceIn(-32768, 32767).toShort()
        }
        linear = end
        filled--
        out(block, size)
    }

    private fun target(): Double {
        if (mode == 0) return 0.0
        val short = loudness(4)
        val long = loudness(30)
        if (short < SILENCE) return if (fresh) 0.0 else gain // Stille: so lassen
        val loud = max(short - 1.5, long) // kurze Spitzen zählen etwas weniger
        val diff = TARGET - loud
        return if (mode == 1) min(0.0, diff) else diff.coerceIn(-24.0, MAX_BOOST)
    }

    /** Lautheit der letzten [n] Blöcke in LUFS. */
    private fun loudness(n: Int): Double {
        val count = min(n, min(blocks, energy.size))
        if (count == 0) return -100.0
        var e = 0.0
        for (i in 1..count) e += energy[(blocks - i) % energy.size]
        return -0.691 + 10 * log10(e / count + 1e-10)
    }

    private fun peak(b: ShortArray): Int { var m = 0; for (s in b) m = max(m, abs(s.toInt())); return m }

    private fun weigh(x: Double, ch: Int): Double {
        val o = ch * 4
        val y = shelf[0] * x + z[o]
        z[o] = shelf[1] * x - shelf[3] * y + z[o + 1]
        z[o + 1] = shelf[2] * x - shelf[4] * y
        val w = pass[0] * y + z[o + 2]
        z[o + 2] = pass[1] * y - pass[3] * w + z[o + 3]
        z[o + 3] = pass[2] * y - pass[4] * w
        return w
    }

    companion object {
        const val LOOKAHEAD = 4
        const val TARGET = -16.0 // LUFS, üblich bei Musikdiensten
        private const val SILENCE = -50.0
        private const val MAX_BOOST = 12.0
        private const val DOWN = 5.0 // dB je 100 ms
        private const val UP = 0.15
        private const val UP_STRONG = 0.3

        // b0, b1, b2, a1, a2
        private fun shelf(rate: Int): DoubleArray {
            val a = 10.0.pow(4.0 / 40)
            val w = 2 * PI * 1681.97 / rate
            val alpha = sin(w) / 2 / 0.7072
            val c = cos(w); val r = 2 * sqrt(a) * alpha
            val a0 = (a + 1) - (a - 1) * c + r
            return doubleArrayOf(
                a * ((a + 1) + (a - 1) * c + r) / a0, -2 * a * ((a - 1) + (a + 1) * c) / a0,
                a * ((a + 1) + (a - 1) * c - r) / a0, 2 * ((a - 1) - (a + 1) * c) / a0, ((a + 1) - (a - 1) * c - r) / a0,
            )
        }

        private fun highPass(rate: Int): DoubleArray {
            val w = 2 * PI * 38.135 / rate
            val alpha = sin(w) / 2 / 0.5003
            val c = cos(w); val a0 = 1 + alpha
            return doubleArrayOf((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }
    }
}

/** Hängt den [Leveler] in die Tonausgabe von ExoPlayer ein. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LevelProcessor : BaseAudioProcessor() {
    @Volatile var mode = 1
        set(value) { field = value; leveler?.mode = value }
    @Volatile private var leveler: Leveler? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val l = leveler ?: return
        val blockBytes = l.blockFrames * inputAudioFormat.bytesPerFrame
        val room = (inputBuffer.remaining() / blockBytes + 1) * blockBytes
        val out = replaceOutputBuffer(room)
        while (inputBuffer.remaining() >= 2) l.feed(inputBuffer.short) { b, n -> for (i in 0 until n) out.putShort(b[i]) }
        out.flip()
    }

    override fun onQueueEndOfStream() {
        val l = leveler ?: return
        val out = replaceOutputBuffer((Leveler.LOOKAHEAD + 2) * l.blockFrames * inputAudioFormat.bytesPerFrame)
        l.drain { b, n -> for (i in 0 until n) out.putShort(b[i]) }
        out.flip()
    }

    override fun onFlush() {
        leveler = Leveler(inputAudioFormat.sampleRate, inputAudioFormat.channelCount).also { it.mode = mode }
    }

    override fun onReset() { leveler = null }
}
