package com.vibe.musicassistant.service.media

/** How VIBE asks a player to play a song by name. */
sealed interface PlaySearchRoute {
    /** Android's MEDIA_PLAY_FROM_SEARCH request, sent only to [packageName]. */
    data class Intent(val packageName: String) : PlaySearchRoute

    /** The current media session's playFromSearch. */
    data object Session : PlaySearchRoute

    /** Nothing installed can play by name. */
    data object None : PlaySearchRoute
}

/**
 * Picks the route that works best in practice: the current player's play-from-search
 * screen (Spotify and YouTube Music handle it reliably), then the session's own
 * play-from-search, then any installed music app that supports the request.
 */
fun choosePlaySearchRoute(
    currentPlayer: String?,
    sessionSupportsSearch: Boolean,
    installedPlayers: List<String>,
    canHandleIntent: (String) -> Boolean,
): PlaySearchRoute {
    if (currentPlayer != null && canHandleIntent(currentPlayer)) return PlaySearchRoute.Intent(currentPlayer)
    if (sessionSupportsSearch) return PlaySearchRoute.Session
    installedPlayers.firstOrNull { it != currentPlayer && canHandleIntent(it) }?.let { return PlaySearchRoute.Intent(it) }
    return PlaySearchRoute.None
}
