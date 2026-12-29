package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class CustomFontFamilyInfo(
    val familyName: String,
    val variantCount: Int,
    val fromImported: Boolean,
    val fromFolder: Boolean
)

data class FontImportResult(
    val importedCount: Int,
    val skippedCount: Int,
    val importedFamilies: List<String>
)

/**
 * Unified custom font manager supporting both:
 * 1. Direct multi-file `.ttf` / `.otf` imports copied into `filesDir/custom_fonts/imported/`
 * 2. Linked SAF font folders cached under `filesDir/custom_fonts/<hash>/`
 *
 * All disk IO runs off the main thread; an in-memory cache + [changeVersion] flow keep
 * Native reader, Readium, Reader Settings, and Typography sheets reactive with zero flicker.
 */
object CustomFontFolderLoader {

    private val FONT_EXTS = setOf("ttf", "otf")
    private val memoryCacheByUri = ConcurrentHashMap<String, List<EpubEmbeddedFont>>()
    @Volatile
    private var cachedImportedFonts: List<EpubEmbeddedFont> = emptyList()
    private val readiumCssCache = ConcurrentHashMap<String, String>()
    private val _changeVersion = MutableStateFlow(0L)
    val changeVersion: StateFlow<Long> = _changeVersion.asStateFlow()

    private fun importedDir(context: Context): File =
        File(context.filesDir, "custom_fonts/imported").apply { mkdirs() }

    private fun folderCacheDir(context: Context, cleanUri: String): File =
        File(context.filesDir, "custom_fonts/${shortHash(cleanUri)}")

    private fun bumpChangeVersion() {
        readiumCssCache.clear()
        _changeVersion.value = _changeVersion.value + 1L
    }

    /** Instant in-memory lookup so Reader Settings and Typography show custom fonts on frame 0. */
    fun getCachedFonts(
        folderUriStr: String?,
        hiddenFamilies: Set<String> = emptySet()
    ): List<EpubEmbeddedFont> {
        val cleanUri = folderUriStr?.trim().orEmpty()
        val folderFonts = if (cleanUri.isBlank()) emptyList() else memoryCacheByUri[cleanUri].orEmpty()
        return mergeCustomFonts(cachedImportedFonts, folderFonts, hiddenFamilies)
    }

    /**
     * Imports one or multiple user-picked `.ttf` / `.otf` font files into app-internal storage.
     * Replaces existing files with the same sanitized name cleanly without duplicating entries.
     */
    suspend fun importFontFiles(
        context: Context,
        uris: List<Uri>
    ): FontImportResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext FontImportResult(0, 0, emptyList())
        val dir = importedDir(context)
        var importedCount = 0
        var skippedCount = 0
        val importedFamilies = LinkedHashSet<String>()

