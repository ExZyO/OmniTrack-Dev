package com.omnitrack.app.data.sync

/**
 * Pure, Android-free OAuth callback routing & CSRF state validation policy.
 *
 * Guarantees:
 * - Strictly matches known scheme + host + path segments (never substring-matching the full URI).
 * - Fails CLOSED for authorization-code exchanges (including SIMKL): rejects if expected state
 *   is missing or does not match the returned state.
 */
object OAuthCallbackPolicy {

    private val KNOWN_SERVICES = setOf(
        "anilist", "mal", "myanimelist", "trakt", "simkl",
        "bangumi", "bgm", "comick", "mdblist", "vndb", "tmdb"
    )

    val AUTH_CODE_SERVICES = setOf(
        "mal", "myanimelist", "trakt", "simkl",
        "bangumi", "bgm", "comick", "mdblist"
    )

    fun resolveService(
        scheme: String?,
        host: String?,
        firstPathSegment: String?
    ): String? {
        val s = scheme?.trim()?.lowercase().orEmpty()
        val h = host?.trim()?.lowercase().orEmpty()
        val seg = firstPathSegment?.trim()?.lowercase().orEmpty()

        val candidate = when {
            s == "app.mihon" && h == "comick-auth" -> "comick"
            s != "omnitrack" -> return null
            h == "auth" || h == "oauth" -> seg
            h.endsWith("-auth") -> h.removeSuffix("-auth")
            else -> return null
        }
        if (candidate == "mdblist-done" || candidate !in KNOWN_SERVICES) return null
        return when (candidate) {
            "myanimelist" -> "mal"
            "bgm" -> "bangumi"
            else -> candidate
        }
    }

    /**
     * Fail-closed constant-time OAuth2 CSRF `state` verification.
     * Both [expectedState] and [receivedState] must be non-blank and identical.
     */
    fun isValidOAuthState(expectedState: String?, receivedState: String?): Boolean {
        val expected = expectedState?.trim().orEmpty()
        val received = receivedState?.trim().orEmpty()
        if (expected.isEmpty() || received.isEmpty() || expected.length != received.length) {
            return false
        }
        var diff = 0
        for (i in expected.indices) {
            diff = diff or (expected[i].code xor received[i].code)
        }
        return diff == 0
    }
}
