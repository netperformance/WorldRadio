package de.worldradio.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.ceil

/** Ein ausgefallener Sender und was es stattdessen gibt. [queue] ist die Liste, aus der [options] stammt, null: nur ähnliche Sender. */
data class Failure(val station: Station, val options: List<Station>, val queue: List<Station>?)

data class Now(
    val station: Station? = null,
    /** Der Nutzer will hören, auch wenn gerade noch verbunden wird. */
    val on: Boolean = false,
    val sounding: Boolean = false,
    val waiting: Boolean = false, // kein Internet
    val song: String = "",
    val queue: List<Station> = emptyList(),
    val timerEnd: Long = 0, // SystemClock.elapsedRealtime, 0: aus
    val minutesLeft: Int = 0,
    val failure: Failure? = null,
    val hidden: Set<String> = emptySet(),
) {
    /** Alle Sender der Reihe nach dem laufenden, am Ende geht es vorne weiter. */
    fun following(): List<Station> {
        val i = queue.indexOfFirst { it.url == station?.url }
        return (queue.drop(i + 1) + queue.take(maxOf(i, 0))).filter { it.url !in hidden }
    }

    /** Der nächste oder vorherige Sender. Ausgeblendete werden übersprungen, bleiben aber in der Reihe, falls sie zurückgeholt werden. */
    fun neighbour(step: Int): Station? {
        val open = queue.filter { it.url !in hidden || it.url == station?.url }
        val i = open.indexOfFirst { it.url == station?.url }
        if (i < 0) return open.firstOrNull()
        return if (open.size < 2) null else open[Math.floorMod(i + step, open.size)]
    }
}

/**
 * Spielt die Sender. Zwei Abspieler: einer ist zu hören, der andere lädt den nächsten Sender vor.
 * Alles läuft auf dem Hauptthread.
 */
