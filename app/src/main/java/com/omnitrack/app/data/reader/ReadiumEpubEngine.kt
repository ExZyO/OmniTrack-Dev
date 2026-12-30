package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.TransformingResource
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

data class EpubTocNode(
    val title: String,
    val href: String,
    val chapterIndex: Int,
    val depth: Int,
    val children: List<EpubTocNode> = emptyList(),
    val anchorId: String? = null
)

internal interface EpubContainerSource : AutoCloseable {
    val title: String
    val author: String?
    val synopsis: String?
    val readingOrderHrefs: List<String>
    val tocTitleByHref: Map<String, String>
    val tocTree: List<EpubTocNode>
    val cssHrefs: List<String>
    val fontHrefs: List<String>
    val coverHref: String?

    suspend fun readText(href: String): String?
    suspend fun readBytes(href: String): ByteArray?
}

internal object ReadiumEpubEngine {

    /**
     * Dummy factory for process-death restoration: EpubNavigatorFragment has
     * no no-arg constructor, so restoring it would crash. Returns a plain
     * Fragment for it; the spike screen removes the dummy by tag and adds a
     * real navigator once the Publication is reopened. Shared by MainActivity
     * (installed before super.onCreate) and the spike screen teardown (reset
     * after exit so the factory never retains a closed Publication).
     */
    /**
     * Lightweight placeholder fragment returned on process-death restoration for
     * EpubNavigatorFragment (which lacks a no-arg constructor). Provides a real empty
     * FrameLayout view so even if FragmentManager reaches onStart before removal,
     * child fragment restoration can never throw "Fragment ... does not have a view".
     */
    class DummyReadiumNavigatorFragment : androidx.fragment.app.Fragment() {
        override fun onCreateView(
            inflater: android.view.LayoutInflater,
            container: android.view.ViewGroup?,
            savedInstanceState: android.os.Bundle?
        ): android.view.View = android.widget.FrameLayout(requireContext())
    }

    fun createDummyNavigatorFactory(): androidx.fragment.app.FragmentFactory =
        object : androidx.fragment.app.FragmentFactory() {
            override fun instantiate(
                classLoader: ClassLoader,
                className: String
            ): androidx.fragment.app.Fragment {
                return if (className ==
                    "org.readium.r2.navigator.epub.EpubNavigatorFragment"
                ) {
                    DummyReadiumNavigatorFragment()
                } else {
                    super.instantiate(classLoader, className)
                }
            }
        }

    @Volatile
    private var cachedHttpClient: DefaultHttpClient? = null

    private fun httpClient(): DefaultHttpClient {
        return cachedHttpClient ?: synchronized(this) {
            cachedHttpClient ?: DefaultHttpClient().also { cachedHttpClient = it }
        }
    }

    suspend fun open(context: Context, localEpubFile: File): EpubContainerSource? {
        return runCatching {
            val appContext = context.applicationContext
            val client = httpClient()
            val assetRetriever = AssetRetriever(
                contentResolver = appContext.contentResolver,
                httpClient = client
            )
            val parser = DefaultPublicationParser(
                context = appContext,
                httpClient = client,
                assetRetriever = assetRetriever,
                pdfFactory = null
            )
            val opener = PublicationOpener(publicationParser = parser)
            val asset = assetRetriever.retrieve(localEpubFile).getOrNull() ?: return null
            val publication = opener.open(asset, allowUserInteraction = false).getOrNull()
                ?: run {
                    asset.close()
                    return null
                }
            ReadiumPublicationSource(publication)
        }.getOrNull()
    }

    /**
     * Phase 0 spike: open the raw Readium [Publication] for EpubNavigatorFragment.
     * Caller owns it and MUST close it (after detaching the navigator fragment,
     * see upstream bug #835). Returns null on any failure; never throws.
     */
    suspend fun openPublication(context: Context, localEpubFile: File): Publication? =
        openPublication(context, localEpubFile, transformConfig = null)

