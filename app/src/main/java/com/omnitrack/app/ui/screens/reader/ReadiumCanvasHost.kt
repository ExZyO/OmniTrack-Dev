package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.ReadiumEpubEngine
import com.omnitrack.app.data.reader.ReadiumTransformConfig
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl

private const val READIUM_CANVAS_TAG = "omnitrack_readium_canvas_navigator"

// Spike tag: a process-death-restored dummy may still carry it if the spike
// screen hosted the navigator last. Removed alongside ours before hosting.
private const val READIUM_SPIKE_TAG = "omnitrack_readium_spike_navigator"

private const val ILLUSTRATION_BRIDGE_PREFIX = "https://omnitrack.local/img"

/**
 * Imperative handle for the Readium canvas, owned by the caller and wired up
 * by [ReadiumCanvasHost]. All navigation calls are safe before the navigator
 * is ready: the latest target is queued and flushed on the first
 * currentLocator emission (upstream bug #843 — go() before initial load
 * freezes location tracking). Calls are expected on the main thread.
 */
@OptIn(ExperimentalReadiumApi::class)
class ReadiumReaderController {

    private var navigator: EpubNavigatorFragment? = null
    private var publication: Publication? = null

    @Volatile
    private var locatorReady: Boolean = false

    @Volatile
    private var lastLocator: Locator? = null

    private var pendingTarget: ((EpubNavigatorFragment, Publication) -> Unit)? = null

    /**
     * Normalized session chapter hrefs (EpubBookSession.chapters order),
     * wired by the host. Session indices and readingOrder indices are NOT
     * interchangeable: a ZIP-fallback session lists the full OPF spine,
     * while Readium's readingOrder may drop spine items (e.g. linear="no"
     * or items its parser rejects), shifting every later index. All
     * chapter-index entry points therefore map by href.
     */
    internal var normalizedSessionChapterHrefs: List<String> = emptyList()

    /** True once a navigator is attached and its first locator has emitted. */
    val isReady: Boolean
        get() = navigator != null && locatorReady

    internal fun attach(nav: EpubNavigatorFragment, pub: Publication) {
        navigator = nav
        publication = pub
        locatorReady = false
    }

    internal fun detach(nav: EpubNavigatorFragment) {
        if (navigator === nav) {
            navigator = null
            publication = null
            locatorReady = false
        }
    }

    /** Full reset on host dispose / book switch. Drops any queued target. */
    internal fun reset() {
        navigator = null
        publication = null
        locatorReady = false
        lastLocator = null
        pendingTarget = null
    }

    internal fun onLocator(locator: Locator) {
        lastLocator = locator
        if (!locatorReady) {
            locatorReady = true
            val pending = pendingTarget
            pendingTarget = null
            val nav = navigator
            val pub = publication
            if (pending != null && nav != null && pub != null) {
                runCatching { pending(nav, pub) }
            }
        }
    }

    private fun dispatch(action: (EpubNavigatorFragment, Publication) -> Unit) {
        val nav = navigator
        val pub = publication
        if (nav != null && pub != null && locatorReady) {
            runCatching { action(nav, pub) }
        } else {
            // Not ready yet (still opening, or pre-first-locator): queue the
            // latest target only; flushed by onLocator.
            pendingTarget = action
        }
    }

    /**
     * Jump to session chapter [index] (mapped to readingOrder by href).
     * If that chapter has no readingOrder resource, land on the nearest
     * mappable chapter in [direction] (+1 forward / -1 backward, so
     * prev/next never dead-end on a dropped spine item), else the nearest
     * in the opposite direction.
     */
    fun goChapter(index: Int, direction: Int = 1) {
        // Capture hrefs at call time: a queued target must map against the
        // book it was issued for, not a later book switch.
        val chapterHrefs = normalizedSessionChapterHrefs
        dispatch { nav, pub ->
            val readingOrderIndex = mapSessionIndexToReadingOrderIndexNearest(
                chapterHrefs, pub, index, direction
            )
            pub.readingOrder.getOrNull(readingOrderIndex)?.let { link ->
                nav.go(link, animated = false)
            }
        }
    }

