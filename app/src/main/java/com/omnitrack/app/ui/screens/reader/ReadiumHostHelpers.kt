package com.omnitrack.app.ui.screens.reader

import android.net.Uri
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.ScaleGestureDetector
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ReadiumEpubEngine
import com.omnitrack.app.data.reader.ReadiumParityLogic
import com.omnitrack.app.util.AppLogger
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.html.HtmlDecorationTemplate
import org.readium.r2.navigator.html.HtmlDecorationTemplates
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication

/**
 * Empty selection ActionMode for the book WebView only (passed via
 * EpubNavigatorFragment.Configuration.selectionActionModeCallback,
 * verified in the 3.1.2 Dokka: createFragmentFactory(initialLocator,
 * readingOrder, initialPreferences, listener, paginationListener,
 * configuration)). Returning true with an empty menu suppresses the
 * system toolbar while keeping selection handles alive; never calling
 * mode.finish() is essential, and Compose text fields are untouched
 * (unlike an Activity-level onActionModeStarted hook). The native
 * ReaderSelectionToolbar is shown instead.
 */
internal object EmptySelectionActionModeCallback : ActionMode.Callback2() {
    @Volatile
    var onSelectionHandleReleased: (() -> Unit)? = null

    override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        menu?.clear()
        AppLogger.d("ReadiumEdgeScroll", "ActionMode created")
        return true
    }
    override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        menu?.clear()
        return true
    }
    override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean = false
    override fun onGetContentRect(mode: ActionMode?, view: android.view.View?, outRect: android.graphics.Rect?) {
        // Android's FloatingActionMode calls onGetContentRect() on every invalidateContentRect()
        // during handle dragging / synthetic selection updates — never cancel edge auto-scroll here.
        super.onGetContentRect(mode, view, outRect)
        AppLogger.d("ReadiumEdgeScroll", "onGetContentRect rect=$outRect")
    }
    override fun onDestroyActionMode(mode: ActionMode?) {
        AppLogger.d("ReadiumEdgeScroll", "ActionMode destroyed")
        onSelectionHandleReleased?.invoke()
    }
}

internal data class ReadiumEdgeZoneHit(
    val dir: Int,
    val proximity: Float,
    val targetYCss: Float
)

/**
 * Pure JVM-testable edge-zone detector matching the injected Readium JS math in CSS px:
 * triggers upward (`-1`) when `rectTopCss < ez` and downward (`+1`) when
 * `viewportHeightCss - rectBottomCss < ez`, with proximity ramping 0..1 toward the edge.
 */
internal fun evaluateReadiumEdgeZone(
    rectTopCss: Float,
    rectBottomCss: Float,
    viewportHeightCss: Float,
    edgeZoneMinCss: Float = 48f,
    edgeZoneMaxCss: Float = 84f,
    edgeZoneFraction: Float = 0.10f
): ReadiumEdgeZoneHit {
    if (viewportHeightCss <= 0f || rectBottomCss <= rectTopCss) {
        return ReadiumEdgeZoneHit(0, 0f, viewportHeightCss * 0.5f)
    }
    val ez = (viewportHeightCss * edgeZoneFraction).coerceIn(edgeZoneMinCss, edgeZoneMaxCss)
    val maxY = (viewportHeightCss - 12f).coerceAtLeast(12f)
    return when {
        rectTopCss < ez -> {
            val prox = ((ez - rectTopCss) / ez).coerceIn(0f, 1f)
            ReadiumEdgeZoneHit(-1, prox, rectTopCss.coerceIn(12f, maxY))
        }
        viewportHeightCss - rectBottomCss < ez -> {
            val prox = ((ez - (viewportHeightCss - rectBottomCss)) / ez).coerceIn(0f, 1f)
            ReadiumEdgeZoneHit(1, prox, rectBottomCss.coerceIn(12f, maxY))
        }
        else -> ReadiumEdgeZoneHit(0, 0f, viewportHeightCss * 0.5f)
    }
}

/**
 * Pure JVM-testable edge auto-scroll speed ramp for Readium selection handle dragging
 * (mirrors Native's proximity ramp: returns 0.0 outside the edge zone, ramps smoothly
 * from [minStepPx] to [maxStepPx] with proximity in either direction).
 */