    /**
     * As [openPublication], but when [transformConfig] is non-null the
     * publication container is wrapped in an [XhtmlTransformingContainer] that
     * rewrites XHTML resources via [ReadiumXhtmlTransformer] (replace rules,
     * Balanced CSS, image-tap script). Non-XHTML resources pass through
     * untouched. A null config keeps the original untransformed behaviour.
     */
    @Volatile
    var lastOpenError: String? = null
        private set

    suspend fun openPublication(
        context: Context,
        localEpubFile: File,
        transformConfig: ReadiumTransformConfig?
    ): Publication? {
        lastOpenError = null
        return runCatching {
            val appContext = context.applicationContext
            val client = httpClient()
            val assetRetriever = AssetRetriever(
                contentResolver = appContext.contentResolver,
                httpClient = client
            )
            val parser = DefaultPublicationParser(
                context = appContext,
                httpClient = client,
                assetRetriever = assetRetriever,
                pdfFactory = null
            )
            val opener = PublicationOpener(publicationParser = parser)
            suspend fun tryOpenFile(file: File): Publication? {
                val assetTry = assetRetriever.retrieve(file)
                val asset = assetTry.getOrNull() ?: run {
                    val err = (assetTry as? Try.Failure)?.value?.message ?: assetTry.toString()
                    lastOpenError = "Asset retrieval failed: $err"
                    AppLogger.e("ReadiumEngine", "retrieve failed for ${file.name}: $err")
                    return null
                }
                // Upstream bug #853: pass onCreatePublication to open(), not the
                // PublicationOpener constructor — the constructor callback may
                // never fire (or be shadowed), silently dropping the transform.
                val openTry = opener.open(
                    asset,
                    allowUserInteraction = false,
                    onCreatePublication = {
                        // Always wrap with SafeResourceContainer so Chromium WebView's
                        // ThreadPoolForeg threads can never throw uncaught
                        // IllegalStateException("zip file closed") across JNI during teardown.
                        if (container !is SafeResourceContainer) {
                            val transformed = if (transformConfig != null &&
                                container !is XhtmlTransformingContainer
                            ) {
                                // onCreatePublication may run twice for one open
                                // (upstream bug #853); never stack a second wrapper.
                                XhtmlTransformingContainer(container, transformConfig)
                            } else {
                                container
                            }
                            container = SafeResourceContainer(transformed)
                        }
                    }
                )
                return openTry.getOrNull() ?: run {
                    val err = (openTry as? Try.Failure)?.value?.message ?: openTry.toString()
                    lastOpenError = "EPUB open failed: $err"
                    AppLogger.e("ReadiumEngine", "open failed for ${file.name}: $err")
                    asset.close()
                    null
                }
            }

            tryOpenFile(localEpubFile)?.let { return@runCatching it }
            // Fallback for EPUBs with malformed META-INF/container.xml (e.g. trailing junk after </container>)
            // or non-standard ZIP structure: sanitize into a cached sibling repaired EPUB and retry once.
            val repaired = repairEpubContainerIfNeeded(localEpubFile)
            if (repaired != null) {
                AppLogger.i("ReadiumEngine", "Retrying open with sanitized container for ${localEpubFile.name}")
                tryOpenFile(repaired)?.let {
                    lastOpenError = null
                    return@runCatching it
                }
            }
            null
        }.onFailure { t ->
            lastOpenError = t.message ?: t.javaClass.simpleName
            AppLogger.e("ReadiumEngine", "exception opening ${localEpubFile.name}: ${t.message}", t)
        }.getOrNull()
    }

