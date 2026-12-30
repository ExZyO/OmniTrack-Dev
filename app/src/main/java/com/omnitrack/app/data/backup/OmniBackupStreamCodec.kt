package com.omnitrack.app.data.backup

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.OutputStream
import java.io.Reader
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.MessageDigest

data class TableStreamStats(
    val name: String,
    val rowCount: Int,
    val totalBytes: Long,
    val maxRowBytes: Long
) {
    fun toLogToken(): String = "$name=$rowCount(${totalBytes}B,max=${maxRowBytes}B)"
}

data class BackupStreamWriteResult(
    val sha256Hex: String,
    val totalBytes: Long,
    val tableStats: List<TableStreamStats>
)

/**
 * Memory-bounded streaming writer for `database_dump.json` inside `.omnibk` backups.
 * Produces output byte-compatible with `Json.encodeToString(OmniDatabaseDump(...))` while
 * computing SHA-256 in a single pass and never materializing the full dump string in RAM.
 */
class OmniDatabaseJsonStreamWriter(
    rawOut: OutputStream,
    private val json: Json
) : AutoCloseable {

    private val digest = MessageDigest.getInstance("SHA-256")
    private val digestOut = DigestOutputStream(rawOut, digest)
    private val out = BufferedOutputStream(digestOut, 32 * 1024)
    private val stats = ArrayList<TableStreamStats>(20)
    private var wroteFirstTable = false
    private var totalWrittenBytes = 0L
    private var closed = false

    init {
        writeAscii("{")
    }

    fun <T> writeArray(
        fieldName: String,
        serializer: KSerializer<T>,
        items: List<T>
    ) {
        beginTable(fieldName)
        var total = 0L
        var maxRow = 0L
        for (i in items.indices) {
            if (i > 0) writeAscii(",")
            val rowBytes = json.encodeToString(serializer, items[i]).toByteArray(StandardCharsets.UTF_8)
            out.write(rowBytes)
            totalWrittenBytes += rowBytes.size.toLong()
            total += rowBytes.size.toLong()
            if (rowBytes.size.toLong() > maxRow) maxRow = rowBytes.size.toLong()
        }
        endTable(fieldName, items.size, total, maxRow)
    }

    suspend fun <T> writePagedArray(
        fieldName: String,
        serializer: KSerializer<T>,
        pageSize: Int = 500,
        idOf: (T) -> Long,
        fetchPage: suspend (afterId: Long, limit: Int) -> List<T>
    ): Int {
        beginTable(fieldName)
        var afterId = Long.MIN_VALUE
        var count = 0
        var total = 0L
        var maxRow = 0L
        while (true) {
            val page = fetchPage(afterId, pageSize)
            if (page.isEmpty()) break
            for (item in page) {
                if (count > 0) writeAscii(",")
                val rowBytes = json.encodeToString(serializer, item).toByteArray(StandardCharsets.UTF_8)
                out.write(rowBytes)
                totalWrittenBytes += rowBytes.size.toLong()
                total += rowBytes.size.toLong()
                if (rowBytes.size.toLong() > maxRow) maxRow = rowBytes.size.toLong()
                count++
            }
            val lastId = idOf(page.last())
            if (page.size < pageSize || lastId <= afterId) break
            afterId = lastId
        }
        endTable(fieldName, count, total, maxRow)
        return count
    }

    fun finish(): BackupStreamWriteResult {
        if (!closed) {
            writeAscii("}")
            out.flush()
            closed = true
        }
        val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
        return BackupStreamWriteResult(
            sha256Hex = shaHex,
            totalBytes = totalWrittenBytes,
            tableStats = stats.toList()
        )
    }

    override fun close() {
        if (!closed) {
            runCatching { writeAscii("}") }
            closed = true
        }
        runCatching { out.flush() }
        runCatching { out.close() }
    }

    private fun beginTable(fieldName: String) {
        if (wroteFirstTable) writeAscii(",")
        wroteFirstTable = true
        writeAscii("\"$fieldName\":[")
    }

    private fun endTable(fieldName: String, rowCount: Int, totalBytes: Long, maxRowBytes: Long) {
        writeAscii("]")
        stats.add(TableStreamStats(fieldName, rowCount, totalBytes, maxRowBytes))
    }

    private fun writeAscii(text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        out.write(bytes)
        totalWrittenBytes += bytes.size.toLong()
    }
}

/**
 * Memory-bounded streaming parser for a top-level JSON object whose fields are arrays of objects.
 * Extracts one raw `{...}` element string at a time (correctly handling string literals, escapes,
 * and nested braces/brackets) so callers can decode every element using `kotlinx.serialization`
 * with zero hand-written entity field parsing.
 */
object OmniDatabaseJsonStreamReader {