internal fun computeReadiumEdgeScrollStep(
    edgeDir: Int,
    edgeProximity: Float,
    minStepPx: Float = 4f,
    maxStepPx: Float = 18f
): Double {
    if (edgeDir == 0 || edgeProximity <= 0f || !edgeProximity.isFinite()) return 0.0
    val clampedProx = edgeProximity.coerceIn(0f, 1f)
    val mag = (minStepPx + (maxStepPx - minStepPx) * clampedProx).toDouble()
    return if (edgeDir < 0) -mag else mag
}

/** Mutable host refs shared between effects and dispose; main-thread only. */
@OptIn(ExperimentalReadiumApi::class)
internal class ReadiumHostRefs {
    var activity: FragmentActivity? = null
    var publication: Publication? = null
    var navigator: EpubNavigatorFragment? = null
    var childFragmentLifecycleCallbacks: FragmentManager.FragmentLifecycleCallbacks? = null
    var currentEpubUri: String? = null

    /** Within-chapter progression (0..1) snapshot for pull-to-switch. */
    var chapterProgression: Double = 0.0

    /** Exact DOM scroll boundary flags refreshed via JS after locator/scroll settles. */
    @Volatile var jsAtTop: Boolean = true
    @Volatile var jsAtBottom: Boolean = false

    /**
     * Scroll mode the live navigator was created with. Live preference
     * submissions pin to this value: a scroll-mode change is applied by
     * reopening only, never submitted to the outgoing navigator.
     */
    var appliedScrollMode: Boolean = true
}

private fun stopWebViewsInTree(view: android.view.View?) {
    if (view == null) return
    if (view is WebView) {
        runCatching { view.stopLoading() }
        return
    }
    if (view is android.view.ViewGroup) {
        for (i in 0 until view.childCount) {
            stopWebViewsInTree(view.getChildAt(i))
        }
    }
}

@OptIn(ExperimentalReadiumApi::class)
internal fun teardownReadiumHost(refs: ReadiumHostRefs, controller: ReadiumReaderController) {
    val nav = refs.navigator
    if (nav != null) {
        runCatching { stopWebViewsInTree(nav.view) }
    }
    val childCb = refs.childFragmentLifecycleCallbacks
    if (nav != null && childCb != null) {
        runCatching {
            nav.childFragmentManager.unregisterFragmentLifecycleCallbacks(childCb)
        }
    }
    refs.childFragmentLifecycleCallbacks = null

    val act = refs.activity
    if (act != null) {
        runCatching {
            val fm = act.supportFragmentManager
            listOf(READIUM_CANVAS_TAG, READIUM_SPIKE_TAG).forEach { tag ->
                fm.findFragmentByTag(tag)?.let { existing ->
                    runCatching { stopWebViewsInTree(existing.view) }
                    fm.beginTransaction().remove(existing).commitNowAllowingStateLoss()
                }
            }
            // Reset factory so it never retains the outgoing Publication.
            fm.fragmentFactory = ReadiumEpubEngine.createDummyNavigatorFactory()
        }
    }
    refs.navigator?.let { controller.detach(it) }
    refs.navigator = null
    // Defer ZipFile close off the main thread so Chromium's ThreadPoolForeg threads finish
    // cancelling in-flight resource reads cleanly (SafeResourceContainer also guards reads).
    refs.publication?.let { pub ->
        com.omnitrack.app.data.reader.ReadiumSafeCloser.closeDeferred(pub, delayMs = 1_500L)
    }
    refs.publication = null
    refs.chapterProgression = 0.0
    refs.jsAtTop = true
    refs.jsAtBottom = false
}

@OptIn(ExperimentalReadiumApi::class)
internal suspend fun refreshJsScrollEdges(
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs
): Triple<Double, Double, Double>? {
    val raw = controller.evaluateJs(
        "(function(){if(document.readyState==='loading'||!document.body)return '';" +
        "var el=document.scrollingElement||document.documentElement;" +
        "if(!el)return '';" +
        "var t=el.scrollTop<=2?1:0;" +
        "var b=(el.scrollTop+window.innerHeight>=el.scrollHeight-4)?1:0;" +
        "return t+'|'+b+'|'+el.scrollTop+'|'+el.scrollHeight+'|'+window.innerHeight;})()"
    )?.trim()?.removeSurrounding("\"").orEmpty()
    val parts = raw.split("|")
    if (parts.size >= 2) {
        refs.jsAtTop = parts[0] == "1"
        refs.jsAtBottom = parts[1] == "1"
    }
    if (parts.size >= 5) {
        val st = parts[2].toDoubleOrNull()
        val sh = parts[3].toDoubleOrNull()
        val ih = parts[4].toDoubleOrNull()
        if (st != null && sh != null && ih != null && sh > 1.0 && ih > 1.0) {
            return Triple(st.coerceAtLeast(0.0), sh, ih)
        }
    }
    return null
}

