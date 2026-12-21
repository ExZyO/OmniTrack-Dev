package com.omnitrack.app.crash

/**
 * Redacts personal data, API keys, OAuth tokens, emails, and local file paths from crash reports
 * so Public users can safely copy or share diagnostics without leaking private information.
 */
object CrashRedactor {

    private val QUERY_SECRET_REGEX = Regex(
        """(?i)(api[_-]?key|apikey|token|access_token|refresh_token|client_secret|password|passwd|auth|authorization)=([^&\s'"\]]+)"""
    )
    private val BEARER_REGEX = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+""")
    private val DISCORD_WEBHOOK_REGEX = Regex(
        """(?i)https?://(?:(?:canary|ptb)\.)?discord(?:app)?\.com/api(?:/v\d+)?/webhooks/[^/\s?#]+/[^/\s?#]+"""
    )
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val CONTENT_URI_REGEX = Regex("""content://[^\s'"\)\]]+""")
    private val LOCAL_PATH_REGEX = Regex("""/(?:storage|sdcard|data/user|mnt)/[^\s'"\)\],:]+""")

    fun redactWebhookUrls(raw: String): String {
        if (raw.isEmpty() || !raw.contains("webhook", ignoreCase = true)) return raw
        return DISCORD_WEBHOOK_REGEX.replace(raw, "https://discord.com/api/webhooks/[REDACTED]")
    }

    fun redact(raw: String): String {
        if (raw.isBlank()) return ""
        var out = raw
        out = redactWebhookUrls(out)
        out = QUERY_SECRET_REGEX.replace(out) { "${it.groupValues[1]}=[REDACTED]" }
        out = BEARER_REGEX.replace(out, "Bearer [REDACTED]")
        out = EMAIL_REGEX.replace(out, "[REDACTED_EMAIL]")
        out = CONTENT_URI_REGEX.replace(out, "content://[REDACTED_URI]")
        out = LOCAL_PATH_REGEX.replace(out, "/[REDACTED_PATH]")
        return out
    }

    fun buildReport(
        appVersion: String,
        androidSdk: Int,
        threadName: String,
        throwable: Throwable
    ): String {
        val sb = StringBuilder()
        sb.appendLine("OmniTrack $appVersion · Android SDK $androidSdk")
        sb.appendLine("Thread: $threadName")
        sb.appendLine("Error: ${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}")
        sb.appendLine()
        val trace = throwable.stackTraceToString()
        sb.append(trace.take(3500))
        return redact(sb.toString())
    }
}
