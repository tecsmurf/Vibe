package com.vibe.musicassistant

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry

/** Grants what a user would grant during onboarding, using shell commands. */
object TestSetup {
    private const val PKG = "com.vibe.musicassistant"
    private const val LISTENER = "$PKG/$PKG.service.media.VibeNotificationListener"

    val app: VibeApplication
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as VibeApplication

    fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }

    fun grantAll() {
        shell("cmd notification allow_listener $LISTENER")
        shell("appops set $PKG SYSTEM_ALERT_WINDOW allow")
        shell("pm grant $PKG android.permission.RECORD_AUDIO")
        if (Build.VERSION.SDK_INT >= 33) shell("pm grant $PKG android.permission.POST_NOTIFICATIONS")
        shell("appops set $PKG GET_USAGE_STATS allow")
        Thread.sleep(500)
    }

    /** Polls [condition] until true or [timeoutMs] passes. */
    fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (condition()) return true
            Thread.sleep(100)
        }
        return condition()
    }
}
