package de.worldradio.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Hält das Radio im Hintergrund am Laufen und zeigt es auf dem Sperrbildschirm. */
@OptIn(UnstableApi::class)
class RadioService : MediaSessionService() {
    private var session: MediaSession? = null
    private var watching: Job? = null

    /** Leitet die Tasten an [Radio] weiter, denn nur dort ist bekannt, welcher Sender der nächste ist. */
    private class Remote(player: Player, private val radio: Radio) : ForwardingSimpleBasePlayer(player) {
        private val handler = Handler(Looper.getMainLooper())

        override fun getState(): State {
            val s = super.getState()
            val commands = s.availableCommands.buildUpon()
                .addAll(COMMAND_PLAY_PAUSE, COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .removeAll(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD, COMMAND_SEEK_TO_MEDIA_ITEM,
                    COMMAND_SET_MEDIA_ITEM, COMMAND_CHANGE_MEDIA_ITEMS, COMMAND_SET_SPEED_AND_PITCH, COMMAND_SET_SHUFFLE_MODE, COMMAND_SET_REPEAT_MODE)
                .build()
            return s.buildUpon().setAvailableCommands(commands).build()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            // Erst nach diesem Aufruf wechseln, weil dabei der Abspieler der Sitzung getauscht wird.
            when (seekCommand) {
                COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> handler.post { radio.next() }
                COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> handler.post { radio.previous() }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (playWhenReady) radio.resume() else radio.pause()
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> { radio.pause(); return Futures.immediateVoidFuture() }
        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture() // die Abspieler gehören Radio
    }

    override fun onCreate() {
        super.onCreate()
        val radio = app.radio
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_radio) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val s = MediaSession.Builder(this, Remote(radio.player, radio)).setSessionActivity(open)
            .setCallback(Buttons()).setMediaButtonPreferences(buttons(false, false)).build()
        session = s
        addSession(s)
        radio.onSwap = { s.player = Remote(radio.player, radio) }
        watching = app.scope.launch {
            combine(radio.now, app.store.saved) { n, d ->
                Triple(d.favorites.stations.any { it.url == n.station?.url }, n.timerEnd > 0, d.language)
            }.distinctUntilChanged().collect { (liked, timer, _) -> s.setMediaButtonPreferences(buttons(liked, timer)) }
        }
    }

    private fun buttons(liked: Boolean, timer: Boolean) = listOf(
        CommandButton.Builder(CommandButton.ICON_UNDEFINED).setSessionCommand(LIKE)
            .setCustomIconResId(if (liked) R.drawable.ic_zeichen_voll else R.drawable.ic_zeichen)
            .setDisplayName(app.text(if (liked) R.string.unlike else R.string.like)).build(),
        CommandButton.Builder(CommandButton.ICON_UNDEFINED).setSessionCommand(TIMER)
            .setCustomIconResId(if (timer) R.drawable.ic_timer_an else R.drawable.ic_timer_aus)
            .setDisplayName(app.text(R.string.timer)).build(),
    )

    private inner class Buttons : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE).add(TIMER).build()).build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            when (command.customAction) {
                LIKE.customAction -> app.radio.now.value.station?.let { app.store.toggle(Saved.FAVORITES, it) }
                TIMER.customAction -> app.radio.cycleTimer()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!app.radio.now.value.on) stopSelf()
    }

    override fun onDestroy() {
        watching?.cancel()
        app.radio.onSwap = null
        app.radio.pause()
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private val LIKE = SessionCommand("de.worldradio.LIKE", Bundle.EMPTY)
        private val TIMER = SessionCommand("de.worldradio.TIMER", Bundle.EMPTY)
    }
}
