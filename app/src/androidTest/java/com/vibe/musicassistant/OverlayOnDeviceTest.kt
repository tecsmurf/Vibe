package com.vibe.musicassistant

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.vibe.musicassistant.domain.model.OrbVisibility
import com.vibe.musicassistant.domain.model.VoiceStatus
import com.vibe.musicassistant.service.VibeDiagnostics
import com.vibe.musicassistant.service.VibeRuntime
import com.vibe.musicassistant.service.overlay.ORB_DESCRIPTION
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Starts VIBE like a user would and drives the floating orb over the home screen. */
@RunWith(AndroidJUnit4::class)
class OverlayOnDeviceTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private lateinit var player: FakePlayer

    @Before fun setUp() {
        TestSetup.grantAll()
        val prefs = TestSetup.app.preferences
        runBlocking {
            prefs.setOnboardingDone()
            prefs.setOrbVisibility(OrbVisibility.ALWAYS)
            prefs.setAssistantEnabled(true)
        }
        player = FakePlayer(InstrumentationRegistry.getInstrumentation().targetContext)
        VibeDiagnostics.clear()
    }

    @After fun tearDown() {
        println("---- Diagnostics ----\n" + VibeDiagnostics.asText())
        runBlocking { TestSetup.app.preferences.setAssistantEnabled(false) }
        player.release()
    }

    @Test fun orbAppearsAndQuickControlsWork() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue("orb service didn't start", TestSetup.waitFor(10_000) { VibeRuntime.serviceRunning.value })
            device.pressHome()

            val orb = device.wait(Until.findObject(By.desc(ORB_DESCRIPTION)), 10_000)
            assertNotNull("orb not on screen", orb)

            // Long press opens the quick controls.
            val c = orb.visibleCenter
            device.swipe(c.x, c.y, c.x, c.y, 300)
            val next = device.wait(Until.findObject(By.desc("Next track")), 5_000)
            assertNotNull("quick controls didn't open", next)
            next.click()
            assertTrue("next didn't reach the player: ${player.events}", TestSetup.waitFor { player.title == "Track C" })

            device.wait(Until.findObject(By.desc("Previous track")), 3_000)!!.click()
            assertTrue("previous didn't reach the player: ${player.events}", TestSetup.waitFor(8_000) { player.title == "Track B" })

            device.wait(Until.findObject(By.desc("Pause")), 3_000)!!.click()
            assertTrue("pause didn't reach the player", TestSetup.waitFor { !player.playing })
            device.wait(Until.findObject(By.desc("Close")), 3_000)?.click()

            // A tap starts listening (or reports why it can't) and never crashes the service.
            device.wait(Until.findObject(By.desc(ORB_DESCRIPTION)), 5_000)!!.click()
            assertTrue(
                "tap did nothing",
                TestSetup.waitFor { VibeRuntime.voiceStatus.value !is VoiceStatus.Idle },
            )
            Thread.sleep(2_000)
            assertTrue("service died after a tap", VibeRuntime.serviceRunning.value)
            println("Tap status: ${VibeRuntime.voiceStatus.value}")
        }
    }

    @Test fun orbCanBeDragged() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(TestSetup.waitFor(10_000) { VibeRuntime.serviceRunning.value })
            device.pressHome()
            val orb = device.wait(Until.findObject(By.desc(ORB_DESCRIPTION)), 10_000)!!
            val start = orb.visibleCenter
            // A quick swipe moves it; press-and-hold opens the controls instead.
            val targetY = if (start.y < device.displayHeight / 2) device.displayHeight * 3 / 4 else device.displayHeight / 4
            device.swipe(start.x, start.y, device.displayWidth / 2, targetY, 40)
            Thread.sleep(1_500) // snap-to-edge animation
            val end = device.findObject(By.desc(ORB_DESCRIPTION))!!.visibleCenter
            assertTrue("orb didn't follow the finger: $start -> $end (target y $targetY)", kotlin.math.abs(end.y - targetY) < device.displayHeight / 10)
            assertTrue("orb didn't snap to an edge: $end", end.x < device.displayWidth / 4 || end.x > device.displayWidth * 3 / 4)
            assertEquals(VoiceStatus.Idle, VibeRuntime.voiceStatus.value)
        }
    }
}
