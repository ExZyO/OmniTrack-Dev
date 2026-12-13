package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import java.io.File
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

data class EpubTocNode(
    val title: String,
    val href: String,
    val chapterIndex: Int,
    val depth: Int,
    val children: List<EpubTocNode> = emptyList()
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

    private val chapterIndexByHref: Map<String, Int> = HashMap<String, Int>(readingOrderHrefs.size * 2).apply {
        readingOrderHrefs.forEachIndexed { idx, href ->
            putIfAbsent(href.lowercase(), idx)
            val decoded = runCatching { Uri.decode(href) }.getOrDefault(href).lowercase()
            putIfAbsent(decoded, idx)
            val tail = decoded.substringAfterLast('/')
            if (tail.isNotBlank()) putIfAbsent(tail, idx)
        }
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
            val rawHref = link.href.toString().substringBefore('#').substringBefore('?')
            val norm = normalizeHref(rawHref)
            val decoded = runCatching { Uri.decode(norm) }.getOrDefault(norm).lowercase()
            val chIdx = chapterIndexByHref[norm.lowercase()]
                ?: chapterIndexByHref[decoded]
                ?: chapterIndexByHref[decoded.substringAfterLast('/')]
                ?: -1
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
                children = kids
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
        val resource = publication.get(link) ?: return null
        return try {
            resource.read().getOrNull()?.toString(Charsets.UTF_8)
        } finally {
            resource.close()
        }
    }

    override suspend fun readBytes(href: String): ByteArray? {
        val link = resolveLink(href) ?: return null
        val resource = publication.get(link) ?: return null
        return try {
            resource.read().getOrNull()
        } finally {
            resource.close()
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
