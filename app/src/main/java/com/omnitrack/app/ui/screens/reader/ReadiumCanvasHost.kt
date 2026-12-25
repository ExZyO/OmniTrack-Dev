package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ActionMode
import android.view.HapticFeedbackConstants
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.ReadiumEpubEngine
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.ReadiumParityLogic
import com.omnitrack.app.data.reader.ReadiumTransformConfig
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.html.HtmlDecorationTemplate
import org.readium.r2.navigator.html.HtmlDecorationTemplates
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
private const val FOOTNOTE_BRIDGE_PREFIX = "https://omnitrack.local/footnote"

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
private object EmptySelectionActionModeCallback : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        menu?.clear()
        return true
    }
    override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
        menu?.clear()
        return true
    }
    override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean = false
    override fun onDestroyActionMode(mode: ActionMode?) = Unit
}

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

    /** Chapter landing to enforce after load (scroll mode): top or bottom. */
    class LandingRequest(val id: Long, val href: String, val bottom: Boolean)
    @Volatile var landingRequest: LandingRequest? = null
        internal set
    private var landingSeq: Long = 0L

    /**
     * Invoked on the main thread immediately BEFORE a go() that changes
     * the spine resource, so the host can snapshot the outgoing chapter
     * and hold it over the incoming WebView until first paint (the
     * quarter-second blank/backdrop flash on chapter switch).
     */
    @Volatile var onBeforeChapterSwitch: (() -> Unit)? = null
    @Volatile var onIllustrationJumpBusy: ((Boolean) -> Unit)? = null

    /** Normalized href of the last emitted locator, or null. */
    fun currentHref(): String? = lastLocator?.href?.toString()
        ?.let(::normalizeHrefPath)

    /**
     * Call inside a dispatch lambda right before nav.go(): snapshots via
     * [onBeforeChapterSwitch] when the resource actually changes, and
     * records the landing to enforce ([bottom] null = exact position,
     * no top/bottom enforcement). Any new navigation supersedes the
     * previous landing.
     */
    private fun prepareChapterSwitch(targetHref: String, bottom: Boolean?) {
        val target = normalizeHrefPath(targetHref)
        if (target.isNotBlank() && target != currentHref()) {
            runCatching { onBeforeChapterSwitch?.invoke() }
        }
        landingRequest = if (bottom != null && target.isNotBlank()) {
            LandingRequest(++landingSeq, target, bottom)
        } else {
            null
        }
    }

    /** User touched the canvas: stop enforcing / covering. */
    fun cancelLanding() { landingRequest = null }

    /**
     * Normalized session chapter hrefs (EpubBookSession.chapters order),
     * wired by the host. Session indices and readingOrder indices are NOT
     * interchangeable: a ZIP-fallback session lists the full OPF spine,
     * while Readium's readingOrder may drop spine items (e.g. linear="no"
     * or items its parser rejects), shifting every later index. All
     * chapter-index entry points therefore map by href.
     */
    internal var normalizedSessionChapterHrefs: List<String> = emptyList()
    internal var cachedReadingOrderHrefs: List<String> = emptyList()
    internal var chapterWordCounts: List<Int> = emptyList()
    @Volatile var chapterProgression: Double = 0.0
        internal set
    @Volatile var selectionActive: Boolean = false
        internal set
    @Volatile var lastProgrammaticScrollMs: Long = 0L
        internal set

    /** True once a navigator is attached and its first locator has emitted. */
    val isReady: Boolean
        get() = navigator != null && locatorReady

    internal fun attach(nav: EpubNavigatorFragment, pub: Publication) {
        navigator = nav
        publication = pub
        cachedReadingOrderHrefs = normalizedReadingOrderHrefs(pub)
        locatorReady = false
    }

    internal fun detach(nav: EpubNavigatorFragment) {
        if (navigator === nav) {
            navigator = null
            publication = null
            cachedReadingOrderHrefs = emptyList()
            locatorReady = false
        }
    }

    /** Full reset on host dispose / book switch. Drops any queued target. */
    internal fun reset() {
        navigator = null
        publication = null
        cachedReadingOrderHrefs = emptyList()
        locatorReady = false
        lastLocator = null
        pendingTarget = null
        landingRequest = null
        lastProgrammaticScrollMs = 0L
    }

    internal fun onLocator(locator: Locator) {
        lastLocator = locator
        chapterProgression = (locator.locations.progression ?: 0.0).coerceIn(0.0, 1.0)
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
        lastProgrammaticScrollMs = System.currentTimeMillis()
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
                prepareChapterSwitch(link.href.toString(), bottom = false)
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
        val counts = chapterWordCounts
        val hrefs = normalizedSessionChapterHrefs
        dispatch { nav, pub ->
            // Weighted by real per-chapter word counts when known.
            // (publication.positions() exists in 3.1.2 but its extension
            // import path could not be verified; weighted mapping is the
            // documented fallback and is close for uneven chapters.)
            val chapterCount = if (hrefs.isNotEmpty()) hrefs.size else pub.readingOrder.size
            val (sessionIdx, inner) = ReadiumParityLogic.fractionToChapter(
                clamped, counts, chapterCount
            )
            val roIdx = mapSessionIndexToReadingOrderIndexNearest(hrefs, pub, sessionIdx, 1)
            val link = pub.readingOrder.getOrNull(roIdx) ?: return@dispatch
            val targetHrefNorm = normalizeHrefPath(link.href.toString())
            if (targetHrefNorm.isNotBlank() && targetHrefNorm == currentHref()) {
                // Same-chapter scrub: jump immediately in DOM without reloading the resource.
                val targetProg = inner.coerceIn(0.0, 1.0)
                chapterProgression = targetProg
                nav.lifecycleScope.launch {
                    runCatching {
                        nav.evaluateJavascript(
                            "(function(){var el=document.scrollingElement||document.documentElement;" +
                            "if(!el)return;var maxS=Math.max(0,el.scrollHeight-window.innerHeight);" +
                            "window.scrollTo(0,Math.round($targetProg*maxS));})()"
                        )
                    }
                }
                return@dispatch
            }
            val base = pub.locatorFromLink(link) ?: return@dispatch
            prepareChapterSwitch(link.href.toString(), bottom = null)
            nav.go(
                base.copy(locations = base.locations.copy(
                    progression = inner, totalProgression = clamped.toDouble())),
                animated = false
            )
        }
    }

    /**
     * Jump to session chapter [index] at within-chapter [progression].
     * [enforceLanding] true = pin to chapter END after load (pull-to-
     * previous), false = pin to START, null = exact position, no JS
     * landing loop. Never infer it from progression: TTS/block jumps
     * near chapter start (progression <= 0.01) must not get pinned to
     * scrollTo(0,0) for seconds.
     */
    fun goChapterProgression(
        index: Int,
        progression: Double,
        direction: Int = 1,
        enforceLanding: Boolean? = null
    ) {
        val hrefs = normalizedSessionChapterHrefs
        dispatch { nav, pub ->
            val roIdx = mapSessionIndexToReadingOrderIndexNearest(hrefs, pub, index, direction)
            val link = pub.readingOrder.getOrNull(roIdx) ?: return@dispatch
            val base = pub.locatorFromLink(link) ?: return@dispatch
            prepareChapterSwitch(link.href.toString(), bottom = enforceLanding)
            nav.go(
                base.copy(locations = base.locations.copy(
                    progression = progression.coerceIn(0.0, 1.0))),
                animated = false
            )
        }
    }

    /**
     * Jump via a text-context locator (href + progression + before/
     * highlight/after), built as Locator JSON to avoid depending on the
     * Locator constructor signature.
     */
    fun goTextContext(
        sessionChapterIndex: Int,
        progression: Double,
        before: String,
        highlight: String,
        after: String
    ) {
        val hrefs = normalizedSessionChapterHrefs
        dispatch { nav, pub ->
            val roIdx = mapSessionIndexToReadingOrderIndexNearest(
                hrefs, pub, sessionChapterIndex, 1)
            val link = pub.readingOrder.getOrNull(roIdx) ?: return@dispatch
            val base = pub.locatorFromLink(link) ?: return@dispatch
            val json = runCatching {
                val obj = base.toJSON()
                obj.put("locations", JSONObject().put(
                    "progression", progression.coerceIn(0.0, 1.0)))
                if (highlight.isNotBlank()) {
                    obj.put("text", JSONObject()
                        .put("before", before)
                        .put("highlight", highlight)
                        .put("after", after))
                }
                obj
            }.getOrNull() ?: return@dispatch
            val locator = runCatching { Locator.fromJSON(json) }.getOrNull()
                ?: return@dispatch
            prepareChapterSwitch(link.href.toString(), bottom = null)
            nav.go(locator, animated = false)
        }
    }

    suspend fun evaluateJs(script: String): String? =
        runCatching { navigator?.evaluateJavascript(script) }.getOrNull()

    /**
     * Returns the trimmed plain text (up to 160 chars) of the topmost visible
     * prose/heading block in the viewport, used to land on the exact same
     * paragraph when switching from Readium back to the native reader.
     */
    suspend fun visibleTopParagraphSnippet(): String? {
        val raw = evaluateJs(
            "(function(){var els=document.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,blockquote');" +
            "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
            "if(r.bottom>8&&r.top<window.innerHeight){" +
            "var t=(els[i].innerText||els[i].textContent||'').replace(/\\s+/g,' ').trim();" +
            "if(t.length>=6)return t.slice(0,160);}}return '';})()"
        )
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching { (JSONTokener(raw).nextValue() as? String)?.trim() }
            .getOrNull()?.takeIf { it.length >= 6 }
    }

    fun clearSelection() {
        // Clear the gesture gate immediately; waiting for the next
        // selection poll tick left swipe/pull ignored for ~400ms.
        selectionActive = false
        runCatching { navigator?.clearSelection() }
    }

    /**
     * Native selection (SelectableNavigator.currentSelection, verified
     * 3.1.2: suspend, returns Selection(locator, rect)). The locator is
     * properly anchored (cssSelector + text before/highlight/after), so
     * highlights saved from it paint as decorations. Null when nothing
     * is selected or the navigator is not attached.
     */
    suspend fun currentSelectionInfo(): Pair<String, String?>? {
        val selection = runCatching { navigator?.currentSelection() }
            .getOrNull() ?: return null
        val text = selection.locator.text.highlight
            ?.takeIf { it.isNotBlank() } ?: return null
        val json = runCatching { selection.locator.toJSON().toString() }
            .getOrNull()
        return text to json
    }

    /**
     * Expands the current WebView selection to its enclosing block element
     * (`p`, `li`, `blockquote`, heading, cell, `pre`) and returns
     * `(selectedText, locatorJson, rawJsProbeJson)`.
     */
    suspend fun selectCurrentParagraph(): Triple<String, String?, String>? {
        val probeRaw = evaluateJs(
            "(function(){var s=window.getSelection();" +
            "if(!s||s.rangeCount===0)return '';" +
            "var r=s.getRangeAt(0);var n=r.commonAncestorContainer;" +
            "if(n&&n.nodeType===3)n=n.parentElement;" +
            "var blk=(n&&n.closest)?n.closest('p,li,blockquote,h1,h2,h3,h4,h5,h6,td,th,pre'):null;" +
            "if(!blk)return '';" +
            "var nr=document.createRange();nr.selectNodeContents(blk);" +
            "window.__otExpanding=true;" +
            "s.removeAllRanges();s.addRange(nr);" +
            "setTimeout(function(){window.__otExpanding=false;" +
            "document.dispatchEvent(new Event('selectionchange'));},350);" +
            "var t=s.toString();if(!t||!t.trim())return '';" +
            "var rect=nr.getBoundingClientRect();" +
            "return JSON.stringify({t:t,b:'',a:'',l:rect.left,tp:rect.top,rt:rect.right,bt:rect.bottom," +
            "vw:window.innerWidth||0,vh:window.innerHeight||0," +
            "r:(typeof window.readium!=='undefined'?1:0)});})()"
        )
        val decoded = runCatching {
            if (probeRaw.isNullOrBlank() || probeRaw == "null") ""
            else JSONTokener(probeRaw).nextValue() as? String ?: ""
        }.getOrDefault("")
        if (!decoded.startsWith("{")) return null
        val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
        val native = if (obj.optInt("r", 0) == 1) currentSelectionInfo() else null
        val text = native?.first ?: obj.optString("t").takeIf { it.isNotBlank() } ?: return null
        val locator = native?.second ?: currentLocatorJson()?.let { base ->
            runCatching {
                JSONObject(base).put(
                    "text",
                    JSONObject()
                        .put("before", "")
                        .put("highlight", text.take(500))
                        .put("after", "")
                ).toString()
            }.getOrDefault(base)
        }
        return Triple(text, locator, decoded)
    }

    /** Scroll the visible resource by [px] CSS px; true if at bottom. */
    suspend fun scrollByJs(px: Double): Boolean {
        lastProgrammaticScrollMs = System.currentTimeMillis()
        val result = evaluateJs(
            "(function(){if(document.readyState==='loading'||!document.body)return 'ok';" +
            "var el=document.scrollingElement||document.documentElement;" +
            "window.scrollBy(0," + px + ");" +
            "return (el.scrollTop+window.innerHeight>=el.scrollHeight-2)?'end':'ok';})()"
        )
        return result?.contains("end") == true
    }

    suspend fun applyHighlightDecorations(
        highlights: List<ReaderHighlightEntity>,
        currentChapterIndex: Int = -1,
        currentChapterPlainText: String = ""
    ) {
        val nav = navigator ?: return
        val pub = publication ?: return
        val roHrefs = cachedReadingOrderHrefs.ifEmpty { normalizedReadingOrderHrefs(pub) }
        val sessionHrefs = normalizedSessionChapterHrefs
        val relevant = if (currentChapterIndex >= 0) {
            highlights.filter { it.chapterIndex == currentChapterIndex || it.applyToEntireBook }
        } else {
            highlights
        }
        val decorations = withContext(Dispatchers.Default) {
            val currentRoLink = if (currentChapterIndex >= 0) {
                val roIdx = mapSessionIndexToReadingOrderIndexNearest(
                    sessionHrefs, pub, currentChapterIndex, 1, roHrefs
                )
                pub.readingOrder.getOrNull(roIdx)
            } else null
            val currentBaseLocator = currentRoLink?.let { pub.locatorFromLink(it) }

            // Outer -> inner, plain -> notes on top so smaller nested highlights
            // and noted highlights always paint above larger outer highlights.
            val ordered = ReadiumParityLogic.sortHighlightsOuterToInnerNotesOnTop(
                highlights = relevant,
                hasNoteOrImage = { !it.noteText.isNullOrBlank() || !it.imagePath.isNullOrBlank() },
                spanLength = { it.selectedText.length },
                id = { it.id }
            )
            val result = ArrayList<Decoration>(ordered.size + 16)
            ordered.forEachIndexed { idx, hl ->
                val hasNote = !hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()
                val normStyle = if (hl.style == "SOLID") "HIGHLIGHT" else hl.style
                // Use Highlight as uniform carrier for all 4 styles so Readium's BOXES
                // template renders HIGHLIGHT, UNDERLINE, STRIKE, and WAVY identically.
                val style = Decoration.Style.Highlight(tint = hl.colorArgb)
                val spanLen = hl.selectedText.length.coerceAtLeast(1)
                val isTiny = hl.selectedText.trim().length <= 2
                val zIndex = (if (hasNote) 500 else 10) + idx.coerceAtMost(480)
                val extras = mapOf<String, Any>(
                    "otStyle" to normStyle,
                    "otHasNote" to hasNote,
                    "otLen" to spanLen,
                    "otTiny" to isTiny,
                    "otZ" to zIndex
                )

                // Book-wide ("apply to entire book") highlights/notes expand across every
                // occurrence in the current chapter so tapping any match opens the same note.
                if (hl.applyToEntireBook && hl.selectedText.trim().length >= 2 &&
                    currentBaseLocator != null && currentChapterPlainText.isNotEmpty()
                ) {
                    val needle = hl.selectedText.trim()
                    val starts = ReadiumParityLogic.findAllOccurrenceIndices(
                        chapterText = currentChapterPlainText,
                        query = needle,
                        caseSensitive = false,
                        wholeWord = false,
                        maxCount = 60
                    )
                    if (starts.isNotEmpty()) {
                        val chLen = currentChapterPlainText.length.coerceAtLeast(1)
                        starts.forEachIndexed { occIdx, startIdx ->
                            val ctx = ReadiumParityLogic.textContext(
                                chapterText = currentChapterPlainText,
                                matchText = needle,
                                startIndex = startIdx
                            )
                            val prog = ReadiumParityLogic.progressionForChar(startIdx, chLen)
                            val loc = runCatching {
                                val obj = currentBaseLocator.toJSON()
                                    .put("locations", JSONObject().put("progression", prog))
                                    .put(
                                        "text",
                                        JSONObject()
                                            .put("before", ctx.before)
                                            .put("highlight", ctx.highlight)
                                            .put("after", ctx.after)
                                    )
                                Locator.fromJSON(obj)
                            }.getOrNull() ?: return@forEachIndexed
                            result.add(
                                Decoration(
                                    id = "hl-${hl.id}-bw-$occIdx-s$normStyle-c${hl.colorArgb}-n${if (hasNote) 1 else 0}",
                                    locator = loc,
                                    style = style,
                                    extras = extras
                                )
                            )
                        }
                        return@forEachIndexed
                    }
                }

                val locator = hl.locatorJson?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
                    ?: synthesizedLocator(hl, roHrefs) ?: return@forEachIndexed
                result.add(
                    Decoration(
                        id = "hl-${hl.id}-s$normStyle-c${hl.colorArgb}-n${if (hasNote) 1 else 0}",
                        locator = locator,
                        style = style,
                        extras = extras
                    )
                )
            }
            result
        }
        runCatching { nav.applyDecorations(decorations, "omnitrack-highlights") }
    }

    /**
     * Paints all search matches on [sessionChapterIndex] in warm amber and highlights
     * the currently jumped occurrence in bright gold. Clears when [query] is blank.
     */
    suspend fun applySearchDecorations(
        sessionChapterIndex: Int,
        query: String?,
        activeOccurrence: Int,
        chapterPlainText: String,
        caseSensitive: Boolean,
        wholeWord: Boolean
    ) {
        val nav = navigator ?: return
        val q = query?.trim().orEmpty()
        if (q.isEmpty() || chapterPlainText.isEmpty()) {
            runCatching { nav.applyDecorations(emptyList(), "omnitrack-search") }
            return
        }
        val pub = publication ?: return
        val roIdx = mapSessionIndexToReadingOrderIndexNearest(
            normalizedSessionChapterHrefs, pub, sessionChapterIndex, 1
        )
        val link = pub.readingOrder.getOrNull(roIdx) ?: return
        val base = pub.locatorFromLink(link) ?: return
        val starts = ReadiumParityLogic.findAllOccurrenceIndices(
            chapterText = chapterPlainText,
            query = q,
            caseSensitive = caseSensitive,
            wholeWord = wholeWord,
            maxCount = 80
        )
        if (starts.isEmpty()) {
            runCatching { nav.applyDecorations(emptyList(), "omnitrack-search") }
            return
        }
        val chLen = chapterPlainText.length.coerceAtLeast(1)
        val decs = ArrayList<Decoration>(starts.size)
        starts.forEachIndexed { occIdx, startIdx ->
            val ctx = ReadiumParityLogic.textContext(
                chapterText = chapterPlainText,
                matchText = q,
                startIndex = startIdx
            )
            val prog = ReadiumParityLogic.progressionForChar(startIdx, chLen)
            val loc = runCatching {
                val obj = base.toJSON()
                    .put("locations", JSONObject().put("progression", prog))
                    .put(
                        "text",
                        JSONObject()
                            .put("before", ctx.before)
                            .put("highlight", ctx.highlight)
                            .put("after", ctx.after)
                    )
                Locator.fromJSON(obj)
            }.getOrNull() ?: return@forEachIndexed
            val isPrimary = occIdx == activeOccurrence
            decs.add(
                Decoration(
                    id = "search-$occIdx",
                    locator = loc,
                    style = Decoration.Style.Highlight(
                        tint = if (isPrimary) 0xFFFF6D00.toInt() else 0xFFD97706.toInt()
                    ),
                    extras = mapOf(
                        "otStyle" to "HIGHLIGHT",
                        "otHasNote" to false,
                        "otLen" to q.length,
                        "otTiny" to (q.length <= 2),
                        "otAlpha" to if (isPrimary) 0.65 else 0.26,
                        "otBorderBottom" to if (isPrimary) "#FFE066" else "",
                        "otZ" to if (isPrimary) 960 else 920
                    )
                )
            )
        }
        runCatching { nav.applyDecorations(decs, "omnitrack-search") }
    }

    /**
     * TTS sentence decoration anchored via readingOrder: session index
     * mapped by href + locatorFromLink (session hrefs can carry a
     * different OPF prefix and silently fail to paint).
     */
    suspend fun applyTtsDecoration(
        sessionChapterIndex: Int,
        progression: Double,
        before: String,
        highlight: String,
        after: String,
        tintArgb: Int
    ) {
        val pub = publication ?: return
        val roIdx = mapSessionIndexToReadingOrderIndexNearest(
            normalizedSessionChapterHrefs, pub, sessionChapterIndex, 1)
        val link = pub.readingOrder.getOrNull(roIdx) ?: return
        val base = pub.locatorFromLink(link) ?: return
        val json = runCatching {
            base.toJSON()
                .put("locations", JSONObject().put(
                    "progression", progression.coerceIn(0.0, 1.0)))
                .put("text", JSONObject()
                    .put("before", before)
                    .put("highlight", highlight)
                    .put("after", after))
                .toString()
        }.getOrNull() ?: return
        applyTtsDecoration(json, tintArgb)
    }

    suspend fun applyTtsDecoration(locatorJson: String?, tintArgb: Int) {
        val nav = navigator ?: return
        val locator = locatorJson?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
        val decorations = if (locator == null) emptyList() else listOf(
            Decoration(
                id = "tts-sentence", locator = locator,
                style = Decoration.Style.Highlight(tint = tintArgb),
                extras = mapOf("otStyle" to "HIGHLIGHT", "otZ" to 970)
            )
        )
        runCatching { nav.applyDecorations(decorations, "omnitrack-tts") }
    }

    suspend fun applyTtsWordDecoration(
        sessionChapterIndex: Int,
        progression: Double,
        before: String,
        highlight: String,
        after: String,
        tintArgb: Int
    ) {
        val nav = navigator ?: return
        val pub = publication ?: return
        if (highlight.isBlank()) {
            runCatching { nav.applyDecorations(emptyList(), "omnitrack-tts-word") }
            return
        }
        val roIdx = mapSessionIndexToReadingOrderIndexNearest(
            normalizedSessionChapterHrefs, pub, sessionChapterIndex, 1
        )
        val link = pub.readingOrder.getOrNull(roIdx) ?: return
        val base = pub.locatorFromLink(link) ?: return
        val locator = runCatching {
            val json = base.toJSON()
                .put("locations", JSONObject().put("progression", progression.coerceIn(0.0, 1.0)))
                .put(
                    "text",
                    JSONObject()
                        .put("before", before)
                        .put("highlight", highlight)
                        .put("after", after)
                )
            Locator.fromJSON(json)
        }.getOrNull() ?: return
        runCatching {
            nav.applyDecorations(
                listOf(
                    Decoration(
                        id = "tts-word",
                        locator = locator,
                        style = Decoration.Style.Highlight(tint = tintArgb),
                        extras = mapOf("otStyle" to "HIGHLIGHT", "otZ" to 985)
                    )
                ),
                "omnitrack-tts-word"
            )
        }
    }

    suspend fun clearTtsWordDecoration() {
        val nav = navigator ?: return
        runCatching { nav.applyDecorations(emptyList(), "omnitrack-tts-word") }
    }

    /**
     * Smoothly scrolls the Readium viewport when the currently highlighted TTS
     * sentence is clipped at the top or bottom edge — or completely off-screen —
     * so the spoken line stays completely visible on screen.
     */
    suspend fun ensureTtsDecorationVisible(fallbackProgression: Double = -1.0) {
        val retryDelays = longArrayOf(0L, 65L, 140L, 260L, 420L)
        for (waitMs in retryDelays) {
            if (waitMs > 0L) delay(waitMs)
            lastProgrammaticScrollMs = System.currentTimeMillis()
            val status = evaluateJs(
                "(function(){var els=document.querySelectorAll('.ot-hl-box[data-ot-dec-id=\"tts-sentence\"]');" +
                "if(!els||els.length===0)return 'miss';" +
                "var top=1e9,bot=-1e9;" +
                "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
                "if(r.width<=0||r.height<=0)continue;if(r.top<top)top=r.top;if(r.bottom>bot)bot=r.bottom;}" +
                "if(top>bot)return 'miss';" +
                "var vh=window.innerHeight||800;" +
                "if(top<48||bot>vh-145){" +
                "var delta=(top-vh*0.24);window.scrollBy({top:delta,behavior:'smooth'});return 'scrolled';}" +
                "return 'visible';})()"
            ).orEmpty()
            if (status.contains("scrolled") || status.contains("visible")) return
        }
        if (fallbackProgression in 0.0..1.0) {
            lastProgrammaticScrollMs = System.currentTimeMillis()
            evaluateJs(
                "(function(){var el=document.scrollingElement||document.documentElement;" +
                "if(!el)return;var maxS=Math.max(0,el.scrollHeight-window.innerHeight);" +
                "var target=Math.round($fallbackProgression*maxS);" +
                "if(Math.abs(el.scrollTop-target)>window.innerHeight*0.35){" +
                "window.scrollTo({top:Math.max(0,target-window.innerHeight*0.24),behavior:'smooth'});}})()"
            )
        }
    }

    /**
     * Selects a highlight's text range directly in the WebView DOM so Chromium
     * displays its native drag handles around an existing highlight/underline/strike/wavy.
     */
    suspend fun selectHighlightTextInJs(selectedText: String, before: String?, after: String?) {
        val needle = selectedText.trim()
        if (needle.isEmpty()) return
        val qNeedle = JSONObject.quote(needle)
        val qBefore = JSONObject.quote(before?.takeLast(28).orEmpty())
        val qAfter = JSONObject.quote(after?.take(28).orEmpty())
        evaluateJs(
            "(function(){try{" +
            "var target=$qNeedle,bef=$qBefore,aft=$qAfter;" +
            "var walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null,false);" +
            "var nodes=[],acc='',n;" +
            "while((n=walker.nextNode())){var v=n.nodeValue||'';nodes.push({n:n,s:acc.length,e:acc.length+v.length});acc+=v;}" +
            "if(!acc)return;" +
            "var idx=-1,pos=0,bestScore=-1;" +
            "while((pos=acc.indexOf(target,pos))!==-1){" +
            "var sc=0;" +
            "if(bef&&acc.slice(Math.max(0,pos-bef.length-16),pos).indexOf(bef.slice(-12))!==-1)sc+=2;" +
            "if(aft&&acc.slice(pos+target.length,pos+target.length+aft.length+16).indexOf(aft.slice(0,12))!==-1)sc+=2;" +
            "if(sc>bestScore){bestScore=sc;idx=pos;}" +
            "if(sc>=4)break;pos+=1;}" +
            "if(idx<0)return;" +
            "var endIdx=idx+target.length,sn=null,so=0,en=null,eo=0;" +
            "for(var i=0;i<nodes.length;i++){var it=nodes[i];" +
            "if(!sn&&idx>=it.s&&idx<=it.e){sn=it.n;so=idx-it.s;}" +
            "if(endIdx>=it.s&&endIdx<=it.e){en=it.n;eo=endIdx-it.s;break;}}" +
            "if(!sn||!en)return;" +
            "var rng=document.createRange();rng.setStart(sn,so);rng.setEnd(en,eo);" +
            "window.__otExpanding=true;" +
            "var sel=window.getSelection();sel.removeAllRanges();sel.addRange(rng);" +
            "setTimeout(function(){window.__otExpanding=false;},320);" +
            "}catch(e){window.__otExpanding=false;}})()"
        )
    }

    /**
     * Jumps to [chapterIndex] and scrolls the exact illustration matching [fileName]
     * or [zipHrefTail] into view inside Readium's WebView, waiting until the target
     * chapter actually finishes loading.
     */
    fun goIllustration(chapterIndex: Int, fileName: String, zipHrefTail: String = "") {
        val chapterHrefs = normalizedSessionChapterHrefs
        val candidates = listOf(fileName, zipHrefTail)
            .map { runCatching { Uri.decode(it) }.getOrDefault(it).substringAfterLast('/').trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
        dispatch { nav, pub ->
            val roIdx = mapSessionIndexToReadingOrderIndexNearest(
                chapterHrefs, pub, chapterIndex, 1, cachedReadingOrderHrefs
            )
            val link = pub.readingOrder.getOrNull(roIdx) ?: return@dispatch
            val targetHrefNorm = normalizeHrefPath(link.href.toString())
            val sameChapter = targetHrefNorm.isNotBlank() && targetHrefNorm == currentHref()
            if (!sameChapter) {
                onIllustrationJumpBusy?.invoke(true)
                prepareChapterSwitch(link.href.toString(), bottom = null)
                nav.go(link, animated = false)
            }
            if (candidates.isNotEmpty()) {
                val jsCandidates = candidates.joinToString(",") { JSONObject.quote(it) }
                nav.lifecycleScope.launch {
                    try {
                        if (!sameChapter) {
                            val deadline = System.currentTimeMillis() + 2600L
                            while (currentHref() != targetHrefNorm && System.currentTimeMillis() < deadline) {
                                delay(45L)
                            }
                        }
                        val waits = longArrayOf(0L, 90L, 210L, 400L)
                        for (w in waits) {
                            if (w > 0L) delay(w)
                            lastProgrammaticScrollMs = System.currentTimeMillis()
                            val res = runCatching {
                                nav.evaluateJavascript(
                                    "(function(){var qs=[$jsCandidates];" +
                                    "var imgs=document.querySelectorAll('img,svg image');" +
                                    "for(var i=0;i<imgs.length;i++){" +
                                    "var el=imgs[i];var raw=(el.getAttribute('src')||el.getAttribute('href')||el.getAttribute('xlink:href')||el.src||'');" +
                                    "var s=raw.toLowerCase();try{s=decodeURIComponent(s);}catch(e){}" +
                                    "for(var k=0;k<qs.length;k++){" +
                                    "if(s.indexOf(qs[k])!==-1){" +
                                    "var target=el.closest('figure,svg')||el;" +
                                    "target.scrollIntoView({behavior:'auto',block:'center'});return 'ok';}}}" +
                                    "return 'miss';})()"
                                )
                            }.getOrNull().orEmpty()
                            if (res.contains("ok")) break
                        }
                    } finally {
                        if (!sameChapter) {
                            delay(40L)
                            onIllustrationJumpBusy?.invoke(false)
                        }
                    }
                }
            } else if (!sameChapter) {
                onIllustrationJumpBusy?.invoke(false)
            }
        }
    }

    /** Updates WebView ::selection CSS live without reopening the book. */
    suspend fun updateSelectionColorCss(colorArgb: Int) {
        val rgba = ReadiumParityLogic.cssColorRgba(colorArgb, 0.56)
        val css = JSONObject.quote("::selection{background-color:$rgba !important;color:#FFFFFF !important;}")
        evaluateJs(
            "(function(){var st=document.getElementById('ot-sel-style');" +
            "if(!st){st=document.createElement('style');st.id='ot-sel-style';" +
            "(document.head||document.documentElement).appendChild(st);}" +
            "st.textContent=$css;})()"
        )
    }

    /**
     * Resolves the paragraph plain text and approximate character offset right
     * under a host touch point `(xHostPx, yHostPx)` for Read Aloud finger-scrubbing.
     */
    suspend fun hitTestParagraphAtHostPoint(
        xHostPx: Float,
        yHostPx: Float,
        hostWidthPx: Float,
        hostHeightPx: Float
    ): Pair<String, Int>? {
        if (hostWidthPx <= 0f || hostHeightPx <= 0f) return null
        val fx = (xHostPx / hostWidthPx).coerceIn(0f, 1f)
        val fy = (yHostPx / hostHeightPx).coerceIn(0f, 1f)
        val raw = evaluateJs(
            "(function(){var vw=window.innerWidth||0,vh=window.innerHeight||0;" +
            "if(vw<=0||vh<=0)return '';" +
            "var x=$fx*vw,y=$fy*vh;" +
            "var rng=document.caretRangeFromPoint?document.caretRangeFromPoint(x,y):null;" +
            "var node=rng?rng.startContainer:document.elementFromPoint(x,y);" +
            "if(!node)return '';" +
            "var el=(node.nodeType===3)?node.parentElement:node;" +
            "var blk=(el&&el.closest)?el.closest('p,li,blockquote,h1,h2,h3,h4,h5,h6,td,th'):null;" +
            "if(!blk){var all=document.querySelectorAll('p,li,blockquote,h1,h2,h3,h4,h5,h6');" +
            "var best=null,bestD=1e9;" +
            "for(var i=0;i<all.length;i++){var r=all[i].getBoundingClientRect();" +
            "if(r.height<=0)continue;var mid=(r.top+r.bottom)*0.5;var d=Math.abs(mid-y);" +
            "if(d<bestD){bestD=d;best=all[i];}}blk=best;}" +
            "if(!blk)return '';" +
            "var txt=(blk.innerText||blk.textContent||'').replace(/\\s+/g,' ').trim();" +
            "if(!txt)return '';" +
            "var off=0;" +
            "if(rng&&blk.contains(rng.startContainer)){" +
            "try{var pre=document.createRange();pre.selectNodeContents(blk);" +
            "pre.setEnd(rng.startContainer,rng.startOffset);off=pre.toString().length;}catch(e){}}" +
            "return JSON.stringify({t:txt.slice(0,220),o:off});})()"
        )
        val decoded = runCatching {
            if (raw.isNullOrBlank() || raw == "null") ""
            else JSONTokener(raw).nextValue() as? String ?: ""
        }.getOrDefault("")
        if (!decoded.startsWith("{")) return null
        val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
        val txt = obj.optString("t").trim().takeIf { it.isNotEmpty() } ?: return null
        val off = obj.optInt("o", 0).coerceAtLeast(0)
        return txt to off
    }

    private fun synthesizedLocator(
        hl: ReaderHighlightEntity,
        precomputedRoHrefs: List<String>? = null
    ): Locator? {
        val pub = publication ?: return null
        val roIdx = mapSessionIndexToReadingOrderIndexNearest(
            normalizedSessionChapterHrefs, pub, hl.chapterIndex, 1, precomputedRoHrefs
        )
        val link = pub.readingOrder.getOrNull(roIdx) ?: return null
        val base = pub.locatorFromLink(link) ?: return null
        if (hl.selectedText.isBlank()) return base
        val json = runCatching {
            base.toJSON().put("text", JSONObject()
                .put("highlight", hl.selectedText.take(500)))
        }.getOrNull() ?: return base
        return runCatching { Locator.fromJSON(json) }.getOrNull() ?: base
    }

    /** Highlight text of the current locator, if any (bookmark snippet). */
    fun currentLocatorText(): String? = lastLocator?.text?.highlight
        ?.takeIf { it.isNotBlank() }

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
            prepareChapterSwitch(
                pub.readingOrder[index].href.toString(),
                bottom = if (anchor == null) false else null
            )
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
        dispatch { nav, _ ->
            prepareChapterSwitch(locator.href.toString(), bottom = null)
            nav.go(locator, animated = false)
        }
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

@OptIn(ExperimentalReadiumApi::class)
private fun teardownReadiumHost(refs: ReadiumHostRefs, controller: ReadiumReaderController) {
    val nav = refs.navigator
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
    refs.jsAtTop = true
    refs.jsAtBottom = false
}

@OptIn(ExperimentalReadiumApi::class)
private suspend fun refreshJsScrollEdges(
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs
) {
    val raw = controller.evaluateJs(
        "(function(){if(document.readyState==='loading'||!document.body)return '';" +
        "var el=document.scrollingElement||document.documentElement;" +
        "if(!el)return '';" +
        "var t=el.scrollTop<=2?1:0;" +
        "var b=(el.scrollTop+window.innerHeight>=el.scrollHeight-4)?1:0;" +
        "return t+'|'+b;})()"
    )?.trim()?.removeSurrounding("\"").orEmpty()
    val parts = raw.split("|")
    if (parts.size == 2) {
        refs.jsAtTop = parts[0] == "1"
        refs.jsAtBottom = parts[1] == "1"
    }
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
private fun mapReadingOrderIndexToSessionIndex(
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
private fun buildOmniTrackDecorationTemplates(isDarkCanvas: Boolean = true): HtmlDecorationTemplates {
    val pillBlendMode = if (isDarkCanvas) "lighten" else "multiply"
    val baseSheet = """
        .ot-hl-box {
            pointer-events: none;
        }
        .ot-hl-box[style*="width: 0px"] {
            display: none !important;
        }
        .ot-hl-pill {
            box-sizing: content-box;
            border-radius: 5px;
            padding: 0 2.5px;
            margin: 0 0 0 -2.5px;
            mix-blend-mode: $pillBlendMode !important;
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
        val spanLen = (decoration.extras["otLen"] as? Number)?.toInt() ?: 999999
        val isTiny = (decoration.extras["otTiny"] as? Boolean) == true
        val zIndex = (decoration.extras["otZ"] as? Number)?.toInt() ?: 10
        val customAlpha = (decoration.extras["otAlpha"] as? Number)?.toDouble() ?: 0.44
        val customBorderBottom = (decoration.extras["otBorderBottom"] as? String).orEmpty()
        val hlId = decoration.id.removePrefix("hl-note-").removePrefix("hl-").substringBefore("-")
        val cls = if (otStyle == "HIGHLIGHT" || otStyle == "SOLID") {
            "ot-hl-box ot-hl-pill"
        } else {
            "ot-hl-box ot-hl-line"
        }
        val solidCss = ReadiumParityLogic.cssColorRgb(rawTint)
        val css = buildString {
            append("z-index:").append(zIndex).append(";")
            when (otStyle) {
                "HIGHLIGHT", "SOLID" -> {
                    val pillBgCss = if (isDarkCanvas) {
                        val r = (((rawTint ushr 16) and 0xFF) * customAlpha).toInt().coerceIn(0, 220)
                        val g = (((rawTint ushr 8) and 0xFF) * customAlpha).toInt().coerceIn(0, 220)
                        val b = ((rawTint and 0xFF) * customAlpha).toInt().coerceIn(0, 220)
                        "rgb($r,$g,$b)"
                    } else {
                        ReadiumParityLogic.cssColorRgba(rawTint, customAlpha)
                    }
                    append("background-color:")
                        .append(pillBgCss)
                        .append(" !important;")
                    when {
                        customBorderBottom.isNotBlank() ->
                            append("border-bottom:2.5px solid ").append(customBorderBottom).append(" !important;")
                        hasNote ->
                            append("border-bottom:2px solid #F3E68F !important;")
                    }
                }
                "STRIKE" -> {
                    append("background-image:linear-gradient(to bottom,transparent 45%,")
                        .append(solidCss).append(" 45%,")
                        .append(solidCss).append(" 55%,transparent 55%) !important;")
                    append("background-repeat:no-repeat !important;")
                    append("background-size:100% 100% !important;")
                    if (hasNote) {
                        append("border-bottom:2px solid #F3E68F !important;")
                    }
                }
                "WAVY" -> {
                    append("background-image:")
                        .append(ReadiumParityLogic.wavyUnderlineDataUri(rawTint))
                        .append(" !important;")
                    append("background-repeat:repeat-x !important;")
                    append("background-position:left bottom !important;")
                    append("background-size:12px 6px !important;")
                }
                else -> {
                    append("background-image:linear-gradient(to top,")
                        .append(solidCss).append(" 0,")
                        .append(solidCss).append(" 2.5px,transparent 2.5px) !important;")
                    append("background-repeat:no-repeat !important;")
                    append("background-size:100% 100% !important;")
                    if (hasNote) {
                        append("box-shadow:inset 0 -1.5px 0 #F3E68F !important;")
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

private data class HighlightJsHit(
    val id: Long,
    val topAnchor: Offset?,
    val bottomY: Float?,
    val startTip: Offset? = null,
    val endTip: Offset? = null
)

private fun cssRectToHostTopAndBottom(
    left: Double,
    top: Double,
    right: Double,
    bottom: Double,
    viewportWidth: Double,
    viewportHeight: Double,
    hostWidthPx: Float,
    hostHeightPx: Float
): Pair<Offset, Float>? {
    val topPair = ReadiumParityLogic.cssRectToHostAnchor(
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx
    ) ?: return null
    val bottomCss = bottom.coerceIn(0.0, viewportHeight)
    val bottomPx = (bottomCss / viewportHeight * hostHeightPx).toFloat()
    return Offset(topPair.first, topPair.second) to bottomPx
}

private suspend fun hitTestHighlightInJs(
    controller: ReadiumReaderController,
    tapXHostPx: Float,
    tapYHostPx: Float,
    hostWidthPx: Float,
    hostHeightPx: Float,
    tinyOnly: Boolean
): HighlightJsHit? {
    if (hostWidthPx <= 0f || hostHeightPx <= 0f) return null
    val fx = (tapXHostPx / hostWidthPx).coerceIn(0f, 1f)
    val fy = (tapYHostPx / hostHeightPx).coerceIn(0f, 1f)
    val raw = controller.evaluateJs(
        "(function(){" +
        "var vw=window.innerWidth||0,vh=window.innerHeight||0;" +
        "if(vw<=0||vh<=0)return '';" +
        "var x=$fx*vw,y=$fy*vh;" +
        "var els=document.querySelectorAll('.ot-hl-box[data-ot-hl-id]');" +
        "var exact=[],lineGap=[],tiny=[],byDec={};" +
        "for(var i=0;i<els.length;i++){" +
        "var el=els[i];var r=el.getBoundingClientRect();" +
        "if(r.width<=0||r.height<=0)continue;" +
        "var id=parseInt(el.getAttribute('data-ot-hl-id')||'0',10);" +
        "if(!id)continue;" +
        "var decId=el.getAttribute('data-ot-dec-id')||('hl-'+id);" +
        "var len=parseInt(el.getAttribute('data-ot-hl-len')||'999999',10);" +
        "var note=parseInt(el.getAttribute('data-ot-hl-note')||'0',10);" +
        "var isTiny=(el.getAttribute('data-ot-hl-tiny')==='1')||r.width<20;" +
        "var hitExact=x>=r.left-1.5&&x<=r.right+1.5&&y>=r.top-1.5&&y<=r.bottom+1.5;" +
        "var item={id:id,decId:decId,len:len,note:note,l:r.left,tp:r.top,rt:r.right,bt:r.bottom};" +
        "if(!byDec[decId])byDec[decId]=[];byDec[decId].push(item);" +
        "if(hitExact&&!${if (tinyOnly) "true" else "false"})exact.push(item);" +
        "else if(isTiny&&x>=r.left-7&&x<=r.right+7&&y>=r.top-7&&y<=r.bottom+7)tiny.push(item);}" +
        "if(exact.length===0&&!${if (tinyOnly) "true" else "false"}){" +
        "for(var dk in byDec){var grp=byDec[dk];if(grp.length<2)continue;" +
        "grp.sort(function(a,b){return a.tp-b.tp;});" +
        "for(var g=0;g<grp.length-1;g++){var a=grp[g],b=grp[g+1];" +
        "if(y>=a.bt-2&&y<=b.tp+2&&(b.tp-a.bt)<=18){" +
        "var minX=Math.min(a.l,b.l)-4,maxX=Math.max(a.rt,b.rt)+4;" +
        "if(x>=minX&&x<=maxX){lineGap.push(a);break;}}}}}" +
        "var list=exact.length>0?exact:(lineGap.length>0?lineGap:tiny);" +
        "if(list.length===0)return '';" +
        "list.sort(function(a,b){if(a.len!==b.len)return a.len-b.len;" +
        "if(a.note!==b.note)return b.note-a.note;return b.id-a.id;});" +
        "var w=list[0];" +
        "var sameDec=byDec[w.decId]||[w];" +
        "sameDec.sort(function(a,b){if(Math.abs(a.tp-b.tp)>4)return a.tp-b.tp;return a.l-b.l;});" +
        "var firstL=sameDec[0],lastL=sameDec[sameDec.length-1];" +
        "var minT=w.tp,maxB=w.bt,minL=w.l,maxR=w.rt;" +
        "for(var j=0;j<sameDec.length;j++){var br=sameDec[j];" +
        "if(br.tp<minT)minT=br.tp;if(br.bt>maxB)maxB=br.bt;" +
        "if(br.l<minL)minL=br.l;if(br.rt>maxR)maxR=br.rt;}" +
        "return JSON.stringify({id:w.id,l:minL,tp:minT,rt:maxR,bt:maxB,sl:firstL.l,sb:firstL.bt,er:lastL.rt,eb:lastL.bt,vw:vw,vh:vh});})()"
    )
    val decoded = runCatching {
        if (raw.isNullOrBlank() || raw == "null") ""
        else JSONTokener(raw).nextValue() as? String ?: ""
    }.getOrDefault("")
    if (!decoded.startsWith("{")) return null
    val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
    val id = obj.optLong("id", 0L).takeIf { it > 0L } ?: return null
    val vw = obj.optDouble("vw", 0.0)
    val vh = obj.optDouble("vh", 0.0)
    val bounds = cssRectToHostTopAndBottom(
        left = obj.optDouble("l"),
        top = obj.optDouble("tp"),
        right = obj.optDouble("rt"),
        bottom = obj.optDouble("bt"),
        viewportWidth = vw,
        viewportHeight = vh,
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx
    )
    val startTip = if (vw > 0.0 && vh > 0.0 && obj.has("sl") && obj.has("sb")) {
        Offset(
            (obj.optDouble("sl").coerceIn(0.0, vw) / vw * hostWidthPx).toFloat(),
            (obj.optDouble("sb").coerceIn(0.0, vh) / vh * hostHeightPx).toFloat()
        )
    } else null
    val endTip = if (vw > 0.0 && vh > 0.0 && obj.has("er") && obj.has("eb")) {
        Offset(
            (obj.optDouble("er").coerceIn(0.0, vw) / vw * hostWidthPx).toFloat(),
            (obj.optDouble("eb").coerceIn(0.0, vh) / vh * hostHeightPx).toFloat()
        )
    } else null
    return HighlightJsHit(
        id = id,
        topAnchor = bounds?.first,
        bottomY = bounds?.second,
        startTip = startTip,
        endTip = endTip
    )
}

private suspend fun resolveHighlightAnchorInJs(
    controller: ReadiumReaderController,
    hlId: Long,
    hostWidthPx: Float,
    hostHeightPx: Float
): Pair<Offset, Float>? {
    if (hostWidthPx <= 0f || hostHeightPx <= 0f) return null
    val raw = controller.evaluateJs(
        "(function(){var vw=window.innerWidth||0,vh=window.innerHeight||0;" +
        "var els=document.querySelectorAll('.ot-hl-box[data-ot-hl-id=\"$hlId\"]');" +
        "if(!els||els.length===0||vw<=0||vh<=0)return '';" +
        "var minT=1e9,maxB=-1e9,minL=1e9,maxR=-1e9;" +
        "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
        "if(r.width<=0||r.height<=0)continue;" +
        "if(r.top<minT)minT=r.top;if(r.bottom>maxB)maxB=r.bottom;" +
        "if(r.left<minL)minL=r.left;if(r.right>maxR)maxR=r.right;}" +
        "if(minT>maxB)return '';" +
        "return JSON.stringify({l:minL,tp:minT,rt:maxR,bt:maxB,vw:vw,vh:vh});})()"
    )
    val decoded = runCatching {
        if (raw.isNullOrBlank() || raw == "null") ""
        else JSONTokener(raw).nextValue() as? String ?: ""
    }.getOrDefault("")
    if (!decoded.startsWith("{")) return null
    val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
    return cssRectToHostTopAndBottom(
        left = obj.optDouble("l"),
        top = obj.optDouble("tp"),
        right = obj.optDouble("rt"),
        bottom = obj.optDouble("bt"),
        viewportWidth = obj.optDouble("vw"),
        viewportHeight = obj.optDouble("vh"),
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx
    )
}

private class OmniTrackSelectionBridge(
    private val onChanging: () -> Unit,
    private val onChanged: (String) -> Unit,
    private val onScrollProg: (Double) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onSelectionChanging() {
        mainHandler.post { onChanging() }
    }

    @JavascriptInterface
    fun onSelectionChanged(payloadJson: String) {
        mainHandler.post { onChanged(payloadJson) }
    }

    @JavascriptInterface
    fun onScrollProgress(scrollTop: Double, scrollHeight: Double, innerHeight: Double) {
        val maxScroll = (scrollHeight - innerHeight).coerceAtLeast(1.0)
        val prog = (scrollTop / maxScroll).coerceIn(0.0, 1.0)
        mainHandler.post { onScrollProg(prog) }
    }
}

private class ReadiumGestureFrameLayout(context: Context) : FrameLayout(context) {

    var currentFontSizeSp: () -> Float = { 21f }
    var onPinchFontSize: ((Float) -> Unit)? = null
    var onPinchEnd: ((Float) -> Unit)? = null

    var pullEnabled: () -> Boolean = { false }
    var chapterProgressionSnapshot: () -> Double = { 0.0 }
    var onPullPrevious: (() -> Unit)? = null
    var onPullNext: (() -> Unit)? = null
    var swipeEnabled: () -> Boolean = { false }
    var canSwipePrevious: () -> Boolean = { false }
    var canSwipeNext: () -> Boolean = { false }
    var onHorizontalSwipeDrag: ((Float) -> Unit)? = null
    var onHorizontalSwipeCancel: (() -> Unit)? = null
    var onSwipePrevious: (() -> Unit)? = null
    var onSwipeNext: (() -> Unit)? = null
    var gesturesBlocked: () -> Boolean = { false }
    var isTtsActive: () -> Boolean = { false }
    var isTtsScreenLocked: () -> Boolean = { false }
    var onTtsTap: (() -> Unit)? = null
    var onTtsScrubBegin: (() -> Unit)? = null
    var onTtsScrubMove: ((Float, Float) -> Unit)? = null
    var onTtsScrubEnd: (() -> Unit)? = null
    var onUserTouchDown: (() -> Unit)? = null
    var onUserScrolled: (() -> Unit)? = null
    var onJsSelectionChanging: (() -> Unit)? = null
    var onJsSelectionChanged: ((String) -> Unit)? = null
    var onJsScrollProgress: ((Double) -> Unit)? = null
    var jsAtTopSnapshot: () -> Boolean = { false }
    var jsAtBottomSnapshot: () -> Boolean = { false }
    var onUserTouchUp: (() -> Unit)? = null
    var onPinchHud: ((Int?) -> Unit)? = null
    @Volatile var lastTapUpFraction: Float = 0.5f
    @Volatile var lastTapUpMs: Long = 0L
    @Volatile var lastCanvasTouchMs: Long = 0L
    @Volatile var isTouchingCanvas: Boolean = false
    private var lastChapterGestureMs: Long = 0L

    /**
     * Background applied to EVERY WebView the moment it attaches
     * (transparent for cinematic, theme bg otherwise). Newly inflated
     * ViewPager2 pages otherwise paint default white for ~150-250ms
     * before ReadiumCSS loads — the chapter-switch flash.
     */
    var desiredWebViewBgArgb: Int = android.graphics.Color.BLACK

    /**
     * Scroll mode: disable ViewPager2 user input so this wrapper's own
     * swipe/pull handlers own chapter transitions (otherwise both fire
     * and the chapter double-jumps). Paginated mode re-enables it.
     */
    var disablePagerSwipe: Boolean = false

    // RecyclerViews (inside ViewPager2) already registered for
    // child-attach callbacks, so repeat syncs never double-register.
    private val registeredRecyclerViews =
        java.util.Collections.newSetFromMap(
            java.util.WeakHashMap<View, Boolean>())
    private val bridgedWebViews =
        java.util.Collections.newSetFromMap(
            java.util.WeakHashMap<WebView, Boolean>())
    val selectionBridge = OmniTrackSelectionBridge(
        onChanging = { onJsSelectionChanging?.invoke() },
        onChanged = { payload -> onJsSelectionChanged?.invoke(payload) },
        onScrollProg = { prog -> onJsScrollProgress?.invoke(prog) }
    )

    fun syncChildViews() {
        applyToTree(this)
    }

    fun syncViewTree(view: View, styleRoot: Boolean = false) {
        if (styleRoot) {
            view.setBackgroundColor(desiredWebViewBgArgb)
        }
        applyToTree(view)
    }

    // Superclass walk, not exact name: ViewPager2's internal recycler
    // is a private subclass (ViewPager2$RecyclerViewImpl), so an exact
    // class-name check never matches it.
    private fun isSubclassOf(view: View, className: String): Boolean {
        var cls: Class<*>? = view.javaClass
        while (cls != null) {
            if (cls.name == className) return true
            cls = cls.superclass
        }
        return false
    }

    private fun applyToTree(view: View) {
        if (desiredWebViewBgArgb == android.graphics.Color.TRANSPARENT) {
            // Cinematic backdrop mode: clear opaque backgrounds on Readium's intermediate
            // ViewPager2, RecyclerView, and page Fragment containers as well as WebViews so
            // the blurred cover art shines through edge-to-edge.
            view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            view.background?.alpha = 0
        }
        if (view is WebView) {
            // Background only: never force a layer type. Software layers
            // drop cinematic scrolling to CPU rasterisation; forced
            // hardware layers waste GPU memory on offscreen pages.
            // Transparency comes from this background + :root CSS vars.
            view.setBackgroundColor(desiredWebViewBgArgb)
            if (desiredWebViewBgArgb == android.graphics.Color.TRANSPARENT) {
                view.background?.alpha = 0
            }
            // Disable Android's rubber-band overscroll stretch so boundary
            // pulls pass straight through to pull-to-switch.
            view.overScrollMode = View.OVER_SCROLL_NEVER
            // OmniTrackSelectionBridge is registered via
            // EpubNavigatorFragment.Configuration.registerJavascriptInterface so it
            // exists before loadUrl() on every chapter WebView.
        } else if (isSubclassOf(
                view, "androidx.viewpager2.widget.ViewPager2")
        ) {
            runCatching {
                view.javaClass
                    .getMethod("setUserInputEnabled", Boolean::class.javaPrimitiveType)
                    .invoke(view, !disablePagerSwipe)
            }
        }
        if (isSubclassOf(
                view, "androidx.recyclerview.widget.RecyclerView")
        ) {
            registerChildAttachListener(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyToTree(view.getChildAt(i))
        }
    }

    /**
     * Additive child-attach callback on the pager's RecyclerView: every
     * newly attached page gets the WebView background before first
     * paint. Deliberately NOT setOnHierarchyChangeListener, which would
     * clobber ViewPager2/RecyclerView/FragmentContainerView internal
     * listeners. Reflective proxy for the same classpath reason as
     * ViewPager2 above.
     */
    private fun registerChildAttachListener(recyclerView: View) {
        if (!registeredRecyclerViews.add(recyclerView)) return
        runCatching {
            val listenerClass = Class.forName(
                "androidx.recyclerview.widget.RecyclerView" +
                    "\$OnChildAttachStateChangeListener")
            val proxy = java.lang.reflect.Proxy.newProxyInstance(
                listenerClass.classLoader,
                arrayOf(listenerClass)
            ) { proxy, method, args ->
                return@newProxyInstance when (method.name) {
                    "onChildViewAttachedToWindow" ->
                        (args?.firstOrNull() as? View)?.let { applyToTree(it) }
                    // Object methods: identity semantics, so a future
                    // remove path / set membership behaves sanely
                    // instead of returning null (equals would NPE on
                    // unboxing, hashCode likewise).
                    "equals" -> proxy === args?.firstOrNull()
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" ->
                        "OmniTrackChildAttachListener@" +
                            Integer.toHexString(System.identityHashCode(proxy))
                    else -> null
                }
            }
            recyclerView.javaClass
                .getMethod("addOnChildAttachStateChangeListener", listenerClass)
                .invoke(recyclerView, proxy)
        }.onFailure {
            // Registration failed (API drift): initial tree walks on
            // sync/update still cover already-attached pages.
            registeredRecyclerViews.remove(recyclerView)
        }
    }

    private var pinchStartFontSp: Float = 21f
    private var pinchAccumulatedFactor: Float = 1f
    private var pinchTargetFontSp: Float = 21f
    private var lastPinchEmitMs: Long = 0L
    private var pinching: Boolean = false
    private var pinchDeadZonePassed: Boolean = false
    private var activePointerCount: Int = 0

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                // Strictly require 2+ fingers so 1-finger double-tap-drag or swipes never resize text.
                if (activePointerCount < 2) return false
                pinching = true
                pinchDeadZonePassed = false
                pinchStartFontSp = currentFontSizeSp().coerceIn(12f, 42f)
                pinchAccumulatedFactor = 1f
                pinchTargetFontSp = pinchStartFontSp
                lastPinchEmitMs = 0L
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (activePointerCount < 2) return false
                val factor = detector.scaleFactor
                if (factor.isNaN() || factor <= 0f) return true
                pinchAccumulatedFactor *= factor
                // Require deliberate ~5% two-finger spread/pinch before first font change
                if (!pinchDeadZonePassed) {
                    if (kotlin.math.abs(pinchAccumulatedFactor - 1f) < 0.05f) return true
                    pinchDeadZonePassed = true
                }
                // Stepped 1sp per 6% like native, remainder carried.
                val (stepped, remainder) = ReadiumParityLogic.steppedPinchFont(
                    pinchTargetFontSp.roundToInt(), pinchAccumulatedFactor
                )
                pinchAccumulatedFactor = remainder
                if (stepped.toFloat() != pinchTargetFontSp) {
                    pinchTargetFontSp = stepped.toFloat()
                    onPinchHud?.invoke(stepped)
                    onPinchFontSize?.invoke(pinchTargetFontSp)
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                val changed = pinchDeadZonePassed && pinchTargetFontSp != pinchStartFontSp
                pinching = false
                pinchDeadZonePassed = false
                if (changed) {
                    // Round-persist the stepped integer size; HUD clears in host.
                    onPinchEnd?.invoke(pinchTargetFontSp.roundToInt().toFloat())
                }
            }
        }
    ).apply {
        // Disable Android's 1-finger double-tap-and-drag quick-scale gesture completely.
        isQuickScaleEnabled = false
    }

    private var pullDownX: Float = 0f
    private var pullDownY: Float = 0f
    private var pullWebView: WebView? = null
    private var pullDownScrollY: Int = -1
    private var pullScrollMoved: Boolean = false
    private var pullScrollNotified: Boolean = false
    private var pullAtChapterStart: Boolean = false
    private var pullAtChapterEnd: Boolean = false
    private var pullTracking: Boolean = false
    private var pullArmed: Int = 0 // -1 prev, +1 next (fires on release)
    private var swipeLock: Int = 0 // 0 undecided, 1 horizontal, 2 vertical
    private var swipeThresholdHapticFired: Boolean = false
    private var ttsDownX: Float = 0f
    private var ttsDownY: Float = 0f
    private var ttsScrubbing: Boolean = false
    private var ttsLastScrubEmitMs: Long = 0L

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isTtsScreenLocked()) {
            // Screen lock during Read Aloud blocks every touch behind the padlock button.
            return true
        }
        if (isTtsActive()) {
            // Scroll-locked Read Aloud parity: lock free WebView scrolling; short tap toggles
            // pause/controls, dragging glides Read Aloud directly under the user's finger.
            val slopPx = 10f * resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    ttsDownX = event.x
                    ttsDownY = event.y
                    ttsScrubbing = false
                    ttsLastScrubEmitMs = 0L
                }
                MotionEvent.ACTION_MOVE -> {
                    val dist = kotlin.math.hypot(
                        (event.x - ttsDownX).toDouble(),
                        (event.y - ttsDownY).toDouble()
                    )
                    if (!ttsScrubbing && dist > slopPx) {
                        ttsScrubbing = true
                        onTtsScrubBegin?.invoke()
                    }
                    if (ttsScrubbing) {
                        val now = System.currentTimeMillis()
                        if (now - ttsLastScrubEmitMs >= 55L) {
                            ttsLastScrubEmitMs = now
                            onTtsScrubMove?.invoke(event.x, event.y)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (ttsScrubbing) {
                        ttsScrubbing = false
                        onTtsScrubEnd?.invoke()
                    } else {
                        onTtsTap?.invoke()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (ttsScrubbing) {
                        ttsScrubbing = false
                        onTtsScrubEnd?.invoke()
                    }
                }
            }
            return true
        }
        activePointerCount = when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 0
            MotionEvent.ACTION_POINTER_UP -> (event.pointerCount - 1).coerceAtLeast(0)
            else -> event.pointerCount
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                isTouchingCanvas = true
                lastCanvasTouchMs = System.currentTimeMillis()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTouchingCanvas = false
                lastCanvasTouchMs = System.currentTimeMillis()
            }
        }
        if (event.pointerCount >= 2 || pinching) {
            scaleDetector.onTouchEvent(event)
        }
        trackPull(event)
        return super.dispatchTouchEvent(event)
    }

    private fun trackPull(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onUserTouchDown?.invoke()
                pullDownX = event.x
                pullDownY = event.y
                val webView = findCenteredShownWebView()
                pullWebView = webView
                pullDownScrollY = webView?.scrollY ?: -1
                pullScrollMoved = false
                pullScrollNotified = false
                val progression = chapterProgressionSnapshot()
                // Require real edge confirmation: either JS reported the DOM
                // scroll container at the edge, or Android confirms no scroll
                // remains AND progression is already at the chapter boundary.
                // Never fall back to a "stuck scrollY" guess mid-chapter.
                if (webView != null) {
                    pullAtChapterStart = jsAtTopSnapshot() ||
                        (!webView.canScrollVertically(-1) && progression <= 0.02)
                    pullAtChapterEnd = jsAtBottomSnapshot() ||
                        (!webView.canScrollVertically(1) && progression >= 0.98)
                } else {
                    pullAtChapterStart = progression <= 0.002 || jsAtTopSnapshot()
                    pullAtChapterEnd = progression >= 0.998 || jsAtBottomSnapshot()
                }
                pullTracking = true
                pullArmed = 0
                swipeLock = 0
                swipeThresholdHapticFired = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (swipeLock == 1) onHorizontalSwipeCancel?.invoke()
                pullTracking = false
                pullArmed = 0
                swipeLock = 0
                swipeThresholdHapticFired = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pullTracking || pinching || event.pointerCount != 1) return
                val wv = pullWebView
                if (wv != null && pullDownScrollY >= 0 &&
                    kotlin.math.abs(wv.scrollY - pullDownScrollY) > 10
                ) {
                    // Page scrolled during this drag: never trigger a chapter switch,
                    // and dismiss any open selection / note / footnote popup even
                    // while gesturesBlocked() is true because a selection is active.
                    pullScrollMoved = true
                    pullArmed = 0
                    if (!pullScrollNotified) {
                        pullScrollNotified = true
                        onUserScrolled?.invoke()
                    }
                }
                if (gesturesBlocked()) return
                val dx = event.x - pullDownX
                val dy = event.y - pullDownY
                val density = resources.displayMetrics.density
                if (swipeLock == 0) {
                    swipeLock = when {
                        kotlin.math.abs(dx) > 20f * density &&
                            kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f -> 1
                        kotlin.math.abs(dy) > 20f * density -> 2
                        else -> 0
                    }
                }
                if (swipeLock == 1 && swipeEnabled()) {
                    val hasTarget = if (dx < 0) canSwipeNext() else canSwipePrevious()
                    val visualDx = if (hasTarget) dx * 0.48f else dx * 0.14f
                    val crossed = hasTarget && kotlin.math.abs(dx) >= 44f * density
                    if (crossed && !swipeThresholdHapticFired) {
                        swipeThresholdHapticFired = true
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    } else if (!crossed && swipeThresholdHapticFired) {
                        swipeThresholdHapticFired = false
                    }
                    onHorizontalSwipeDrag?.invoke(visualDx)
                }
                // Pull arms past 72dp ONLY when touch-down started at a confirmed
                // chapter edge (diagonal/horizontal rejected); fires on release.
                if (pullEnabled() && swipeLock != 1 && !pullScrollMoved &&
                    kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.15f
                ) {
                    val thresholdPx = 72f * density
                    val armed = when {
                        pullAtChapterStart && dy > thresholdPx -> -1
                        pullAtChapterEnd && dy < -thresholdPx -> 1
                        else -> 0
                    }
                    if (armed != 0 && pullArmed == 0) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    pullArmed = armed
                }
            }
            MotionEvent.ACTION_UP -> {
                if (width > 0) lastTapUpFraction = event.x / width
                lastTapUpMs = System.currentTimeMillis()
                val dx = event.x - pullDownX
                val dy = event.y - pullDownY
                val now = System.currentTimeMillis()
                val cooled = now - lastChapterGestureMs > 500L
                var switched = false
                if (pullTracking && !pinching && cooled && !gesturesBlocked()) {
                    when {
                        pullArmed == -1 && pullEnabled() -> {
                            lastChapterGestureMs = now
                            switched = true
                            onPullPrevious?.invoke()
                        }
                        pullArmed == 1 && pullEnabled() -> {
                            lastChapterGestureMs = now
                            switched = true
                            onPullNext?.invoke()
                        }
                        swipeEnabled() && swipeLock == 1 &&
                            kotlin.math.abs(dx) > 44f * resources.displayMetrics.density &&
                            kotlin.math.abs(dx) > kotlin.math.abs(dy) -> {
                            val hasTarget = if (dx < 0) canSwipeNext() else canSwipePrevious()
                            if (hasTarget) {
                                lastChapterGestureMs = now
                                switched = true
                                if (!swipeThresholdHapticFired) {
                                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                if (dx < 0) onSwipeNext?.invoke()
                                else onSwipePrevious?.invoke()
                            } else {
                                onHorizontalSwipeCancel?.invoke()
                            }
                        }
                    }
                }
                if (!switched && swipeLock == 1) {
                    onHorizontalSwipeCancel?.invoke()
                }
                pullWebView = null
                pullTracking = false
                pullArmed = 0
                swipeLock = 0
                swipeThresholdHapticFired = false
                pullScrollMoved = false
                if (!switched) onUserTouchUp?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (swipeLock == 1) onHorizontalSwipeCancel?.invoke()
                pullWebView = null
                pullTracking = false
                pullArmed = 0
                swipeLock = 0
                swipeThresholdHapticFired = false
                pullScrollMoved = false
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
    onLiveChapterProgressionChanged: (Double) -> Unit = {},
    onFallbackToNative: () -> Unit,
    chapterWordCounts: List<Int> = emptyList(),
    highlights: List<ReaderHighlightEntity> = emptyList(),
    onHighlightTap: (ReaderHighlightEntity, Offset?, Float?) -> Unit = { _, _, _ -> },
    onFootnoteHref: (href: String, label: String) -> Unit = { _, _ -> },
    onSelectionText: (text: String, locatorJson: String?, anchorOffset: Offset?, anchorBottomY: Float?) -> Unit = { _, _, _, _ -> },
    onSelectionChanging: () -> Unit = {},
    onSelectionCleared: () -> Unit = {},
    onBack: () -> Unit = {},
    onContentScrolled: () -> Unit = {},
    onPinchHud: (Int?) -> Unit = {},
    onChapterGesture: (targetIndex: Int, toBottom: Boolean) -> Unit = { _, _ -> },
    gesturesBlocked: () -> Boolean = { false },
    currentChapterPlainText: String = "",
    activeSearchQuery: String? = null,
    activeSearchOccurrence: Int = -1,
    activeSearchCaseSensitive: Boolean = false,
    activeSearchWholeWord: Boolean = false,
    isTtsActive: Boolean = false,
    isTtsScreenLocked: Boolean = false,
    onBeginTtsScrub: () -> Unit = {},
    onTtsScrubAtText: (paragraphText: String, charOffset: Int) -> Unit = { _, _ -> },
    onCommitTtsScrub: () -> Unit = {},
    isAutoScrolling: Boolean = false,
    onAutoScrollChapterEnd: () -> Unit = {},
    onStopAutoScroll: () -> Unit = {},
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
    SideEffect {
        controller.normalizedSessionChapterHrefs = normalizedChapterHrefs
        controller.chapterWordCounts = chapterWordCounts
    }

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
    val onLiveChapterProgressionState = rememberUpdatedState(onLiveChapterProgressionChanged)
    val onFootnoteState = rememberUpdatedState(onFootnoteHref)
    val onSelectionTextState = rememberUpdatedState(onSelectionText)
    val onSelectionChangingState = rememberUpdatedState(onSelectionChanging)
    val onSelectionClearedState = rememberUpdatedState(onSelectionCleared)
    val onContentScrolledState = rememberUpdatedState(onContentScrolled)
    val onHighlightTapState = rememberUpdatedState(onHighlightTap)
    val highlightsState = rememberUpdatedState(highlights)
    val hostScope = rememberCoroutineScope()
    val gesturesBlockedState = rememberUpdatedState(gesturesBlocked)
    val isTtsActiveState = rememberUpdatedState(isTtsActive)
    val isTtsScreenLockedState = rememberUpdatedState(isTtsScreenLocked)
    val onBeginTtsScrubState = rememberUpdatedState(onBeginTtsScrub)
    val onTtsScrubAtTextState = rememberUpdatedState(onTtsScrubAtText)
    val onCommitTtsScrubState = rememberUpdatedState(onCommitTtsScrub)
    val onChapterGestureState = rememberUpdatedState(onChapterGesture)
    val onAutoScrollChapterEndState =
        rememberUpdatedState(onAutoScrollChapterEnd)
    val cinematic = effectiveBg.alpha == 0f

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
    // Cinematic: every layer transparent so the cover backdrop shows.
    val containerBgArgb = if (effectiveBg.alpha > 0f) {
        effectiveBg.toArgb()
    } else {
        android.graphics.Color.TRANSPARENT
    }

    val navigatorListener = remember {
        object : EpubNavigatorFragment.Listener {
            override fun onExternalLinkActivated(url: AbsoluteUrl) {
                val urlString = url.toString()
                if (urlString.startsWith(FOOTNOTE_BRIDGE_PREFIX)) {
                    val uri = runCatching { Uri.parse(urlString) }.getOrNull()
                    val href = uri?.getQueryParameter("href").orEmpty()
                    val label = uri?.getQueryParameter("label").orEmpty()
                    if (href.isNotBlank()) onFootnoteState.value(href, label)
                } else if (urlString.startsWith(ILLUSTRATION_BRIDGE_PREFIX)) {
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

    var gestureFrameRef by remember { mutableStateOf<ReadiumGestureFrameLayout?>(null) }
    val swipeOffsetX = remember { Animatable(0f) }
    val swipeAlpha = remember { Animatable(1f) }

    // Chapter-switch cover: snapshot of the outgoing chapter held over
    // the canvas until the incoming resource has painted and landed.
    // Without it the new WebView shows blank (theme bg, or bare
    // cinematic backdrop, or default white before CSS) for ~250ms.
    var coverBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var coverFading by remember { mutableStateOf(false) }
    var illustrationJumpMask by remember { mutableStateOf(false) }
    var tappedHighlightHandles by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var skipNextCoverCapture by remember { mutableStateOf(false) }
    var locatorEmissions by remember { mutableIntStateOf(0) }
    var hasFirstLocator by remember(navigatorState) { mutableStateOf(false) }
    var scrollEdgeRefreshTick by remember { mutableIntStateOf(0) }
    var coverEmissionsAtCapture by remember { mutableIntStateOf(0) }
    val coverAlpha by animateFloatAsState(
        targetValue = if (coverFading) 0f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "readiumCoverAlpha"
    )
    fun captureCover() {
        if (skipNextCoverCapture) {
            skipNextCoverCapture = false
            return
        }
        // Cinematic: skip the snapshot. The backdrop is already
        // continuous across chapters (transparent WebView), and a
        // captured frame would double-darken it during the fade.
        if (effectiveBgState.value.alpha == 0f) return
        val frame = gestureFrameRef ?: return
        if (!frame.isShown || frame.width <= 0 || frame.height <= 0 ||
            frame.width > 4096 || frame.height > 4096
        ) {
            return
        }
        runCatching {
            val bitmap = Bitmap.createBitmap(
                frame.width, frame.height, Bitmap.Config.ARGB_8888)
            // Synchronous draw: cannot be timed out, so keep it to one
            // frame-sized bitmap and verify the result below. WebView
            // draw() can come back blank on some devices (hardware
            // layers); if device testing shows blank covers, switch to
            // PixelCopy pre-capture instead.
            frame.draw(Canvas(bitmap))
            // Blank guard: a uniform-color capture (all sampled pixels
            // identical) is a failed draw, not a chapter; discard it
            // rather than freezing a blank page over the switch.
            val sample = intArrayOf(
                bitmap.getPixel(bitmap.width / 4, bitmap.height / 4),
                bitmap.getPixel(bitmap.width / 2, bitmap.height / 4),
                bitmap.getPixel(3 * bitmap.width / 4, bitmap.height / 4),
                bitmap.getPixel(bitmap.width / 4, bitmap.height / 2),
                bitmap.getPixel(bitmap.width / 2, bitmap.height / 2),
                bitmap.getPixel(3 * bitmap.width / 4, bitmap.height / 2),
                bitmap.getPixel(bitmap.width / 4, 3 * bitmap.height / 4),
                bitmap.getPixel(bitmap.width / 2, 3 * bitmap.height / 4),
                bitmap.getPixel(3 * bitmap.width / 4, 3 * bitmap.height / 4)
            )
            if (sample.all { it == sample[0] }) {
                bitmap.recycle()
                return@runCatching
            }
            coverFading = false
            coverEmissionsAtCapture = locatorEmissions
            // No explicit recycle(): RenderThread may still draw the
            // previous ImageBitmap this frame; minSdk 26 native memory
            // is reclaimed once unreferenced.
            coverBitmap = bitmap.asImageBitmap()
        }
    }
    fun dismissCover() {
        // Never recycle a bitmap handed to Compose (see captureCover).
        coverBitmap = null
        coverFading = false
    }
    val captureCoverState = rememberUpdatedState(::captureCover)
    SideEffect {
        controller.onBeforeChapterSwitch = {
            // Scroll mode only: paginated page turns keep their own feel.
            if (settingsState.value.readiumScrollMode) {
                captureCoverState.value()
            }
        }
        controller.onIllustrationJumpBusy = { busy ->
            illustrationJumpMask = busy
        }
    }
    LaunchedEffect(controller.selectionActive) {
        if (!controller.selectionActive) {
            tappedHighlightHandles = null
        }
    }
    fun frameToRootAnchor(frameOffset: Offset?): Offset? {
        frameOffset ?: return null
        val frame = gestureFrameRef ?: return frameOffset
        val loc = IntArray(2)
        frame.getLocationInWindow(loc)
        return Offset(frameOffset.x + loc[0].toFloat(), frameOffset.y + loc[1].toFloat())
    }

    fun frameToRootY(frameY: Float?): Float? {
        frameY ?: return null
        val frame = gestureFrameRef ?: return frameY
        val loc = IntArray(2)
        frame.getLocationInWindow(loc)
        return frameY + loc[1].toFloat()
    }

    fun decodeBoundsFromProbe(obj: JSONObject?): Pair<Offset, Float>? {
        obj ?: return null
        val frame = gestureFrameRef ?: return null
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val pair = cssRectToHostTopAndBottom(
            left = obj.optDouble("l", Double.NaN),
            top = obj.optDouble("tp", Double.NaN),
            right = obj.optDouble("rt", Double.NaN),
            bottom = obj.optDouble("bt", Double.NaN),
            viewportWidth = obj.optDouble("vw", 0.0),
            viewportHeight = obj.optDouble("vh", 0.0),
            hostWidthPx = w,
            hostHeightPx = h
        ) ?: return null
        val rootTop = frameToRootAnchor(pair.first) ?: return null
        val rootBot = frameToRootY(pair.second) ?: rootTop.y
        return rootTop to rootBot
    }

    val tapListener = remember {
        object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                if (controller.selectionActive) {
                    // Tap while selecting clears only, no overlay toggle.
                    controller.clearSelection()
                    controller.selectionActive = false
                    onSelectionClearedState.value()
                    return true
                }
                if (!settingsState.value.readiumScrollMode) {
                    // Paginated edge taps turn pages (Directional adapter);
                    // don't also toggle the overlay.
                    val frame = gestureFrameRef
                    val frac = frame?.lastTapUpFraction ?: 0.5f
                    val fresh = frame != null &&
                        System.currentTimeMillis() - frame.lastTapUpMs < 600L
                    if (fresh && (frac < 0.15f || frac > 0.85f)) return true
                }
                val frame = gestureFrameRef
                if (highlightsState.value.isNotEmpty() && frame != null && frame.width > 0 && frame.height > 0) {
                    val tapX = event.point.x
                    val tapY = event.point.y
                    val fw = frame.width.toFloat()
                    val fh = frame.height.toFloat()
                    hostScope.launch {
                        val hit = hitTestHighlightInJs(
                            controller, tapX, tapY, fw, fh, tinyOnly = false
                        )
                        val hl = hit?.id?.let { id ->
                            highlightsState.value.firstOrNull { it.id == id }
                        }
                        if (hl != null) {
                            if (hl.noteText.isNullOrBlank() && hl.imagePath.isNullOrBlank()) {
                                val (bef, aft) = hl.locatorJson?.let { j ->
                                    runCatching {
                                        val t = JSONObject(j).optJSONObject("text")
                                        t?.optString("before") to t?.optString("after")
                                    }.getOrDefault(null to null)
                                } ?: (null to null)
                                controller.selectHighlightTextInJs(hl.selectedText, bef, aft)
                                tappedHighlightHandles = if (hit.startTip != null && hit.endTip != null) {
                                    hit.startTip to hit.endTip
                                } else null
                            } else {
                                tappedHighlightHandles = null
                            }
                            onHighlightTapState.value(
                                hl,
                                frameToRootAnchor(hit.topAnchor),
                                frameToRootY(hit.bottomY)
                            )
                        } else {
                            tappedHighlightHandles = null
                            onToggleOverlayState.value()
                        }
                    }
                    return true
                }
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
        settings.paragraphSpacingDp,
        settings.italicBody,
        settings.overrideFontName,
        effectiveBg.alpha == 0f,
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

        if (sameBook && refs.navigator != null &&
            settingsState.value.readiumScrollMode
        ) {
            captureCoverState.value()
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
            textColorHex = currentSettings.textColorHex,
            paragraphSpacingDp = currentSettings.paragraphSpacingDp,
            fontSizeSp = currentSettings.fontSizeSp,
            italicBody = currentSettings.italicBody,
            fontFamilyOverride = currentSettings.overrideFontName
                ?.takeIf { it in setOf("SERIF", "SANS", "MONOSPACE") },
            transparentBackground = effectiveBgState.value.alpha == 0f,
            selectionColorArgb = currentSettings.customHighlightColorArgb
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
            val detail = ReadiumEpubEngine.lastOpenError?.takeIf { it.isNotBlank() }
                ?.let { " ($it)" }.orEmpty()
            error = "Could not open this EPUB with Readium$detail. " +
                "Tap below to switch to the Native reader."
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
            val matchedParsedRoIdx = parsedLocator?.let { locator ->
                val roIdx = matchReadingOrderIndex(publication, locator.href.toString())
                val matchesChapter = liveLocatorJson != null ||
                    mapReadingOrderIndexToSessionIndex(
                        normalizedChapterHrefsState.value,
                        publication,
                        roIdx
                    ) == initialChapterIndexState.value
                roIdx.takeIf { matchesChapter && it >= 0 }
            }
            val initialLocator = if (parsedLocator != null && matchedParsedRoIdx != null) {
                val roLink = publication.readingOrder.getOrNull(matchedParsedRoIdx)
                val anchored = roLink?.let { publication.locatorFromLink(it) }
                if (anchored != null && anchored.href != parsedLocator.href) {
                    // Re-anchor synthesized/session href onto Readium's exact readingOrder link
                    // while preserving progression and text context for mid-chapter handoff.
                    anchored.copy(
                        locations = parsedLocator.locations,
                        text = parsedLocator.text
                    )
                } else {
                    parsedLocator
                }
            } else {
                publication.readingOrder
                    .getOrNull(
                        mapSessionIndexToReadingOrderIndexNearest(
                            normalizedChapterHrefsState.value,
                            publication,
                            initialChapterIndexState.value,
                            direction = 1
                        )
                    )
                    ?.let { link -> publication.locatorFromLink(link) }
            }
            // Pin the scroll mode this navigator is created with; live
            // preference submissions below reuse it so a pending scroll
            // change is never submitted to the outgoing navigator.
            refs.appliedScrollMode = settingsState.value.readiumScrollMode
            fm.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
                initialLocator = initialLocator,
                initialPreferences = buildEpubPreferences(
                    settingsState.value,
                    isDarkBackground(effectiveBgState.value, settingsState.value),
                    cinematic = effectiveBgState.value.alpha == 0f
                ),
                listener = navigatorListener,
                // .apply{} compiles whether these flags are primary
                // constructor params or body vars in 3.1.2 (Configuration
                // has historically mixed both).
                configuration = EpubNavigatorFragment.Configuration().apply {
                    selectionActionModeCallback =
                        EmptySelectionActionModeCallback
                    // Custom tight rounded pills, strike, wavy SVG, inline z-index, white-text blend mode.
                    decorationTemplates = buildOmniTrackDecorationTemplates(
                        isDarkCanvas = isDarkBackground(effectiveBgState.value, settingsState.value)
                    )
                    // Registered before loadUrl() on every chapter WebView.
                    gestureFrameRef?.selectionBridge?.let { bridge ->
                        registerJavascriptInterface("OmniTrackSelectionBridge") { _ -> bridge }
                    }
                    // Host already applies status/nav bar padding.
                    shouldApplyInsetsPadding = false
                    // First-party scroll-mode swipe lock (since
                    // Readium 3.1.0): horizontal swipes must not turn
                    // resources while scrolling; our gesture layer
                    // owns chapter swipes. Reflective ViewPager2
                    // disable kept as belt-and-braces.
                    disablePageTurnsWhileScrolling = true
                }
            )
            val fragment = fm.fragmentFactory.instantiate(
                act.classLoader,
                EpubNavigatorFragment::class.java.name
            ) as EpubNavigatorFragment
            fm.beginTransaction()
                .add(containerId, fragment, READIUM_CANVAS_TAG)
                .commitNowAllowingStateLoss()
            val childCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentViewCreated(
                    fm: FragmentManager,
                    f: Fragment,
                    v: View,
                    savedInstanceState: Bundle?
                ) {
                    gestureFrameRef?.syncViewTree(v, styleRoot = true)
                    v.post { gestureFrameRef?.syncViewTree(v, styleRoot = true) }
                }

                override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
                    f.view?.let { gestureFrameRef?.syncViewTree(it, styleRoot = true) }
                }
            }
            runCatching {
                fragment.childFragmentManager.registerFragmentLifecycleCallbacks(
                    childCallbacks,
                    true
                )
                refs.childFragmentLifecycleCallbacks = childCallbacks
            }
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
            runCatching {
                fragment.addDecorationListener(
                    "omnitrack-highlights",
                    object : org.readium.r2.navigator.DecorableNavigator.Listener {
                        override fun onDecorationActivated(
                            event: org.readium.r2.navigator.DecorableNavigator
                                .OnActivatedEvent
                        ): Boolean {
                            val fallbackId = event.decoration.id
                                .removePrefix("hl-note-")
                                .removePrefix("hl-")
                                .substringBefore("-")
                                .toLongOrNull()
                            val frame = gestureFrameRef
                            val pt = event.point
                            if (frame != null && pt != null && frame.width > 0 && frame.height > 0) {
                                val fw = frame.width.toFloat()
                                val fh = frame.height.toFloat()
                                hostScope.launch {
                                    // Deterministic exact-pill -> smallest-wins -> tiny-cushion
                                    // hit-test + getBoundingClientRect() anchor (bypasses both
                                    // Readium's mutating items.reverse() and bug #837).
                                    val hit = hitTestHighlightInJs(
                                        controller, pt.x, pt.y, fw, fh, tinyOnly = false
                                    )
                                    if (hit == null) {
                                        // Line gap / empty space: same as unhighlighted tap.
                                        onToggleOverlayState.value()
                                        return@launch
                                    }
                                    val winnerId = hit.id
                                    val hl = highlightsState.value.firstOrNull { it.id == winnerId }
                                        ?: return@launch
                                    val fallbackBounds = if (hit.topAnchor == null) {
                                        resolveHighlightAnchorInJs(controller, winnerId, fw, fh)
                                    } else null
                                    val anchorTop = frameToRootAnchor(hit.topAnchor ?: fallbackBounds?.first)
                                    val anchorBot = frameToRootY(hit.bottomY ?: fallbackBounds?.second)
                                    if (hl.noteText.isNullOrBlank() && hl.imagePath.isNullOrBlank()) {
                                        val (bef, aft) = hl.locatorJson?.let { j ->
                                            runCatching {
                                                val t = JSONObject(j).optJSONObject("text")
                                                t?.optString("before") to t?.optString("after")
                                            }.getOrDefault(null to null)
                                        } ?: (null to null)
                                        controller.selectHighlightTextInJs(hl.selectedText, bef, aft)
                                        tappedHighlightHandles = if (hit.startTip != null && hit.endTip != null) {
                                            hit.startTip to hit.endTip
                                        } else null
                                    } else {
                                        tappedHighlightHandles = null
                                    }
                                    onHighlightTapState.value(hl, anchorTop, anchorBot)
                                }
                                return true
                            }
                            val hl = fallbackId?.let { id ->
                                highlightsState.value.firstOrNull { it.id == id }
                            } ?: return false
                            onHighlightTapState.value(hl, null, null)
                            return true
                        }
                    }
                )
            }
            refs.navigator = fragment
            // Paint/disable-pager on the just-attached tree too; the
            // RecyclerView child-attach catches later-inflated pages.
            gestureFrameRef?.syncChildViews()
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
        var lastScrollProg = Double.NaN
        var lastChapterHref = ""
        var lastProgrammaticNavMs = System.currentTimeMillis()
        nav.currentLocator.collect { locator ->
            locatorEmissions++
            val wasFirst = !hasFirstLocator
            hasFirstLocator = true
            gestureFrameRef?.syncChildViews()
            scrollEdgeRefreshTick++
            controller.onLocator(locator)
            val total = (locator.locations.totalProgression ?: 0.0).coerceIn(0.0, 1.0)
            val withinChapter = (locator.locations.progression ?: 0.0).coerceIn(0.0, 1.0)
            val hrefStr = locator.href.toString()
            val nowMs = System.currentTimeMillis()
            val chapterChanged = hrefStr != lastChapterHref
            if (chapterChanged) {
                // Drop outgoing chapter's cached edge flags immediately so a
                // quick pull on the new chapter never reuses stale boundaries.
                refs.jsAtTop = false
                refs.jsAtBottom = false
            }
            if (controller.landingRequest != null || wasFirst || chapterChanged) {
                lastProgrammaticNavMs = nowMs
            } else {
                val frame = gestureFrameRef
                val userRecentlyTouchedCanvas = frame != null &&
                    (frame.isTouchingCanvas || (nowMs - frame.lastCanvasTouchMs) < 1500L)
                val notProgrammatic =
                    (nowMs - lastProgrammaticNavMs) > 350L &&
                    (nowMs - controller.lastProgrammaticScrollMs) > 500L
                if (!lastScrollProg.isNaN() &&
                    kotlin.math.abs(withinChapter - lastScrollProg) > 0.002 &&
                    notProgrammatic &&
                    userRecentlyTouchedCanvas
                ) {
                    // Catches DOM-only user scrolls / flings while ignoring
                    // Chromium PopupWindow handle-drag auto-scroll and
                    // same-chapter programmatic jumps / TTS / auto-scroll.
                    onContentScrolledState.value()
                }
            }
            lastScrollProg = withinChapter
            lastChapterHref = hrefStr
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
                    matchReadingOrderIndex(pub, locator.href.toString()),
                    controller.cachedReadingOrderHrefs
                )
                if (sessionIndex >= 0) chapterIndexState = sessionIndex
            }
            val locatorJson = runCatching { locator.toJSON().toString() }
                .getOrNull().orEmpty()
            onLocatorChangedState.value(total.toFloat(), chapterIndexState, locatorJson)
        }
    }

    LaunchedEffect(navigatorState, hasFirstLocator, scrollEdgeRefreshTick) {
        if (navigatorState == null || !hasFirstLocator) return@LaunchedEffect
        delay(40L)
        refreshJsScrollEdges(controller, refs)
        // Follow-up checks after fast flings settle: newer ticks cancel
        // and restart this effect automatically.
        delay(140L)
        refreshJsScrollEdges(controller, refs)
        delay(220L)
        refreshJsScrollEdges(controller, refs)
    }

    // Landing enforcement (scroll mode): a progression locator alone
    // lands wherever the resource height was when Readium applied it;
    // images/fonts loading afterwards shift the end. Re-scroll to the
    // very top/bottom until scrollHeight is stable across checks and
    // no images are pending (deadline 3s). User touch cancels.
    LaunchedEffect(navigatorState) {
        if (navigatorState == null) return@LaunchedEffect
        var handledId = -1L
        while (isActive) {
            val request = controller.landingRequest
            if (request == null || request.id == handledId) {
                delay(50L)
                continue
            }
            if (!settingsState.value.readiumScrollMode) {
                // Paginated: progression locator already lands on the
                // first/last page; no JS enforcement.
                controller.cancelLanding()
                handledId = request.id
                continue
            }
            // Wait for the target resource to become current.
            val waitDeadline = System.currentTimeMillis() + 3000L
            while (isActive && controller.currentHref() != request.href &&
                System.currentTimeMillis() < waitDeadline &&
                controller.landingRequest?.id == request.id
            ) {
                delay(40L)
            }
            if (controller.landingRequest?.id != request.id) continue
            val script = if (request.bottom) {
                "(function(){if(document.readyState==='loading'||!document.body)return '';" +
                "var el=document.scrollingElement||" +
                "document.documentElement;window.scrollTo(0,el.scrollHeight);" +
                "var p=0;for(var i=0;i<document.images.length;i++)" +
                "{if(!document.images[i].complete)p++;}" +
                "return el.scrollHeight+'|'+el.scrollTop+'|'+window.innerHeight+'|'+p;})()"
            } else {
                "(function(){if(document.readyState==='loading'||!document.body)return '';" +
                "var el=document.scrollingElement||" +
                "document.documentElement;window.scrollTo(0,0);" +
                "var p=0;for(var i=0;i<document.images.length;i++)" +
                "{if(!document.images[i].complete)p++;}" +
                "return el.scrollHeight+'|'+el.scrollTop+'|'+window.innerHeight+'|'+p;})()"
            }
            var lastHeight = -1.0
            var stableChecks = 0
            val deadline = System.currentTimeMillis() + 3000L
            while (isActive && System.currentTimeMillis() < deadline &&
                controller.landingRequest?.id == request.id
            ) {
                val raw = controller.evaluateJs(script)
                    ?.trim()?.removeSurrounding("\"").orEmpty()
                val parts = raw.split("|").mapNotNull { it.toDoubleOrNull() }
                if (parts.size == 4) {
                    val (height, top, inner, pending) = parts
                    val atTarget = if (request.bottom) {
                        top + inner >= height - 2.0
                    } else {
                        top <= 1.0
                    }
                    stableChecks = if (height == lastHeight && atTarget) {
                        stableChecks + 1
                    } else {
                        0
                    }
                    lastHeight = height
                    // Settled: height stable, at target, images done
                    // (or stable long enough that pending images are
                    // not changing layout).
                    if (stableChecks >= 2 && pending == 0.0) break
                    if (stableChecks >= 6) break
                }
                delay(40L)
            }
            if (controller.landingRequest?.id == request.id) {
                controller.cancelLanding()
            }
            refreshJsScrollEdges(controller, refs)
            handledId = request.id
        }
    }

    // Cover reveal: fade once a new locator has emitted since capture,
    // the incoming document has content, and landing has settled.
    // Hard 550ms cap: a fast/weird chapter can never leave the old
    // page frozen on screen. The overlay Image has no pointer input,
    // so touches pass through to the canvas (and touch-down dismisses).
    LaunchedEffect(coverBitmap) {
        if (coverBitmap == null) return@LaunchedEffect
        val emissionsAtCapture = coverEmissionsAtCapture
        val deadline = System.currentTimeMillis() + 260L
        while (isActive && System.currentTimeMillis() < deadline) {
            val painted = locatorEmissions > emissionsAtCapture &&
                controller.landingRequest == null
            if (painted) {
                val ready = controller.evaluateJs(
                    "(function(){var el=document.scrollingElement||" +
                    "document.documentElement;" +
                    "return (document.readyState!=='loading'&&" +
                    "el.scrollHeight>0)?'ready':'wait';})()"
                )?.contains("ready") == true
                if (ready) break
            }
            delay(35L)
        }
        // One frame for the revealed WebView to composite under us.
        delay(30L)
        coverFading = true
        delay(100L)
        dismissCover()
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
                isDarkBackground(effectiveBgState.value, settingsState.value),
                cinematic = effectiveBgState.value.alpha == 0f
            )
        )
    }

    // Live ::selection color sync so WebView text selection matches Normal mode immediately.
    LaunchedEffect(navigatorState, hasFirstLocator, chapterIndexState, settings.customHighlightColorArgb) {
        if (navigatorState != null && hasFirstLocator) {
            controller.updateSelectionColorCss(settings.customHighlightColorArgb)
        }
    }

    // Highlight decorations follow the entity list + current chapter plain text (for book-wide notes).
    LaunchedEffect(navigatorState, hasFirstLocator, highlights, chapterIndexState, currentChapterPlainText) {
        if (navigatorState != null && hasFirstLocator) {
            controller.applyHighlightDecorations(
                highlights = highlights,
                currentChapterIndex = chapterIndexState,
                currentChapterPlainText = currentChapterPlainText
            )
        }
    }

    // Search match decorations paint all occurrences in amber and the active jumped match in gold.
    LaunchedEffect(
        navigatorState,
        hasFirstLocator,
        chapterIndexState,
        currentChapterPlainText,
        activeSearchQuery,
        activeSearchOccurrence,
        activeSearchCaseSensitive,
        activeSearchWholeWord
    ) {
        if (navigatorState != null && hasFirstLocator) {
            controller.applySearchDecorations(
                sessionChapterIndex = chapterIndexState,
                query = activeSearchQuery,
                activeOccurrence = activeSearchOccurrence,
                chapterPlainText = currentChapterPlainText,
                caseSensitive = activeSearchCaseSensitive,
                wholeWord = activeSearchWholeWord
            )
        }
    }

    // Instant selection via JS `selectionchange` bridge (OmniTrackSelectionBridge).
    // Hides the toolbar while handles are actively dragging, then resolves
    // Readium's anchored Locator + JS getBoundingClientRect() anchor (bypassing
    // Readium bug #837) once selection settles. A slow fallback poll runs only
    // when the JS bridge has not fired yet on the current navigator.
    var jsSelectionBridgeSeen by remember(navigatorState) { mutableStateOf(false) }
    var lastSelectionKey by remember(navigatorState) { mutableStateOf("") }

    suspend fun handleDecodedSelection(decoded: String) {
        if (controller.landingRequest != null) return
        if (decoded == "wait") return
        var selected = ""
        var locatorJson: String? = null
        var anchor: Offset? = null
        var anchorBottomY: Float? = null
        if (decoded.startsWith("{")) {
            val obj = runCatching { JSONObject(decoded) }.getOrNull()
            val bounds = decodeBoundsFromProbe(obj)
            anchor = bounds?.first
            anchorBottomY = bounds?.second
            val native = if (obj?.optInt("r", 0) == 1) {
                controller.currentSelectionInfo()
            } else {
                null
            }
            if (native != null) {
                selected = native.first
                locatorJson = native.second
            } else {
                selected = obj?.optString("t").orEmpty()
            }
            if (native == null && selected.isNotBlank()) {
                locatorJson = controller.currentLocatorJson()?.let { base ->
                    runCatching {
                        JSONObject(base).put(
                            "text",
                            JSONObject()
                                .put("before", obj?.optString("b").orEmpty())
                                .put("highlight", selected.take(500))
                                .put("after", obj?.optString("a").orEmpty())
                        ).toString()
                    }.getOrDefault(base)
                }
            }
        }
        val key = if (selected.isBlank()) "" else selected + "|" + locatorJson.orEmpty()
        if (key.isNotBlank()) {
            // Always re-emit so a toolbar hidden by onSelectionChanging un-hides.
            lastSelectionKey = key
            controller.selectionActive = true
            onSelectionTextState.value(selected, locatorJson, anchor, anchorBottomY)
        } else if (key.isBlank() && (lastSelectionKey.isNotBlank() || controller.selectionActive)) {
            lastSelectionKey = ""
            if (controller.selectionActive) {
                controller.selectionActive = false
                onSelectionClearedState.value()
            }
        }
    }

    SideEffect {
        gestureFrameRef?.onJsSelectionChanging = {
            onSelectionChangingState.value()
        }
        gestureFrameRef?.onJsSelectionChanged = { payload ->
            jsSelectionBridgeSeen = true
            hostScope.launch {
                handleDecodedSelection(payload)
            }
        }
        gestureFrameRef?.onJsScrollProgress = { liveProg ->
            if (controller.landingRequest == null) {
                refs.chapterProgression = liveProg
                controller.chapterProgression = liveProg
                chapterProgression = liveProg.toFloat()
                onLiveChapterProgressionState.value(liveProg)
            }
        }
    }

    LaunchedEffect(navigatorState, hasFirstLocator) {
        if (navigatorState == null || !hasFirstLocator) return@LaunchedEffect
        while (isActive) {
            delay(if (jsSelectionBridgeSeen) 2500L else 600L)
            if (jsSelectionBridgeSeen || controller.landingRequest != null) continue
            val probeRaw = controller.evaluateJs(
                "(function(){if(document.readyState==='loading'||!document.body)return 'wait';" +
                "var s=window.getSelection();" +
                "if(!s||s.rangeCount===0||s.isCollapsed)return '';" +
                "var t=s.toString();if(!t||!t.trim())return '';" +
                "var r=s.getRangeAt(0);var rect=r.getBoundingClientRect();" +
                "var c=r.commonAncestorContainer;var root=(c.nodeType===3?c.parentNode:c);" +
                "var pre=document.createRange();pre.selectNodeContents(root);" +
                "pre.setEnd(r.startContainer,r.startOffset);" +
                "var post=document.createRange();post.selectNodeContents(root);" +
                "post.setStart(r.endContainer,r.endOffset);" +
                "return JSON.stringify({t:t,b:pre.toString().slice(-80)," +
                "a:post.toString().slice(0,80)," +
                "l:rect.left,tp:rect.top,rt:rect.right,bt:rect.bottom," +
                "vw:window.innerWidth||0,vh:window.innerHeight||0," +
                "r:(typeof window.readium!=='undefined'?1:0)});})()"
            )
            val decoded = runCatching {
                if (probeRaw.isNullOrBlank() || probeRaw == "null") ""
                else JSONTokener(probeRaw).nextValue() as? String ?: ""
            }.getOrDefault("")
            handleDecodedSelection(decoded)
        }
    }

    // Auto-scroll via JS, speeds mirroring ReaderSideEffectsHost native
    // engine. Rolling-blind modes advance the page when the blind fills
    // (overlay hosted below); RSVP is handled by the overlay host.
    var rollingBlind by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isAutoScrolling, settings.autoScrollMode, settings.autoScrollSpeed, navigatorState) {
        if (!isAutoScrolling || navigatorState == null) {
            rollingBlind = 0f
            return@LaunchedEffect
        }
        val mode = AutoScrollMode.fromKey(settings.autoScrollMode)
        if (mode == AutoScrollMode.RSVP) return@LaunchedEffect
        val speed = settings.autoScrollSpeed.coerceIn(1, 100)
        while (isActive) {
            val atEnd = when (mode) {
                AutoScrollMode.SCROLL_PIXEL -> {
                    delay(16L)
                    controller.scrollByJs((0.4 + (speed / 100.0) * 5.2) * 2.0)
                }
                AutoScrollMode.SCROLL_LINE -> {
                    delay((1600L - speed * 14L).coerceIn(180L, 1600L))
                    controller.scrollByJs(56.0)
                }
                AutoScrollMode.SCROLL_PAGE -> {
                    delay((12000L - speed * 100L).coerceIn(1800L, 12000L))
                    val h = controller.evaluateJs("window.innerHeight")
                        ?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: 800.0
                    controller.scrollByJs(h * 0.88)
                }
                AutoScrollMode.ROLLING_BLIND_PIXEL -> {
                    delay(16L)
                    rollingBlind += 0.0008f + (speed / 100f) * 0.005f
                    if (rollingBlind >= 1f) {
                        rollingBlind = 0f
                        val h = controller.evaluateJs("window.innerHeight")
                            ?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: 800.0
                        controller.scrollByJs(h * 0.9)
                    } else false
                }
                AutoScrollMode.ROLLING_BLIND_LINE -> {
                    delay((1200L - speed * 10L).coerceIn(160L, 1200L))
                    rollingBlind += 0.055f
                    if (rollingBlind >= 1f) {
                        rollingBlind = 0f
                        val h = controller.evaluateJs("window.innerHeight")
                            ?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: 800.0
                        controller.scrollByJs(h * 0.9)
                    } else false
                }
                AutoScrollMode.RSVP -> false
            }
            if (atEnd) {
                val idx = chapterIndexStateUpdated.value
                if (idx < chapterCountStateUpdated.value - 1) {
                    onAutoScrollChapterEndState.value()
                    delay(600L)
                } else {
                    onStopAutoScroll()
                    break
                }
            }
        }
    }

    // Final teardown only; book switches/reopens tear down in the open
    // effect above, so this must not key on epubUri (it could otherwise
    // race and close the freshly reopened publication).
    DisposableEffect(Unit) {
        onDispose {
            controller.onBeforeChapterSwitch = null
            teardownReadiumHost(refs, controller)
            controller.reset()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(containerBgArgb))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = swipeOffsetX.value
                        alpha = swipeAlpha.value
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        ReadiumGestureFrameLayout(ctx).apply {
                            gestureFrameRef = this
                            desiredWebViewBgArgb = containerBgArgb
                            disablePagerSwipe = settings.readiumScrollMode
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
                        gestureFrameRef = wrapper
                        wrapper.setBackgroundColor(containerBgArgb)
                        wrapper.desiredWebViewBgArgb = containerBgArgb
                        wrapper.disablePagerSwipe =
                            settingsState.value.readiumScrollMode
                        wrapper.syncChildViews()
                        (wrapper.getChildAt(0) as? FragmentContainerView)
                            ?.setBackgroundColor(containerBgArgb)
                        wrapper.currentFontSizeSp = { settingsState.value.fontSizeSp }
                        wrapper.onPinchFontSize = { fontSp ->
                            onUpdateLiveSettingsState.value(
                                settingsState.value.copy(fontSizeSp = fontSp)
                            )
                        }
                        wrapper.onPinchEnd = { fontSp ->
                            val next = settingsState.value.copy(
                                fontSizeSp = fontSp.roundToInt().toFloat()
                            )
                            onUpdateLiveSettingsState.value(next)
                            onPersistSettingsState.value(next)
                        }
                        wrapper.pullEnabled = {
                            settingsState.value.readiumScrollMode &&
                                settingsState.value.chapterPullToSwitch &&
                                controller.isReady
                        }
                        wrapper.chapterProgressionSnapshot = { refs.chapterProgression }
                        wrapper.jsAtTopSnapshot = { refs.jsAtTop }
                        wrapper.jsAtBottomSnapshot = { refs.jsAtBottom }
                        wrapper.gesturesBlocked = {
                            gesturesBlockedState.value() || controller.selectionActive
                        }
                        wrapper.isTtsActive = { isTtsActiveState.value }
                        wrapper.isTtsScreenLocked = { isTtsScreenLockedState.value }
                        wrapper.onTtsTap = { onToggleOverlayState.value() }
                        wrapper.onTtsScrubBegin = { onBeginTtsScrubState.value() }
                        wrapper.onTtsScrubMove = { xPx, yPx ->
                            val fw = wrapper.width.toFloat()
                            val fh = wrapper.height.toFloat()
                            val edgePx = 72f * wrapper.resources.displayMetrics.density
                            hostScope.launch {
                                if (fh > 0f && yPx < edgePx) {
                                    controller.scrollByJs(-34.0)
                                } else if (fh > 0f && yPx > fh - edgePx) {
                                    controller.scrollByJs(34.0)
                                }
                                val hit = controller.hitTestParagraphAtHostPoint(xPx, yPx, fw, fh)
                                if (hit != null) {
                                    onTtsScrubAtTextState.value(hit.first, hit.second)
                                }
                            }
                        }
                        wrapper.onTtsScrubEnd = { onCommitTtsScrubState.value() }
                        wrapper.onUserTouchDown = {
                            controller.cancelLanding()
                            dismissCover()
                        }
                        wrapper.onUserScrolled = {
                            onContentScrolledState.value()
                        }
                        wrapper.onUserTouchUp = {
                            scrollEdgeRefreshTick++
                        }
                        wrapper.onPinchHud = onPinchHud
                        wrapper.onPullPrevious = {
                            val index = chapterIndexStateUpdated.value
                            if (index > 0) onChapterGestureState.value(index - 1, true)
                        }
                        wrapper.onPullNext = {
                            val index = chapterIndexStateUpdated.value
                            if (index < chapterCountStateUpdated.value - 1) {
                                onChapterGestureState.value(index + 1, false)
                            }
                        }
                        wrapper.swipeEnabled = {
                            settingsState.value.readiumScrollMode &&
                                settingsState.value.chapterSwipeToSwitch
                        }
                        wrapper.canSwipePrevious = { chapterIndexStateUpdated.value > 0 }
                        wrapper.canSwipeNext = {
                            chapterIndexStateUpdated.value < chapterCountStateUpdated.value - 1
                        }
                        wrapper.onHorizontalSwipeDrag = { visualDx ->
                            hostScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                swipeOffsetX.snapTo(visualDx)
                            }
                        }
                        wrapper.onHorizontalSwipeCancel = {
                            hostScope.launch {
                                swipeOffsetX.animateTo(
                                    0f,
                                    spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                        wrapper.onSwipePrevious = {
                            val index = chapterIndexStateUpdated.value
                            if (index > 0) {
                                val w = (gestureFrameRef?.width ?: 1080).toFloat()
                                hostScope.launch {
                                    skipNextCoverCapture = true
                                    swipeOffsetX.animateTo(w * 0.34f, tween(95, easing = FastOutLinearInEasing))
                                    swipeAlpha.snapTo(0.25f)
                                    onChapterGestureState.value(index - 1, false)
                                    swipeOffsetX.snapTo(-w * 0.14f)
                                    launch { swipeAlpha.animateTo(1f, tween(135)) }
                                    swipeOffsetX.animateTo(0f, tween(145, easing = FastOutSlowInEasing))
                                }
                            }
                        }
                        wrapper.onSwipeNext = {
                            val index = chapterIndexStateUpdated.value
                            if (index < chapterCountStateUpdated.value - 1) {
                                val w = (gestureFrameRef?.width ?: 1080).toFloat()
                                hostScope.launch {
                                    skipNextCoverCapture = true
                                    swipeOffsetX.animateTo(-w * 0.34f, tween(95, easing = FastOutLinearInEasing))
                                    swipeAlpha.snapTo(0.25f)
                                    onChapterGestureState.value(index + 1, false)
                                    swipeOffsetX.snapTo(w * 0.14f)
                                    launch { swipeAlpha.animateTo(1f, tween(135)) }
                                    swipeOffsetX.animateTo(0f, tween(145, easing = FastOutSlowInEasing))
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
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
                    (loading || !hasFirstLocator) && coverBitmap == null -> {
                        var showSpinner by remember(epubUri) { mutableStateOf(false) }
                        var showSlowFallback by remember(epubUri) { mutableStateOf(false) }
                        LaunchedEffect(epubUri, loading, hasFirstLocator) {
                            showSpinner = false
                            showSlowFallback = false
                            delay(450L)
                            showSpinner = true
                            delay(5000L)
                            if (loading || !hasFirstLocator) {
                                showSlowFallback = true
                            }
                        }
                        if (showSlowFallback) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black.copy(alpha = 0.86f))
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Readium is taking too long on this book",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.padding(top = 6.dp))
                                Text(
                                    text = "Large or complex EPUBs can stall Readium. You can switch to the Native reader or go back.",
                                    color = Color(0xFFB8BCC6),
                                    fontSize = 13.sp
                                )
                                Spacer(Modifier.padding(top = 12.dp))
                                TextButton(onClick = onFallbackToNative) {
                                    Text("Open in Native Reader", color = Color(0xFFFACC15))
                                }
                                TextButton(onClick = onBack) {
                                    Text("Go Back", color = Color.White)
                                }
                            }
                        } else if (showSpinner) {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center),
                                color = Color.White
                            )
                        }
                    }
                }

                coverBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = coverAlpha }
                    )
                }

                if (illustrationJumpMask) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(if (effectiveBg.alpha == 0f) Color.Black.copy(alpha = 0.72f) else effectiveBg)
                    )
                }

                // Visual blue pentagon selection handles when tapping an existing highlight/underline/strike/wavy
                tappedHighlightHandles?.let { (startTip, endTip) ->
                    val halfW = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toPx() }
                    val handleColor = Color(0xFF2196F3)
                    listOf(startTip, endTip).forEach { tip ->
                        androidx.compose.foundation.Canvas(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (tip.x - halfW).roundToInt(),
                                        (tip.y - 2f).roundToInt()
                                    )
                                }
                                .size(width = 24.dp, height = 28.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            val p = androidx.compose.ui.graphics.Path().apply {
                                moveTo(w / 2f, 0f)
                                lineTo(w, h * 0.38f)
                                lineTo(w, h)
                                lineTo(0f, h)
                                lineTo(0f, h * 0.38f)
                                close()
                            }
                            drawPath(p, color = handleColor)
                        }
                    }
                }

                if (error == null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(56.dp)
                            .clickable { onToggleBookmark() },
                        contentAlignment = Alignment.TopEnd
                    ) {
                        if (isCurrentPositionBookmarked) Icon(
                            imageVector = Icons.Filled.Bookmark,
                            contentDescription = "Bookmarked",
                            tint = Color.White,
                            modifier = Modifier
                                .padding(top = 6.dp, end = 10.dp)
                                .size(22.dp)
                        )
                    }
                }
            }

            if (error == null) {
                val chapterCount = chapterTitles.size.coerceAtLeast(1)
                val effectiveTotalWords = if (totalWords > 0) {
                    totalWords
                } else {
                    chapterCount * 250
                }
                val totalPages = (effectiveTotalWords / 250.0).roundToInt().coerceAtLeast(1)
                val currentPage = (totalPages * progression).roundToInt()
                    .coerceIn(1, totalPages)
                val chapterWords = chapterWordCounts
                    .getOrNull(chapterIndexState)?.takeIf { it > 0 }
                    ?: (effectiveTotalWords / chapterCount).coerceAtLeast(1)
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
                    backgroundColor = if (cinematic) Color.Transparent else Color(containerBgArgb)
                )
            }
        }
        if (isAutoScrolling && rollingBlind > 0f) {
            ReaderRollingBlindOverlay(progressFraction = rollingBlind)
        }
    }
}
