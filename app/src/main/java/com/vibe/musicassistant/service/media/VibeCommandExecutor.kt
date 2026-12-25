package com.vibe.musicassistant.service.media

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.MediaStore
import android.view.KeyEvent
import com.vibe.musicassistant.domain.model.MediaInfo
import com.vibe.musicassistant.domain.model.VoiceCommand
import com.vibe.musicassistant.domain.model.VoiceStatus
import com.vibe.musicassistant.service.VibeDiagnostics
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Executes a [VoiceCommand] on the current player and checks the player's own state
 * afterwards. Returns [VoiceStatus.Success] only when the change is observed.
 */
class VibeCommandExecutor(
    context: Context,
    private val media: VibeMediaRepository,
    private val volume: VibeVolumeController,
) {
    private val appContext = context.applicationContext

    suspend fun execute(command: VoiceCommand, query: String? = null): VoiceStatus {
        VibeDiagnostics.log("cmd", "Run ${command.name}${query?.let { " query=\"$it\"" } ?: ""}")
        val result = run(command, query)
        VibeDiagnostics.log("cmd", "Result: $result")
        return result
    }

    private suspend fun run(command: VoiceCommand, query: String?): VoiceStatus = when (command) {
        VoiceCommand.VOLUME_UP, VoiceCommand.VOLUME_DOWN -> adjustVolume(command == VoiceCommand.VOLUME_UP)
        VoiceCommand.PLAY_SEARCH ->
            if (query.isNullOrBlank()) controlPlayer(VoiceCommand.PLAY) else playSearch(query.take(MAX_QUERY))
        else -> controlPlayer(command)
    }

    /** Play/pause toggle for the quick-control panel. */
    suspend fun togglePlayPause(): VoiceStatus {
        val playing = media.current.value?.isPlaying == true
        return controlPlayer(if (playing) VoiceCommand.PAUSE else VoiceCommand.PLAY)
    }

    private fun adjustVolume(up: Boolean): VoiceStatus {
        val r = volume.adjust(up)
        return when {
            r.atLimit -> VoiceStatus.Success(if (up) "Volume is already at max" else "Volume is already at minimum")
            r.changed -> VoiceStatus.Success("Volume ${r.percent}%")
            else -> VoiceStatus.Error("Volume didn't change. Do Not Disturb or the device may be blocking it.")
        }
    }

    private suspend fun controlPlayer(command: VoiceCommand): VoiceStatus {
        media.refresh()
        val controller = media.activeController()
        val before = media.current.value
        if (controller == null || before == null) {
            return if (!media.hasAccess.value) {
                VoiceStatus.Error("Turn on notification access for VIBE so it can control music.")
            } else {
                VoiceStatus.Error("No music player found. Start a song in your music app first.")
            }
        }
        val app = before.appName
        VibeDiagnostics.log(
            "player",
            "${controller.packageName} state=${VibeDiagnostics.describeState(controller.playbackState?.state)} " +
                "actions=${VibeDiagnostics.describeActions(controller.playbackState?.actions ?: 0L)} track=\"${before.title}\"",
        )

        return when (command) {
            VoiceCommand.NEXT_TRACK -> {
                send(controller, PlaybackState.ACTION_SKIP_TO_NEXT, KeyEvent.KEYCODE_MEDIA_NEXT) { it.skipToNext() }
                val changed = awaitChange { it.trackKey != before.trackKey }
                if (changed != null) VoiceStatus.Success(listOfNotNull("Next track", changed.title).joinToString(" · "))
                else VoiceStatus.Unconfirmed("Sent \"Next track\" to $app, but it didn't confirm")
            }

            VoiceCommand.PREVIOUS_TRACK -> previousTrack(controller, before)

            VoiceCommand.PLAY -> {
                if (before.isPlaying) return VoiceStatus.Success("Already playing on $app")
                send(controller, PlaybackState.ACTION_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY) { it.play() }
                if (awaitChange { it.isPlaying } != null) VoiceStatus.Success("Playing on $app")
                else VoiceStatus.Unconfirmed("Asked $app to play, but it didn't start")
            }

            VoiceCommand.PAUSE -> {
                if (!before.isPlaying) return VoiceStatus.Success("Already paused")
                send(controller, PlaybackState.ACTION_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE) { it.pause() }
                if (awaitChange { !it.isPlaying } != null) VoiceStatus.Success("Paused $app")
                else VoiceStatus.Unconfirmed("Asked $app to pause, but it didn't confirm")
            }

            VoiceCommand.SEEK_FORWARD, VoiceCommand.SEEK_BACKWARD -> seek(controller, before, command)

            VoiceCommand.VOLUME_UP, VoiceCommand.VOLUME_DOWN, VoiceCommand.PLAY_SEARCH -> error("handled above")
        }
    }

    private suspend fun seek(controller: MediaController, before: MediaInfo, command: VoiceCommand): VoiceStatus {
        val state = controller.playbackState
        if (state == null || (state.actions and PlaybackState.ACTION_SEEK_TO) == 0L) {
            return VoiceStatus.Error("${before.appName} doesn't allow seeking from other apps")
        }
        val now = VibeMediaRepository.currentPosition(state)
        val delta = if (command == VoiceCommand.SEEK_FORWARD) SEEK_MS else -SEEK_MS
        var target = (now + delta).coerceAtLeast(0L)
        if (before.durationMs > 0) target = target.coerceAtMost(before.durationMs - 1_000)
        controller.transportControls.seekTo(target)
        val moved = awaitChange(fresh = true) { kotlin.math.abs(it.positionMs - target) < 4_000 }
        return if (moved != null) VoiceStatus.Success(command.label)
        else VoiceStatus.Unconfirmed("Asked ${before.appName} to seek, but it didn't confirm")
    }

    /**
     * Most players (Spotify, YouTube Music) restart the current song on "previous" once it
     * has played for a few seconds. So VIBE first rewinds to 0:00 and then presses previous,
     * which reliably lands on the earlier track. If the player still only restarted the
     * song, it presses once more.
     */
    private suspend fun previousTrack(controller: MediaController, before: MediaInfo): VoiceStatus {
        val app = before.appName
        val state = controller.playbackState
        val position = state?.let(VibeMediaRepository::currentPosition) ?: 0L
        val canSeek = ((state?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO) != 0L
        val previous: (MediaController.TransportControls) -> Unit = { it.skipToPrevious() }
        fun pressPrevious() =
            send(controller, PlaybackState.ACTION_SKIP_TO_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PREVIOUS, previous)
        suspend fun rewind() {
            controller.transportControls.seekTo(0)
            awaitChange(REWIND_WAIT_MS, fresh = true) { it.positionMs < RESTART_THRESHOLD_MS }
        }

        val rewound = position > RESTART_THRESHOLD_MS && canSeek
        if (rewound) {
            VibeDiagnostics.log("player", "Previous: rewinding from ${position / 1000}s first")
            rewind()
        }
        pressPrevious()
        // Either the track changes, or (if the player only restarted the song) the position
        // jumps back to the start. React to a restart quickly: waiting longer would let the
        // song play past the player's own "restart" threshold again.
        val watchRestart = !rewound && position > RESTART_THRESHOLD_MS
        val first = awaitChange(fresh = true) {
            it.trackKey != before.trackKey || (watchRestart && it.positionMs < RESTART_THRESHOLD_MS)
        }
        var changed = first?.takeIf { it.trackKey != before.trackKey }
            ?: first?.let { awaitChange(SETTLE_MS) { it.trackKey != before.trackKey } }
        if (changed == null) {
            VibeDiagnostics.log("player", "Previous: still the same song, pressing again")
            if (canSeek) rewind()
            pressPrevious()
            changed = awaitChange { it.trackKey != before.trackKey }
        }
        return if (changed != null) VoiceStatus.Success(listOfNotNull("Previous track", changed.title).joinToString(" · "))
        else VoiceStatus.Unconfirmed("$app didn't go back. This may be the first song in the queue.")
    }

    /**
     * Plays a specific song. Prefers Android's standard "play from search" request (what
     * Google Assistant uses), sent only to the current player or an installed music app:
     * Spotify and YouTube Music open and play the top result. Falls back to the media
     * session's play-from-search for players that only support that.
     */
    private suspend fun playSearch(query: String): VoiceStatus {
        media.refresh()
        val controller = media.activeController()
        val before = media.current.value
        val actions = controller?.playbackState?.actions ?: 0L
        val sessionSearch = controller != null && (actions and PlaybackState.ACTION_PLAY_FROM_SEARCH) != 0L
        VibeDiagnostics.log(
            "search",
            "player=${controller?.packageName ?: "none"} actions=${VibeDiagnostics.describeActions(actions)}",
        )

        val route = choosePlaySearchRoute(
            currentPlayer = controller?.packageName,
            sessionSupportsSearch = sessionSearch,
            installedPlayers = PREFERRED_PLAYERS,
            canHandleIntent = { pkg -> searchIntent(pkg, query).resolveActivity(appContext.packageManager) != null },
        )
        VibeDiagnostics.log("search", "Route: $route")
        when (route) {
            is PlaySearchRoute.Intent -> {
                val appName = media.appLabel(route.packageName)
                try {
                    appContext.startActivity(searchIntent(route.packageName, query))
                } catch (e: Exception) {
                    VibeDiagnostics.log("search", "Intent failed: ${e.javaClass.simpleName} ${e.message}")
                    if (!sessionSearch) return VoiceStatus.Error("Couldn't open $appName to play \"$query\"")
                    controller!!.transportControls.playFromSearch(query, Bundle())
                }
                val started = awaitChange(SEARCH_WAIT_MS) { it.isPlaying && it.trackKey != before?.trackKey }
                return if (started != null) VoiceStatus.Success("Playing ${started.title ?: query}")
                else VoiceStatus.Unconfirmed("Opened $appName for \"$query\"")
            }
            PlaySearchRoute.Session -> {
                controller!!.transportControls.playFromSearch(query, Bundle())
                val started = awaitChange(SEARCH_WAIT_MS) { it.isPlaying && it.trackKey != before?.trackKey }
                return if (started != null) VoiceStatus.Success("Playing ${started.title ?: query}")
                else VoiceStatus.Unconfirmed("Asked ${before?.appName ?: "the player"} to play \"$query\", but it didn't start")
            }
            PlaySearchRoute.None -> return VoiceStatus.Error(
                "Your music app can't play a song by name. Spotify and YouTube Music can.",
            )
        }
    }

    private fun searchIntent(packageName: String, query: String): Intent =
        Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(packageName)
            .putExtra(SearchManager.QUERY, query)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Uses the session's transport control when it advertises [action]; otherwise falls back
     * to a media-button key event, which many players still honour.
     */
    private fun send(
        controller: MediaController,
        action: Long,
        keyCode: Int,
        transport: (MediaController.TransportControls) -> Unit,
    ) {
        val actions = controller.playbackState?.actions ?: 0L
        if ((actions and action) != 0L) {
            VibeDiagnostics.log("player", "Sent via transport control")
            transport(controller.transportControls)
        } else {
            VibeDiagnostics.log("player", "Action not advertised; sent media key $keyCode")
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    /**
     * Waits for the player to report a state matching [predicate]. With [fresh], the
     * snapshot already held is skipped: its position may be minutes old. Commands run on
     * the main thread, so no update can slip in between sending and subscribing here.
     */
    private suspend fun awaitChange(
        timeoutMs: Long = VERIFY_TIMEOUT_MS,
        fresh: Boolean = false,
        predicate: (MediaInfo) -> Boolean,
    ): MediaInfo? =
        withTimeoutOrNull(timeoutMs) {
            media.current.drop(if (fresh) 1 else 0).filterNotNull().first(predicate)
        }

    companion object {
        private const val VERIFY_TIMEOUT_MS = 3_000L
        private const val SEEK_MS = 15_000L
        private const val RESTART_THRESHOLD_MS = 2_500L
        private const val REWIND_WAIT_MS = 1_500L
        private const val SETTLE_MS = 700L
        private const val SEARCH_WAIT_MS = 8_000L
        private const val MAX_QUERY = 120
        private val PREFERRED_PLAYERS = listOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.jio.media.jiobeats",
            "com.bsbportal.music",
            "com.gaana",
            "com.amazon.mp3",
        )
    }
}