    /**
     * Jump to a whole-book [fraction] (0..1). Approximated as an even split
     * across reading-order resources plus inner-resource progression; Readium
     * totalProgression is position-based, so this is close but not exact for
     * books with uneven chapter lengths.
     */
    fun goFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        dispatch { nav, pub ->
            val order = pub.readingOrder
            if (order.isEmpty()) return@dispatch
            val scaled = clamped.toDouble() * order.size
            val index = scaled.toInt().coerceIn(0, order.lastIndex)
            val inner = (scaled - index).coerceIn(0.0, 1.0)
            val base = pub.locatorFromLink(order[index]) ?: return@dispatch
            val locator = base.copy(
                locations = base.locations.copy(
                    progression = inner,
                    totalProgression = clamped.toDouble()
                )
            )
            nav.go(locator, animated = false)
        }
    }

    /**
     * Jump to [href] (matched against the reading order by normalized path
     * suffix, so TOC hrefs with/without the OPF folder prefix both resolve),
     * optionally at [anchorId] within the resource. An anchor embedded in
     * [href] as a fragment is used when [anchorId] is null.
     */
    fun goHref(href: String, anchorId: String? = null) {
        dispatch { nav, pub ->
            val index = matchReadingOrderIndex(pub, href)
            if (index < 0) return@dispatch
            val base = pub.locatorFromLink(pub.readingOrder[index]) ?: return@dispatch
            val anchor = anchorId?.removePrefix("#")?.takeIf { it.isNotBlank() }
                ?: href.substringAfter('#', "").substringBefore('?')
                    .takeIf { it.isNotBlank() }
            val locator = if (anchor != null) {
                base.copy(locations = base.locations.copy(fragments = listOf(anchor)))
            } else {
                base
            }
            nav.go(locator, animated = false)
        }
    }

    /**
     * Jump to an exact serialized [Locator] (e.g. a bookmark's locatorJson).
     * Returns false when [json] does not parse, so the caller can fall back
     * to a chapter-level jump. Queued like other targets until the first
     * locator emission.
     */
    fun goLocatorJson(json: String): Boolean {
        val locator = runCatching { Locator.fromJSON(JSONObject(json)) }
            .getOrNull() ?: return false
        dispatch { nav, _ -> nav.go(locator, animated = false) }
        return true
    }

    fun goForward() {
        dispatch { nav, _ -> nav.goForward(animated = false) }
    }

    fun goBackward() {
        dispatch { nav, _ -> nav.goBackward(animated = false) }
    }

    /** Serialized last-known locator, or null before the first emission. */
    fun currentLocatorJson(): String? =
        lastLocator?.let { locator ->
            runCatching { locator.toJSON().toString() }.getOrNull()
        }
}

/** Mutable host refs shared between effects and dispose; main-thread only. */
@OptIn(ExperimentalReadiumApi::class)
private class ReadiumHostRefs {
    var activity: FragmentActivity? = null
    var publication: Publication? = null
    var navigator: EpubNavigatorFragment? = null
    var currentEpubUri: String? = null

    /** Within-chapter progression (0..1) snapshot for pull-to-switch. */
    var chapterProgression: Double = 0.0

    /**
     * Scroll mode the live navigator was created with. Live preference
     * submissions pin to this value: a scroll-mode change is applied by
     * reopening only, never submitted to the outgoing navigator.
     */
    var appliedScrollMode: Boolean = true
}

/**
 * Teardown order matters (upstream bug #835): remove the navigator fragment
 * and reset the fragment factory to the dummy BEFORE closing the Publication,
 * or in-flight WebView resource requests can throw "zip file closed".
 */
@OptIn(ExperimentalReadiumApi::class)
private fun teardownReadiumHost(refs: ReadiumHostRefs, controller: ReadiumReaderController) {
    val act = refs.activity
    if (act != null) {
        runCatching {
            val fm = act.supportFragmentManager
            listOf(READIUM_CANVAS_TAG, READIUM_SPIKE_TAG).forEach { tag ->
                fm.findFragmentByTag(tag)?.let { existing ->
                    fm.beginTransaction().remove(existing).commitNowAllowingStateLoss()
                }
            }
            // Reset factory so it never retains the closed Publication.
            fm.fragmentFactory = ReadiumEpubEngine.createDummyNavigatorFactory()
        }
    }
    refs.navigator?.let { controller.detach(it) }
    refs.navigator = null
    runCatching { refs.publication?.close() }
    refs.publication = null
    refs.chapterProgression = 0.0
}