internal fun normalizeHrefPath(raw: String): String {
    val noFragment = raw.substringBefore('#').substringBefore('?')
    val decoded = runCatching { Uri.decode(noFragment) }.getOrDefault(noFragment)
    return decoded.replace('\\', '/').trimStart('/').lowercase()
}

/**
 * Index of the reading-order resource matching [href], or -1. Exact and
 * path-suffix matches win (longest candidate first, so "Vol2/ch01.xhtml"
 * beats a bare "ch01.xhtml"); basename-only fallback requires uniqueness.
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun matchReadingOrderIndex(publication: Publication, href: String): Int {
    val target = normalizeHrefPath(href)
    if (target.isBlank()) return -1
    var bestIndex = -1
    var bestLength = -1
    publication.readingOrder.forEachIndexed { index, link ->
        val candidate = normalizeHrefPath(link.href.toString())
        if (candidate.isBlank()) return@forEachIndexed
        val matches = candidate == target ||
            candidate.endsWith("/$target") ||
            target.endsWith("/$candidate")
        if (matches && candidate.length > bestLength) {
            bestIndex = index
            bestLength = candidate.length
        }
    }
    if (bestIndex >= 0) return bestIndex
    val tail = target.substringAfterLast('/')
    if (tail.isBlank()) return -1
    val tailHits = publication.readingOrder.withIndex().filter { (_, link) ->
        normalizeHrefPath(link.href.toString()).substringAfterLast('/') == tail
    }
    return if (tailHits.size == 1) tailHits.first().index else -1
}

internal fun normalizedHrefsMatch(a: String, b: String): Boolean =
    a.isNotBlank() && b.isNotBlank() &&
        (a == b || a.endsWith("/$b") || b.endsWith("/$a"))

/**
 * Map [sourceIndex] from one href list to the other by normalized href,
 * or -1 when the href has no counterpart. Exact matches win over
 * path-suffix matches; duplicate hrefs (repeated spine entries) resolve
 * by occurrence ordinal, so the nth copy maps to the nth copy.
 */
internal fun mapIndexByNormalizedHref(
    sourceNormalizedHrefs: List<String>,
    targetNormalizedHrefs: List<String>,
    sourceIndex: Int
): Int {
    val target = sourceNormalizedHrefs.getOrNull(sourceIndex)
        ?.takeIf { it.isNotBlank() } ?: return -1
    val occurrence = sourceNormalizedHrefs
        .subList(0, sourceIndex)
        .count { it == target }
    val exact = targetNormalizedHrefs.withIndex()
        .filter { it.value == target }
        .map { it.index }
    val candidates = exact.ifEmpty {
        targetNormalizedHrefs.withIndex()
            .filter { normalizedHrefsMatch(it.value, target) }
            .map { it.index }
    }
    if (candidates.isEmpty()) return -1
    return candidates.getOrElse(occurrence) { candidates.last() }
}

@OptIn(ExperimentalReadiumApi::class)
internal fun normalizedReadingOrderHrefs(publication: Publication): List<String> =
    publication.readingOrder.map { normalizeHrefPath(it.href.toString()) }

