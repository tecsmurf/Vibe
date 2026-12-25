package com.vibe.musicassistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vibe.musicassistant.domain.model.VoiceCommand
import com.vibe.musicassistant.domain.model.VoiceStatus
import com.vibe.musicassistant.service.VibeDiagnostics
import com.vibe.musicassistant.service.voice.VibeCommandParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs spoken phrases through the real parser and command executor against a real media
 * session on an Android device, the same path as the orb after speech recognition.
 */
@RunWith(AndroidJUnit4::class)
class VoiceCommandsOnDeviceTest {
    private lateinit var player: FakePlayer
    private val app get() = TestSetup.app

    private fun newPlayer(seek: Boolean = true, search: Boolean = true) {
        if (::player.isInitialized) player.release()
        player = FakePlayer(InstrumentationRegistry.getInstrumentation().targetContext, seek, search)
        Thread.sleep(300)
    }

    @Before fun setUp() {
        TestSetup.grantAll()
        VibeDiagnostics.clear()
        newPlayer()
    }

    @After fun tearDown() {
        println("---- Diagnostics ----\n" + VibeDiagnostics.asText())
        player.release()
    }

    /** What happens after the recogniser returns [heard]. */
    private fun say(vararg heard: String): VoiceStatus {
        val match = VibeCommandParser.parseBest(heard.toList())
        assertNotNull("\"${heard.first()}\" was not understood", match)
        return runBlocking(Dispatchers.Main) { app.commandExecutor.execute(match!!.command, match.query) }
    }

    @Test fun nextSong() {
        val status = say("next song")
        assertTrue("$status", status is VoiceStatus.Success)
        assertEquals("Track C", player.title)
    }

    @Test fun previousSongAfterPlayingAWhile() {
        player.setPositionNow(45_000)
        Thread.sleep(200)
        val status = say("previous song")
        assertTrue("$status ${player.events}", status is VoiceStatus.Success)
        assertEquals("Track A", player.title)
    }

    @Test fun previousSongAtTheStartOfATrack() {
        player.setPositionNow(500)
        Thread.sleep(200)
        val status = say("pichla gaana")
        assertTrue("$status ${player.events}", status is VoiceStatus.Success)
        assertEquals("Track A", player.title)
    }

    @Test fun previousSongWhenPlayerCannotSeek() {
        newPlayer(seek = false)
        player.setPositionNow(60_000)
        Thread.sleep(200)
        val status = say("play the previous song")
        assertTrue("$status ${player.events}", status is VoiceStatus.Success)
        assertEquals("Track A", player.title)
    }

    @Test fun previousSongWhenPlayerLastReportedLongAgo() {
        // Like Spotify: the last state update was at 0:01 and the song has played on since.
        newPlayer(seek = false)
        player.setPositionNow(1_000)
        Thread.sleep(6_000)
        val status = say("previous song")
        assertTrue("$status ${player.events}", status is VoiceStatus.Success)
        assertEquals("Track A", player.title)
    }

    @Test fun playSpecificSong() {
        val status = say("play Kesariya")
        assertTrue("$status ${player.events}", status is VoiceStatus.Success)
        assertEquals("kesariya", player.title)
    }

    @Test fun playSpecificSongInHinglish() {
        val status = say("tum hi ho gaana bajao")
        assertTrue("$status ${player.events}", status is VoiceStatus.Success)
        assertEquals("tum hi ho", player.title)
    }

    @Test fun pauseAndPlay() {
        assertTrue(say("pause") is VoiceStatus.Success)
        assertTrue(TestSetup.waitFor { !player.playing })
        assertTrue(say("music chalao") is VoiceStatus.Success)
        assertTrue(TestSetup.waitFor { player.playing })
    }

    @Test fun seekForward() {
        player.setPositionNow(10_000)
        Thread.sleep(200)
        assertTrue(say("skip ahead") is VoiceStatus.Success)
    }

    @Test fun playerWithoutSearchHandsTheSongToAnInstalledMusicApp() {
        newPlayer(search = false)
        val status = say("play Kesariya")
        // The emulator image ships YouTube Music, which accepts the request but isn't
        // signed in, so it can't confirm. With no music app at all this is an Error.
        assertTrue("$status", status is VoiceStatus.Unconfirmed || status is VoiceStatus.Error)
        assertTrue("fake player shouldn't be asked to search: ${player.events}", player.events.none { it.startsWith("search") })
    }

    @Test fun volume() {
        val status = runBlocking(Dispatchers.Main) { app.commandExecutor.execute(VoiceCommand.VOLUME_UP) }
        assertTrue("$status", status is VoiceStatus.Success)
    }
}