    /**
     * Pure-JVM sanitizer for malformed `META-INF/container.xml` (e.g. trailing bytes after `</container>`,
     * leading garbage/BOM, or invalid XML). Returns sanitized UTF-8 XML if repair was needed, or null if clean.
     */
    internal fun sanitizeContainerXml(rawXml: String, discoveredOpfPath: String? = null): String? {
        val stripped = rawXml.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val closeTag = "</container>"
        val closeIdx = stripped.indexOf(closeTag, ignoreCase = true)
        if (closeIdx >= 0) {
            val startIdx = stripped.indexOf('<').coerceAtLeast(0)
            val trimmed = stripped.substring(startIdx, closeIdx + closeTag.length)
            if (trimmed != rawXml.trim()) {
                return trimmed
            }
        }
        // If still broken or missing rootfile, synthesize a clean standard container.xml
        val opf = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(stripped)?.groupValues?.getOrNull(1)
            ?: discoveredOpfPath
            ?: return null
        return """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="$opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
    }

    private fun repairEpubContainerIfNeeded(sourceFile: File): File? {
        return runCatching {
            val repairedFile = File(sourceFile.parentFile ?: return null, "book_repaired_v1.epub")
            if (repairedFile.exists() && repairedFile.length() > 0L &&
                repairedFile.lastModified() >= sourceFile.lastModified()
            ) {
                return repairedFile
            }
            java.util.zip.ZipFile(sourceFile).use { zf ->
                val containerEntry = zf.getEntry("META-INF/container.xml")
                val rawContainer = containerEntry?.let { zf.getInputStream(it).bufferedReader(Charsets.UTF_8).use { r -> r.readText() } }
                val opfEntryName = zf.entries().asSequence()
                    .map { it.name }
                    .firstOrNull { it.endsWith(".opf", ignoreCase = true) }
                val fixedContainer = if (rawContainer != null) {
                    sanitizeContainerXml(rawContainer, opfEntryName)
                } else if (opfEntryName != null) {
                    sanitizeContainerXml("", opfEntryName)
                } else null
                if (fixedContainer == null) return null

                val tmpFile = File(repairedFile.parentFile, "book_repaired_v1.epub.tmp")
                val buf = ByteArray(64 * 1024)
                java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(tmpFile))).use { zos ->
                    // 1. Write standard uncompressed mimetype first per EPUB spec
                    val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
                    val mimeEntry = java.util.zip.ZipEntry("mimetype").apply {
                        method = java.util.zip.ZipEntry.STORED
                        size = mimeBytes.size.toLong()
                        compressedSize = mimeBytes.size.toLong()
                        crc = java.util.zip.CRC32().apply { update(mimeBytes) }.value
                    }
                    zos.putNextEntry(mimeEntry)
                    zos.write(mimeBytes)
                    zos.closeEntry()

                    // 2. Write sanitized META-INF/container.xml
                    val containerBytes = fixedContainer.toByteArray(Charsets.UTF_8)
                    zos.putNextEntry(java.util.zip.ZipEntry("META-INF/container.xml"))
                    zos.write(containerBytes)
                    zos.closeEntry()

                    // 3. Stream all other entries at NO_COMPRESSION (store-level speed) so repairing
                    // a 100+ MB EPUB container finishes in ~0.5s instead of ~10s of re-deflating.
                    zos.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
                    val entries = zf.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.name == "mimetype" || entry.name == "META-INF/container.xml") continue
                        val outEntry = java.util.zip.ZipEntry(entry.name)
                        zos.putNextEntry(outEntry)
                        if (!entry.isDirectory) {
                            zf.getInputStream(entry).use { input ->
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    zos.write(buf, 0, n)
                                }
                            }
                        }
                        zos.closeEntry()
                    }
                }
                if (repairedFile.exists()) repairedFile.delete()
                if (!tmpFile.renameTo(repairedFile)) {
                    tmpFile.copyTo(repairedFile, overwrite = true)
                    tmpFile.delete()
                }
                repairedFile.takeIf { it.exists() && it.length() > 0L }
            }
        }.onFailure { t ->
            AppLogger.w("ReadiumEngine", "Container repair failed for ${sourceFile.name}: ${t.message}")
        }.getOrNull()
    }

    /**
     * Resolve [uriString] to the same local cached EPUB file the native reader
     * uses (cacheDir/omnitrack_epub_cache/<sha256(uri).take(20)>/book.epub),
     * copying from SAF only when missing or size-mismatched. Null on failure.
     * Call from Dispatchers.IO.
     */
    fun localCachedEpubFile(context: Context, uriString: String): File? {
        return runCatching {
            val uri = NativeEpubParser.resolveReadableUri(context, uriString)
            val cacheKey = NativeEpubParser.sha256(uriString).take(20)
            val cacheRoot = File(context.cacheDir, "omnitrack_epub_cache/$cacheKey")
                .apply { mkdirs() }
            val localEpubFile = File(cacheRoot, "book.epub")
            val sourceSize = NativeEpubParser.queryFileSize(context, uri)
            if (!localEpubFile.exists() ||
                localEpubFile.length() == 0L ||
                (sourceSize > 0L && localEpubFile.length() != sourceSize)
            ) {
                val input = NativeEpubParser.openReadableStream(context, uriString, uri)
                    ?: return null
                // Atomic copy: write to .tmp then rename, so a kill mid-copy
                // never leaves a half-written book.epub behind.
                val tmpFile = File(cacheRoot, "book.epub.tmp")
                input.use { stream ->
                    java.io.FileOutputStream(tmpFile).use { out ->
                        stream.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                if (localEpubFile.exists()) localEpubFile.delete()
                if (!tmpFile.renameTo(localEpubFile)) {
                    tmpFile.copyTo(localEpubFile, overwrite = true)
                    tmpFile.delete()
                }
            }
            localEpubFile.takeIf { it.exists() && it.length() > 0L }
        }.getOrNull()
    }
}

/**
 * Wraps the publication [Container] by delegation (entries, sourceUrl and
 * close() forward to [delegate] untouched) and rewrites only XHTML/HTML
 * resources on access; every other resource passes through as-is.
 *
 * Custom instead of Readium's TransformingContainer/EntryTransformer: in
 * 3.1.2 those live in org.readium.r2.shared.util.resource, but ReadError
 * lives in org.readium.r2.shared.util.data (not .resource), and this
 * container only needs the verified Container/Resource/TransformingResource
 * surface. Guard against double-wrapping at the call site with
 * `container !is XhtmlTransformingContainer`.
 */
private class XhtmlTransformingContainer(
    private val delegate: Container<Resource>,
    private val config: ReadiumTransformConfig
) : Container<Resource> by delegate {

    override fun get(url: Url): Resource? {
        val resource = delegate[url] ?: return null
        val path = url.toString()
            .substringBefore('#')
            .substringBefore('?')
            .lowercase()
        return if (path.endsWith(".xhtml") ||
            path.endsWith(".html") ||
            path.endsWith(".htm")
        ) {
            xhtmlTransformingResource(resource)
        } else {
            resource
        }
    }

    private fun xhtmlTransformingResource(resource: Resource): Resource =
        object : TransformingResource(resource, cacheBytes = true) {
            override suspend fun transform(
                data: Try<ByteArray, ReadError>
            ): Try<ByteArray, ReadError> {
                // Failure (or any transform error) returns the original Try
                // so the navigator sees the publisher bytes / original
                // ReadError, never a half-transformed document.
                val raw = data.getOrNull() ?: return data
                return try {
                    val transformed = ReadiumXhtmlTransformer.transformXhtml(
                        raw.toString(Charsets.UTF_8),
                        config
                    )
                    Try.success(transformed.toByteArray(Charsets.UTF_8))
                } catch (e: Exception) {
                    data
                }
            }
        }
}

/**
 * Pure JVM helper identifying exceptions caused by a closed underlying ZipFile/Stream.
 */
internal fun isClosedZipThrowable(t: Throwable?): Boolean {
    var cur = t
    var depth = 0
    while (cur != null && depth < 6) {
        if (cur is IllegalStateException && cur.message?.contains("closed", ignoreCase = true) == true) {
            return true
        }
        if (cur is java.io.IOException && cur.message?.contains("closed", ignoreCase = true) == true) {
            return true
        }
        cur = cur.cause
        depth++
    }
    return false
}

/**
 * Closes a Readium [Publication] gracefully off the main thread so Chromium WebView's
 * in-flight `ThreadPoolForeg` resource reads have time to abort before the OS closes the ZipFile.
 */
internal object ReadiumSafeCloser {
    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun closeDeferred(publication: Publication, delayMs: Long = 1_500L) {
        closeScope.launch {
            if (delayMs > 0L) delay(delayMs)
            runCatching { publication.close() }
        }
    }
}

/**
 * Thread-safe Readium [Container] guard wrapping EVERY resource (XHTML, images, fonts, CSS)
 * so concurrent `close()` and Chromium WebView `read()` calls never throw uncaught
 * `IllegalStateException: zip file closed` across JNI.
 */
private class SafeResourceContainer(
    private val delegate: Container<Resource>
) : Container<Resource> by delegate {
    private val closed = AtomicBoolean(false)
    private val delegateClosed = AtomicBoolean(false)
    private val activeReads = AtomicInteger(0)
    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun get(url: Url): Resource? {
        if (closed.get()) return null
        val resource = runCatching { delegate[url] }.getOrNull() ?: return null
        return SafeResource(resource)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (activeReads.get() == 0) {
            if (delegateClosed.compareAndSet(false, true)) {
                runCatching { delegate.close() }
            }
            return
        }
        closeScope.launch {
            val deadlineNs = System.nanoTime() + 2_000_000_000L
            while (activeReads.get() > 0 && System.nanoTime() < deadlineNs) {
                delay(25L)
            }
            if (delegateClosed.compareAndSet(false, true)) {
                runCatching { delegate.close() }
            }
        }
    }

    private inner class SafeResource(
        private val inner: Resource
    ) : Resource {
        override val sourceUrl: AbsoluteUrl? get() = inner.sourceUrl

        private fun <S> closedError(): Try<S, ReadError> =
            Try.failure(ReadError.Decoding("Resource closed"))

        private fun <S> handleFailure(t: Throwable): Try<S, ReadError> {
            return if (closed.get() || isClosedZipThrowable(t)) {
                closedError()
            } else {
                Try.failure(ReadError.Decoding(t as? Exception ?: Exception(t)))
            }
        }

        override suspend fun properties(): Try<Resource.Properties, ReadError> {
            if (closed.get()) return closedError()
            activeReads.incrementAndGet()
            return try {
                if (closed.get()) closedError() else inner.properties()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                handleFailure(t)
            } finally {
                activeReads.decrementAndGet()
            }
        }

        override suspend fun length(): Try<Long, ReadError> {
            if (closed.get()) return closedError()
            activeReads.incrementAndGet()
            return try {
                if (closed.get()) closedError() else inner.length()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                handleFailure(t)
            } finally {
                activeReads.decrementAndGet()
            }
        }

        override suspend fun read(range: LongRange?): Try<ByteArray, ReadError> {
            if (closed.get()) return closedError()
            activeReads.incrementAndGet()
            return try {
                if (closed.get()) closedError() else inner.read(range)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                handleFailure(t)
            } finally {
                activeReads.decrementAndGet()
            }
        }

        override fun close() {
            if (closed.get() && delegateClosed.get()) return
            runCatching { inner.close() }
        }
    }
}

private class ReadiumPublicationSource(
    private val publication: Publication
) : EpubContainerSource {

    private val allLinks: List<Link> = buildList {
        addAll(publication.readingOrder)
        addAll(publication.resources)
        addAll(publication.links)
    }

    private val linkByNormalizedHref: Map<String, Link> = HashMap<String, Link>(allLinks.size * 2).apply {
        allLinks.forEach { link ->
            val raw = link.href.toString().substringBefore('#').substringBefore('?')
            val norm = normalizeHref(raw)
            putIfAbsent(norm, link)
            putIfAbsent(norm.lowercase(), link)
            val decoded = runCatching { Uri.decode(norm) }.getOrDefault(norm)
            putIfAbsent(decoded.lowercase(), link)
        }
    }

    override val title: String = publication.metadata.title?.trim()
        ?.takeIf { it.isNotBlank() } ?: "Untitled Book"

    override val author: String? = publication.metadata.authors
        .firstOrNull()
        ?.name
        ?.trim()
        ?.takeIf { it.isNotBlank() }

    override val synopsis: String? = publication.metadata.description
        ?.trim()
        ?.takeIf { it.isNotBlank() }

    override val readingOrderHrefs: List<String> = publication.readingOrder.map {
        normalizeHref(it.href.toString().substringBefore('#').substringBefore('?'))
    }

    private val normalizedReadingOrder: List<String> = readingOrderHrefs.map { href ->
        runCatching { Uri.decode(href) }.getOrDefault(href).replace('\\', '/').trimStart('/').lowercase()
    }

    private val chapterIndexByExactHref: Map<String, Int> = HashMap<String, Int>(readingOrderHrefs.size * 2).apply {
        readingOrderHrefs.forEachIndexed { idx, href ->
            val rawLower = href.replace('\\', '/').trimStart('/').lowercase()
            putIfAbsent(rawLower, idx)
            putIfAbsent(normalizedReadingOrder[idx], idx)
        }
    }

    private val uniqueTailToChapterIndex: Map<String, Int> = run {
        val counts = HashMap<String, Int>()
        val firstIdx = HashMap<String, Int>()
        normalizedReadingOrder.forEachIndexed { idx, norm ->
            val tail = norm.substringAfterLast('/')
            if (tail.isNotBlank()) {
                counts[tail] = (counts[tail] ?: 0) + 1
                firstIdx.putIfAbsent(tail, idx)
            }
        }
        firstIdx.filter { (tail, _) -> counts[tail] == 1 }
    }

    private fun resolveChapterIndexForHref(rawHref: String): Int {
        val norm = normalizeHref(rawHref.substringBefore('#').substringBefore('?')).replace('\\', '/').trimStart('/')
        if (norm.isBlank()) return -1
        val normLower = norm.lowercase()
        val decodedLower = runCatching { Uri.decode(norm) }.getOrDefault(norm).replace('\\', '/').trimStart('/').lowercase()
        chapterIndexByExactHref[normLower]?.let { return it }
        chapterIndexByExactHref[decodedLower]?.let { return it }
        // Longest path-suffix match preserves multi-volume folder names (e.g. "Vol2/ch01.xhtml" vs "Vol1/ch01.xhtml")
        val suffixHits = normalizedReadingOrder.withIndex().filter { (_, spine) ->
            spine.endsWith("/$decodedLower") || decodedLower.endsWith("/$spine")
        }
        if (suffixHits.size == 1) return suffixHits.first().index
        // Fallback to basename tail ONLY if unique across the entire spine
        val tail = decodedLower.substringAfterLast('/')
        return uniqueTailToChapterIndex[tail] ?: -1
    }

    override val tocTitleByHref: Map<String, String> = HashMap<String, String>().apply {
        fun collect(links: List<Link>) {
            links.forEach { link ->
                val rawHref = link.href.toString().substringBefore('#').substringBefore('?')
                val norm = normalizeHref(rawHref)
                val decoded = runCatching { Uri.decode(norm) }.getOrDefault(norm)
                val label = link.title?.trim().orEmpty()
                if (label.isNotBlank()) {
                    if (norm.isNotBlank()) putIfAbsent(norm.lowercase(), label)
                    if (decoded.isNotBlank()) putIfAbsent(decoded.lowercase(), label)
                }
                if (link.children.isNotEmpty()) {
                    collect(link.children)
                }
            }
        }
        collect(publication.tableOfContents)
    }

    override val tocTree: List<EpubTocNode> = buildTocNodes(publication.tableOfContents, 0)

    private fun buildTocNodes(links: List<Link>, depth: Int): List<EpubTocNode> {
        return links.mapNotNull { link ->
            val label = link.title?.trim().orEmpty()
            val fullHref = link.href.toString()
            val anchorId = fullHref.substringAfter('#', "").substringBefore('?').takeIf { it.isNotBlank() }
            val rawHref = fullHref.substringBefore('#').substringBefore('?')
            val norm = normalizeHref(rawHref)
            val chIdx = resolveChapterIndexForHref(rawHref)
            val kids = if (link.children.isNotEmpty() && depth < 5) {
                buildTocNodes(link.children, depth + 1)
            } else emptyList()
            val resolvedIdx = if (chIdx >= 0) chIdx else kids.firstOrNull { it.chapterIndex >= 0 }?.chapterIndex ?: 0
            if (label.isBlank() && kids.isEmpty()) null
            else EpubTocNode(
                title = label.ifBlank { "Section ${resolvedIdx + 1}" },
                href = norm,
                chapterIndex = resolvedIdx,
                depth = depth,
                children = kids,
                anchorId = anchorId
            )
        }
    }

    override val cssHrefs: List<String> = publication.resources
        .filter { link ->
            val mt = link.mediaType?.toString()?.lowercase().orEmpty()
            val path = link.href.toString().lowercase()
            mt.contains("css") || path.endsWith(".css")
        }
        .map { normalizeHref(it.href.toString().substringBefore('#').substringBefore('?')) }
        .distinct()

    override val fontHrefs: List<String> = publication.resources
        .filter { link ->
            val mt = link.mediaType?.toString()?.lowercase().orEmpty()
            val path = link.href.toString().substringBefore('?').substringBefore('#').lowercase()
            mt.contains("font") ||
                path.endsWith(".ttf") ||
                path.endsWith(".otf") ||
                path.endsWith(".woff") ||
                path.endsWith(".woff2")
        }
        .map { normalizeHref(it.href.toString().substringBefore('#').substringBefore('?')) }
        .distinct()

    override val coverHref: String? = run {
        val coverLink = publication.linkWithRel("cover")
            ?: publication.resources.firstOrNull { link ->
                val mt = link.mediaType?.toString()?.lowercase().orEmpty()
                val path = link.href.toString().lowercase()
                mt.startsWith("image/") && path.substringAfterLast('/').contains("cover")
            }
        coverLink?.href?.toString()?.substringBefore('#')?.substringBefore('?')?.let(::normalizeHref)
    }

    override suspend fun readText(href: String): String? {
        val link = resolveLink(href) ?: return null
        val resource = runCatching { publication.get(link) }.getOrNull() ?: return null
        return try {
            val len = runCatching { resource.length().getOrNull() }.getOrNull()
            if (len != null && len > 16L * 1024L * 1024L) return null
            val bytes = runCatching { resource.read().getOrNull() }.getOrNull() ?: return null
            if (bytes.size > 16 * 1024 * 1024) return null
            bytes.toString(Charsets.UTF_8)
        } finally {
            runCatching { resource.close() }
        }
    }

    override suspend fun readBytes(href: String): ByteArray? {
        val link = resolveLink(href) ?: return null
        val resource = runCatching { publication.get(link) }.getOrNull() ?: return null
        return try {
            runCatching { resource.read().getOrNull() }.getOrNull()
        } finally {
            runCatching { resource.close() }
        }
    }

    override fun close() {
        runCatching { publication.close() }
    }

    private fun resolveLink(href: String): Link? {
        val clean = normalizeHref(href.substringBefore('#').substringBefore('?'))
        linkByNormalizedHref[clean]?.let { return it }
        linkByNormalizedHref[clean.lowercase()]?.let { return it }
        val decoded = runCatching { Uri.decode(clean) }.getOrDefault(clean).lowercase()
        linkByNormalizedHref[decoded]?.let { return it }
        val spaceNormalized = clean.replace("%20", " ").lowercase()
        linkByNormalizedHref[spaceNormalized]?.let { return it }
        val fileName = decoded.substringAfterLast('/')
        if (fileName.isNotBlank()) {
            return allLinks.firstOrNull { candidate ->
                val candClean = normalizeHref(candidate.href.toString().substringBefore('#').substringBefore('?'))
                val candDec = runCatching { Uri.decode(candClean) }.getOrDefault(candClean).lowercase()
                candDec == decoded || candDec == spaceNormalized || candDec.endsWith("/$decoded") || candDec.endsWith("/$fileName")
            }
        }
        return null
    }

    private fun normalizeHref(raw: String): String = raw.trimStart('/')
}
