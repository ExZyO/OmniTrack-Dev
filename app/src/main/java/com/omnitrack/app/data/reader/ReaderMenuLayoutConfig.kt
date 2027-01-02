package com.omnitrack.app.data.reader

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ReaderMenuAction(val key: String, val label: String) {
    READIUM("READIUM", "Readium"),
    REPLACE("REPLACE", "Replace"),
    ART("ART", "Art"),
    FONT("FONT", "Font"),
    SEARCH("SEARCH", "Search"),
    LISTEN("LISTEN", "Listen"),
    THEME("THEME", "Theme"),
    AUTO_SCROLL("AUTO_SCROLL", "Auto-Scroll"),
    BOOKMARKS("BOOKMARKS", "Bookmarks"),
    CONTENTS("CONTENTS", "Contents"),
    HIGHLIGHTS("HIGHLIGHTS", "Highlights"),
    NOTES("NOTES", "Notes"),
    READ_ALOUD("READ_ALOUD", "Read Aloud"),
    TTS_CACHE("TTS_CACHE", "TTS Cache"),
    AUDIOBOOK("AUDIOBOOK", "Audiobook"),
    CINEMATIC("CINEMATIC", "Cinematic"),
    CONTINUOUS("CONTINUOUS", "Continuous"),
    RSVP("RSVP", "Speed Read"),
    BOOK_INFO("BOOK_INFO", "Book Info"),
    DETAILS("DETAILS", "Details"),
    KEEP_AWAKE("KEEP_AWAKE", "Keep Awake"),
    QUICK_BOOKMARK("QUICK_BOOKMARK", "Mark Spot"),
    HISTORY("HISTORY", "History"),
    PREV_CHAPTER("PREV_CHAPTER", "Prev Ch"),
    NEXT_CHAPTER("NEXT_CHAPTER", "Next Ch"),
    SETTINGS("SETTINGS", "Settings");

    companion object {
        fun fromKey(key: String): ReaderMenuAction? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Customizable Reader Top Bar, 5-column Free-Snap Bottom Grid, and 3-Dot Overflow Menu layout.
 *
 * Empty strings (`""`) inside [bottomGridSlots] act as genuine spacer cells so any button can
 * snap freely to the left, center, or far right of any row without forcing sequential packing.
 */
@Serializable
data class ReaderMenuLayoutConfig(
    val topBarActions: List<String> = emptyList(),
    val bottomGridSlots: List<String> = DEFAULT_BOTTOM_SLOTS,
    val overflowActions: List<String> = DEFAULT_OVERFLOW_ACTIONS
) {
    companion object {
        const val COLUMNS = 5
        const val MAX_TOP_BAR_ACTIONS = 3
        const val MIN_SLOTS = 10
        const val MAX_SLOTS = 15

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        val DEFAULT_BOTTOM_SLOTS = listOf(
            ReaderMenuAction.READIUM.key,
            ReaderMenuAction.REPLACE.key,
            ReaderMenuAction.TTS_CACHE.key,
            ReaderMenuAction.FONT.key,
            ReaderMenuAction.SEARCH.key,
            ReaderMenuAction.LISTEN.key,
            ReaderMenuAction.THEME.key,
            ReaderMenuAction.AUTO_SCROLL.key,
            ReaderMenuAction.BOOKMARKS.key,
            ReaderMenuAction.CONTENTS.key
        )

        val DEFAULT_OVERFLOW_ACTIONS = listOf(
            ReaderMenuAction.ART.key,
            ReaderMenuAction.KEEP_AWAKE.key,
            ReaderMenuAction.BOOK_INFO.key,
            ReaderMenuAction.HISTORY.key,
            ReaderMenuAction.SETTINGS.key
        )

        val STANDARD = ReaderMenuLayoutConfig()

        val MINIMAL = ReaderMenuLayoutConfig(
            topBarActions = listOf(ReaderMenuAction.SEARCH.key),
            bottomGridSlots = listOf(
                ReaderMenuAction.FONT.key,
                ReaderMenuAction.THEME.key,
                ReaderMenuAction.BOOKMARKS.key,
                ReaderMenuAction.HIGHLIGHTS.key,
                ReaderMenuAction.CONTENTS.key,
                "", "", "", "", ""
            ),
            overflowActions = listOf(
                ReaderMenuAction.READIUM.key,
                ReaderMenuAction.LISTEN.key,
                ReaderMenuAction.REPLACE.key,
                ReaderMenuAction.ART.key,
                ReaderMenuAction.AUTO_SCROLL.key,
                ReaderMenuAction.KEEP_AWAKE.key,
                ReaderMenuAction.BOOK_INFO.key,
                ReaderMenuAction.SETTINGS.key
            )
        )

        val AUDIO_FOCUS = ReaderMenuLayoutConfig(
            topBarActions = listOf(ReaderMenuAction.SEARCH.key, ReaderMenuAction.BOOKMARKS.key),
            bottomGridSlots = listOf(
                ReaderMenuAction.READ_ALOUD.key,
                ReaderMenuAction.AUDIOBOOK.key,
                ReaderMenuAction.TTS_CACHE.key,
                ReaderMenuAction.FONT.key,
                ReaderMenuAction.CONTENTS.key,
                "", "", "", "", ""
            ),
            overflowActions = listOf(
                ReaderMenuAction.KEEP_AWAKE.key,
                ReaderMenuAction.READIUM.key,
                ReaderMenuAction.THEME.key,
                ReaderMenuAction.AUTO_SCROLL.key,
                ReaderMenuAction.BOOK_INFO.key,
                ReaderMenuAction.SETTINGS.key
            )
        )

        fun decode(raw: String?): ReaderMenuLayoutConfig {
            if (raw.isNullOrBlank()) return STANDARD
            return runCatching {
                val parsed = json.decodeFromString(serializer(), raw)
                parsed.normalized()
            }.getOrDefault(STANDARD)
        }
    }

    fun encode(): String = json.encodeToString(serializer(), normalized())

    fun normalized(): ReaderMenuLayoutConfig {
        val validKeys = ReaderMenuAction.entries.map { it.key }.toSet()
        val cleanTop = topBarActions.filter { it in validKeys }.distinct().take(MAX_TOP_BAR_ACTIONS)
        val rawBottom = bottomGridSlots.map { if (it in validKeys) it else "" }
        val targetSize = when {
            rawBottom.size > MIN_SLOTS -> MAX_SLOTS
            else -> MIN_SLOTS
        }
        val padded = (rawBottom + List((targetSize - rawBottom.size).coerceAtLeast(0)) { "" }).take(MAX_SLOTS)
        val cleanOverflow = overflowActions.filter { it in validKeys }.distinct()
        return copy(
            topBarActions = cleanTop,
            bottomGridSlots = padded,
            overflowActions = cleanOverflow
        )
    }

    /** Returns non-empty 5-column rows (skipping rows that are 100% empty while keeping inline spacers). */
    fun activeBottomRows(showReadiumSwitch: Boolean): List<List<ReaderMenuAction?>> {
        val norm = normalized().bottomGridSlots
        val rows = norm.chunked(COLUMNS).map { chunk ->
            chunk.map { key ->
                val action = ReaderMenuAction.fromKey(key)
                if (action == ReaderMenuAction.READIUM && !showReadiumSwitch) null else action
            }
        }
        val nonEmpty = rows.filter { row -> row.any { it != null } }
        return nonEmpty
    }

    fun swapOrMoveBottomSlot(fromIdx: Int, toIdx: Int): ReaderMenuLayoutConfig {
        val slots = normalized().bottomGridSlots.toMutableList()
        if (fromIdx !in slots.indices || toIdx !in slots.indices || fromIdx == toIdx) return this
        val tmp = slots[fromIdx]
        slots[fromIdx] = slots[toIdx]
        slots[toIdx] = tmp
        return copy(bottomGridSlots = slots)
    }

    fun placeActionInBottomSlot(actionKey: String, slotIdx: Int): ReaderMenuLayoutConfig {
        val slots = normalized().bottomGridSlots.toMutableList()
        if (slotIdx !in slots.indices) return this
        val existingIdx = slots.indexOf(actionKey)
        if (existingIdx >= 0) slots[existingIdx] = ""
        slots[slotIdx] = actionKey
        return copy(
            topBarActions = topBarActions.filterNot { it == actionKey },
            bottomGridSlots = slots
        )
    }

    fun removeBottomSlot(slotIdx: Int): ReaderMenuLayoutConfig {
        val slots = normalized().bottomGridSlots.toMutableList()
        if (slotIdx !in slots.indices) return this
        slots[slotIdx] = ""
        return copy(bottomGridSlots = slots)
    }

    fun addToFirstEmptyBottomSlot(actionKey: String): ReaderMenuLayoutConfig {
        val norm = normalized()
        if (actionKey in norm.bottomGridSlots) return norm
        val slots = norm.bottomGridSlots.toMutableList()
        val emptyIdx = slots.indexOfFirst { it.isBlank() }
        if (emptyIdx >= 0) {
            slots[emptyIdx] = actionKey
            return norm.copy(bottomGridSlots = slots)
        }
        if (slots.size < MAX_SLOTS) {
            val expanded = (slots + List(COLUMNS) { "" }).toMutableList()
            expanded[slots.size] = actionKey
            return norm.copy(bottomGridSlots = expanded)
        }
        return norm
    }

    fun addToTopBar(actionKey: String): ReaderMenuLayoutConfig {
        val norm = normalized()
        if (actionKey in norm.topBarActions || norm.topBarActions.size >= MAX_TOP_BAR_ACTIONS) return norm
        val cleanSlots = norm.bottomGridSlots.map { if (it == actionKey) "" else it }
        return norm.copy(
            topBarActions = norm.topBarActions + actionKey,
            bottomGridSlots = cleanSlots
        )
    }

    fun removeFromTopBar(actionKey: String): ReaderMenuLayoutConfig =
        normalized().copy(topBarActions = topBarActions.filterNot { it == actionKey })

    fun toggleInOverflow(actionKey: String): ReaderMenuLayoutConfig {
        val norm = normalized()
        val updated = if (actionKey in norm.overflowActions) {
            norm.overflowActions.filterNot { it == actionKey }
        } else {
            norm.overflowActions + actionKey
        }
        return norm.copy(overflowActions = updated)
    }

    fun reorderOverflow(fromIdx: Int, toIdx: Int): ReaderMenuLayoutConfig {
        val norm = normalized()
        val list = norm.overflowActions.toMutableList()
        if (fromIdx !in list.indices || toIdx !in list.indices || fromIdx == toIdx) return norm
        val moved = list.removeAt(fromIdx)
        list.add(toIdx, moved)
        return norm.copy(overflowActions = list)
    }

    fun setOverflowOrder(orderedKeys: List<String>): ReaderMenuLayoutConfig {
        val validKeys = ReaderMenuAction.entries.map { it.key }.toSet()
        return normalized().copy(overflowActions = orderedKeys.filter { it in validKeys }.distinct())
    }

    fun toggleThirdRow(): ReaderMenuLayoutConfig {
        val norm = normalized()
        return if (norm.bottomGridSlots.size <= MIN_SLOTS) {
            norm.copy(bottomGridSlots = norm.bottomGridSlots + List(COLUMNS) { "" })
        } else {
            norm.copy(bottomGridSlots = norm.bottomGridSlots.take(MIN_SLOTS))
        }
    }
}
