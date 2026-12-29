package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads user-provided `.ttf` and `.otf` font files from a SAF folder URI into a local cache
 * directory (`filesDir/custom_fonts/<hash>/`) off the main thread so [ReaderFontRegistry]
 * can build true multi-weight Compose [FontFamily] instances without main-thread disk IO.
 */
object CustomFontFolderLoader {

    private val FONT_EXTS = setOf("ttf", "otf")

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

        found.sortedBy { it.familyName.lowercase() }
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
