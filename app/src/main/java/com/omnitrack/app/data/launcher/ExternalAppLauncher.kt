package com.omnitrack.app.data.launcher

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ExternalAppLauncher {

    enum class LaunchKind {
        NUVIO,
        CHIMANEW,
        MOON_READER,
        EPUB_CHOOSER
    }

    data class LaunchAction(
        val label: String,
        val kind: LaunchKind
    )

    private val NUVIO_PACKAGES = listOf("com.nuvio.app", "com.nuviodebug.com")
    private val CHIMANEW_PACKAGES = listOf(
        "app.chimanew",
        "app.chimanew.dev",
        "app.chimanew.beta",
        "app.chimanew.foss",
        "app.chimanew.rt"
    )
    private val MOON_READER_PACKAGES = listOf(
        "com.flyersoft.moonreaderp",
        "com.flyersoft.moonreader"
    )

    @Volatile
    private var pendingNuvioMediaId: Long = -1L

    @Volatile
    private var pendingNuvioLaunchMs: Long = 0L

    @Volatile
    private var pendingReaderMediaId: Long = -1L

    @Volatile
    private var pendingReaderLaunchMs: Long = 0L

    @Volatile
    private var pendingChimanewMediaId: Long = -1L

    @Volatile
    private var pendingChimanewLaunchMs: Long = 0L

    private val installedCache = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private const val INSTALLED_CACHE_TTL_MS = 30_000L

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        val now = System.currentTimeMillis()
        installedCache[packageName]?.let { (cached, ts) ->
            if (now - ts < INSTALLED_CACHE_TTL_MS) return cached
        }
        val installed = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
        installedCache[packageName] = installed to now
        return installed
    }

    fun findInstalledNuvioPackage(context: Context): String? =
        NUVIO_PACKAGES.firstOrNull { isPackageInstalled(context, it) }

    fun findInstalledChimanewPackage(context: Context): String? =
        CHIMANEW_PACKAGES.firstOrNull { isPackageInstalled(context, it) }

    fun findInstalledMoonReaderPackage(context: Context): String? =
        MOON_READER_PACKAGES.firstOrNull { isPackageInstalled(context, it) }

    data class ResolvedDetailLaunch(
        val action: LaunchAction,
        val bestLocalEpub: LocalEpubFileEntity?,
        val primaryLocalEpubUri: String?,
        val isBuiltInEpubLaunch: Boolean
    )

    fun isReadableBookType(mediaType: MediaType): Boolean =
        mediaType == MediaType.BOOK || mediaType == MediaType.NOVEL || mediaType == MediaType.FANFICTION

    /**
     * Single source of truth for whether a Details page (or sibling swipe preview) shows a
     * primary Read / Watch action button. Guarantees:
     * - Non-book types (Show, Movie, Anime, Game, Comic, etc.) NEVER show a Read button.
     * - Books/Novels/Fanfiction NEVER show a Read button unless an EPUB is attached to that item.
     */
    fun resolveDetailLaunchAction(
        context: Context,
        item: MediaItemEntity,
        localEpubFiles: List<LocalEpubFileEntity>,
        watchedVolumes: Set<Int> = emptySet(),
        useBuiltInReaderByDefault: Boolean,
        showExternalLaunchButton: Boolean
    ): ResolvedDetailLaunch? {
        val isBookType = isReadableBookType(item.mediaType)
        val epubsForItem = if (isBookType) localEpubFiles.filter { it.mediaId == item.id } else emptyList()
        val bestEpub = if (isBookType) {
            selectBestLocalEpub(epubsForItem, watchedVolumes, preferredUri = item.localEpubUri)
        } else null
        val primaryUri = if (isBookType) {
            bestEpub?.uri ?: item.localEpubUri?.takeIf { it.isNotBlank() }
        } else null
        val hasAttachedEpub = !primaryUri.isNullOrBlank()
        val isBuiltIn = isBookType && hasAttachedEpub && useBuiltInReaderByDefault

        if (isBuiltIn) {
            val volLabel = if (epubsForItem.size > 1) {
                bestEpub?.volumeLabel?.takeIf { it.isNotBlank() }
                    ?: bestEpub?.volumeNumber?.let { "Vol. $it" }
            } else null
            return ResolvedDetailLaunch(
                action = LaunchAction(
                    label = if (volLabel != null) "Read $volLabel" else "Read",
                    kind = LaunchKind.EPUB_CHOOSER
                ),
                bestLocalEpub = bestEpub,
                primaryLocalEpubUri = primaryUri,
                isBuiltInEpubLaunch = true
            )
        }
        if (!showExternalLaunchButton) return null
        val base = primaryLaunchAction(context, item, hasAttachedEpub = hasAttachedEpub) ?: return null
        val labeled = if (isBookType &&
            (base.kind == LaunchKind.MOON_READER || base.kind == LaunchKind.EPUB_CHOOSER) &&
            epubsForItem.size > 1
        ) {
            val volLabel = bestEpub?.volumeLabel?.takeIf { it.isNotBlank() }
                ?: bestEpub?.volumeNumber?.let { "Vol. $it" }
            if (volLabel != null) {
                val suffix = if (base.kind == LaunchKind.MOON_READER) "in Moon+ Reader" else ""
                base.copy(label = "Read $volLabel $suffix".trim())
            } else base
        } else base
        return ResolvedDetailLaunch(
            action = labeled,
            bestLocalEpub = bestEpub,
            primaryLocalEpubUri = primaryUri,
            isBuiltInEpubLaunch = false
        )
    }

    fun primaryLaunchAction(
        context: Context,
        item: MediaItemEntity,
        hasAttachedEpub: Boolean = !item.localEpubUri.isNullOrBlank()
    ): LaunchAction? {
        return when (item.mediaType) {
            MediaType.MOVIE, MediaType.SHOW, MediaType.ANIME -> {
                if (findInstalledNuvioPackage(context) != null) {
                    LaunchAction("Watch in Nuvio", LaunchKind.NUVIO)
                } else null
            }
            MediaType.MANGA -> {
                if (findInstalledChimanewPackage(context) != null) {
                    LaunchAction("Read in Chimanew", LaunchKind.CHIMANEW)
                } else null
            }
            MediaType.NOVEL, MediaType.BOOK, MediaType.FANFICTION -> {
                if (!hasAttachedEpub) {
                    null
                } else if (findInstalledMoonReaderPackage(context) != null) {
                    LaunchAction("Read in Moon+ Reader", LaunchKind.MOON_READER)
                } else {
                    LaunchAction("Open EPUB", LaunchKind.EPUB_CHOOSER)
                }
            }
            else -> null
        }
    }

    fun launch(context: Context, item: MediaItemEntity, kind: LaunchKind): Boolean {
        return when (kind) {
            LaunchKind.NUVIO -> launchInNuvio(context, item)
            LaunchKind.CHIMANEW -> launchInChimanew(context, item)
            LaunchKind.MOON_READER -> launchInMoonReader(context, item, preferMoonReader = true)
            LaunchKind.EPUB_CHOOSER -> launchInMoonReader(context, item, preferMoonReader = false)
        }
    }

    fun launchInNuvio(context: Context, item: MediaItemEntity): Boolean {
        val pkg = findInstalledNuvioPackage(context)
        // CRITICAL: Nuvio expects "movie" or "series" — never pass "anime".
        val nuvioType = when (item.mediaType) {
            MediaType.MOVIE -> "movie"
            MediaType.ANIME -> if ((item.totalProgress ?: 0.0) == 1.0) "movie" else "series"
            else -> "series"
        }
        val cleanImdb = item.imdbId?.trim()?.takeIf { it.startsWith("tt") }
        val metaId = cleanImdb ?: item.tmdbId?.let { "tmdb:$it" }

        val launched = if (metaId != null) {
            val uri = Uri.parse("nuvio://meta?type=$nuvioType&id=${Uri.encode(metaId)}")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                if (pkg != null) setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(intent)
                true
            }.getOrElse {
                // Retry without explicit package in case of alternate flavor
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }.getOrDefault(false)
            }
        } else if (pkg != null) {
            runCatching {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?: return false
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        if (launched && item.id > 0L) {
            pendingNuvioMediaId = item.id
            pendingNuvioLaunchMs = System.currentTimeMillis()
        }
        return launched
    }

    suspend fun launchInChimanewAsync(
        context: Context,
        item: MediaItemEntity,
        onResolvedMangaId: (Long) -> Unit = {}
    ): Boolean {
        val existingId = item.chimanewMangaId?.takeIf { it > 0L }
        val resolvedId = existingId ?: com.omnitrack.app.data.chimanew.ChimanewBridgeManager
            .resolveMangaIdOffMainThread(context, item)
        if (existingId == null && resolvedId != null && resolvedId > 0L) {
            onResolvedMangaId(resolvedId)
        }
        return withContext(Dispatchers.Main) {
            if (resolvedId != null && resolvedId > 0L) {
                if (launchChimanewMangaId(context, resolvedId, item.title, mediaId = item.id)) {
                    return@withContext true
                }
            }
            val pkg = findInstalledChimanewPackage(context) ?: return@withContext false
            val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(pkg)
                putExtra(SearchManager.QUERY, item.title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launchedSearch = runCatching { context.startActivity(searchIntent); true }.getOrDefault(false)
            if (launchedSearch) {
                markPendingChimanewReturn(item.id)
                return@withContext true
            }
            val launchedApp = runCatching {
                val fallback = context.packageManager.getLaunchIntentForPackage(pkg)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?: return@runCatching false
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
            if (launchedApp) markPendingChimanewReturn(item.id)
            launchedApp
        }
    }

    fun launchInChimanew(context: Context, item: MediaItemEntity): Boolean {
        val mangaId = item.chimanewMangaId?.takeIf { it > 0L }
            ?: resolveChimanewMangaIdFromBridge(context, item)
        if (mangaId != null && mangaId > 0L) {
            if (launchChimanewMangaId(context, mangaId, item.title, mediaId = item.id)) return true
        }
        val pkg = findInstalledChimanewPackage(context) ?: return false
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, item.title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(searchIntent); true }.getOrDefault(false)) {
            markPendingChimanewReturn(item.id)
            return true
        }
        val launchedFallback = runCatching {
            val fallback = context.packageManager.getLaunchIntentForPackage(pkg)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?: return false
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
        if (launchedFallback) markPendingChimanewReturn(item.id)
        return launchedFallback
    }

    private fun resolveChimanewMangaIdFromBridge(context: Context, item: MediaItemEntity): Long? {
        val pkg = findInstalledChimanewPackage(context) ?: return null
        val providerUri = Uri.parse("content://$pkg.omnitrack.bridge/library")
        val targetTitles = buildSet {
            add(normalizeSimpleTitle(item.title))
            item.nativeTitle?.let { add(normalizeSimpleTitle(it)) }
            item.searchAliases?.split("|")?.forEach { add(normalizeSimpleTitle(it)) }
        }.filter { it.isNotBlank() }.toSet()

        return runCatching {
            context.contentResolver.query(providerUri, null, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex("manga_id")
                val titleIdx = c.getColumnIndex("title")
                val malIdx = c.getColumnIndex("mal_id")
                val alIdx = c.getColumnIndex("anilist_id")
                val muIdx = c.getColumnIndex("mangaupdates_id")
                val bgmIdx = c.getColumnIndex("bangumi_id")
                var titleMatchId: Long? = null
                while (c.moveToNext()) {
                    val mId = if (idIdx >= 0) c.getLong(idIdx) else 0L
                    if (mId <= 0L) continue
                    val mal = if (malIdx >= 0) c.getString(malIdx)?.toLongOrNull() else null
                    val al = if (alIdx >= 0) c.getString(alIdx)?.toLongOrNull() else null
                    val mu = if (muIdx >= 0) c.getString(muIdx)?.takeIf { it.isNotBlank() } else null
                    val bgm = if (bgmIdx >= 0) c.getString(bgmIdx)?.toLongOrNull() else null
                    if ((item.anilistId != null && al == item.anilistId) ||
                        (item.malId != null && mal == item.malId) ||
                        (!item.mangaUpdatesId.isNullOrBlank() && mu == item.mangaUpdatesId) ||
                        (item.bangumiId != null && bgm == item.bangumiId)
                    ) {
                        return@use mId
                    }
                    if (titleMatchId == null && titleIdx >= 0) {
                        val normTitle = normalizeSimpleTitle(c.getString(titleIdx).orEmpty())
                        if (normTitle.isNotBlank() && normTitle in targetTitles) {
                            titleMatchId = mId
                        }
                    }
                }
                titleMatchId
            }
        }.getOrNull()
    }

    private fun normalizeSimpleTitle(raw: String): String =
        raw.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    fun launchChimanewMangaId(
        context: Context,
        mangaId: Long,
        fallbackTitle: String = "",
        mediaId: Long = -1L
    ): Boolean {
        val pkg = findInstalledChimanewPackage(context) ?: return false
        if (mangaId > 0L) {
            val launchComponent = context.packageManager.getLaunchIntentForPackage(pkg)?.component
            val directIntent = Intent("eu.kanade.tachiyomi.SHOW_MANGA").apply {
                if (launchComponent != null) {
                    component = launchComponent
                } else {
                    setClassName(pkg, "eu.kanade.tachiyomi.ui.main.MainActivity")
                }
                putExtra("manga", mangaId)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            if (runCatching { context.startActivity(directIntent); true }.getOrDefault(false)) {
                markPendingChimanewReturn(mediaId)
                return true
            }
        }
        if (fallbackTitle.isNotBlank()) {
            val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(pkg)
                putExtra(SearchManager.QUERY, fallbackTitle)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(searchIntent); true }.getOrDefault(false)) {
                markPendingChimanewReturn(mediaId)
                return true
            }
        }
        return false
    }

    fun launchInMoonReader(
        context: Context,
        item: MediaItemEntity,
        preferMoonReader: Boolean = true
    ): Boolean {
        val epubUriStr = item.localEpubUri?.trim()?.takeIf { it.isNotBlank() }
        if (epubUriStr != null) {
            return launchEpubUri(
                context = context,
                uriString = epubUriStr,
                preferMoonReader = preferMoonReader,
                mediaId = item.id
            )
        }
        val moonPkg = if (preferMoonReader) findInstalledMoonReaderPackage(context) else null
        if (moonPkg != null) {
            val launched = runCatching {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(moonPkg)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?: return false
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (launched && item.id > 0L) {
                pendingReaderMediaId = item.id
                pendingReaderLaunchMs = System.currentTimeMillis()
            }
            return launched
        }
        return false
    }

    private fun resolveRealStoragePath(uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return uri.path?.takeIf { it.isNotBlank() }
        }
        if (!uri.scheme.equals("content", ignoreCase = true)) return null
        if (uri.authority != "com.android.externalstorage.documents") return null
        val docId = runCatching { android.provider.DocumentsContract.getDocumentId(uri) }.getOrNull()
            ?: uri.path?.substringAfter("/document/", "")?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) }
            ?: return null
        if (!docId.contains(':')) return null
        val volume = docId.substringBefore(':')
        val relPath = docId.substringAfter(':').trimStart('/')
        if (relPath.isBlank()) return null
        return if (volume.equals("primary", ignoreCase = true)) {
            "/sdcard/$relPath"
        } else {
            "/storage/$volume/$relPath"
        }
    }

    fun launchEpubUri(
        context: Context,
        uriString: String,
        preferMoonReader: Boolean = true,
        mediaId: Long = -1L
    ): Boolean {
        val moonPkg = if (preferMoonReader) findInstalledMoonReaderPackage(context) else null
        val uri = Uri.parse(uriString)
        val realStoragePath = if (moonPkg != null) resolveRealStoragePath(uri) else null
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/epub+zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (moonPkg != null) {
                setPackage(moonPkg)
                if (!realStoragePath.isNullOrBlank()) {
                    // Opens the exact shelf book in Moon+ Reader without copying to attachments
                    // or triggering the "Save book?" prompt on close.
                    putExtra("bookFile", realStoragePath)
                    putExtra("fromWidget", true)
                }
            }
        }
        val launched = runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrElse {
            val chooserIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/epub+zip")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(chooserIntent)
                true
            }.getOrDefault(false)
        }
        if (launched && mediaId > 0L) {
            pendingReaderMediaId = mediaId
            pendingReaderLaunchMs = System.currentTimeMillis()
        }
        return launched
    }

    /**
     * Picks the smartest volume to open when the user taps the top Read button:
     * 1) Explicitly pinned volume
     * 2) Currently in progress in either built-in reader or Moon+ (0.5%..94.9%), preferring most recently read
     * 3) Preferred URI (if provided and valid)
     * 4) First unread volume (not >=95% and not marked read in OmniTrack)
     * 5) First linked local EPUB
     */
    fun selectBestLocalEpub(
        epubs: List<LocalEpubFileEntity>,
        watchedVolumeNumbers: Set<Int> = emptySet(),
        preferredUri: String? = null
    ): LocalEpubFileEntity? {
        if (epubs.isEmpty()) return null
        epubs.firstOrNull { it.isPinned }?.let { return it }
        val inProgress = epubs
            .filter { maxOf(it.readerProgressPercent, it.moonProgressPercent ?: 0f) in 0.5f..94.9f }
            .maxByOrNull { maxOf(it.readerLastOpenedMs, it.moonLastReadMs ?: 0L) }
        if (inProgress != null) return inProgress
        if (!preferredUri.isNullOrBlank()) {
            epubs.firstOrNull { it.uri == preferredUri }?.let { return it }
        }
        val nextUnread = epubs.firstOrNull { epub ->
            val pct = maxOf(epub.readerProgressPercent, epub.moonProgressPercent ?: 0f)
            val volWatched = epub.volumeNumber != null && epub.volumeNumber in watchedVolumeNumbers
            pct < 95f && !volWatched
        }
        return nextUnread ?: epubs.first()
    }

    fun markPendingChimanewReturn(mediaId: Long) {
        if (mediaId > 0L) {
            pendingChimanewMediaId = mediaId
            pendingChimanewLaunchMs = System.currentTimeMillis()
        }
    }

    fun consumePendingChimanewReturn(mediaId: Long): Boolean {
        if (mediaId <= 0L || pendingChimanewMediaId != mediaId) return false
        val elapsedMs = System.currentTimeMillis() - pendingChimanewLaunchMs
        if (elapsedMs < 1_500L) return false
        pendingChimanewMediaId = -1L
        pendingChimanewLaunchMs = 0L
        return elapsedMs <= 4L * 60L * 60L * 1000L
    }

    fun consumePendingReaderReturn(mediaId: Long): Boolean {
        if (mediaId <= 0L || pendingReaderMediaId != mediaId) return false
        val elapsedMs = System.currentTimeMillis() - pendingReaderLaunchMs
        if (elapsedMs < 2_000L) return false
        pendingReaderMediaId = -1L
        pendingReaderLaunchMs = 0L
        return elapsedMs <= 4L * 60L * 60L * 1000L
    }

    /**
     * Returns true once if the user recently launched Nuvio for [mediaId] and returned to OmniTrack
     * after at least 2 seconds (and within 4 hours).
     */
    fun consumePendingNuvioReturn(mediaId: Long): Boolean {
        if (mediaId <= 0L || pendingNuvioMediaId != mediaId) return false
        val elapsedMs = System.currentTimeMillis() - pendingNuvioLaunchMs
        if (elapsedMs < 2_000L) return false
        pendingNuvioMediaId = -1L
        pendingNuvioLaunchMs = 0L
        return elapsedMs <= 4L * 60L * 60L * 1000L
    }
}
