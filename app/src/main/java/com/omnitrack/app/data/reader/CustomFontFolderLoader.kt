package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads user-provided `.ttf` and `.otf` font files from a SAF folder URI into a local cache
 * directory (`filesDir/custom_fonts/<hash>/`) off the main thread so [ReaderFontRegistry]
 * and Readium can build true multi-weight fonts without main-thread disk IO or visible flicker.
 */
object CustomFontFolderLoader {

    private val FONT_EXTS = setOf("ttf", "otf")
    private val memoryCacheByUri = ConcurrentHashMap<String, List<EpubEmbeddedFont>>()
    private val readiumCssCache = ConcurrentHashMap<String, String>()

    /** Instant in-memory lookup so Reader Settings and Typography show custom fonts on frame 0. */
    fun getCachedFonts(folderUriStr: String?): List<EpubEmbeddedFont> {
        val cleanUri = folderUriStr?.trim().orEmpty()
        if (cleanUri.isBlank()) return emptyList()
        return memoryCacheByUri[cleanUri].orEmpty()
    }

    /**
     * Builds inline `@font-face` CSS (base64 data URIs) for a user-selected custom font family so
     * Readium's sandboxed WebView renders custom `.ttf`/`.otf` fonts reliably across all weights.
     */
    suspend fun buildReadiumFontFaceCss(
        context: Context,
        folderUriStr: String?,
        selectedFontName: String?
    ): String? = withContext(Dispatchers.IO) {
        val cleanUri = folderUriStr?.trim().orEmpty()
        val targetName = selectedFontName?.trim().orEmpty()
        if (cleanUri.isBlank() || targetName.isBlank()) return@withContext null
        if (targetName.uppercase() in setOf("EPUB_DEFAULT", "SERIF", "SANS", "MONOSPACE")) return@withContext null
        val cacheKey = "$cleanUri|${targetName.lowercase()}"
        readiumCssCache[cacheKey]?.let { return@withContext it }

        val fonts = memoryCacheByUri[cleanUri] ?: loadCustomFontsFromFolder(context, cleanUri)
        val matching = fonts.filter { it.familyName.equals(targetName, ignoreCase = true) }
        if (matching.isEmpty()) return@withContext null

        val sb = StringBuilder()
        for (variant in matching) {
            val file = File(variant.filePath)
            if (!file.exists() || file.length() <= 128L || file.length() > 12L * 1024L * 1024L) continue
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            val isOtf = file.extension.equals("otf", ignoreCase = true)
            val mime = if (isOtf) "font/otf" else "font/ttf"
            val fmt = if (isOtf) "opentype" else "truetype"
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val weight = if (variant.isBold) "700" else "400"
            val style = if (variant.isItalic) "italic" else "normal"
            sb.append("@font-face{font-family:\"OmniTrackUserFont\";src:url(\"data:")
                .append(mime).append(";base64,").append(b64)
                .append("\") format(\"").append(fmt)
                .append("\");font-weight:").append(weight)
                .append(";font-style:").append(style)
                .append(";font-display:swap;}")
        }
        val css = sb.toString().takeIf { it.isNotBlank() } ?: return@withContext null
        readiumCssCache[cacheKey] = css
        css
    }

    suspend fun loadCustomFontsFromFolder(
        context: Context,
        folderUriStr: String?
    ): List<EpubEmbeddedFont> = withContext(Dispatchers.IO) {
        val cleanUri = folderUriStr?.trim().orEmpty()
        if (cleanUri.isBlank()) return@withContext emptyList()
        val treeUri = runCatching { Uri.parse(cleanUri) }.getOrNull() ?: return@withContext emptyList()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return@withContext emptyList()

        val cacheRoot = File(context.filesDir, "custom_fonts/${shortHash(cleanUri)}")
        cacheRoot.mkdirs()

        val found = mutableListOf<EpubEmbeddedFont>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        val liveFileNames = HashSet<String>()

        while (queue.isNotEmpty() && found.size < 64) {
            val (dirId, depth) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext() && found.size < 64) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < 1 && !name.startsWith(".")) {
                                queue.add(docId to (depth + 1))
                            }
                            continue
                        }
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext !in FONT_EXTS) continue
                        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        liveFileNames.add(safeName)
                        val cachedFile = File(cacheRoot, safeName)
                        val needsCopy = !cachedFile.exists() ||
                            cachedFile.length() < 128L ||
                            (size > 128L && cachedFile.length() != size)
                        if (needsCopy) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val copied = runCatching {
                                context.contentResolver.openInputStream(docUri)?.use { input ->
                                    cachedFile.outputStream().use { out -> input.copyTo(out) }
                                }
                                cachedFile.exists() && cachedFile.length() > 128L
                            }.getOrDefault(false)
                            if (!copied) continue
                        }
                        val (familyName, isBold, isItalic) = parseFontStyleFromFileName(name)
                        if (familyName.isNotBlank()) {
                            found.add(
                                EpubEmbeddedFont(
                                    familyName = familyName,
                                    filePath = cachedFile.absolutePath,
                                    isBold = isBold,
                                    isItalic = isItalic
                                )
                            )
                        }
                    }
                }
            }
        }

        if (liveFileNames.isNotEmpty()) {
            cacheRoot.listFiles()?.forEach { f ->
                if (f.name !in liveFileNames) runCatching { f.delete() }
            }
        }

        val sorted = found.sortedBy { it.familyName.lowercase() }
        memoryCacheByUri[cleanUri] = sorted
        sorted
    }

    internal fun parseFontStyleFromFileName(fileName: String): Triple<String, Boolean, Boolean> {
        val stem = fileName.substringBeforeLast('.').trim()
        val lower = stem.lowercase()
        val isBold = Regex("""(?:^|[-_\s])(bold|semibold|demibold|extrabold|black|heavy|bd)(?:$|[-_\s])""").containsMatchIn(lower) ||
            lower.endsWith("bolditalic") || lower.endsWith("boldoblique")
        val isItalic = Regex("""(?:^|[-_\s])(italic|oblique|slant|it)(?:$|[-_\s])""").containsMatchIn(lower) ||
            lower.endsWith("bolditalic") || lower.endsWith("boldoblique")
        val cleanedFamily = stem
            .replace(Regex("""[-_\s]*(BoldItalic|BoldOblique|SemiBold|DemiBold|ExtraBold|ExtraLight|UltraLight|Regular|Medium|Light|Thin|Black|Heavy|Bold|Italic|Oblique|Roman|Book|VariableFont[^\s]*)$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[-_]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { stem.replace(Regex("""[-_]+"""), " ").trim() }
        return Triple(cleanedFamily, isBold, isItalic)
    }

    private fun shortHash(input: String): String = runCatching {
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it) }
    }.getOrDefault("default")
}
