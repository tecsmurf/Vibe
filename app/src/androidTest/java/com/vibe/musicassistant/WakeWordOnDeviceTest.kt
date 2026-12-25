package com.vibe.musicassistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vibe.musicassistant.service.voice.VibeWakeWordEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Downloads the real "Hey VIBE" model the way the app does (HTTPS, checksum, unzip), loads
 * it with the native Vosk library, and feeds it synthesised speech.
 * Audio files: wake/yes-*.wav should trigger, wake/no-*.wav should not (made in CI).
 */
@RunWith(AndroidJUnit4::class)
class WakeWordOnDeviceTest {

    @Test fun modelDownloadsLoadsAndSpotsTheWakePhrase() {
        val app = TestSetup.app
        assertTrue("model download failed: ${app.wakeModel.state.value}", runBlocking { app.wakeModel.download() })
        assertTrue("engine failed to load the model", VibeWakeWordEngine(app.wakeModel.modelPath).load())

        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val files = assets.list("wake").orEmpty().filter { it.endsWith(".wav") }
        assumeTrue("no test audio", files.isNotEmpty())

        val model = Model(app.wakeModel.modelPath)
        val results = files.associateWith { name ->
            val pcm = assets.open("wake/$name").use { it.readBytes() }.let { it.copyOfRange(44, it.size) }
            Recognizer(model, VibeWakeWordEngine.SAMPLE_RATE, VibeWakeWordEngine.GRAMMAR).use { rec ->
                var heard = ""
                var i = 0
                while (i < pcm.size) {
                    val n = minOf(4096, pcm.size - i)
                    if (rec.acceptWaveForm(pcm.copyOfRange(i, i + n), n)) {
                        heard += " " + JSONObject(rec.result).optString("text")
                    }
                    i += n
                }
                (heard + " " + JSONObject(rec.finalResult).optString("text")).trim()
            }
        }
        model.close()
        results.forEach { (name, text) -> println("WAKE $name -> \"$text\" wake=${VibeWakeWordEngine.isWakePhrase(text)}") }

        val positives = results.filterKeys { it.startsWith("yes-") }
        val negatives = results.filterKeys { it.startsWith("no-") }
        val hits = positives.count { VibeWakeWordEngine.isWakePhrase(it.value) }
        assertTrue("only $hits of ${positives.size} wake phrases detected: $positives", hits * 2 >= positives.size)
        assertTrue("false wake: $negatives", negatives.none { VibeWakeWordEngine.isWakePhrase(it.value) })
    }
}