private fun normalizeHrefPath(raw: String): String {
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
private fun matchReadingOrderIndex(publication: Publication, href: String): Int {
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

private fun normalizedHrefsMatch(a: String, b: String): Boolean =
    a.isNotBlank() && b.isNotBlank() &&
        (a == b || a.endsWith("/$b") || b.endsWith("/$a"))

/**
 * Map [sourceIndex] from one href list to the other by normalized href,
 * or -1 when the href has no counterpart. Exact matches win over
 * path-suffix matches; duplicate hrefs (repeated spine entries) resolve
 * by occurrence ordinal, so the nth copy maps to the nth copy.
 */
private fun mapIndexByNormalizedHref(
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
private fun normalizedReadingOrderHrefs(publication: Publication): List<String> =
    publication.readingOrder.map { normalizeHrefPath(it.href.toString()) }

/**
 * Session chapter index -> readingOrder index. Identity only when no
 * session hrefs were supplied (legacy callers); -1 when the chapter has
 * no readingOrder resource.
 */
@OptIn(ExperimentalReadiumApi::class)
private fun mapSessionIndexToReadingOrderIndex(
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
private fun mapSessionIndexToReadingOrderIndexNearest(
    normalizedChapterHrefs: List<String>,
    publication: Publication,
    sessionIndex: Int,
    direction: Int
): Int {
    if (normalizedChapterHrefs.isEmpty()) {
        return sessionIndex.takeIf { it in publication.readingOrder.indices } ?: -1
    }
    val readingOrderHrefs = normalizedReadingOrderHrefs(publication)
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
private fun mapReadingOrderIndexToSessionIndex(
    normalizedChapterHrefs: List<String>,
    publication: Publication,
    readingOrderIndex: Int
): Int {
    if (normalizedChapterHrefs.isEmpty()) return readingOrderIndex
    return mapIndexByNormalizedHref(
        normalizedReadingOrderHrefs(publication),
        normalizedChapterHrefs,
        readingOrderIndex
    )
}

/** Parse #RGB / #RRGGBB / #AARRGGBB into an ARGB int; [fallback] on failure. */
private fun parseHexColorArgb(hex: String, fallback: Int): Int {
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

private fun isDarkBackground(effectiveBg: Color, settings: ReaderThemeSettings): Boolean {
    val bg = if (effectiveBg.alpha > 0f) {
        effectiveBg
    } else {
        // Cinematic/transparent canvas: judge darkness from the theme hex.
        Color(parseHexColorArgb(settings.bgColorHex, android.graphics.Color.BLACK))
    }
    return bg.luminance() < 0.5f
}

@OptIn(ExperimentalReadiumApi::class)
private fun buildEpubPreferences(
    settings: ReaderThemeSettings,
    darkTheme: Boolean
): EpubPreferences = EpubPreferences(
    theme = if (darkTheme) Theme.DARK else Theme.LIGHT,
    backgroundColor = ReadiumColor(
        parseHexColorArgb(settings.bgColorHex, android.graphics.Color.BLACK)
    ),
    textColor = ReadiumColor(
        parseHexColorArgb(settings.textColorHex, android.graphics.Color.WHITE)
    ),
    publisherStyles = true,
    scroll = settings.readiumScrollMode,
    // Native defaults are 21sp / 22dp; Readium takes factors around 1.0.
    fontSize = (settings.fontSizeSp / 21.0).coerceIn(0.5, 2.5),
    pageMargins = (settings.horizontalMarginDp / 22.0).coerceIn(0.2, 3.0)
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
private class ReadiumGestureFrameLayout(context: Context) : FrameLayout(context) {

    var currentFontSizeSp: () -> Float = { 21f }
    var onPinchFontSize: ((Float) -> Unit)? = null
    var onPinchEnd: ((Float) -> Unit)? = null

    var pullEnabled: () -> Boolean = { false }
    var chapterProgressionSnapshot: () -> Double = { 0.0 }
    var onPullPrevious: (() -> Unit)? = null
    var onPullNext: (() -> Unit)? = null

    private var pinchStartFontSp: Float = 21f
    private var pinchAccumulatedFactor: Float = 1f
    private var pinchTargetFontSp: Float = 21f
    private var lastPinchEmitMs: Long = 0L
    private var pinching: Boolean = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinching = true
                pinchStartFontSp = currentFontSizeSp().coerceIn(12f, 42f)
                pinchAccumulatedFactor = 1f
                pinchTargetFontSp = pinchStartFontSp
                lastPinchEmitMs = 0L
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                if (factor.isNaN() || factor <= 0f) return true
                pinchAccumulatedFactor *= factor
                pinchTargetFontSp =
                    (pinchStartFontSp * pinchAccumulatedFactor).coerceIn(12f, 42f)
                val now = System.currentTimeMillis()
                if (now - lastPinchEmitMs >= 80L) {
                    lastPinchEmitMs = now
                    onPinchFontSize?.invoke(pinchTargetFontSp)
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                pinching = false
                onPinchEnd?.invoke(pinchTargetFontSp)
            }
        }
    )

    private var pullDownY: Float = 0f
    private var pullAtChapterStart: Boolean = false
    private var pullAtChapterEnd: Boolean = false
    private var pullTracking: Boolean = false
    private var pullFired: Boolean = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        trackPull(event)
        return super.dispatchTouchEvent(event)
    }

    private fun trackPull(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pullDownY = event.y
                // Boundary snapshot at touch-down: scrolling into the
                // boundary mid-gesture must not arm a chapter switch.
                val webView = findCenteredShownWebView()
                if (webView != null) {
                    pullAtChapterStart = !webView.canScrollVertically(-1)
                    pullAtChapterEnd = !webView.canScrollVertically(1)
                } else {
                    val progression = chapterProgressionSnapshot()
                    pullAtChapterStart = progression <= 0.002
                    pullAtChapterEnd = progression >= 0.998
                }
                pullTracking = true
                pullFired = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Second finger: this is a pinch, not a pull.
                pullTracking = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pullTracking || pullFired || pinching) return
                if (event.pointerCount != 1 || !pullEnabled()) return
                val thresholdPx = 72f * resources.displayMetrics.density
                val dy = event.y - pullDownY
                when {
                    pullAtChapterStart && dy > thresholdPx -> {
                        pullFired = true
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onPullPrevious?.invoke()
                    }
                    pullAtChapterEnd && dy < -thresholdPx -> {
                        pullFired = true
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onPullNext?.invoke()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pullTracking = false
                pullFired = false
            }
        }
    }

    /**
     * The active page's WebView: shown, laid out, at least partly visible
     * on screen, and centered closest to this wrapper's center. Adjacent
     * ViewPager2 pages keep their WebViews shown but off-center, so the
     * centered one wins. Null when no WebView qualifies.
     */
    private fun findCenteredShownWebView(): WebView? {
        val candidates = mutableListOf<WebView>()
        collectShownWebViews(this, candidates)
        if (candidates.isEmpty()) return null
        val wrapperLocation = IntArray(2)
        getLocationOnScreen(wrapperLocation)
        val centerX = wrapperLocation[0] + width / 2f
        val centerY = wrapperLocation[1] + height / 2f
        val visibleRect = Rect()
        return candidates
            .filter { webView ->
                webView.getGlobalVisibleRect(visibleRect) && !visibleRect.isEmpty
            }
            .minByOrNull { webView ->
                val location = IntArray(2)
                webView.getLocationOnScreen(location)
                val dx = location[0] + webView.width / 2f - centerX
                val dy = location[1] + webView.height / 2f - centerY
                dx * dx + dy * dy
            }
    }

    private fun collectShownWebViews(view: View, out: MutableList<WebView>) {
        if (view.visibility != View.VISIBLE || !view.isShown) return
        if (view is WebView) {
            if (view.width > 0 && view.height > 0) out.add(view)
            return
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectShownWebViews(view.getChildAt(index), out)
            }
        }
    }
}

/**
 * Build 1 Readium canvas: hosts EpubNavigatorFragment inside the existing
 * reader chrome. The WebView container statically reserves the status bar,
 * navigation bar, and status-footer height, so toggling the reader overlay
 * never resizes (reflows) it. Position is reported via [onLocatorChanged];
 * the caller debounces persistence.
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
fun ReadiumCanvasHost(
    epubUri: String,
    controller: ReadiumReaderController,
    settings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    onPersistSettings: (ReaderThemeSettings) -> Unit,
    effectiveBg: Color,
    compiledReplaceRules: List<CompiledReplaceRule>,
    initialLocatorJson: String?,
    initialChapterIndex: Int,
    chapterTitles: List<String>,
    // Session chapter hrefs in session-index order; used to map between
    // session indices and readingOrder indices by href (they can differ).
    chapterHrefs: List<String> = emptyList(),
    totalWords: Int,
    isCurrentPositionBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onToggleOverlayOrStopScroll: () -> Unit,
    onOpenIllustrationHref: (String) -> Unit,
    onLocatorChanged: (progression: Float, chapterIndex: Int, locatorJson: String) -> Unit,
    onFallbackToNative: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val appContext = remember(context) { context.applicationContext }

    val refs = remember { ReadiumHostRefs() }
    SideEffect { refs.activity = activity }

    val normalizedChapterHrefs = remember(chapterHrefs) {
        chapterHrefs.map(::normalizeHrefPath)
    }
    val normalizedChapterHrefsState = rememberUpdatedState(normalizedChapterHrefs)
    SideEffect { controller.normalizedSessionChapterHrefs = normalizedChapterHrefs }

    // Latest-value holders for long-lived callbacks/effects.
    val settingsState = rememberUpdatedState(settings)
    val effectiveBgState = rememberUpdatedState(effectiveBg)
    val rulesState = rememberUpdatedState(compiledReplaceRules)
    val initialLocatorJsonState = rememberUpdatedState(initialLocatorJson)
    val initialChapterIndexState = rememberUpdatedState(initialChapterIndex)
    val onUpdateLiveSettingsState = rememberUpdatedState(onUpdateLiveSettings)
    val onPersistSettingsState = rememberUpdatedState(onPersistSettings)
    val onToggleOverlayState = rememberUpdatedState(onToggleOverlayOrStopScroll)
    val onOpenIllustrationState = rememberUpdatedState(onOpenIllustrationHref)
    val onLocatorChangedState = rememberUpdatedState(onLocatorChanged)

    var navigatorState by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var progression by remember { mutableFloatStateOf(0f) }
    var chapterProgression by remember { mutableFloatStateOf(0f) }
    var chapterIndexState by remember { mutableIntStateOf(initialChapterIndex) }
    // Latest-value holders for the pull-to-switch callbacks wired into the
    // AndroidView below (they read these at gesture time).
    val chapterIndexStateUpdated = rememberUpdatedState(chapterIndexState)
    val chapterCountStateUpdated = rememberUpdatedState(chapterTitles.size)

    val containerId = remember { View.generateViewId() }
    val rulesFingerprint = remember(compiledReplaceRules) {
        ReaderTextReplacer.computeRulesFingerprint(compiledReplaceRules)
    }
    val containerBgArgb = if (effectiveBg.alpha > 0f) {
        effectiveBg.toArgb()
    } else {
        parseHexColorArgb(settings.bgColorHex, android.graphics.Color.BLACK)
    }

    val navigatorListener = remember {
        object : EpubNavigatorFragment.Listener {
            override fun onExternalLinkActivated(url: AbsoluteUrl) {
                val urlString = url.toString()
                if (urlString.startsWith(ILLUSTRATION_BRIDGE_PREFIX)) {
                    // Injected image-tap script: href is the raw img src.
                    val href = runCatching {
                        Uri.parse(urlString).getQueryParameter("href")
                    }.getOrNull()
                    if (!href.isNullOrBlank()) {
                        onOpenIllustrationState.value(href)
                    }
                } else {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlString))
                        val host = refs.activity
                        if (host != null) {
                            host.startActivity(intent)
                        } else {
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            appContext.startActivity(intent)
                        }
                    }
                }
                // Internal links (incl. footnotes) never reach here; the
                // navigator follows them by default for Build 1.
            }
        }
    }

    val tapListener = remember {
        object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                onToggleOverlayState.value()
                return true
            }
        }
    }

    // Open (and reopen) the Publication. Transform-affecting settings are
    // baked into the XHTML transformer, so changing them reopens the book
    // at the preserved locator: that includes the theme colors and the
    // effective background's darkness (both feed ReadiumTransformConfig),
    // and the scroll mode, which is applied by reopen only. Font/margin
    // (and theme colors, for instant feedback) also flow through live
    // EpubPreferences below. Reopens are debounced so slider drags in the
    // typography sheet don't thrash the navigator.
    LaunchedEffect(
        epubUri,
        settings.lineHeightMultiplier,
        settings.textJustified,
        settings.paragraphIndent,
        settings.readiumScrollMode,
        isDarkBackground(effectiveBg, settings),
        settings.bgColorHex,
        settings.textColorHex,
        rulesFingerprint
    ) {
        val act = activity
        if (act == null) {
            error = "Readium beta needs a FragmentActivity host."
            loading = false
            return@LaunchedEffect
        }
        val sameBook = refs.currentEpubUri == epubUri
        val liveLocatorJson = if (sameBook) controller.currentLocatorJson() else null
        val preserveLocatorJson = liveLocatorJson ?: initialLocatorJsonState.value
        if (!sameBook) {
            controller.reset()
            progression = 0f
            chapterProgression = 0f
            chapterIndexState = initialChapterIndexState.value
        }
        refs.currentEpubUri = epubUri

        if (refs.publication != null) {
            // Reopen path only: let rapid setting changes settle first.
            delay(300L)
        }

        teardownReadiumHost(refs, controller)
        navigatorState = null
        error = null
        loading = true

        val currentSettings = settingsState.value
        val transformConfig = ReadiumTransformConfig(
            replaceRules = rulesState.value,
            lineHeight = currentSettings.lineHeightMultiplier.toDouble(),
            textJustified = currentSettings.textJustified,
            paragraphIndent = currentSettings.paragraphIndent,
            darkTheme = isDarkBackground(effectiveBgState.value, currentSettings),
            scrollMode = currentSettings.readiumScrollMode,
            bgColorHex = currentSettings.bgColorHex,
            textColorHex = currentSettings.textColorHex
        )
        val publication = withContext(Dispatchers.IO) {
            val file = ReadiumEpubEngine.localCachedEpubFile(appContext, epubUri)
                ?: return@withContext null
            ReadiumEpubEngine.openPublication(appContext, file, transformConfig)
        }
        if (!isActive) {
            // Superseded by a newer reopen/dispose while opening.
            runCatching { publication?.close() }
            return@LaunchedEffect
        }
        if (publication == null) {
            error = "Could not open this EPUB with Readium. " +
                "Turn off Reader Engine: Readium (Beta) in Reader Settings to use the Native reader."
            loading = false
            return@LaunchedEffect
        }
        refs.publication = publication

        runCatching {
            val fm = act.supportFragmentManager
            // Remove any restored/dummy fragment from process death first.
            listOf(READIUM_CANVAS_TAG, READIUM_SPIKE_TAG).forEach { tag ->
                fm.findFragmentByTag(tag)?.let { existing ->
                    fm.beginTransaction().remove(existing).commitNowAllowingStateLoss()
                }
            }
            val parsedLocator = preserveLocatorJson
                ?.let { json ->
                    runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()
                }
            // Stale-locator guard (first open / toggle-on only; a live
            // locator from this canvas session is always trusted): native
            // saves keep the stored Readium locator, so if native reading
            // advanced to another chapter since, the locator's href chapter
            // disagrees with initialChapterIndex and must not drag the
            // reader backwards. Fall back to that chapter's start.
            // Compare in session-index space: the locator's readingOrder
            // index is mapped back by href before comparing with
            // initialChapterIndex (a session index).
            val initialLocator = parsedLocator
                ?.takeIf { locator ->
                    liveLocatorJson != null ||
                        mapReadingOrderIndexToSessionIndex(
                            normalizedChapterHrefsState.value,
                            publication,
                            matchReadingOrderIndex(
                                publication,
                                locator.href.toString()
                            )
                        ) == initialChapterIndexState.value
                }
                ?: publication.readingOrder
                    .getOrNull(
                        mapSessionIndexToReadingOrderIndexNearest(
                            normalizedChapterHrefsState.value,
                            publication,
                            initialChapterIndexState.value,
                            direction = 1
                        )
                    )
                    ?.let { link -> publication.locatorFromLink(link) }
            // Pin the scroll mode this navigator is created with; live
            // preference submissions below reuse it so a pending scroll
            // change is never submitted to the outgoing navigator.
            refs.appliedScrollMode = settingsState.value.readiumScrollMode
            fm.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
                initialLocator = initialLocator,
                initialPreferences = buildEpubPreferences(
                    settingsState.value,
                    isDarkBackground(effectiveBgState.value, settingsState.value)
                ),
                listener = navigatorListener
            )
            val fragment = fm.fragmentFactory.instantiate(
                act.classLoader,
                EpubNavigatorFragment::class.java.name
            ) as EpubNavigatorFragment
            fm.beginTransaction()
                .add(containerId, fragment, READIUM_CANVAS_TAG)
                .commitNowAllowingStateLoss()
            if (!settingsState.value.readiumScrollMode) {
                // Paginated edge taps only. In scroll mode taps fall through
                // to the overlay toggle instead of jumping chapters.
                fragment.addInputListener(
                    DirectionalNavigationAdapter(
                        fragment,
                        animatedTransition = true
                    )
                )
            }
            fragment.addInputListener(tapListener)
            refs.navigator = fragment
            controller.attach(fragment, publication)
            navigatorState = fragment
        }.onFailure {
            teardownReadiumHost(refs, controller)
            navigatorState = null
            error = "Readium navigator failed to start: " +
                (it.message ?: it.javaClass.simpleName)
        }
        loading = false
    }

    // Track position; first emission also flushes any queued controller
    // target (bug #843 guard lives in the controller).
    LaunchedEffect(navigatorState) {
        val nav = navigatorState ?: return@LaunchedEffect
        nav.currentLocator.collect { locator ->
            controller.onLocator(locator)
            val total = (locator.locations.totalProgression ?: 0.0).coerceIn(0.0, 1.0)
            val withinChapter = (locator.locations.progression ?: 0.0).coerceIn(0.0, 1.0)
            refs.chapterProgression = withinChapter
            progression = total.toFloat()
            chapterProgression = withinChapter.toFloat()
            refs.publication?.let { pub ->
                // chapterIndexState (footer title + onLocatorChanged) is a
                // session index; map the locator's readingOrder index back
                // by href. Unmappable resources keep the previous index.
                val sessionIndex = mapReadingOrderIndexToSessionIndex(
                    normalizedChapterHrefsState.value,
                    pub,
                    matchReadingOrderIndex(pub, locator.href.toString())
                )
                if (sessionIndex >= 0) chapterIndexState = sessionIndex
            }
            val locatorJson = runCatching { locator.toJSON().toString() }
                .getOrNull().orEmpty()
            onLocatorChangedState.value(total.toFloat(), chapterIndexState, locatorJson)
        }
    }

    // Live preferences for font/margin/theme. Scroll mode is deliberately
    // absent: it is applied by the reopen above only, and submitting it
    // here would race that reopen (new mode on the outgoing navigator).
    // The submitted preferences also pin scroll to the mode the live
    // navigator was created with, so an unrelated font/margin/theme change
    // made while a scroll change is pending cannot smuggle it in. Skip the
    // first fire per navigator: initialPreferences already applied via
    // createFragmentFactory, resubmitting would double-reflow on open.
    var appliedInitialPrefs by remember(navigatorState) { mutableStateOf(false) }
    LaunchedEffect(
        settings.fontSizeSp,
        settings.horizontalMarginDp,
        settings.bgColorHex,
        settings.textColorHex,
        effectiveBg,
        navigatorState
    ) {
        val nav = navigatorState ?: return@LaunchedEffect
        if (!appliedInitialPrefs) {
            appliedInitialPrefs = true
            return@LaunchedEffect
        }
        nav.submitPreferences(
            buildEpubPreferences(
                settingsState.value.copy(
                    readiumScrollMode = refs.appliedScrollMode
                ),
                isDarkBackground(effectiveBgState.value, settingsState.value)
            )
        )
    }

    // Final teardown only; book switches/reopens tear down in the open
    // effect above, so this must not key on epubUri (it could otherwise
    // race and close the freshly reopened publication).
    DisposableEffect(Unit) {
        onDispose {
            teardownReadiumHost(refs, controller)
            controller.reset()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(containerBgArgb))
    ) {
        // Always present so the fragment container exists before the
        // Publication finishes opening. Background set before first paint
        // to avoid OLED white flashes.
        AndroidView(
            factory = { ctx ->
                ReadiumGestureFrameLayout(ctx).apply {
                    setBackgroundColor(containerBgArgb)
                    addView(
                        FragmentContainerView(ctx).apply {
                            id = containerId
                            setBackgroundColor(containerBgArgb)
                        },
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
            },
            update = { wrapper ->
                wrapper.setBackgroundColor(containerBgArgb)
                (wrapper.getChildAt(0) as? FragmentContainerView)
                    ?.setBackgroundColor(containerBgArgb)
                wrapper.currentFontSizeSp = { settingsState.value.fontSizeSp }
                wrapper.onPinchFontSize = { fontSp ->
                    onUpdateLiveSettingsState.value(
                        settingsState.value.copy(fontSizeSp = fontSp)
                    )
                }
                wrapper.onPinchEnd = { fontSp ->
                    val next = settingsState.value.copy(fontSizeSp = fontSp)
                    onUpdateLiveSettingsState.value(next)
                    onPersistSettingsState.value(next)
                }
                // Pull-to-switch is a scroll-mode gesture only; in
                // paginated mode edge taps / page turns own navigation.
                wrapper.pullEnabled = {
                    settingsState.value.readiumScrollMode &&
                        settingsState.value.chapterPullToSwitch
                }
                wrapper.chapterProgressionSnapshot = { refs.chapterProgression }
                // Explicit chapter jumps (not page turns), bounds-checked
                // against the chapter list, mirroring the bottom bar's
                // previous/next chapter arrows.
                wrapper.onPullPrevious = {
                    val index = chapterIndexStateUpdated.value
                    if (index > 0) controller.goChapter(index - 1, direction = -1)
                }
                wrapper.onPullNext = {
                    val index = chapterIndexStateUpdated.value
                    if (index < chapterCountStateUpdated.value - 1) {
                        controller.goChapter(index + 1)
                    }
                }
            },
            // Static insets only: status bar + navigation bar + the
            // ReaderBottomStatusFooter content height. The footer is two
            // 9.5sp rows with a 1dp spacer and 3dp vertical padding, and
            // itself applies navigationBarsPadding; the native canvas
            // reserves 34dp for it (ReaderCanvasHost bottom padding), so
            // 34dp here plus navigationBarsPadding clears it exactly.
            // Nothing here keys on overlay visibility, so toggling the
            // overlay causes zero WebView reflow.
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = 34.dp)
        )

        when {
            error != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(20.dp)
                ) {
                    Text(
                        text = "Readium (Beta) couldn't open this book",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.padding(top = 8.dp))
                    Text(
                        text = error.orEmpty(),
                        color = Color(0xFFB8BCC6),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.padding(top = 16.dp))
                    TextButton(onClick = onFallbackToNative) {
                        Text("Open in Native Reader")
                    }
                }
            }
            loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            }
        }

        if (error == null) {
            // Top-right invisible bookmark zone, mirroring the native canvas.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .size(56.dp)
                    .clickable { onToggleBookmark() },
                contentAlignment = Alignment.TopEnd
            ) {
                Icon(
                    imageVector = if (isCurrentPositionBookmarked) {
                        Icons.Filled.Bookmark
                    } else {
                        Icons.Outlined.BookmarkBorder
                    },
                    contentDescription = if (isCurrentPositionBookmarked) {
                        "Bookmarked"
                    } else {
                        "Bookmark"
                    },
                    tint = if (isCurrentPositionBookmarked) {
                        Color.White
                    } else {
                        Color.White.copy(alpha = 0.35f)
                    },
                    modifier = Modifier
                        .padding(top = 6.dp, end = 10.dp)
                        .size(22.dp)
                )
            }
        }

        if (error == null && navigatorState != null) {
            // Status footer; its height is reserved statically by the
            // AndroidView padding above, so it never covers chapter text
            // and toggling the overlay never resizes the WebView.
            val chapterCount = chapterTitles.size.coerceAtLeast(1)
            val effectiveTotalWords = if (totalWords > 0) {
                totalWords
            } else {
                chapterCount * 250
            }
            val totalPages = (effectiveTotalWords / 250.0).roundToInt().coerceAtLeast(1)
            val currentPage = (totalPages * progression).roundToInt()
                .coerceIn(1, totalPages)
            // Per-chapter word counts aren't available here; estimate an
            // even split and drive within-chapter position from the
            // locator's chapter progression.
            val chapterWords = (effectiveTotalWords / chapterCount).coerceAtLeast(1)
            val chPages = (chapterWords / 250.0).roundToInt().coerceAtLeast(1)
            val curChPage = (chPages * chapterProgression).roundToInt()
                .coerceIn(1, chPages)
            val chMinsLeft = ((chapterWords * (1f - chapterProgression)) / 260.0)
                .roundToInt().coerceAtLeast(1)
            val bookMinsLeft = ((effectiveTotalWords * (1f - progression)) / 260.0)
                .roundToInt().coerceAtLeast(1)
            ReaderBottomStatusFooter(
                chapterTitle = chapterTitles.getOrNull(chapterIndexState)
                    ?: "Chapter ${chapterIndexState + 1}",
                chMinsLeft = chMinsLeft,
                bookMinsLeft = bookMinsLeft,
                curChPage = curChPage,
                chPages = chPages,
                currentPage = currentPage,
                totalPages = totalPages,
                backgroundColor = Color(containerBgArgb),
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
