package com.omnitrack.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-JVM bounded ring buffer of the last [MAX_EVENTS] structured UX/state breadcrumbs.
 *
 * Captures lightweight navigation, back, selection, scroll, dock, delete, reader, and sync
 * transitions WITHOUT storing private titles, filenames, URLs, tokens, or request bodies.
 * Used by:
 *  - Debug logcat captures (emitted with `[OBS]` tag prefix when [logToConsole] is enabled)
 *  - [com.omnitrack.app.crash.CrashHandler] crash reports (last 200 events before crash)
 *  - [com.omnitrack.app.ui.components.DiagnosticsSheet] exports
 */
object DebugBreadcrumbLog {

    const val MAX_EVENTS = 200

    data class Event(
        val timestampMs: Long,
        val category: String,
        val screen: String,
        val action: String,
        val before: String = "",
        val after: String = "",
        val detail: String = ""
    ) {
        fun toLogLine(): String {
            val parts = buildList {
                add("cat=$category")
                add("screen=$screen")
                add("action=$action")
                if (before.isNotBlank()) add("before=$before")
                if (after.isNotBlank()) add("after=$after")
                if (detail.isNotBlank()) add("detail=$detail")
            }
            return "[OBS] ${parts.joinToString(" ")}"
        }
    }

    @Volatile
    var logCallback: ((String) -> Unit)? = null

    private val lock = Any()
    private val ring = ArrayDeque<Event>(MAX_EVENTS)

    fun record(
        category: String,
        screen: String,
        action: String,
        before: String = "",
        after: String = "",
        detail: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) {
        val evt = Event(
            timestampMs = nowMs,
            category = sanitizeToken(category, 20),
            screen = sanitizeToken(screen, 32),
            action = sanitizeToken(action, 32),
            before = sanitizeToken(before, 48),
            after = sanitizeToken(after, 48),
            detail = sanitizeToken(detail, 80)
        )
        synchronized(lock) {
            if (ring.size >= MAX_EVENTS) ring.removeFirst()
            ring.addLast(evt)
        }
        logCallback?.invoke(evt.toLogLine())
    }

    fun snapshot(): List<Event> = synchronized(lock) { ring.toList() }

    fun clear() = synchronized(lock) { ring.clear() }

    fun formatBreadcrumbs(limit: Int = MAX_EVENTS): String {
        val events = synchronized(lock) { ring.takeLast(limit.coerceIn(1, MAX_EVENTS)) }
        if (events.isEmpty()) return ""
        val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("=== BREADCRUMBS (LAST ${events.size}) ===")
        events.forEach { evt ->
            sb.append(fmt.format(Date(evt.timestampMs)))
            sb.append(' ')
            sb.appendLine(evt.toLogLine())
        }
        return sb.toString().trimEnd()
    }

    private fun sanitizeToken(raw: String, maxLen: Int): String =
        raw.trim()
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("\\s+"), "_")
            .take(maxLen)
}