    suspend fun streamObjectOfArrays(
        reader: Reader,
        onArrayEnd: suspend (fieldName: String) -> Unit = {},
        onElement: suspend (fieldName: String, rawElementJson: String) -> Unit
    ) {
        val buf = if (reader is BufferedReader) reader else BufferedReader(reader, 32 * 1024)
        var ch = skipWs(buf)
        if (ch != '{'.code) {
            throw IllegalStateException("Backup database JSON is truncated or missing root object")
        }

        var closedRoot = false
        while (true) {
            ch = skipWs(buf)
            if (ch < 0) break
            if (ch == '}'.code) {
                closedRoot = true
                break
            }
            if (ch == ','.code) continue
            if (ch != '"'.code) {
                throw IllegalStateException("Malformed backup database JSON: expected field name")
            }
            val key = readJsonStringContents(buf)
            ch = skipWs(buf)
            if (ch != ':'.code) {
                throw IllegalStateException("Malformed backup database JSON: expected ':' after '$key'")
            }
            ch = skipWs(buf)
            if (ch == '['.code) {
                var closedArray = false
                while (true) {
                    val elemStart = skipWs(buf)
                    if (elemStart < 0) break
                    if (elemStart == ']'.code) {
                        closedArray = true
                        break
                    }
                    if (elemStart == ','.code) continue
                    val rawElement = readJsonValue(buf, elemStart)
                    if (rawElement.isNotEmpty()) {
                        onElement(key, rawElement)
                    }
                }
                if (!closedArray) {
                    throw IllegalStateException("Backup database JSON truncated inside array '$key'")
                }
                onArrayEnd(key)
            } else if (ch >= 0) {
                // Gracefully skip unknown non-array future fields
                skipJsonValue(buf, ch)
            } else {
                throw IllegalStateException("Backup database JSON truncated at field '$key'")
            }
        }
        if (!closedRoot) {
            throw IllegalStateException("Backup database JSON is truncated before closing '}'")
        }
    }

    private fun skipWs(buf: BufferedReader): Int {
        while (true) {
            val c = buf.read()
            if (c < 0) return -1
            if (c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code) return c
        }
    }

    private fun readJsonStringContents(buf: BufferedReader): String {
        val sb = StringBuilder(32)
        var escaped = false
        while (true) {
            val c = buf.read()
            if (c < 0) break
            if (escaped) {
                when (c.toChar()) {
                    '"', '\\', '/' -> sb.append(c.toChar())
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        val hex = CharArray(4)
                        var ok = true
                        for (i in 0 until 4) {
                            val h = buf.read()
                            if (h < 0) {
                                ok = false
                                break
                            }
                            hex[i] = h.toChar()
                        }
                        if (ok) {
                            String(hex).toIntOrNull(16)?.let { sb.append(it.toChar()) }
                        }
                    }
                    else -> sb.append(c.toChar())
                }
                escaped = false
            } else if (c == '\\'.code) {
                escaped = true
            } else if (c == '"'.code) {
                break
            } else {
                sb.append(c.toChar())
            }
        }
        return sb.toString()
    }

    private fun readJsonValue(buf: BufferedReader, firstChar: Int): String {
        val sb = StringBuilder(256)
        when (firstChar) {
            '{'.code, '['.code -> {
                var depth = 0
                var inString = false
                var escaped = false
                var c = firstChar
                while (c >= 0) {
                    sb.append(c.toChar())
                    if (inString) {
                        if (escaped) {
                            escaped = false
                        } else if (c == '\\'.code) {
                            escaped = true
                        } else if (c == '"'.code) {
                            inString = false
                        }
                    } else {
                        when (c) {
                            '"'.code -> inString = true
                            '{'.code, '['.code -> depth++
                            '}'.code, ']'.code -> {
                                depth--
                                if (depth == 0) break
                            }
                        }
                    }
                    c = buf.read()
                }
            }
            '"'.code -> {
                sb.append('"')
                var escaped = false
                while (true) {
                    val c = buf.read()
                    if (c < 0) break
                    sb.append(c.toChar())
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\'.code) {
                        escaped = true
                    } else if (c == '"'.code) {
                        break
                    }
                }
            }
            else -> {
                // Primitive (number/true/false/null) — shouldn't happen in object arrays, handle safely
                sb.append(firstChar.toChar())
                while (true) {
                    buf.mark(1)
                    val c = buf.read()
                    if (c < 0) break
                    val ch = c.toChar()
                    if (ch == ',' || ch == ']' || ch == '}' || ch.isWhitespace()) {
                        buf.reset()
                        break
                    }
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private fun skipJsonValue(buf: BufferedReader, firstChar: Int) {
        when (firstChar) {
            '{'.code, '['.code -> {
                var depth = 1
                var inString = false
                var escaped = false
                while (depth > 0) {
                    val c = buf.read()
                    if (c < 0) break
                    if (inString) {
                        if (escaped) escaped = false
                        else if (c == '\\'.code) escaped = true
                        else if (c == '"'.code) inString = false
                    } else {
                        when (c) {
                            '"'.code -> inString = true
                            '{'.code, '['.code -> depth++
                            '}'.code, ']'.code -> depth--
                        }
                    }
                }
            }
            '"'.code -> {
                var escaped = false
                while (true) {
                    val c = buf.read()
                    if (c < 0) break
                    if (escaped) escaped = false
                    else if (c == '\\'.code) escaped = true
                    else if (c == '"'.code) break
                }
            }
            else -> {
                while (true) {
                    buf.mark(1)
                    val c = buf.read()
                    if (c < 0) break
                    val ch = c.toChar()
                    if (ch == ',' || ch == '}' || ch == ']' || ch.isWhitespace()) {
                        buf.reset()
                        break
                    }
                }
            }
        }
    }
}