/**
 * Session chapter index -> readingOrder index. Identity only when no
 * session hrefs were supplied (legacy callers); -1 when the chapter has
 * no readingOrder resource.
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun mapSessionIndexToReadingOrderIndex(
    normalizedChapterHrefs: List<String>,
    publication: Publication,
    sessionIndex: Int
): Int {
    if (normalizedChapterHrefs.isEmpty()) {
        return sessionIndex.takeIf { it in publication.readingOrder.indices } ?: -1
    }
    return mapIndexByNormalizedHref(
        normalizedChapterHrefs,
        normalizedReadingOrderHrefs(publication),
        sessionIndex
    )
}

/** As [mapSessionIndexToReadingOrderIndex], nearest mappable fallback. */
@OptIn(ExperimentalReadiumApi::class)
internal fun mapSessionIndexToReadingOrderIndexNearest(
    normalizedChapterHrefs: List<String>,
    publication: Publication,
    sessionIndex: Int,
    direction: Int,
    precomputedReadingOrderHrefs: List<String>? = null
): Int {
    if (normalizedChapterHrefs.isEmpty()) {
        return sessionIndex.takeIf { it in publication.readingOrder.indices } ?: -1
    }
    val readingOrderHrefs = precomputedReadingOrderHrefs?.takeIf { it.isNotEmpty() }
        ?: normalizedReadingOrderHrefs(publication)
    val exact = mapIndexByNormalizedHref(
        normalizedChapterHrefs, readingOrderHrefs, sessionIndex
    )
    if (exact >= 0) return exact
    val step = if (direction < 0) -1 else 1
    var i = sessionIndex + step
    while (i in normalizedChapterHrefs.indices) {
        val mapped = mapIndexByNormalizedHref(
            normalizedChapterHrefs, readingOrderHrefs, i
        )
        if (mapped >= 0) return mapped
        i += step
    }
    i = sessionIndex - step
    while (i in normalizedChapterHrefs.indices) {
        val mapped = mapIndexByNormalizedHref(
            normalizedChapterHrefs, readingOrderHrefs, i
        )
        if (mapped >= 0) return mapped
        i -= step
    }
    return -1
}

