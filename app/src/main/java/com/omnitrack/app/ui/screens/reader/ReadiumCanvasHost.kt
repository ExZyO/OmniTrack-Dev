package com.omnitrack.app.ui.screens.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.view.View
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
import com.omnitrack.app.util.AppLogger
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
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl

/**
 * Pure JVM-testable scroll-top restoration math for Readium font/margin reflows:
 * keeps the exact top-visible line (`savedElemFrac` into the anchor element, or `savedTopOffset`
 * below viewport top) locked in place as element heights change.
 */
internal fun computeAnchoredScrollTop(
    currentScrollTop: Double,
    rectTop: Double,
    rectHeight: Double,
    savedElemFrac: Double,
    savedTopOffset: Double,
    maxScroll: Double
): Int {
    val safeMax = maxScroll.coerceAtLeast(0.0)
    val safeFrac = savedElemFrac.coerceIn(0.0, 1.0)
    val target = currentScrollTop + rectTop + (safeFrac * rectHeight.coerceAtLeast(0.0)) - savedTopOffset
    return kotlin.math.round(target.coerceIn(0.0, safeMax)).toInt()
}

internal const val READIUM_CANVAS_TAG = "omnitrack_readium_canvas_navigator"

// Spike tag: a process-death-restored dummy may still carry it if the spike
// screen hosted the navigator last. Removed alongside ours before hosting.
internal const val READIUM_SPIKE_TAG = "omnitrack_readium_spike_navigator"