        for (uri in uris) {
            val rawName = resolveDisplayName(context, uri)
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes == null || bytes.size <= 128 || bytes.size > 16 * 1024 * 1024) {
                skippedCount++
                continue
            }
            val detectedExt = detectValidFontExtension(rawName, bytes)
            if (detectedExt == null) {
                skippedCount++
                continue
            }
            val baseName = rawName.ifBlank { "CustomFont_${shortHash(uri.toString())}.$detectedExt" }
            val normalizedName = if (baseName.substringAfterLast('.', "").lowercase() in FONT_EXTS) {
                baseName
            } else {
                "$baseName.$detectedExt"
            }
            val safeName = normalizedName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destFile = File(dir, safeName)
            val written = runCatching {
                destFile.writeBytes(bytes)
                destFile.exists() && destFile.length() > 128L
            }.getOrDefault(false)
            if (written) {
                importedCount++
                val (family, _, _) = parseFontStyleFromFileName(normalizedName)
                if (family.isNotBlank()) importedFamilies.add(family)
            } else {
                skippedCount++
            }
        }

        if (importedCount > 0) {
            cachedImportedFonts = scanImportedDirectory(dir)
            bumpChangeVersion()
        }
        FontImportResult(
            importedCount = importedCount,
            skippedCount = skippedCount,
            importedFamilies = importedFamilies.toList()
        )
    }

    /**
     * Removes one or multiple font families.
     * - Directly imported variants are deleted from internal storage (original Downloads files untouched).
     * - Linked-folder variants are NOT deleted from the user's phone; their lowercase family names are
     *   returned so the caller can persist them in `ReaderThemeSettings.hiddenCustomFontFamilies`.
     */
    suspend fun removeFontFamilies(
        context: Context,
        familyNames: Collection<String>,
        folderUriStr: String?
    ): Set<String> = withContext(Dispatchers.IO) {
        val targetNorms = familyNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        if (targetNorms.isEmpty()) return@withContext emptySet()

        val dir = importedDir(context)
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val (family, _, _) = parseFontStyleFromFileName(file.name)
            if (family.trim().lowercase() in targetNorms) {
                runCatching { file.delete() }
            }
        }
        cachedImportedFonts = scanImportedDirectory(dir)

        val cleanUri = folderUriStr?.trim().orEmpty()
        val folderFonts = if (cleanUri.isBlank()) {
            emptyList()
        } else {
            memoryCacheByUri[cleanUri] ?: scanLinkedFolder(context, cleanUri)
        }
        val folderNormsToHide = folderFonts
            .map { it.familyName.trim().lowercase() }
            .filterTo(LinkedHashSet()) { it in targetNorms }

        bumpChangeVersion()
        folderNormsToHide
    }

    suspend fun disconnectFontFolderCache(
        context: Context,
        folderUriStr: String?
    ) = withContext(Dispatchers.IO) {
        val cleanUri = folderUriStr?.trim().orEmpty()
        if (cleanUri.isNotBlank()) {
            memoryCacheByUri.remove(cleanUri)
            runCatching { folderCacheDir(context, cleanUri).deleteRecursively() }
        }
        bumpChangeVersion()
    }

    suspend fun listAllCustomFontFamilies(
        context: Context,
        folderUriStr: String?,
        hiddenFamilies: Set<String> = emptySet()
    ): List<CustomFontFamilyInfo> = withContext(Dispatchers.IO) {
        val imported = scanImportedDirectory(importedDir(context)).also { cachedImportedFonts = it }
        val cleanUri = folderUriStr?.trim().orEmpty()
        val folder = if (cleanUri.isBlank()) emptyList() else scanLinkedFolder(context, cleanUri)
        buildFamilyInfoList(imported, folder, hiddenFamilies)
    }

    /**
     * Builds inline `@font-face` CSS (base64 data URIs) for a user-selected custom font family so
     * Readium's sandboxed WebView renders custom `.ttf`/`.otf` fonts reliably across all weights.
     */
    suspend fun buildReadiumFontFaceCss(
        context: Context,
        folderUriStr: String?,
        selectedFontName: String?,
        hiddenFamilies: Set<String> = emptySet()
    ): String? = withContext(Dispatchers.IO) {
        val cleanUri = folderUriStr?.trim().orEmpty()
        val targetName = selectedFontName?.trim().orEmpty()
        if (targetName.isBlank()) return@withContext null
        if (targetName.uppercase() in setOf("EPUB_DEFAULT", "SERIF", "SANS", "MONOSPACE")) return@withContext null
        val cacheKey = "${_changeVersion.value}|$cleanUri|${targetName.lowercase()}|${hiddenFamilies.size}"
        readiumCssCache[cacheKey]?.let { return@withContext it }

        val fonts = loadCustomFontsFromFolder(context, cleanUri, hiddenFamilies)
        val matching = fonts.filter { it.familyName.equals(targetName, ignoreCase = true) }
        if (matching.isEmpty()) return@withContext null

        val sb = StringBuilder()
        for (variant in matching) {
            val file = File(variant.filePath)
            if (!file.exists() || file.length() <= 128L || file.length() > 16L * 1024L * 1024L) continue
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
        folderUriStr: String?,
        hiddenFamilies: Set<String> = emptySet()
    ): List<EpubEmbeddedFont> = withContext(Dispatchers.IO) {
        val imported = scanImportedDirectory(importedDir(context)).also { cachedImportedFonts = it }
        val cleanUri = folderUriStr?.trim().orEmpty()
        val folderFonts = if (cleanUri.isBlank()) emptyList() else scanLinkedFolder(context, cleanUri)
        mergeCustomFonts(imported, folderFonts, hiddenFamilies)
    }

    private fun scanImportedDirectory(dir: File): List<EpubEmbeddedFont> {
        if (!dir.exists()) return emptyList()
        val found = mutableListOf<EpubEmbeddedFont>()
        dir.listFiles()?.forEach { file ->
            if (!file.isFile || file.length() <= 128L) return@forEach
            val ext = file.extension.lowercase()
            if (ext !in FONT_EXTS) return@forEach
            val (familyName, isBold, isItalic) = parseFontStyleFromFileName(file.name)
            if (familyName.isNotBlank()) {
                found.add(
                    EpubEmbeddedFont(
                        familyName = familyName,
                        filePath = file.absolutePath,
                        isBold = isBold,
                        isItalic = isItalic
                    )
                )
            }
        }
        return found.sortedBy { it.familyName.lowercase() }
    }

    private fun scanLinkedFolder(
        context: Context,
        cleanUri: String
    ): List<EpubEmbeddedFont> {
        val treeUri = runCatching { Uri.parse(cleanUri) }.getOrNull() ?: return emptyList()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()

        val cacheRoot = folderCacheDir(context, cleanUri).apply { mkdirs() }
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
        return sorted
    }

    internal fun mergeCustomFonts(
        imported: List<EpubEmbeddedFont>,
        folderFonts: List<EpubEmbeddedFont>,
        hiddenFamilies: Set<String>
    ): List<EpubEmbeddedFont> {
        val hiddenNorms = hiddenFamilies.mapTo(HashSet()) { it.trim().lowercase() }
        val byKey = LinkedHashMap<String, EpubEmbeddedFont>()
        for (font in imported) {
            val key = "${font.familyName.trim().lowercase()}|${font.isBold}|${font.isItalic}"
            byKey[key] = font
        }
        for (font in folderFonts) {
            val norm = font.familyName.trim().lowercase()
            if (norm in hiddenNorms) continue
            val key = "$norm|${font.isBold}|${font.isItalic}"
            byKey.putIfAbsent(key, font)
        }
        return byKey.values.sortedBy { it.familyName.lowercase() }
    }

    internal fun buildFamilyInfoList(
        imported: List<EpubEmbeddedFont>,
        folderFonts: List<EpubEmbeddedFont>,
        hiddenFamilies: Set<String>
    ): List<CustomFontFamilyInfo> {
        val hiddenNorms = hiddenFamilies.mapTo(HashSet()) { it.trim().lowercase() }
        val visibleFolder = folderFonts.filter { it.familyName.trim().lowercase() !in hiddenNorms }
        val importedByNorm = imported.groupBy { it.familyName.trim().lowercase() }
        val folderByNorm = visibleFolder.groupBy { it.familyName.trim().lowercase() }
        val allNorms = (importedByNorm.keys + folderByNorm.keys).distinct()
        return allNorms.map { norm ->
            val imp = importedByNorm[norm].orEmpty()
            val fld = folderByNorm[norm].orEmpty()
            val displayName = imp.firstOrNull()?.familyName ?: fld.first().familyName
            val variantKeys = (imp + fld).mapTo(HashSet()) { "${it.isBold}|${it.isItalic}" }
            CustomFontFamilyInfo(
                familyName = displayName,
                variantCount = variantKeys.size,
                fromImported = imp.isNotEmpty(),
                fromFolder = fld.isNotEmpty()
            )
        }.sortedBy { it.familyName.lowercase() }
    }

    /** If the user removes the font they're currently reading with, fall back cleanly to Book default. */
    internal fun resolveActiveFontAfterRemoval(
        currentOverrideFontName: String?,
        removedFamilies: Collection<String>
    ): String? {
        val active = currentOverrideFontName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val removedNorms = removedFamilies.mapTo(HashSet()) { it.trim().lowercase() }
        return if (active.lowercase() in removedNorms) null else currentOverrideFontName
    }

    internal fun detectValidFontExtension(fileName: String, bytes: ByteArray): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in FONT_EXTS) return ext
        if (bytes.size < 4) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // OpenType CFF ('OTTO')
        if (b0 == 0x4F && b1 == 0x54 && b2 == 0x54 && b3 == 0x4F) return "otf"
        // TrueType (0x00010000, 'true', or 'ttcf')
        val isTtfHeader = (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) ||
            (b0 == 0x74 && b1 == 0x72 && b2 == 0x75 && b3 == 0x65) ||
            (b0 == 0x74 && b1 == 0x74 && b2 == 0x63 && b3 == 0x66)
        return if (isTtfHeader) "ttf" else null
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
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
