package com.vibe.musicassistant

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A stand-in music player with a real Android media session, behaving like Spotify and
 * YouTube Music: "previous" restarts the song once it has played for 3 s.
 */
class FakePlayer(
    context: Context,
    private val supportsSeek: Boolean = true,
    private val supportsSearch: Boolean = true,
) {
    private val thread = HandlerThread("fake-player").apply { start() }
    private val handler = Handler(thread.looper)
    private val session = MediaSession(context, "FakePlayer")
    val tracks = CopyOnWriteArrayList(listOf("Track A", "Track B", "Track C"))
    val events = CopyOnWriteArrayList<String>()

    @Volatile var index = 1
        private set
    @Volatile var playing = true
        private set
    @Volatile private var position = 30_000L
    @Volatile private var positionAt = SystemClock.elapsedRealtime()

    val title: String get() = tracks[index]

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = update("play") { playing = true }
            override fun onPause() = update("pause") { playing = false }
            override fun onSkipToNext() = update("next") {
                index = (index + 1).coerceAtMost(tracks.lastIndex)
                setPosition(0)
            }
            override fun onSkipToPrevious() = update("previous") {
                if (currentPosition() > 3_000) setPosition(0)
                else {
                    index = (index - 1).coerceAtLeast(0)
                    setPosition(0)
                }
            }
            override fun onSeekTo(pos: Long) = update("seek:$pos") { setPosition(pos) }
            override fun onPlayFromSearch(query: String?, extras: Bundle?) = update("search:$query") {
                tracks.add(query ?: "?")
                index = tracks.lastIndex
                setPosition(0)
                playing = true
            }
        }, handler)
        session.isActive = true
        publish()
    }

    /** Pretend the current song has been playing for [ms]. */
    fun setPositionNow(ms: Long) = handler.post {
        setPosition(ms)
        publish()
    }

    private fun setPosition(ms: Long) {
        position = ms
        positionAt = SystemClock.elapsedRealtime()
    }

    private fun currentPosition(): Long =
        if (playing) position + (SystemClock.elapsedRealtime() - positionAt) else position

    private fun update(event: String, change: () -> Unit) {
        events += event
        change()
        publish()
    }

    private fun publish() {
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (supportsSeek) actions = actions or PlaybackState.ACTION_SEEK_TO
        if (supportsSearch) actions = actions or PlaybackState.ACTION_PLAY_FROM_SEARCH
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Fake Artist")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    currentPosition(),
                    if (playing) 1f else 0f,
                    SystemClock.elapsedRealtime(),
                )
                .build(),
        )
    }

    fun release() {
        session.isActive = false
        session.release()
        thread.quitSafely()
    }
}