/**
 * ReadingOrder index -> session chapter index, or -1 when that resource
 * is not a session chapter (caller keeps its previous session index
 * rather than persisting a readingOrder index as a session index).
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun mapReadingOrderIndexToSessionIndex(
    normalizedChapterHrefs: List<String>,
    publication: Publication,
    readingOrderIndex: Int,
    precomputedReadingOrderHrefs: List<String>? = null
): Int {
    if (normalizedChapterHrefs.isEmpty()) return readingOrderIndex
    return mapIndexByNormalizedHref(
        precomputedReadingOrderHrefs?.takeIf { it.isNotEmpty() }
            ?: normalizedReadingOrderHrefs(publication),
        normalizedChapterHrefs,
        readingOrderIndex
    )
}

/** Parse #RGB / #RRGGBB / #AARRGGBB into an ARGB int; [fallback] on failure. */
internal fun parseHexColorArgb(hex: String, fallback: Int): Int {
    val cleaned = hex.trim().removePrefix("#")
    return runCatching {
        when (cleaned.length) {
            3 -> {
                val r = cleaned[0].digitToInt(16) * 17
                val g = cleaned[1].digitToInt(16) * 17
                val b = cleaned[2].digitToInt(16) * 17
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> (0xFF000000L or cleaned.toLong(16)).toInt()
            8 -> cleaned.toLong(16).toInt()
            else -> fallback
        }
    }.getOrDefault(fallback)
}

internal fun isDarkBackground(effectiveBg: Color, settings: ReaderThemeSettings): Boolean {
    val bg = if (effectiveBg.alpha > 0f) {
        effectiveBg
    } else {
        // Cinematic/transparent canvas: judge darkness from the theme hex.
        Color(parseHexColorArgb(settings.bgColorHex, android.graphics.Color.BLACK))
    }
    return bg.luminance() < 0.5f
}

@OptIn(ExperimentalReadiumApi::class)
internal fun buildEpubPreferences(
    settings: ReaderThemeSettings,
    darkTheme: Boolean,
    cinematic: Boolean = false
): EpubPreferences = EpubPreferences(
    theme = if (darkTheme) Theme.DARK else Theme.LIGHT,
    // Cinematic: null (NOT ReadiumColor(0), which serializes to opaque
    // #000000 in ReadiumCSS) so no --USER__backgroundColor is emitted;
    // transformer CSS + transparent WebView let the backdrop through.
    backgroundColor = if (cinematic) {
        null
    } else {
        ReadiumColor(
            parseHexColorArgb(settings.bgColorHex, android.graphics.Color.BLACK))
    },
    textColor = ReadiumColor(
        parseHexColorArgb(settings.textColorHex, android.graphics.Color.WHITE)
    ),
    // Font/italic overrides are applied via transformer CSS (only when
    // the user set an override), so publisher styles stay on otherwise.
    publisherStyles = true,
    scroll = settings.readiumScrollMode,
    // Native defaults are 21sp / 22dp; Readium takes factors around 1.0.
    fontSize = ReadiumParityLogic.fontSizeFactor(settings.fontSizeSp),
    pageMargins = ReadiumParityLogic.pageMarginsFactor(settings.horizontalMarginDp)
)

/**
 * Gesture wrapper around the fragment container. Observes touches in
 * dispatchTouchEvent but never consumes them (always returns super), so the
 * navigator WebView keeps full control of scrolling/taps/selection.
 *
 * - Pinch: ScaleGestureDetector -> live font size (12-42sp, throttled 80ms),
 *   persisted on gesture end. Note: the WebView itself is not publicly
 *   reachable through EpubNavigatorFragment, so its built-in zoom cannot be
 *   disabled from here; Readium's navigator is expected to have it off.
 * - Pull-at-boundary: single-finger vertical pull >72dp, starting (at
 *   touch-down) at the chapter start/end, switches chapter once per
 *   gesture. The boundary is read from the centered shown WebView's
 *   canScrollVertically(-1/1) — adjacent ViewPager2 pages also host shown
 *   WebViews, so the one centered in this wrapper is the active page —
 *   falling back to the chapter progression snapshot when no WebView is
 *   found (e.g. navigator not laid out yet).
 */
/**
 * Builds Readium 3.1.2 HTML decoration templates for tight per-line rounded
 * pills (with thin line gaps & translucent overlap brightening), real
 * strikethrough, real SVG wavy underline, inline z-index layering, and
 * `data-ot-hl-*` metadata for deterministic smallest-wins hit-testing.
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun buildOmniTrackDecorationTemplates(isDarkCanvas: Boolean = true): HtmlDecorationTemplates {
    // Use `screen` on dark canvases (1 - (1-a)(1-b)) instead of idempotent `lighten` (max(a,b)):
    // single highlights on OLED black stay identical and white text stays 100% pure white, while
    // stacked/overlapping highlights visibly brighten & saturate where they overlap.
    val pillBlendMode = if (isDarkCanvas) "screen" else "multiply"
    val baseSheet = """
        .ot-hl-box {
            pointer-events: none;
        }
        .ot-hl-box[style*="width: 0px"] {
            display: none !important;
        }
        .ot-hl-pill {
            box-sizing: border-box !important;
            background-color: transparent !important;
            mix-blend-mode: $pillBlendMode !important;
        }
        .ot-hl-pill::before {
            content: "";
            position: absolute;
            left: -2px;
            right: -2px;
            top: max(2.5px, 11%);
            bottom: max(2.5px, 11%);
            border-radius: 5px;
            background-color: var(--ot-pill-bg, transparent) !important;
            border-bottom: var(--ot-pill-bb, none) !important;
            pointer-events: none;
        }
        .ot-hl-line {
            box-sizing: border-box;
            min-height: 2px;
            margin: 0;
            padding: 0;
            background-color: transparent !important;
        }
    """.trimIndent()

    fun buildElement(decoration: Decoration, isHighlightDefault: Boolean): String {
        val rawTint = (decoration.style as? Decoration.Style.Tinted)?.tint
            ?: android.graphics.Color.YELLOW
        val otStyle = (decoration.extras["otStyle"] as? String)
            ?: if (isHighlightDefault) "HIGHLIGHT" else "UNDERLINE"
        val hasNote = (decoration.extras["otHasNote"] as? Boolean) == true
        val normalizedTint = resolveRenderHighlightColorArgb(rawTint, hasNote, isDarkCanvas)
        val spanLen = (decoration.extras["otLen"] as? Number)?.toInt() ?: 999999
        val isTiny = (decoration.extras["otTiny"] as? Boolean) == true
        val zIndex = (decoration.extras["otZ"] as? Number)?.toInt() ?: 10
        val explicitExtraAlpha = (decoration.extras["otAlpha"] as? Number)?.toDouble()
        val customAlpha = explicitExtraAlpha ?: resolveHighlightFillAlpha(normalizedTint, 0.44f).toDouble()
        val customBorderBottom = (decoration.extras["otBorderBottom"] as? String).orEmpty()
        val hlId = decoration.id.removePrefix("hl-note-").removePrefix("hl-").substringBefore("-")
        val hasPillFill = otStyle != "NOTE" && (otStyle == "HIGHLIGHT" || otStyle == "SOLID" || hasNote)
        val cls = if (hasPillFill) {
            "ot-hl-box ot-hl-pill"
        } else {
            "ot-hl-box ot-hl-line"
        }
        fun pillBgFor(alphaVal: Double): String = if (isDarkCanvas) {
            val r = (((normalizedTint ushr 16) and 0xFF) * alphaVal).toInt().coerceIn(0, 220)
            val g = (((normalizedTint ushr 8) and 0xFF) * alphaVal).toInt().coerceIn(0, 220)
            val b = ((normalizedTint and 0xFF) * alphaVal).toInt().coerceIn(0, 220)
            "rgb($r,$g,$b)"
        } else {
            ReadiumParityLogic.cssColorRgba(normalizedTint, alphaVal)
        }
        val solidCss = ReadiumParityLogic.cssColorRgb(normalizedTint)
        val css = buildString {
            append("z-index:").append(zIndex).append(";")
            when (otStyle) {
                "NOTE" -> {
                    append("border-bottom:2px solid #F3E68F !important;")
                }
                "HIGHLIGHT", "SOLID" -> {
                    append("--ot-pill-bg:")
                        .append(pillBgFor(customAlpha))
                        .append(";")
                    when {
                        customBorderBottom.isNotBlank() ->
                            append("--ot-pill-bb:2.5px solid ").append(customBorderBottom).append(";")
                        hasNote ->
                            append("--ot-pill-bb:2px solid #F3E68F;")
                    }
                }
                "STRIKE" -> {
                    if (hasNote) {
                        append("--ot-pill-bg:").append(pillBgFor(0.30)).append(";")
                    }
                    append("background-image:linear-gradient(to bottom,transparent 45%,")
                        .append(solidCss).append(" 45%,")
                        .append(solidCss).append(" 55%,transparent 55%) !important;")
                    append("background-repeat:no-repeat !important;")
                    append("background-size:100% 100% !important;")
                    if (hasNote) {
                        append("--ot-pill-bb:2px solid #F3E68F;")
                    }
                }
                "WAVY" -> {
                    if (hasNote) {
                        append("--ot-pill-bg:").append(pillBgFor(0.30)).append(";")
                    }
                    append("background-image:")
                        .append(ReadiumParityLogic.wavyUnderlineDataUri(if (hasNote) NOTE_UNDERLINE_YELLOW_ARGB else normalizedTint))
                        .append(" !important;")
                    append("background-repeat:repeat-x !important;")
                    append("background-position:left bottom !important;")
                    append("background-size:12px 6px !important;")
                }
                else -> {
                    if (hasNote) {
                        append("--ot-pill-bg:").append(pillBgFor(0.30)).append(";")
                        append("--ot-pill-bb:2px solid #F3E68F;")
                    } else {
                        append("background-image:linear-gradient(to top,")
                            .append(solidCss).append(" 0,")
                            .append(solidCss).append(" 2.5px,transparent 2.5px) !important;")
                        append("background-repeat:no-repeat !important;")
                        append("background-size:100% 100% !important;")
                    }
                }
            }
        }
        return "<div class=\"$cls\" " +
            "data-ot-dec-id=\"${decoration.id}\" " +
            "data-ot-hl-id=\"$hlId\" " +
            "data-ot-hl-len=\"$spanLen\" " +
            "data-ot-hl-note=\"${if (hasNote) 1 else 0}\" " +
            "data-ot-hl-tiny=\"${if (isTiny) 1 else 0}\" " +
            "style=\"$css\"></div>"
    }

    return HtmlDecorationTemplates {
        set(
            Decoration.Style.Highlight::class,
            HtmlDecorationTemplate(
                layout = HtmlDecorationTemplate.Layout.BOXES,
                element = { dec -> buildElement(dec, isHighlightDefault = true) },
                stylesheet = baseSheet
            )
        )
        set(
            Decoration.Style.Underline::class,
            HtmlDecorationTemplate(
                layout = HtmlDecorationTemplate.Layout.BOXES,
                element = { dec -> buildElement(dec, isHighlightDefault = false) },
                stylesheet = baseSheet
            )
        )
    }
}
