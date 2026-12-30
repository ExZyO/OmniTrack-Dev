package com.omnitrack.app.data.sync

/**
 * Pure, Android-free OAuth callback routing & service-bound CSRF state validation policy.
 *
 * Guarantees:
 * - Strictly matches known scheme + host + path segments (never substring-matching the full URI).
 * - Fails CLOSED for ALL credential-bearing callbacks (both authorization-code and token-only
 *   implicit flows like AniList `#access_token=...`): rejects if expected state is missing,
 *   belongs to a different service, or does not match the returned state.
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

    val STATE_REQUIRED_SERVICES = setOf(
        "anilist", "mal", "myanimelist", "trakt", "simkl",
        "bangumi", "bgm", "comick", "mdblist"
    )

    fun normalizeService(raw: String): String = when (raw.trim().lowercase()) {
        "myanimelist" -> "mal"
        "bgm" -> "bangumi"
        else -> raw.trim().lowercase()
    }

    /** Binds a CSPRNG OAuth state token strictly to its target tracker service (`"<service>:<nonce>"`). */
    fun bindState(service: String, rawNonce: String): String {
        val norm = normalizeService(service)
        val nonce = rawNonce.trim()
        return "$norm:$nonce"
    }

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
        return normalizeService(candidate)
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

    /**
     * Service-bound fail-closed CSRF check:
     * When [expectedBoundState] is stored as `"<service>:<nonce>"`, [callbackService] MUST match
     * `<service>` and [receivedState] MUST match the full bound string in constant time.
     * Cross-service replay or missing/blank state ALWAYS returns `false`.
     */
    fun isValidBoundOAuthState(
        expectedBoundState: String?,
        callbackService: String?,
        receivedState: String?
    ): Boolean {
        val expected = expectedBoundState?.trim().orEmpty()
        val svc = callbackService?.let(::normalizeService).orEmpty()
        if (expected.isEmpty() || svc.isEmpty()) return false
        val colonIdx = expected.indexOf(':')
        if (colonIdx <= 0) return false
        val boundService = normalizeService(expected.substring(0, colonIdx))
        val boundNonce = expected.substring(colonIdx + 1)
        if (boundService != svc || boundNonce.isBlank()) return false
        return isValidOAuthState(expected, receivedState)
    }
}