@OptIn(UnstableApi::class)
class Radio(
    private val context: Context,
    private val store: Store,
    private val visible: StateFlow<Visible>,
    private val scope: CoroutineScope,
) {
    private inner class Deck : Player.Listener {
        val level = LevelProcessor()
        var station: Station? = null
        var broken = false
        var title = "" // letzter Titel, auch wenn noch ein anderer Sender zu hören ist
        val player: ExoPlayer = ExoPlayer.Builder(context, renderers(level), DefaultMediaSourceFactory(source()))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 20_000, 1_500, 3_000).build())
            .build().also { it.addListener(this) }

        override fun onPlayerError(error: PlaybackException) {
            broken = true
            if (this === main) troubled(error)
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (this !== main) return
            if (state == Player.STATE_ENDED) troubled(null) else watch(state)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) { if (this === main) sounding(isPlaying) }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Kopfhörer gezogen oder andere App spielt
            if (this === main && !playWhenReady && now.value.on && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) pause()
        }

        override fun onMetadata(metadata: Metadata) {
            for (i in 0 until metadata.length()) (metadata[i] as? IcyInfo)?.title?.let { title = it; if (this === main) song(it) }
        }
    }

    private val state = MutableStateFlow(Now())
    val now: StateFlow<Now> = state
    private var main = Deck()
    private var spare: Deck? = null
    val player: Player get() = main.player
    /** Der Dienst hängt hier seine Sitzung um, wenn die Abspieler tauschen. */
    var onSwap: (() -> Unit)? = null

    private var starting: Job? = null
    private var retry: Job? = null
    private var watchdog: Job? = null
    private var preload: Job? = null
    private var steady: Job? = null
    private var timer: Job? = null
    private var attempts = 0
    private val failed = HashSet<String>() // seit der letzten Wahl des Nutzers ausgefallen
    private var asHls = false
    private var wasHeard = false
    private var pausedAt = 0L

    private val net = context.getSystemService(ConnectivityManager::class.java)
    private val online get() = net.activeNetwork != null

    init {
        net.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch { if (state.value.waiting && state.value.on) { attempts = 0; reconnect() } }
            }
        })
        scope.launch {
            store.saved.collect { d ->
                val hidden = d.hidden.mapTo(HashSet()) { it.url }
                if (hidden != state.value.hidden) {
                    state.update { it.copy(hidden = hidden) }
                    if (state.value.sounding) preloadNext() // der vorgeladene Sender kann gerade ausgeblendet worden sein
                }
                main.level.mode = d.even
                spare?.level?.mode = d.even
            }
        }
    }

    // ---- Bedienung

    fun play(station: Station, queue: List<Station>) {
        failed.clear()
        start(station, queue)
    }

    fun toggle() = if (state.value.on) pause() else resume()

    fun pause() {
        state.update { it.copy(on = false, waiting = false) }
        listOf(starting, retry, watchdog, preload).forEach { it?.cancel() }
        main.player.pause()
        spare?.player?.stop()
        spare?.station = null
        pausedAt = SystemClock.elapsedRealtime()
    }

    fun resume() {
        val s = state.value.station ?: return
        if (state.value.on) return
        state.update { it.copy(on = true, failure = null) }
        // Radio läuft weiter, während Pause ist. Nach kurzer Zeit deshalb neu verbinden statt Altes zu spielen.
        val stale = SystemClock.elapsedRealtime() - pausedAt > 8_000 || main.player.playbackState != Player.STATE_READY
        if (stale) { attempts = 0; load(main, s, true) } else main.player.play()
        applyVolume()
    }

    fun next() = step(1)
    fun previous() = step(-1)

    private fun step(by: Int) {
        val n = state.value
        n.neighbour(by)?.let { play(it, n.queue) }
    }

    fun hide(s: Station) {
        state.update { it.copy(hidden = it.hidden + s.url) }
        if (state.value.station?.url == s.url) {
            val n = state.value.neighbour(1)
            if (n != null && state.value.on) next()
            else {
                // In der Pause beginnt durch das Ausblenden nichts zu spielen, der nächste Sender steht nur bereit.
                pause(); main.player.stop()
                state.update { it.copy(station = n, song = "", sounding = false, failure = null) }
            }
        }
        store.hide(s)
    }

    fun retryFailed() { state.value.failure?.let { play(it.station, state.value.queue) } }
    fun report() { state.value.station?.let { s -> state.update { it.copy(failure = failure(s, s)) } } }
    fun dismissFailure() = state.update { it.copy(failure = null) }

    // ---- Starten und Vorladen

    private fun start(s: Station, queue: List<Station>) {
        listOf(starting, retry, watchdog, preload, steady).forEach { it?.cancel() }
        attempts = 0; asHls = false; wasHeard = false
        state.update { it.copy(station = s, on = true, sounding = false, waiting = false, song = "", failure = null,
            queue = if (queue.any { q -> q.url == s.url }) queue else listOf(s) + queue) }
        val ready = spare?.takeIf { it.station?.url == s.url && !it.broken && it.player.playbackState != Player.STATE_IDLE }
        if (ready != null) {
            val old = main
            old.player.stop()
            old.station = null
            main = ready
            spare = old
            applyVolume()
            onSwap?.invoke()
            describe()
            // Beim Vorladen kam der Titel schon an, der Sender schickt ihn erst beim nächsten Lied wieder.
            if (ready.title.isNotEmpty()) song(ready.title)
            ready.player.play()
            watch(ready.player.playbackState)
        } else {
            load(main, s, true)
            applyVolume()
        }
        store.heard(s)
    }

    private fun load(deck: Deck, s: Station, play: Boolean) {
        deck.station = s
        deck.broken = false
        deck.title = ""
        deck.level.mode = store.now.even
        val job = scope.launch {
            val address = if (isPlaylistFile(s.url)) withContext(Dispatchers.IO) { runCatching { readPlaylist(s.url) }.getOrNull() } ?: s.url else s.url
            if (deck.station?.url != s.url) return@launch
            deck.player.setMediaItem(item(s, address, deck === main))
            deck.player.playWhenReady = play && state.value.on
            deck.player.prepare()
        }
        if (deck === main) { starting?.cancel(); starting = job }
    }

    private fun item(s: Station, address: String, current: Boolean) = MediaItem.Builder()
        .setMediaId(s.url).setUri(address.toUri())
        .apply { if (s.codec == "HLS" || ".m3u8" in address || (current && asHls)) setMimeType(MimeTypes.APPLICATION_M3U8) }
        .setMediaMetadata(meta(s)).build()

    private fun meta(s: Station): MediaMetadata {
        val n = state.value
        val current = n.station?.url == s.url
        val line = listOfNotNull(
            n.song.takeIf { current && it.isNotEmpty() } ?: s.genres.firstOrNull()?.replaceFirstChar { it.uppercase() },
            context.app.text(R.string.timer_line, n.minutesLeft).takeIf { n.timerEnd > 0 },
        ).joinToString(" · ")
        return MediaMetadata.Builder().setTitle(s.name).setArtist(line).setStation(s.name)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION).setIsPlayable(true).setIsBrowsable(false).build()
    }

    /** Neue zweite Zeile für den Sperrbildschirm, ohne den Ton zu unterbrechen. */
    private fun describe() {
        val s = main.station ?: return
        val old = main.player.currentMediaItem ?: return
        val fresh = meta(s)
        if (old.mediaMetadata != fresh) main.player.replaceMediaItem(0, old.buildUpon().setMediaMetadata(fresh).build())
    }

    private fun song(title: String) {
        val clean = title.trim().trim('-').trim()
        if (clean == state.value.song || clean == state.value.station?.name) return
        state.update { it.copy(song = clean) }
        describe()
    }

    private fun sounding(yes: Boolean) {
        state.update { it.copy(sounding = yes, waiting = if (yes) false else it.waiting) }
        steady?.cancel()
        if (!yes) return
        wasHeard = true
        steady = scope.launch {
            delay(3_000)
            preloadNext()
            delay(12_000)
            attempts = 0
            failed.clear()
        }
    }

    private fun preloadNext() {
        val d = store.now
        if (!d.preload || (!d.preloadMobile && net.isActiveNetworkMetered)) return
        val target = state.value.neighbour(1) ?: return
        val deck = spare ?: Deck().also { spare = it }
        if (deck.station?.url == target.url && !deck.broken) return
        preload?.cancel()
        preload = scope.launch { load(deck, target, false) }
    }

    // ---- Störungen

    /** Hängt der Sender beim Laden fest, gilt das nach einer Weile auch als Störung. */
    private fun watch(playbackState: Int) {
        watchdog?.cancel()
        if (playbackState == Player.STATE_BUFFERING && state.value.on) {
            watchdog = scope.launch { delay(if (wasHeard) 25_000 else 15_000); troubled(null) }
        }
    }

    private fun troubled(error: PlaybackException?) {
        if (!state.value.on) return // in der Pause abgerissen: beim Fortsetzen wird neu verbunden
        watchdog?.cancel()
        if (!online) { state.update { it.copy(waiting = true, sounding = false) }; return }
        attempts++
        val unreadable = error?.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            error?.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
        if (unreadable && !asHls && !wasHeard) { asHls = true; reconnect(); return }
        if (attempts > if (wasHeard) 5 else 1) { giveUp(); return }
        retry?.cancel()
        retry = scope.launch { delay(attempts * 1_000L); reconnect() }
    }

    private fun reconnect() {
        state.value.station?.let { load(main, it, true) }
    }

    private fun giveUp() {
        val s = state.value.station ?: return
        failed += s.url
        val f = failure(state.value.failure?.station ?: s, s)
        if (store.now.goOn && failed.size <= MAX_SWITCHES && f.queue != null) {
            start(f.options.first(), f.queue)
        } else {
            pause()
            main.player.stop()
        }
        state.update { it.copy(failure = f) }
    }

    /**
     * Nach [last] geht es mit der Liste weiter, aus der er gewählt wurde. Ist dort nichts mehr übrig, mit seinem Land.
     * Ähnliche Sender aus aller Welt werden nur angeboten und nie von selbst gestartet.
     */
    private fun failure(shown: Station, last: Station): Failure {
        val n = state.value
        val country = if (last.cc.isEmpty()) emptyList() else visible.value.byCountry[last.cc].orEmpty()
        for (queue in listOf(n.queue, country)) {
            val next = n.copy(station = last, queue = queue).following().filter { it.url !in failed && it.url != last.url }.take(20)
            if (next.isNotEmpty()) return Failure(shown, next, queue)
        }
        return Failure(shown, similar(last, visible.value, 6), null)
    }

    // ---- Einschlaftimer

    fun setTimer(minutes: Int) {
        timer?.cancel()
        if (minutes <= 0) {
            state.update { it.copy(timerEnd = 0, minutesLeft = 0) }
            applyVolume(); describe()
            return
        }
        val end = SystemClock.elapsedRealtime() + minutes * 60_000L
        state.update { it.copy(timerEnd = end, minutesLeft = minutes) }
        describe()
        timer = scope.launch {
            while (true) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) break
                val m = ceil(left / 60_000.0).toInt()
                if (m != state.value.minutesLeft) { state.update { it.copy(minutesLeft = m) }; describe() }
                applyVolume()
                delay(if (left <= FADE) 250 else minOf(left - FADE + 1, 5_000))
            }
            pause()
            state.update { it.copy(timerEnd = 0, minutesLeft = 0) }
            applyVolume(); describe()
        }
    }

    /** Auf dem Sperrbildschirm gibt es keine Auswahl, dort schaltet jeder Tipp eine Stufe weiter. */
    fun cycleTimer() = setTimer(TIMES.firstOrNull { it > state.value.minutesLeft } ?: 0)

    private fun applyVolume() {
        val end = state.value.timerEnd
        val left = end - SystemClock.elapsedRealtime()
        main.player.volume = if (end == 0L || !store.now.fade || left >= FADE) 1f else (left / FADE.toFloat()).coerceIn(0f, 1f).let { it * it }
    }

    // ---- Technik

    private fun source() = DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true).setUserAgent("WorldRadio/${BuildConfig.VERSION_NAME}")
        .setConnectTimeoutMs(10_000).setReadTimeoutMs(15_000))

    private fun renderers(level: LevelProcessor) = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(level)).build()
    }

    companion object {
        val TIMES = listOf(15, 30, 45, 60, 90, 120)
        private const val FADE = 60_000L
        private const val MAX_SWITCHES = 10

        fun isPlaylistFile(url: String): Boolean {
            val path = url.substringBefore('?').lowercase()
            return listOf(".pls", ".m3u", ".xspf", ".asx").any { path.endsWith(it) }
        }

        /** Erste Senderadresse aus einer PLS-, M3U-, XSPF- oder ASX-Datei. */
        fun firstAddress(text: String): String? =
            Regex("""https?://[^\s"'<>]+""").findAll(text).map { it.value }.firstOrNull { "xspf.org" !in it }?.replace("&amp;", "&")

        private fun readPlaylist(url: String): String? {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8_000; c.readTimeout = 8_000
            return try {
                // Manche Adressen heißen .m3u und liefern trotzdem gleich Ton
                val type = c.contentType.orEmpty()
                if (type.startsWith("audio/mpeg") && "url" !in type || type.startsWith("audio/aac")) return null
                val buffer = ByteArray(32 * 1024)
                var n = 0
                c.inputStream.use { i -> while (n < buffer.size) { val r = i.read(buffer, n, buffer.size - n); if (r < 0) break; n += r } }
                firstAddress(String(buffer, 0, n))
            } finally { c.disconnect() }
        }
    }
}
