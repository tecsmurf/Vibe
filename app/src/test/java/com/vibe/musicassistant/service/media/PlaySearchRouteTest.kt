package com.vibe.musicassistant.service.media

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaySearchRouteTest {
    private val installed = listOf("com.spotify.music", "com.google.android.apps.youtube.music")

    @Test fun currentPlayerHandlesSearchIntent() {
        val route = choosePlaySearchRoute("com.spotify.music", sessionSupportsSearch = true, installed) { true }
        assertEquals(PlaySearchRoute.Intent("com.spotify.music"), route)
    }

    @Test fun sessionSearchWhenPlayerHasNoSearchScreen() {
        val route = choosePlaySearchRoute("com.example.player", sessionSupportsSearch = true, installed) { false }
        assertEquals(PlaySearchRoute.Session, route)
    }

    @Test fun fallsBackToAnInstalledMusicApp() {
        val route = choosePlaySearchRoute("com.example.player", false, installed) { it == "com.google.android.apps.youtube.music" }
        assertEquals(PlaySearchRoute.Intent("com.google.android.apps.youtube.music"), route)
    }

    @Test fun noPlayerAtAll() {
        assertEquals(PlaySearchRoute.Intent("com.spotify.music"), choosePlaySearchRoute(null, false, installed) { true })
        assertEquals(PlaySearchRoute.None, choosePlaySearchRoute(null, false, installed) { false })
    }
}