internal const val ILLUSTRATION_BRIDGE_PREFIX = "https://omnitrack.local/img"
internal const val FOOTNOTE_BRIDGE_PREFIX = "https://omnitrack.local/footnote"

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
    @Volatile var isDraggingSelectionHandle: Boolean = false
        internal set
    @Volatile var lastProgrammaticScrollMs: Long = 0L
    @Volatile var lastTtsScrubCommitMs: Long = 0L
    @Volatile var isTtsFingerScrubbing: Boolean = false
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
        after: String,
        isBookmarkJump: Boolean = false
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
                if (highlight.isNotBlank() && !isBookmarkJump) {
                    obj.put("text", JSONObject()
                        .put("before", before)
                        .put("highlight", highlight)
                        .put("after", after))
                }
                obj
            }.getOrNull() ?: return@dispatch
            val locator = runCatching { Locator.fromJSON(json) }.getOrNull()
                ?: return@dispatch
            val targetHrefNorm = normalizeHrefPath(link.href.toString())
            val sameChapter = targetHrefNorm.isNotBlank() && targetHrefNorm == currentHref()
            prepareChapterSwitch(link.href.toString(), bottom = null)
            nav.go(locator, animated = false)
            if (highlight.isNotBlank()) {
                scrollVisibleTextToCenterAsync(
                    nav = nav,
                    targetHrefNorm = targetHrefNorm,
                    sameChapter = sameChapter,
                    before = before,
                    highlight = highlight,
                    after = after,
                    isBookmarkJump = isBookmarkJump
                )
            }
        }
    }

    private fun scrollVisibleTextToCenterAsync(
        nav: EpubNavigatorFragment,
        targetHrefNorm: String,
        sameChapter: Boolean,
        before: String,
        highlight: String,
        after: String,
        isBookmarkJump: Boolean = false
    ) {
        val cleanHighlight = highlight.trim().substringBefore('\n').take(120)
        if (cleanHighlight.isBlank()) return
        val qTarget = JSONObject.quote(cleanHighlight)
        val qBefore = JSONObject.quote(before.trim().takeLast(24))
        val qAfter = JSONObject.quote(after.trim().take(24))
        val isBmJs = if (isBookmarkJump) "true" else "false"
        nav.lifecycleScope.launch {
            if (!sameChapter) {
                val deadline = System.currentTimeMillis() + 2600L
                while (currentHref() != targetHrefNorm && System.currentTimeMillis() < deadline) {
                    delay(35L)
                }
            }
            val waits = longArrayOf(16L, 85L, 200L)
            for (w in waits) {
                delay(w)
                lastProgrammaticScrollMs = System.currentTimeMillis()
                val res = evaluateJs(
                    "(function(){try{" +
                    "var target=$qTarget,bef=$qBefore,aft=$qAfter,isBm=$isBmJs;" +
                    "if(!target)return 'none';" +
                    "var walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null,false);" +
                    "var nodes=[],acc='',n;" +
                    "while((n=walker.nextNode())){var v=n.nodeValue||'';nodes.push({n:n,s:acc.length,e:acc.length+v.length});acc+=v;}" +
                    "if(!acc)return 'none';" +
                    "var accLow=acc.toLowerCase(),tgtLow=target.toLowerCase(),befLow=bef.toLowerCase(),aftLow=aft.toLowerCase();" +
                    "function findBest(hay,needle,bStr,aStr){" +
                    "var idx=-1,pos=0,best=-1;" +
                    "while((pos=hay.indexOf(needle,pos))!==-1){" +
                    "var sc=0;" +
                    "if(bStr&&hay.slice(Math.max(0,pos-bStr.length-16),pos).indexOf(bStr.slice(-10))!==-1)sc+=2;" +
                    "if(aStr&&hay.slice(pos+needle.length,pos+needle.length+aStr.length+16).indexOf(aStr.slice(0,10))!==-1)sc+=2;" +
                    "if(sc>best){best=sc;idx=pos;}if(sc>=4)break;pos+=1;}return idx;}" +
                    "var idx=findBest(acc,target,bef,aft);" +
                    "if(idx<0)idx=findBest(accLow,tgtLow,befLow,aftLow);" +
                    "if(idx<0&&tgtLow.length>24)idx=findBest(accLow,tgtLow.slice(0,24),befLow,'');" +
                    "if(idx<0)return 'miss';" +
                    "var endIdx=Math.min(acc.length,idx+target.length),sn=null,so=0,en=null,eo=0;" +
                    "for(var i=0;i<nodes.length;i++){var it=nodes[i];" +
                    "if(!sn&&idx>=it.s&&idx<=it.e){sn=it.n;so=idx-it.s;}" +
                    "if(endIdx>=it.s&&endIdx<=it.e){en=it.n;eo=endIdx-it.s;break;}}" +
                    "if(!sn||!en)return 'miss';" +
                    "var rng=document.createRange();rng.setStart(sn,so);rng.setEnd(en,eo);" +
                    "var rects=rng.getClientRects();" +
                    "var r=(rects&&rects.length>0)?rects[0]:rng.getBoundingClientRect();" +
                    "if(!r||r.height<=0)return 'miss';" +
                    "var vh=window.innerHeight||700;" +
                    "if(isBm){" +
                    "var bmDelta=r.top-24;" +
                    "if(Math.abs(bmDelta)>6){window.scrollBy(0,bmDelta);}" +
                    "return 'ok';}" +
                    "var targetY=Math.round(vh*0.36);" +
                    "var delta=r.top-targetY;" +
                    "if(Math.abs(delta)>8){window.scrollBy(0,delta);}" +
                    "return 'ok';}catch(e){return 'err';}})()"
                ).orEmpty()
                if (res.contains("ok")) break
            }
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
            "var fallback='';" +
            "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
            "if(r.bottom<=8||r.top>=window.innerHeight)continue;" +
            "var t=(els[i].innerText||els[i].textContent||'').replace(/\\s+/g,' ').trim();" +
            "if(t.length<6)continue;" +
            "if(r.top>=-12)return t.slice(0,160);" +
            "if(!fallback)fallback=t.slice(0,160);}" +
            "return fallback;})()"
        )
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching { (JSONTokener(raw).nextValue() as? String)?.trim() }
            .getOrNull()?.takeIf { it.length >= 6 }
    }

    fun clearSelection() {
        // Clear the gesture gate immediately; waiting for the next
        // selection poll tick left swipe/pull ignored for ~400ms.
        selectionActive = false
        isDraggingSelectionHandle = false
        runCatching { navigator?.clearSelection() }
    }

    /**
     * Scrolls the WebView by [stepPx] CSS pixels and extends the active selection's moving
     * endpoint (`start` or `end`) under the held handle position. Returns false when the
     * chapter boundary is reached or no active selection exists.
     */
    suspend fun autoScrollAndExtendSelectionJs(
        stepPx: Double,
        xFrac: Float,
        yFrac: Float,
        movedEnd: String,
        allowExtend: Boolean = false
    ): String {
        lastProgrammaticScrollMs = System.currentTimeMillis()
        val endArg = if (movedEnd == "start") "'start'" else "'end'"
        val extArg = if (allowExtend) "true" else "false"
        val raw = evaluateJs(
            "(function(){return (typeof window.__otAutoScrollExtend==='function')" +
                "?window.__otAutoScrollExtend($stepPx,$xFrac,$yFrac,$endArg,$extArg):'miss';})()"
        )
        return runCatching {
            if (raw.isNullOrBlank() || raw == "null") "miss"
            else (JSONTokener(raw).nextValue() as? String) ?: raw.trim('"')
        }.getOrDefault("miss")
    }

    suspend fun extendSelectionAtJs(
        xFrac: Float,
        yFrac: Float,
        movedEnd: String,
        dir: Int
    ): Boolean {
        val endArg = if (movedEnd == "start") "'start'" else "'end'"
        val res = evaluateJs(
            "(function(){return (typeof window.__otExtendSelectionAt==='function')" +
                "?String(window.__otExtendSelectionAt($xFrac,$yFrac,$endArg,$dir)):'0';})()"
        ).orEmpty()
        return res.contains("1")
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

    /**
     * Captures the topmost visible text block (DOM element + intra-element scroll fraction +
     * fallback chapter progression) in `window.__otReflowAnchor` so font-size / margin reflows
     * restore the exact reading line instead of jumping to a different part of the chapter.
     */
    suspend fun captureVisibleReadingAnchorJs(): Boolean {
        val res = evaluateJs(
            "(function(){try{" +
            "var el=document.scrollingElement||document.documentElement;if(!el)return 'no';" +
            "var vh=window.innerHeight||800;" +
            "var maxS=Math.max(1,el.scrollHeight-vh);" +
            "var prog=Math.min(1,Math.max(0,(el.scrollTop||0)/maxS));" +
            "var nodes=document.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,blockquote,td,th');" +
            "var pick=null,pickIdx=-1,pickR=null;" +
            "for(var i=0;i<nodes.length;i++){var r=nodes[i].getBoundingClientRect();" +
            "if(r.height<=0)continue;" +
            "if(r.bottom>10&&r.top<vh){pick=nodes[i];pickIdx=i;pickR=r;break;}}" +
            "if(pick&&pickR){" +
            "var frac=pickR.top<0?Math.min(1,Math.max(0,(-pickR.top)/Math.max(1,pickR.height))):0;" +
            "var topOff=pickR.top>0?Math.min(vh*0.5,pickR.top):0;" +
            "window.__otReflowAnchor={el:pick,idx:pickIdx,frac:frac,topOff:topOff,prog:prog};" +
            "}else{window.__otReflowAnchor={el:null,idx:-1,frac:0,topOff:0,prog:prog};}" +
            "return 'ok';}catch(e){return 'err';}})()"
        ).orEmpty()
        return res.contains("ok")
    }

    /**
     * Restores the viewport scroll position to `window.__otReflowAnchor` after CSS reflow.
     */
    suspend fun restoreVisibleReadingAnchorJs(): Boolean {
        lastProgrammaticScrollMs = System.currentTimeMillis()
        val res = evaluateJs(
            "(function(){try{" +
            "var a=window.__otReflowAnchor;if(!a)return 'none';" +
            "var sc=document.scrollingElement||document.documentElement;if(!sc)return 'none';" +
            "var vh=window.innerHeight||800;" +
            "var maxS=Math.max(0,sc.scrollHeight-vh);" +
            "var targetEl=(a.el&&document.body&&document.body.contains(a.el))?a.el:null;" +
            "if(!targetEl&&a.idx>=0){" +
            "var nodes=document.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,blockquote,td,th');" +
            "if(a.idx<nodes.length)targetEl=nodes[a.idx];}" +
            "var targetTop;" +
            "if(targetEl){" +
            "var r=targetEl.getBoundingClientRect();" +
            "if(r.height>0){" +
            "targetTop=(sc.scrollTop||0)+r.top+(a.frac*r.height)-a.topOff;" +
            "}else{targetTop=a.prog*maxS;}" +
            "}else{targetTop=a.prog*maxS;}" +
            "var clamped=Math.round(Math.min(maxS,Math.max(0,targetTop)));" +
            "window.scrollTo(0,clamped);" +
            "return 'ok';}catch(e){return 'err';}})()"
        ).orEmpty()
        return res.contains("ok")
    }

    suspend fun clearVisibleReadingAnchorJs() {
        evaluateJs("(function(){window.__otReflowAnchor=null;})()")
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
                        wholeWord = true,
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

                val parsedLocator = hl.locatorJson?.takeIf { it.isNotBlank() && it.contains("\"href\"") }
                    ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
                val locators = if (parsedLocator != null) {
                    listOf(parsedLocator)
                } else {
                    synthesizedContextLocators(
                        hl = hl,
                        currentChapterIndex = currentChapterIndex,
                        currentBaseLocator = currentBaseLocator,
                        currentChapterPlainText = currentChapterPlainText,
                        precomputedRoHrefs = roHrefs
                    )
                }
                locators.forEachIndexed { segIdx, locator ->
                    val segSuffix = if (locators.size > 1) "-seg$segIdx" else ""
                    result.add(
                        Decoration(
                            id = "hl-${hl.id}$segSuffix-s$normStyle-c${hl.colorArgb}-n${if (hasNote) 1 else 0}",
                            locator = locator,
                            style = style,
                            extras = extras
                        )
                    )
                }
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
                extras = mapOf("otStyle" to "HIGHLIGHT", "otAlpha" to 0.85, "otZ" to 970)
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
                        extras = mapOf("otStyle" to "HIGHLIGHT", "otAlpha" to 0.92, "otZ" to 985)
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
     * Smoothly scrolls the Readium viewport when the enclosing paragraph of the spoken TTS
     * sentence is clipped at the top or bottom edge (or completely off-screen) so the full
     * paragraph stays visible on screen (or the active sentence if the paragraph exceeds screen
     * height). Applies equally when advancing forward or swiping up/down to a clipped paragraph.
     */
    suspend fun ensureTtsDecorationVisible(
        fallbackProgression: Double = -1.0,
        ttsControlsVisible: Boolean = false
    ) {
        if (isTtsFingerScrubbing) return
        val inPostScrubGuard = (System.currentTimeMillis() - lastTtsScrubCommitMs) < 1_500L
        val topGuardPx = 56
        val botGuardPx = if (ttsControlsVisible) 248 else 86
        val downPadFrac = if (inPostScrubGuard) 0.08 else 0.18
        val upPadFrac = if (inPostScrubGuard) 0.08 else 0.14
        val retryDelays = longArrayOf(0L, 65L, 140L, 260L, 420L)
        for (waitMs in retryDelays) {
            if (isTtsFingerScrubbing) return
            if (waitMs > 0L) delay(waitMs)
            if (isTtsFingerScrubbing) return
            val status = evaluateJs(
                "(function(){var els=document.querySelectorAll('.ot-hl-box[data-ot-dec-id=\"tts-sentence\"]');" +
                "if(!els||els.length===0)return 'miss';" +
                "var sTop=1e9,sBot=-1e9,sLeft=1e9,sRight=-1e9;" +
                "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
                "if(r.width<=0||r.height<=0)continue;" +
                "if(r.top<sTop)sTop=r.top;if(r.bottom>sBot)sBot=r.bottom;" +
                "if(r.left<sLeft)sLeft=r.left;if(r.right>sRight)sRight=r.right;}" +
                "if(sTop>sBot)return 'miss';" +
                "var vh=window.innerHeight||800;" +
                "var safeTop=$topGuardPx,safeBot=Math.max(safeTop+140,vh-$botGuardPx);" +
                "var safeH=Math.max(140,safeBot-safeTop);" +
                "var tTop=sTop,tBot=sBot;" +
                "try{var mx=(sLeft+sRight)/2,my=Math.min(Math.max(sTop+4,1),vh-2);" +
                "var stack=document.elementsFromPoint?document.elementsFromPoint(mx,my):[];" +
                "var pTags={P:1,BLOCKQUOTE:1,LI:1,H1:1,H2:1,H3:1,H4:1,H5:1,H6:1,DD:1,DT:1};" +
                "for(var j=0;j<stack.length;j++){var el=stack[j];" +
                "if(!el||!el.tagName)continue;" +
                "if(el.classList&&el.classList.contains('ot-hl-box'))continue;" +
                "var cur=el;" +
                "while(cur&&cur!==document.body&&cur!==document.documentElement){" +
                "if(pTags[cur.tagName]){" +
                "var pr=cur.getBoundingClientRect();" +
                "if(pr.height>0&&pr.height<=safeH&&pr.top<=sTop+6&&pr.bottom>=sBot-6){tTop=pr.top;tBot=pr.bottom;}" +
                "break;}cur=cur.parentElement;}" +
                "if(tTop!==sTop||tBot!==sBot)break;}}catch(e){}" +
                "if(tBot>safeBot){" +
                "var dDown=(tBot-safeBot)+Math.round(safeH*$downPadFrac);" +
                "var maxDown=Math.max(0,tTop-safeTop);" +
                "if(tBot-tTop<=safeH)dDown=Math.min(dDown,maxDown);" +
                "if(dDown>4){window.scrollBy({top:dDown,behavior:'smooth'});return 'scrolled';}}" +
                "if(tTop<safeTop){" +
                "var dUp=(tTop-safeTop)-Math.round(safeH*$upPadFrac);" +
                "var minUp=Math.min(0,tBot-safeBot);" +
                "if(tBot-tTop<=safeH)dUp=Math.max(dUp,minUp);" +
                "if(dUp<-4){window.scrollBy({top:dUp,behavior:'smooth'});return 'scrolled';}}" +
                "return 'visible';})()"
            ).orEmpty()
            if (status.contains("scrolled")) {
                lastProgrammaticScrollMs = System.currentTimeMillis()
                return
            }
            if (status.contains("visible")) return
        }
        if (!inPostScrubGuard && !isTtsFingerScrubbing && fallbackProgression in 0.0..1.0) {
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

    private fun buildSingleParagraphLocator(
        segment: String,
        moonPos: Int?,
        searchStartHint: Int,
        currentBaseLocator: Locator,
        currentChapterPlainText: String
    ): Pair<Locator, Int>? {
        val cleanSeg = segment.trim()
        if (cleanSeg.isEmpty() || currentChapterPlainText.isEmpty()) return null
        val starts = ReadiumParityLogic.findAllOccurrenceIndices(
            chapterText = currentChapterPlainText,
            query = cleanSeg,
            caseSensitive = false,
            wholeWord = false,
            maxCount = 80
        )
        fun isWhole(idx: Int, len: Int): Boolean {
            val end = (idx + len).coerceAtMost(currentChapterPlainText.length)
            if (end <= idx) return false
            val lOk = !cleanSeg.first().isLetterOrDigit() || idx == 0 || !currentChapterPlainText[idx - 1].isLetterOrDigit()
            val rOk = !cleanSeg.last().isLetterOrDigit() || end >= currentChapterPlainText.length || !currentChapterPlainText[end].isLetterOrDigit()
            return lOk && rOk
        }
        var matchStart = -1
        var matchLen = cleanSeg.length
        if (starts.isNotEmpty()) {
            val filtered = if (searchStartHint > 0) starts.filter { it >= searchStartHint }.ifEmpty { starts } else starts
            matchStart = if (moonPos != null) {
                filtered.minWithOrNull(
                    compareBy<Int> { if (isWhole(it, cleanSeg.length)) 0 else 1 }
                        .thenBy { kotlin.math.abs(it - moonPos) }
                ) ?: filtered.first()
            } else {
                filtered.firstOrNull { isWhole(it, cleanSeg.length) } ?: filtered.first()
            }
        } else if (cleanSeg.length >= 24) {
            // Head + tail fuzzy verbatim slice for updated EPUBs with minor typo/spacing edits
            // (e.g. "thank me" vs "thankme"): slices the exact verbatim EPUB DOM text!
            val headProbe = cleanSeg.take(minOf(26, cleanSeg.length / 2)).trim()
            val tailProbe = cleanSeg.takeLast(minOf(26, cleanSeg.length / 2)).trim()
            val headHits = if (headProbe.length >= 8) {
                ReadiumParityLogic.findAllOccurrenceIndices(currentChapterPlainText, headProbe, caseSensitive = false, wholeWord = false, maxCount = 20)
            } else emptyList()
            val hStart = if (headHits.isNotEmpty()) {
                val filtered = if (searchStartHint > 0) headHits.filter { it >= searchStartHint }.ifEmpty { headHits } else headHits
                if (moonPos != null) filtered.minByOrNull { kotlin.math.abs(it - moonPos) } ?: filtered.first()
                else filtered.first()
            } else -1
            if (hStart >= 0) {
                val paraEnd = currentChapterPlainText.indexOf('\n', hStart).let { if (it < 0) currentChapterPlainText.length else it }
                val windowEnd = minOf(paraEnd, hStart + (cleanSeg.length * 1.35f).toInt() + 48)
                val sub = currentChapterPlainText.substring(hStart, windowEnd)
                val tHits = if (tailProbe.length >= 8) {
                    ReadiumParityLogic.findAllOccurrenceIndices(sub, tailProbe, caseSensitive = false, wholeWord = false, maxCount = 5)
                } else emptyList()
                matchStart = hStart
                matchLen = if (tHits.isNotEmpty()) {
                    (tHits.first() + tailProbe.length).coerceAtMost(paraEnd - hStart)
                } else {
                    cleanSeg.length.coerceAtMost(paraEnd - hStart)
                }
            }
        }
        if (matchStart < 0 || matchLen <= 0) return null
        val verbatim = currentChapterPlainText.substring(
            matchStart,
            minOf(currentChapterPlainText.length, matchStart + matchLen)
        ).substringBefore('\n').take(500)
        if (verbatim.isBlank()) return null
        val ctx = ReadiumParityLogic.textContext(
            chapterText = currentChapterPlainText,
            matchText = verbatim,
            startIndex = matchStart
        )
        val prog = ReadiumParityLogic.progressionForChar(matchStart, currentChapterPlainText.length.coerceAtLeast(1))
        val loc = runCatching {
            val obj = currentBaseLocator.toJSON()
                .put("locations", JSONObject().put("progression", prog))
                .put(
                    "text",
                    JSONObject()
                        .put("before", ctx.before)
                        .put("highlight", ctx.highlight.ifBlank { verbatim })
                        .put("after", ctx.after)
                )
            Locator.fromJSON(obj)
        }.getOrNull() ?: return null
        return loc to (matchStart + verbatim.length)
    }

    private fun synthesizedContextLocators(
        hl: ReaderHighlightEntity,
        currentChapterIndex: Int,
        currentBaseLocator: Locator?,
        currentChapterPlainText: String,
        precomputedRoHrefs: List<String>? = null
    ): List<Locator> {
        val needle = hl.selectedText.trim()
        if (needle.isNotBlank() &&
            hl.chapterIndex == currentChapterIndex &&
            currentBaseLocator != null &&
            currentChapterPlainText.isNotEmpty()
        ) {
            val moonPos = com.omnitrack.app.data.reader.ReaderAnnotationLocator.extractMoonPosHint(hl.locatorJson)
            val segments = needle.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (segments.isNotEmpty()) {
                val built = ArrayList<Locator>(segments.size)
                var cursor = 0
                for ((i, seg) in segments.withIndex()) {
                    val res = buildSingleParagraphLocator(
                        segment = seg,
                        moonPos = if (i == 0) moonPos else null,
                        searchStartHint = cursor,
                        currentBaseLocator = currentBaseLocator,
                        currentChapterPlainText = currentChapterPlainText
                    )
                    if (res != null) {
                        built.add(res.first)
                        cursor = res.second
                    }
                }
                if (built.isNotEmpty()) return built
            }
        }
        return listOfNotNull(synthesizedLocator(hl, precomputedRoHrefs))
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
     * Reads the exact live JS vertical scroll ratio `scrollTop / (scrollHeight - innerHeight)`
     * directly from the active Readium WebView so bookmark save & jump share one exact scale.
     */
    suspend fun readCurrentScrollRatioAsync(): Double? {
        val raw = evaluateJs(
            "(function(){var el=document.scrollingElement||document.documentElement;" +
                "if(!el)return '';var maxS=Math.max(1,el.scrollHeight-window.innerHeight);" +
                "return String(Math.max(0,Math.min(1,el.scrollTop/maxS)));})()"
        )?.trim()?.trim('"') ?: return null
        return raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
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
    fun goLocatorJson(json: String, isBookmarkJump: Boolean = false): Boolean {
        if (!json.contains("\"href\"")) return false
        val locator = runCatching { Locator.fromJSON(JSONObject(json)) }
            .getOrNull() ?: return false
        dispatch { nav, _ ->
            val targetHrefNorm = normalizeHrefPath(locator.href.toString())
            val sameChapter = targetHrefNorm.isNotBlank() && targetHrefNorm == currentHref()
            val savedProg = locator.locations.progression?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
            val hlText = locator.text.highlight.orEmpty().trim()
            if (isBookmarkJump && savedProg != null) {
                // For Readium bookmarks, jump to the exact saved scroll progression without
                // letting Readium's text-search matcher highlight or recenter the passage.
                if (sameChapter) {
                    chapterProgression = savedProg
                    nav.lifecycleScope.launch {
                        runCatching {
                            lastProgrammaticScrollMs = System.currentTimeMillis()
                            nav.evaluateJavascript(
                                "(function(){var el=document.scrollingElement||document.documentElement;" +
                                "if(!el)return;var maxS=Math.max(0,el.scrollHeight-window.innerHeight);" +
                                "window.scrollTo(0,Math.round($savedProg*maxS));})()"
                            )
                        }
                    }
                    return@dispatch
                }
                val strippedLocator = runCatching {
                    val obj = locator.toJSON()
                    obj.remove("text")
                    Locator.fromJSON(obj)
                }.getOrNull() ?: locator
                prepareChapterSwitch(locator.href.toString(), bottom = null)
                nav.go(strippedLocator, animated = false)
                nav.lifecycleScope.launch {
                    val deadline = System.currentTimeMillis() + 2600L
                    while (currentHref() != targetHrefNorm && System.currentTimeMillis() < deadline) {
                        delay(35L)
                    }
                    for (waitMs in longArrayOf(24L, 95L, 210L)) {
                        delay(waitMs)
                        lastProgrammaticScrollMs = System.currentTimeMillis()
                        val res = evaluateJs(
                            "(function(){if(document.readyState==='loading'||!document.body)return 'wait';" +
                            "var el=document.scrollingElement||document.documentElement;" +
                            "if(!el||el.scrollHeight<=0)return 'wait';" +
                            "var maxS=Math.max(0,el.scrollHeight-window.innerHeight);" +
                            "window.scrollTo(0,Math.round($savedProg*maxS));return 'ok';})()"
                        ).orEmpty()
                        if (res.contains("ok")) {
                            chapterProgression = savedProg
                            break
                        }
                    }
                }
                return@dispatch
            }
            prepareChapterSwitch(locator.href.toString(), bottom = null)
            nav.go(locator, animated = false)
            if (hlText.isNotBlank()) {
                scrollVisibleTextToCenterAsync(
                    nav = nav,
                    targetHrefNorm = targetHrefNorm,
                    sameChapter = sameChapter,
                    before = locator.text.before.orEmpty(),
                    highlight = hlText,
                    after = locator.text.after.orEmpty(),
                    isBookmarkJump = isBookmarkJump
                )
            }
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
    hasActiveHighlightToolbar: Boolean = false,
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
    onFooterHeightChanged: (androidx.compose.ui.unit.Dp) -> Unit = {},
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
    val hasActiveHighlightToolbarState = rememberUpdatedState(hasActiveHighlightToolbar)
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
    val customFontVersion by com.omnitrack.app.data.reader.CustomFontFolderLoader.changeVersion.collectAsState()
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
    val bridgeOnChangingRef = remember { java.util.concurrent.atomic.AtomicReference<() -> Unit>({}) }
    val bridgeOnChangedRef = remember { java.util.concurrent.atomic.AtomicReference<(String) -> Unit>({}) }
    val bridgeOnScrollProgRef = remember {
        java.util.concurrent.atomic.AtomicReference<(Double, Boolean, Boolean) -> Unit>({ _, _, _ -> })
    }
    val bridgeOnScrollMetricsRef = remember {
        java.util.concurrent.atomic.AtomicReference<(Double, Double, Double) -> Unit>({ _, _, _ -> })
    }
    val bridgeOnDragEdgeRef = remember {
        java.util.concurrent.atomic.AtomicReference<(Int, Float, Float, Float, String, String) -> Unit>({ _, _, _, _, _, _ -> })
    }
    val hostSelectionBridge = remember {
        OmniTrackSelectionBridge(
            onChanging = { bridgeOnChangingRef.get().invoke() },
            onChanged = { payload -> bridgeOnChangedRef.get().invoke(payload) },
            onScrollProg = { prog, atTop, atBottom -> bridgeOnScrollProgRef.get().invoke(prog, atTop, atBottom) },
            onDragEdge = { dir, prox, xf, yf, movedEnd, diag ->
                bridgeOnDragEdgeRef.get().invoke(dir, prox, xf, yf, movedEnd, diag)
            },
            onScrollMetrics = { st, sh, ih -> bridgeOnScrollMetricsRef.get().invoke(st, sh, ih) }
        )
    }
    var liveScrollTopPx by remember { mutableStateOf(0.0) }
    var liveScrollHeightPx by remember { mutableStateOf(0.0) }
    var liveViewportHeightPx by remember { mutableStateOf(0.0) }
    var calibratedWordsPerScreen by remember(
        settings.fontSizeSp,
        settings.usePublisherLineHeight,
        settings.lineHeightMultiplier,
        settings.usePublisherParagraphSpacing,
        settings.paragraphSpacingDp,
        settings.horizontalMarginDp,
        settings.overrideFontName
    ) {
        mutableStateOf(0.0)
    }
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
    var edgeScrollDir by remember(navigatorState) { mutableIntStateOf(0) }
    var edgeScrollFromTouch by remember(navigatorState) { mutableStateOf(false) }
    var edgeScrollProx by remember(navigatorState) { mutableFloatStateOf(0f) }
    var edgeScrollXFrac by remember(navigatorState) { mutableFloatStateOf(0.5f) }
    var edgeScrollYFrac by remember(navigatorState) { mutableFloatStateOf(0.5f) }
    var edgeScrollMovedEnd by remember(navigatorState) { mutableStateOf("end") }
    var lastEdgeDragEventMs by remember(navigatorState) { mutableStateOf(0L) }
    var jsSelectionBridgeSeen by remember(navigatorState) { mutableStateOf(false) }
    var lastSelectionKey by remember(navigatorState) { mutableStateOf("") }

    fun stopSelectionEdgeAutoScroll(emitSettled: Boolean = false) {
        val wasEdgeScrolling = edgeScrollDir != 0
        edgeScrollDir = 0
        edgeScrollFromTouch = false
        edgeScrollProx = 0f
        controller.isDraggingSelectionHandle = false
        if (emitSettled && wasEdgeScrolling && controller.selectionActive) {
            hostScope.launch {
                controller.evaluateJs(
                    "(function(){if(typeof window.__otEmitSettledSel==='function')window.__otEmitSettledSel();})()"
                )
            }
        }
    }

    fun dismissActiveSelectionAndToolbar() {
        stopSelectionEdgeAutoScroll(emitSettled = false)
        tappedHighlightHandles = null
        lastSelectionKey = ""
        if (controller.selectionActive) {
            controller.clearSelection()
        }
        controller.selectionActive = false
        onSelectionClearedState.value()
    }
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
    LaunchedEffect(controller.selectionActive, hasActiveHighlightToolbar) {
        if (!controller.selectionActive && !hasActiveHighlightToolbar) {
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
                    // Tap while selecting clears selection + toolbar only, no overlay toggle.
                    dismissActiveSelectionAndToolbar()
                    return true
                }
                val toolbarWasOpen = hasActiveHighlightToolbarState.value || tappedHighlightHandles != null
                if (!settingsState.value.readiumScrollMode && !toolbarWasOpen) {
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
                            lastSelectionKey = ""
                            controller.selectionActive = false
                            if (hl.noteText.isNullOrBlank() && hl.imagePath.isNullOrBlank()) {
                                // Keep custom visual handles without activating Chromium's DOM selection
                                // (which steals vertical touch gestures and blocks page scrolling).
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
                        } else if (toolbarWasOpen) {
                            // Mirror Native mode: tapping outside an existing selected highlight
                            // dismisses BOTH the handles and the highlight toolbar without toggling overlay.
                            dismissActiveSelectionAndToolbar()
                        } else {
                            tappedHighlightHandles = null
                            onToggleOverlayState.value()
                        }
                    }
                    return true
                }
                if (toolbarWasOpen) {
                    dismissActiveSelectionAndToolbar()
                } else {
                    onToggleOverlayState.value()
                }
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
        settings.usePublisherLineHeight,
        settings.lineHeightMultiplier,
        settings.textAlignMode,
        settings.hyphenationMode,
        settings.paragraphIndentMode,
        settings.readiumScrollMode,
        isDarkBackground(effectiveBg, settings),
        settings.bgColorHex,
        settings.textColorHex,
        settings.usePublisherParagraphSpacing,
        settings.paragraphSpacingDp,
        settings.italicBody,
        settings.overrideFontName,
        settings.customFontFolderUri,
        settings.hiddenCustomFontFamilies,
        customFontVersion,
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
        val customFontCss = com.omnitrack.app.data.reader.CustomFontFolderLoader.buildReadiumFontFaceCss(
            context = appContext,
            folderUriStr = currentSettings.customFontFolderUri,
            selectedFontName = currentSettings.overrideFontName,
            hiddenFamilies = currentSettings.hiddenCustomFontFamilies
        )
        val transformConfig = ReadiumTransformConfig(
            replaceRules = rulesState.value,
            lineHeight = currentSettings.lineHeightMultiplier.toDouble(),
            usePublisherLineHeight = currentSettings.usePublisherLineHeight,
            textAlignMode = com.omnitrack.app.data.reader.ReaderTypographyPolicy.alignmentMode(currentSettings),
            hyphenationMode = com.omnitrack.app.data.reader.ReaderTypographyPolicy.hyphenationMode(currentSettings),
            paragraphIndentMode = com.omnitrack.app.data.reader.ReaderTypographyPolicy.indentMode(currentSettings),
            darkTheme = isDarkBackground(effectiveBgState.value, currentSettings),
            scrollMode = currentSettings.readiumScrollMode,
            bgColorHex = currentSettings.bgColorHex,
            textColorHex = currentSettings.textColorHex,
            paragraphSpacingDp = currentSettings.paragraphSpacingDp,
            usePublisherParagraphSpacing = currentSettings.usePublisherParagraphSpacing,
            fontSizeSp = currentSettings.fontSizeSp,
            italicBody = currentSettings.italicBody,
            fontFamilyOverride = currentSettings.overrideFontName
                ?.takeIf { it in setOf("SERIF", "SANS", "MONOSPACE") },
            customFontFaceCss = customFontCss,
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
            publication?.let { com.omnitrack.app.data.reader.ReadiumSafeCloser.closeDeferred(it, delayMs = 500L) }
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
                    // Registered unconditionally before loadUrl() on every chapter WebView.
                    AppLogger.d("ReadiumEdgeScroll", "registerJavascriptInterface OmniTrackSelectionBridge")
                    registerJavascriptInterface("OmniTrackSelectionBridge") { _ -> hostSelectionBridge }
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
                                        // Line gap / empty space: dismiss open selection/toolbar, else toggle overlay.
                                        if (controller.selectionActive || hasActiveHighlightToolbarState.value || tappedHighlightHandles != null) {
                                            dismissActiveSelectionAndToolbar()
                                        } else {
                                            onToggleOverlayState.value()
                                        }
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
                                    lastSelectionKey = ""
                                    controller.selectionActive = false
                                    if (hl.noteText.isNullOrBlank() && hl.imagePath.isNullOrBlank()) {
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
                    userRecentlyTouchedCanvas &&
                    !controller.isDraggingSelectionHandle &&
                    edgeScrollDir == 0
                ) {
                    // Catches DOM-only user scrolls / flings while ignoring
                    // Chromium PopupWindow handle-drag auto-scroll and
                    // same-chapter programmatic jumps / TTS / auto-scroll.
                    tappedHighlightHandles = null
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

    LaunchedEffect(
        navigatorState,
        hasFirstLocator,
        scrollEdgeRefreshTick,
        chapterIndexState,
        settings.fontSizeSp,
        settings.usePublisherLineHeight,
        settings.lineHeightMultiplier,
        settings.usePublisherParagraphSpacing,
        settings.paragraphSpacingDp,
        settings.horizontalMarginDp,
        settings.overrideFontName
    ) {
        if (navigatorState == null || !hasFirstLocator) return@LaunchedEffect
        delay(40L)
        refreshJsScrollEdges(controller, refs)?.let { (st, sh, ih) ->
            liveScrollTopPx = st
            liveScrollHeightPx = sh
            liveViewportHeightPx = ih
        }
        // Follow-up checks after fast flings / CSS font resizes settle: newer ticks cancel
        // and restart this effect automatically.
        delay(140L)
        refreshJsScrollEdges(controller, refs)?.let { (st, sh, ih) ->
            liveScrollTopPx = st
            liveScrollHeightPx = sh
            liveViewportHeightPx = ih
        }
        delay(220L)
        refreshJsScrollEdges(controller, refs)?.let { (st, sh, ih) ->
            liveScrollTopPx = st
            liveScrollHeightPx = sh
            liveViewportHeightPx = ih
        }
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
    var lastSubmittedFontSp by remember(navigatorState) { mutableFloatStateOf(settings.fontSizeSp) }
    var lastSubmittedMarginDp by remember(navigatorState) { mutableFloatStateOf(settings.horizontalMarginDp) }
    var isPinchingFontSize by remember(navigatorState) { mutableStateOf(false) }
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
            lastSubmittedFontSp = settings.fontSizeSp
            lastSubmittedMarginDp = settings.horizontalMarginDp
            return@LaunchedEffect
        }
        val layoutMetricsChanged = settings.fontSizeSp != lastSubmittedFontSp ||
            settings.horizontalMarginDp != lastSubmittedMarginDp
        lastSubmittedFontSp = settings.fontSizeSp
        lastSubmittedMarginDp = settings.horizontalMarginDp
        val shouldAnchorReflow = refs.appliedScrollMode && layoutMetricsChanged
        if (shouldAnchorReflow && !isPinchingFontSize) {
            controller.captureVisibleReadingAnchorJs()
        }
        if (shouldAnchorReflow) {
            controller.lastProgrammaticScrollMs = System.currentTimeMillis()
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
        if (shouldAnchorReflow) {
            delay(40L)
            controller.restoreVisibleReadingAnchorJs()
            delay(90L)
            controller.restoreVisibleReadingAnchorJs()
            if (!isPinchingFontSize) {
                controller.clearVisibleReadingAnchorJs()
            }
        }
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
    // (jsSelectionBridgeSeen and lastSelectionKey are hoisted above tapListener)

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
        // Fires ONLY on onDestroyActionMode (selection dismissed), never on onGetContentRect.
        EmptySelectionActionModeCallback.onSelectionHandleReleased = {
            if (edgeScrollDir != 0 || controller.isDraggingSelectionHandle) {
                AppLogger.d("ReadiumEdgeScroll", "stop reason=action_mode_destroyed")
                stopSelectionEdgeAutoScroll(emitSettled = false)
            }
        }
        val handleChanging: () -> Unit = {
            controller.isDraggingSelectionHandle = true
            onSelectionChangingState.value()
        }
        val handleDragEdge: (Int, Float, Float, Float, String, String) -> Unit = { dir, prox, xf, yf, movedEnd, diag ->
            lastEdgeDragEventMs = System.currentTimeMillis()
            if (dir != 0 && prox > 0f && settingsState.value.readiumScrollMode) {
                val prevDir = edgeScrollDir
                controller.selectionActive = true
                controller.isDraggingSelectionHandle = true
                if (!edgeScrollFromTouch) {
                    edgeScrollDir = dir
                    edgeScrollProx = prox
                    edgeScrollXFrac = xf
                    edgeScrollYFrac = yf
                    edgeScrollMovedEnd = movedEnd
                }
                if (prevDir != dir) {
                    AppLogger.d(
                        "ReadiumEdgeScroll",
                        "bridge edge dir=$dir prox=${"%.2f".format(prox)} xf=${"%.2f".format(xf)} yf=${"%.2f".format(yf)} end=$movedEnd $diag"
                    )
                }
            } else if (edgeScrollDir != 0 && !edgeScrollFromTouch) {
                AppLogger.d("ReadiumEdgeScroll", "stop reason=dir_zero $diag")
                edgeScrollDir = 0
                edgeScrollProx = 0f
            }
        }
        val handleChanged: (String) -> Unit = { payload ->
            jsSelectionBridgeSeen = true
            if (edgeScrollDir == 0) {
                controller.isDraggingSelectionHandle = false
                hostScope.launch {
                    handleDecodedSelection(payload)
                }
            }
        }
        val handleScrollProg: (Double, Boolean, Boolean) -> Unit = { liveProg, atTop, atBottom ->
            refs.jsAtTop = atTop
            refs.jsAtBottom = atBottom
            if (controller.landingRequest == null) {
                refs.chapterProgression = liveProg
                controller.chapterProgression = liveProg
                chapterProgression = liveProg.toFloat()
                onLiveChapterProgressionState.value(liveProg)
            }
        }
        val handleScrollMetrics: (Double, Double, Double) -> Unit = { st, sh, ih ->
            liveScrollTopPx = st
            liveScrollHeightPx = sh
            liveViewportHeightPx = ih
        }
        bridgeOnChangingRef.set(handleChanging)
        bridgeOnDragEdgeRef.set(handleDragEdge)
        bridgeOnChangedRef.set(handleChanged)
        bridgeOnScrollProgRef.set(handleScrollProg)
        bridgeOnScrollMetricsRef.set(handleScrollMetrics)
        gestureFrameRef?.onJsSelectionChanging = handleChanging
        gestureFrameRef?.onJsSelectionDragEdge = handleDragEdge
        gestureFrameRef?.onJsSelectionChanged = handleChanged
        gestureFrameRef?.onJsScrollProgress = handleScrollProg
        gestureFrameRef?.onJsScrollMetrics = handleScrollMetrics
    }

    // Smooth edge auto-scroll while dragging a Readium selection handle near viewport top/bottom.
    LaunchedEffect(navigatorState, edgeScrollDir) {
        if (navigatorState == null || edgeScrollDir == 0) return@LaunchedEffect
        AppLogger.d("ReadiumEdgeScroll", "loop start dir=$edgeScrollDir prox=${"%.2f".format(edgeScrollProx)} end=$edgeScrollMovedEnd")
        var tick = 0
        while (isActive && edgeScrollDir != 0) {
            if (!settingsState.value.readiumScrollMode) {
                AppLogger.d("ReadiumEdgeScroll", "stop reason=not_scroll_mode")
                stopSelectionEdgeAutoScroll(emitSettled = false)
                break
            }
            // Stop cleanly if finger is lifted straight off the edge without moving out of the zone.
            val idleMs = System.currentTimeMillis() - lastEdgeDragEventMs
            val idleLimitMs = if (edgeScrollFromTouch) 1600L else 2400L
            if (idleMs > idleLimitMs) {
                AppLogger.d("ReadiumEdgeScroll", "stop reason=idle_watchdog(${idleMs}ms) ticks=$tick")
                stopSelectionEdgeAutoScroll(emitSettled = true)
                break
            }
            val stepPx = computeReadiumEdgeScrollStep(
                edgeDir = edgeScrollDir,
                edgeProximity = edgeScrollProx,
                minStepPx = 5f,
                maxStepPx = 20f
            )
            if (stepPx != 0.0) {
                val res = controller.autoScrollAndExtendSelectionJs(
                    stepPx = stepPx,
                    xFrac = edgeScrollXFrac,
                    yFrac = edgeScrollYFrac,
                    movedEnd = edgeScrollMovedEnd,
                    allowExtend = edgeScrollFromTouch
                )
                tick++
                if (tick == 1 || tick % 25 == 0) {
                    AppLogger.d("ReadiumEdgeScroll", "tick=$tick step=${"%.1f".format(stepPx)} touch=$edgeScrollFromTouch res=$res")
                }
                if (res.startsWith("stuck:")) {
                    val density = gestureFrameRef?.resources?.displayMetrics?.density ?: 3f
                    val nativeMoved = gestureFrameRef?.scrollActiveWebViewByPx((stepPx * density).roundToInt()) == true
                    if (nativeMoved) {
                        if (edgeScrollFromTouch) {
                            controller.extendSelectionAtJs(
                                xFrac = edgeScrollXFrac,
                                yFrac = edgeScrollYFrac,
                                movedEnd = edgeScrollMovedEnd,
                                dir = edgeScrollDir
                            )
                        }
                        if (tick == 1) AppLogger.d("ReadiumEdgeScroll", "native WebView.scrollBy fallback moved")
                    } else {
                        AppLogger.d("ReadiumEdgeScroll", "stop reason=$res(native_stuck)")
                        stopSelectionEdgeAutoScroll(emitSettled = true)
                        break
                    }
                } else if (!res.startsWith("ok:")) {
                    AppLogger.d("ReadiumEdgeScroll", "stop reason=$res ticks=$tick")
                    stopSelectionEdgeAutoScroll(emitSettled = true)
                    break
                }
            }
            delay(24L)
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
            EmptySelectionActionModeCallback.onSelectionHandleReleased = null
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
                    .clipToBounds()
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
                        wrapper.onPinchBegin = {
                            if (refs.appliedScrollMode) {
                                isPinchingFontSize = true
                                controller.lastProgrammaticScrollMs = System.currentTimeMillis()
                                hostScope.launch {
                                    controller.captureVisibleReadingAnchorJs()
                                }
                            }
                        }
                        wrapper.onPinchFontSize = { fontSp ->
                            if (refs.appliedScrollMode) {
                                controller.lastProgrammaticScrollMs = System.currentTimeMillis()
                            }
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
                            if (refs.appliedScrollMode) {
                                hostScope.launch {
                                    delay(140L)
                                    controller.restoreVisibleReadingAnchorJs()
                                    delay(90L)
                                    controller.clearVisibleReadingAnchorJs()
                                    isPinchingFontSize = false
                                }
                            } else {
                                isPinchingFontSize = false
                            }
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
                            gesturesBlockedState.value() || controller.selectionActive || controller.isDraggingSelectionHandle
                        }
                        wrapper.isSelectionActive = { controller.selectionActive }
                        wrapper.isSelectionHandleDragging = {
                            controller.isDraggingSelectionHandle || edgeScrollDir != 0
                        }
                        wrapper.onTouchSelectionDragEdge = { dir, prox, xf, yf ->
                            lastEdgeDragEventMs = System.currentTimeMillis()
                            if (dir != 0 && prox > 0f && settingsState.value.readiumScrollMode) {
                                controller.isDraggingSelectionHandle = true
                                onSelectionChangingState.value()
                                edgeScrollFromTouch = true
                                edgeScrollDir = dir
                                edgeScrollProx = prox
                                edgeScrollXFrac = xf
                                edgeScrollYFrac = yf
                                edgeScrollMovedEnd = if (dir < 0) "start" else "end"
                            } else if (edgeScrollFromTouch && edgeScrollDir != 0) {
                                stopSelectionEdgeAutoScroll(emitSettled = true)
                            }
                        }
                        wrapper.isTtsActive = { isTtsActiveState.value }
                        wrapper.isTtsScreenLocked = { isTtsScreenLockedState.value }
                        var ttsScrubMoveJob: kotlinx.coroutines.Job? = null
                        wrapper.onTtsTap = { onToggleOverlayState.value() }
                        wrapper.onTtsScrubBegin = {
                            controller.isTtsFingerScrubbing = true
                            onBeginTtsScrubState.value()
                        }
                        wrapper.onTtsScrubMove = { xPx, yPx ->
                            val fw = wrapper.width.toFloat()
                            val fh = wrapper.height.toFloat()
                            val edgePx = 72f * wrapper.resources.displayMetrics.density
                            ttsScrubMoveJob?.cancel()
                            ttsScrubMoveJob = hostScope.launch {
                                if (!controller.isTtsFingerScrubbing) return@launch
                                if (fh > 0f && yPx < edgePx) {
                                    controller.scrollByJs(-30.0)
                                } else if (fh > 0f && yPx > fh - edgePx) {
                                    controller.scrollByJs(30.0)
                                }
                                val hit = controller.hitTestParagraphAtHostPoint(xPx, yPx, fw, fh)
                                if (hit != null && controller.isTtsFingerScrubbing) {
                                    onTtsScrubAtTextState.value(hit.first, hit.second)
                                }
                            }
                        }
                        wrapper.onTtsScrubEnd = {
                            ttsScrubMoveJob?.cancel()
                            ttsScrubMoveJob = null
                            controller.isTtsFingerScrubbing = false
                            controller.lastTtsScrubCommitMs = System.currentTimeMillis()
                            onCommitTtsScrubState.value()
                        }
                        wrapper.onUserTouchDown = {
                            if (edgeScrollDir != 0) {
                                AppLogger.d("ReadiumEdgeScroll", "stop reason=touch_down")
                                stopSelectionEdgeAutoScroll(emitSettled = false)
                            }
                            controller.cancelLanding()
                            dismissCover()
                        }
                        wrapper.onUserScrolled = {
                            if (!controller.isDraggingSelectionHandle && edgeScrollDir == 0) {
                                tappedHighlightHandles = null
                                onContentScrolledState.value()
                            }
                        }
                        wrapper.onUserTouchUp = {
                            if (edgeScrollDir != 0) {
                                stopSelectionEdgeAutoScroll(emitSettled = true)
                            }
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
                val chapterWordCountsArray = remember(chapterWordCounts) {
                    if (chapterWordCounts.isEmpty()) null else chapterWordCounts.toIntArray()
                }
                val fallbackChWords = chapterWordCounts
                    .getOrNull(chapterIndexState)?.takeIf { it > 0 }
                    ?: (if (totalWords > 0) totalWords / chapterCount else 250).coerceAtLeast(1)
                val footerDensity = androidx.compose.ui.platform.LocalDensity.current
                val hostWdp = gestureFrameRef?.width?.takeIf { it > 0 }?.let { with(footerDensity) { it.toDp().value } } ?: 360f
                val hostHdp = gestureFrameRef?.height?.takeIf { it > 0 }?.let { with(footerDensity) { it.toDp().value } } ?: 700f
                val effectiveReadiumLineMul = com.omnitrack.app.data.reader.ReaderTypographyPolicy.effectiveLineHeightForMetrics(settings)
                val fallbackWordsPerScreen = com.omnitrack.app.data.reader.ReaderProgressCalculator.estimateWordsPerScreen(
                    viewportWidthDp = hostWdp,
                    viewportHeightDp = hostHdp,
                    fontSizeSp = settings.fontSizeSp,
                    lineHeightMultiplier = effectiveReadiumLineMul,
                    horizontalMarginDp = settings.horizontalMarginDp.toFloat()
                )
                val readiumVertPadCssPx = 48.0
                val readiumLineHeightCssPx = (settings.fontSizeSp * effectiveReadiumLineMul).toDouble()
                val progressStats = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeFooterStats(
                    chapterIndex = chapterIndexState,
                    chapterFraction = chapterProgression,
                    chapterWordCount = fallbackChWords,
                    chapterWordCounts = chapterWordCountsArray,
                    totalWordsOverride = totalWords,
                    totalChapters = chapterCount,
                    fallbackBookFraction = progression,
                    chapterHeightPx = liveScrollHeightPx,
                    viewportHeightPx = liveViewportHeightPx,
                    scrollTopPx = liveScrollTopPx,
                    verticalPaddingPx = readiumVertPadCssPx,
                    lineHeightPx = readiumLineHeightCssPx,
                    calibratedWordsPerScreen = calibratedWordsPerScreen,
                    fallbackWordsPerScreen = fallbackWordsPerScreen
                )
                LaunchedEffect(progressStats.measuredWordsPerScreen) {
                    if (progressStats.measuredWordsPerScreen > 0.0 &&
                        kotlin.math.abs(progressStats.measuredWordsPerScreen - calibratedWordsPerScreen) > 0.5
                    ) {
                        calibratedWordsPerScreen = progressStats.measuredWordsPerScreen
                    }
                }
                ReaderBottomStatusFooter(
                    chapterTitle = chapterTitles.getOrNull(chapterIndexState)
                        ?: "Chapter ${chapterIndexState + 1}",
                    chMinsLeft = progressStats.chMinsLeft,
                    bookMinsLeft = progressStats.bookMinsLeft,
                    curChPage = progressStats.curChPage,
                    chPages = progressStats.chPages,
                    currentPage = progressStats.currentPage,
                    totalPages = progressStats.totalPages,
                    backgroundColor = if (cinematic) Color.Transparent else Color(containerBgArgb),
                    modifier = Modifier.onGloballyPositioned { coords ->
                        val hDp = with(footerDensity) { coords.size.height.toDp() }
                        if (hDp > 0.dp) onFooterHeightChanged(hDp)
                    }
                )
            }
        }
        if (isAutoScrolling && rollingBlind > 0f) {
            ReaderRollingBlindOverlay(progressFraction = rollingBlind)
        }
    }
}
