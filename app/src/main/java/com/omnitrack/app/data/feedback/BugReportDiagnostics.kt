package com.omnitrack.app.data.feedback

import android.os.Build
import com.omnitrack.app.BuildConfig
import com.omnitrack.app.crash.CrashRedactor
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.util.AppLogger

/** Route-pattern breadcrumbs only (e.g. "detail/{mediaId}"); never arguments, ids or titles. */
object RouteBreadcrumbs {
    private const val MAX = 20
    private val entries = ArrayDeque<String>()

    @Synchronized
    fun record(routePattern: String?) {
        val clean = sanitizeRoute(routePattern) ?: return
        if (entries.lastOrNull() == clean) return
        entries.addLast(clean)
        while (entries.size > MAX) entries.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<String> = entries.toList()

    fun sanitizeRoute(routePattern: String?): String? {
        val raw = routePattern?.trim().orEmpty()
        if (raw.isEmpty()) return null
        // Keep only the pattern before any query; replace concrete segments that
        // look like ids/encoded payloads so a raw route can never leak them.
        val path = raw.substringBefore('?')
        val cleaned = path.split('/').joinToString("/") { segment ->
            when {
                segment.startsWith("{") && segment.endsWith("}") -> segment
                segment.all { it.isDigit() } && segment.isNotEmpty() -> "{id}"
                segment.length > 40 -> "{value}"
                else -> segment
            }
        }
        return cleaned.take(80).ifBlank { null }
    }
}

object BugReportScrubber {
    private const val MEDIA_EXT =
        "epub|pdf|cbz|cbr|zip|m4b|mp3|mp4|mkv|jpg|jpeg|png|webp|omnibk|tachibk|mrpro"
    private val githubToken = Regex("""\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\b""")
    private val urlWithQuery = Regex("""https?://[^\s'"\)\]]+\?[^\s'"\)\]]+""")
    // Unquoted values run to end of line / closing delimiter so multi-word
    // titles (title=My Secret Book) cannot leak past the first space.
    private val titleKv = Regex(
        """(?i)\b(?:title|name|book|manga|novel|file|filename)\s*[:=]\s*(?:'[^'\n]{1,200}'|"[^"\n]{1,200}"|[^\n,;\)\]}]{1,200})"""
    )
    // Spaced filenames: path-prefixed (…/My Secret Book.epub) or bare
    // multi-word (My Secret Book.epub). Over-redacting a preceding log word
    // is acceptable; leaking title words is not.
    private val mediaFilename = Regex(
        """(?iu)(?:[^\s'"/\\]+/)+[^\n'"]*?\.(?:$MEDIA_EXT)\b|\b[\w][\w\-'\u2019]*(?: [\w][\w\-'\u2019]*){0,8}\.(?:$MEDIA_EXT)\b"""
    )
    private val windowsPath = Regex(
        """(?i)[A-Za-z]:\\[^\n'")\]]*?\.(?:$MEDIA_EXT)\b|[A-Za-z]:\\[^\s'")\]]+"""
    )
    private val homePath = Regex(
        """(?i)/(?:home|users)/[^\n'")\]]*?\.(?:$MEDIA_EXT)\b|/(?:home|users)/[^\s'")\]]+"""
    )
    private val usernameKv = Regex("""(?i)\b(?:username|user_name|account|login)\s*[:=]\s*[^\s,;]+""")

    fun scrub(raw: String): String {
        if (raw.isBlank()) return ""
        var out = CrashRedactor.redact(raw)
        out = AppLogger.sanitize(out)
        out = githubToken.replace(out, "[REDACTED_TOKEN]")
        out = urlWithQuery.replace(out) { it.value.substringBefore('?') + "?[REDACTED_QUERY]" }
        out = windowsPath.replace(out, "[REDACTED_PATH]")
        out = homePath.replace(out, "/[REDACTED_PATH]")
        out = mediaFilename.replace(out, "[REDACTED_FILE]")
        out = titleKv.replace(out) { match ->
            match.value.substringBefore('=').substringBefore(':') + "=[REDACTED]"
        }
        out = usernameKv.replace(out) { match ->
            match.value.substringBefore('=').substringBefore(':') + "=[REDACTED]"
        }
        return out
    }

    /** Last [maxLines] scrubbed lines, hard-capped so the JSON body stays small. */
    fun scrubLogs(raw: String, maxLines: Int = 250, maxChars: Int = 80_000): String {
        // Slice before scrubbing so discarded lines never hit the regex passes.
        val tail = raw.lines().takeLast(maxLines).joinToString("\n")
        var joined = scrub(tail)
        if (joined.length > maxChars) {
            joined = joined.takeLast(maxChars).substringAfter('\n', joined.takeLast(maxChars))
        }
        return joined
    }
}

data class BugReportDiagnostics(
    val appVersion: String,
    val build: String,
    val android: String,
    val device: String,
    val reader: String,
    val routes: List<String>,
    val logs: String
) {
    fun previewText(): String = buildString {
        appendLine("App version: $appVersion")
        appendLine("Build: $build")
        appendLine("Android: $android")
        appendLine("Device: $device")
        appendLine("Reader: $reader")
        appendLine("Recent screens: ${routes.joinToString(" > ").ifBlank { "(none recorded)" }}")
        appendLine()
        appendLine("Scrubbed logs:")
        append(logs.ifBlank { "(no logs captured)" })
    }

    companion object {
        fun collect(includeDiagnostics: Boolean, reader: String? = null): BugReportDiagnostics {
            if (!includeDiagnostics) {
                return BugReportDiagnostics(
                    appVersion = BuildConfig.VERSION_NAME,
                    build = BuildConfig.VERSION_CODE.toString(),
                    android = "", device = "", reader = "", routes = emptyList(), logs = ""
                )
            }
            return BugReportDiagnostics(
                appVersion = BuildConfig.VERSION_NAME,
                build = BuildConfig.VERSION_CODE.toString(),
                android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                device = listOf(Build.MANUFACTURER, Build.MODEL)
                    .filter { it.isNotBlank() }.joinToString(" ").take(80),
                reader = (reader ?: if (
                    PreferenceManager.cachedReaderThemeSettings.useReadiumBetaEngine
                ) "Readium" else "Native").take(40),
                routes = RouteBreadcrumbs.snapshot(),
                logs = BugReportScrubber.scrubLogs(AppLogger.getLogsAsText())
            )
        }
    }
}
