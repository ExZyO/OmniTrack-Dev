package com.omnitrack.app.ui.screens.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.fragment.app.FragmentContainerView
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.util.AppLogger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import kotlin.math.abs

internal fun captureReadiumCoverBitmap(
    frame: ReadiumGestureFrameLayout?
): ImageBitmap? {
    frame ?: return null
    if (!frame.isShown || frame.width <= 0 || frame.height <= 0 ||
        frame.width > 4096 || frame.height > 4096
    ) {
        return null
    }
    return runCatching {
        val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        frame.draw(Canvas(bitmap))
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
            return@runCatching null
        }
        bitmap.asImageBitmap()
    }.getOrNull()
}

internal suspend fun runReadiumLandingEnforcement(
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs,
    isScrollMode: () -> Boolean
) {
    var handledId = -1L
    while (coroutineContext.isActive) {
        val request = controller.landingRequest
        if (request == null || request.id == handledId) {
            delay(50L)
            continue
        }
        if (!isScrollMode()) {
            controller.cancelLanding()
            handledId = request.id
            continue
        }
        val waitDeadline = System.currentTimeMillis() + 3000L
        while (coroutineContext.isActive && controller.currentHref() != request.href &&
            System.currentTimeMillis() < waitDeadline &&
            controller.landingRequest?.id == request.id
        ) {
            delay(40L)
        }
        if (controller.landingRequest?.id != request.id) continue
        val scrollTarget = if (request.bottom) "el.scrollHeight" else "0"
        val script = "(function(){if(document.readyState==='loading'||!document.body)return '';" +
            "var el=document.scrollingElement||document.documentElement;window.scrollTo(0,$scrollTarget);" +
            "var p=0;for(var i=0;i<document.images.length;i++){if(!document.images[i].complete)p++;}" +
            "return el.scrollHeight+'|'+el.scrollTop+'|'+window.innerHeight+'|'+p;})()"
        var lastHeight = -1.0
        var stableChecks = 0
        val deadline = System.currentTimeMillis() + 3000L
        while (coroutineContext.isActive && System.currentTimeMillis() < deadline &&
            controller.landingRequest?.id == request.id
        ) {
            val raw = controller.evaluateJs(script)?.trim()?.removeSurrounding("\"").orEmpty()
            val parts = raw.split("|").mapNotNull { it.toDoubleOrNull() }
            if (parts.size == 4) {
                val (height, top, inner, pending) = parts
                val atTarget = if (request.bottom) top + inner >= height - 2.0 else top <= 1.0
                stableChecks = if (height == lastHeight && atTarget) stableChecks + 1 else 0
                lastHeight = height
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

internal suspend fun runReadiumSelectionEdgeScrollLoop(
    controller: ReadiumReaderController,
    gestureFrameProvider: () -> ReadiumGestureFrameLayout?,
    isScrollMode: () -> Boolean,
    edgeScrollDirProvider: () -> Int,
    edgeScrollFromTouchProvider: () -> Boolean,
    edgeScrollProxProvider: () -> Float,
    edgeScrollXFracProvider: () -> Float,
    edgeScrollYFracProvider: () -> Float,
    edgeScrollMovedEndProvider: () -> String,
    lastEdgeDragEventMsProvider: () -> Long,
    onStopEdgeAutoScroll: (emitSettled: Boolean) -> Unit
) {
    AppLogger.d(
        "ReadiumEdgeScroll",
        "loop start dir=${edgeScrollDirProvider()} prox=${"%.2f".format(edgeScrollProxProvider())} end=${edgeScrollMovedEndProvider()}"
    )
    var tick = 0
    while (coroutineContext.isActive && edgeScrollDirProvider() != 0) {
        if (!isScrollMode()) {
            AppLogger.d("ReadiumEdgeScroll", "stop reason=not_scroll_mode")
            onStopEdgeAutoScroll(false)
            break
        }
        val fromTouch = edgeScrollFromTouchProvider()
        val idleMs = System.currentTimeMillis() - lastEdgeDragEventMsProvider()
        val idleLimitMs = if (fromTouch) 1600L else 2400L
        if (idleMs > idleLimitMs) {
            AppLogger.d("ReadiumEdgeScroll", "stop reason=idle_watchdog(${idleMs}ms) ticks=$tick")
            onStopEdgeAutoScroll(true)
            break
        }
        val dir = edgeScrollDirProvider()
        val stepPx = computeReadiumEdgeScrollStep(
            edgeDir = dir,
            edgeProximity = edgeScrollProxProvider(),
            minStepPx = 5f,
            maxStepPx = 20f
        )
        if (stepPx != 0.0) {
            val xFrac = edgeScrollXFracProvider()
            val yFrac = edgeScrollYFracProvider()
            val movedEnd = edgeScrollMovedEndProvider()
            val res = controller.autoScrollAndExtendSelectionJs(
                stepPx = stepPx,
                xFrac = xFrac,
                yFrac = yFrac,
                movedEnd = movedEnd,
                allowExtend = fromTouch
            )
            tick++
            if (tick == 1 || tick % 25 == 0) {
                AppLogger.d("ReadiumEdgeScroll", "tick=$tick step=${"%.1f".format(stepPx)} touch=$fromTouch res=$res")
            }
            if (res.startsWith("stuck:")) {
                val frame = gestureFrameProvider()
                val density = frame?.resources?.displayMetrics?.density ?: 3f
                val nativeMoved = frame?.scrollActiveWebViewByPx((stepPx * density).roundToInt()) == true
                if (nativeMoved) {
                    if (fromTouch) {
                        controller.extendSelectionAtJs(
                            xFrac = xFrac,
                            yFrac = yFrac,
                            movedEnd = movedEnd,
                            dir = dir
                        )
                    }
                    if (tick == 1) AppLogger.d("ReadiumEdgeScroll", "native WebView.scrollBy fallback moved")
                } else {
                    AppLogger.d("ReadiumEdgeScroll", "stop reason=$res(native_stuck)")
                    onStopEdgeAutoScroll(true)
                    break
                }
            } else if (!res.startsWith("ok:")) {
                AppLogger.d("ReadiumEdgeScroll", "stop reason=$res ticks=$tick")
                onStopEdgeAutoScroll(true)
                break
            }
        }
        delay(24L)
    }
}

internal suspend fun runReadiumSelectionFallbackPoll(
    controller: ReadiumReaderController,
    jsSelectionBridgeSeenProvider: () -> Boolean,
    onDecodedSelection: suspend (String) -> Unit
) {
    while (coroutineContext.isActive) {
        delay(if (jsSelectionBridgeSeenProvider()) 2500L else 600L)
        if (jsSelectionBridgeSeenProvider() || controller.landingRequest != null) continue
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
        onDecodedSelection(decoded)
    }
}

internal suspend fun runReadiumAutoScrollLoop(
    controller: ReadiumReaderController,
    mode: AutoScrollMode,
    autoScrollSpeed: Int,
    rollingBlindProvider: () -> Float,
    onRollingBlindChange: (Float) -> Unit,
    chapterIndexProvider: () -> Int,
    chapterCountProvider: () -> Int,
    onAutoScrollChapterEnd: () -> Unit,
    onStopAutoScroll: () -> Unit
) {
    if (mode == AutoScrollMode.RSVP) return
    val speed = autoScrollSpeed.coerceIn(1, 100)
    while (coroutineContext.isActive) {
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
                val next = rollingBlindProvider() + 0.0008f + (speed / 100f) * 0.005f
                if (next >= 1f) {
                    onRollingBlindChange(0f)
                    val h = controller.evaluateJs("window.innerHeight")
                        ?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: 800.0
                    controller.scrollByJs(h * 0.9)
                } else {
                    onRollingBlindChange(next)
                    false
                }
            }
            AutoScrollMode.ROLLING_BLIND_LINE -> {
                delay((1200L - speed * 10L).coerceIn(160L, 1200L))
                val next = rollingBlindProvider() + 0.055f
                if (next >= 1f) {
                    onRollingBlindChange(0f)
                    val h = controller.evaluateJs("window.innerHeight")
                        ?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: 800.0
                    controller.scrollByJs(h * 0.9)
                } else {
                    onRollingBlindChange(next)
                    false
                }
            }
            AutoScrollMode.RSVP -> false
        }
        if (atEnd) {
            val idx = chapterIndexProvider()
            if (idx < chapterCountProvider() - 1) {
                onAutoScrollChapterEnd()
                delay(600L)
            } else {
                onStopAutoScroll()
                break
            }
        }
    }
}

internal suspend fun handleDecodedReadiumSelection(
    decoded: String,
    controller: ReadiumReaderController,
    decodeBoundsFromProbe: (JSONObject?) -> Pair<Offset, Float>?,
    lastSelectionKeyProvider: () -> String,
    onLastSelectionKeyChange: (String) -> Unit,
    onSelectionText: (String, String?, Offset?, Float?) -> Unit,
    onSelectionCleared: () -> Unit
) {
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
        val native = if (obj?.optInt("r", 0) == 1) controller.currentSelectionInfo() else null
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
        onLastSelectionKeyChange(key)
        controller.selectionActive = true
        onSelectionText(selected, locatorJson, anchor, anchorBottomY)
    } else if (lastSelectionKeyProvider().isNotBlank() || controller.selectionActive) {
        onLastSelectionKeyChange("")
        if (controller.selectionActive) {
            controller.selectionActive = false
            onSelectionCleared()
        }
    }
}

internal fun bindReadiumGestureFrameCallbacks(
    wrapper: ReadiumGestureFrameLayout,
    containerBgArgb: Int,
    refs: ReadiumHostRefs,
    controller: ReadiumReaderController,
    hostScope: CoroutineScope,
    settingsProvider: () -> ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    onPersistSettings: (ReaderThemeSettings) -> Unit,
    onIsPinchingFontSizeChange: (Boolean) -> Unit,
    gesturesBlockedProvider: () -> Boolean,
    edgeScrollDirProvider: () -> Int,
    edgeScrollFromTouchProvider: () -> Boolean,
    onTouchDragEdgeStart: (dir: Int, prox: Float, xf: Float, yf: Float) -> Unit,
    onTouchDragEdgeStop: () -> Unit,
    onSelectionChanging: () -> Unit,
    isTtsActiveProvider: () -> Boolean,
    isTtsScreenLockedProvider: () -> Boolean,
    onToggleOverlay: () -> Unit,
    onBeginTtsScrub: () -> Unit,
    onTtsScrubAtText: (String, Int) -> Unit,
    onCommitTtsScrub: () -> Unit,
    onUserTouchDownStopEdgeScroll: () -> Unit,
    onDismissCover: () -> Unit,
    onClearTappedHandles: () -> Unit,
    onContentScrolled: () -> Unit,
    onScrollEdgeRefresh: () -> Unit,
    onPinchHud: (Int?) -> Unit,
    chapterIndexProvider: () -> Int,
    chapterCountProvider: () -> Int,
    onChapterGesture: (Int, Boolean) -> Unit,
    swipeOffsetX: Animatable<Float, AnimationVector1D>,
    swipeAlpha: Animatable<Float, AnimationVector1D>,
    onSkipNextCoverCapture: () -> Unit
) {
    wrapper.setBackgroundColor(containerBgArgb)
    wrapper.desiredWebViewBgArgb = containerBgArgb
    wrapper.disablePagerSwipe = settingsProvider().readiumScrollMode
    wrapper.syncChildViews()
    (wrapper.getChildAt(0) as? FragmentContainerView)?.setBackgroundColor(containerBgArgb)
    wrapper.currentFontSizeSp = { settingsProvider().fontSizeSp }
    wrapper.onPinchBegin = {
        if (refs.appliedScrollMode) {
            onIsPinchingFontSizeChange(true)
            controller.lastProgrammaticScrollMs = System.currentTimeMillis()
            hostScope.launch { controller.captureVisibleReadingAnchorJs() }
        }
    }
    wrapper.onPinchFontSize = { fontSp ->
        if (refs.appliedScrollMode) {
            controller.lastProgrammaticScrollMs = System.currentTimeMillis()
        }
        onUpdateLiveSettings(settingsProvider().copy(fontSizeSp = fontSp))
    }
    wrapper.onPinchEnd = { fontSp ->
        val next = settingsProvider().copy(fontSizeSp = fontSp.roundToInt().toFloat())
        onUpdateLiveSettings(next)
        onPersistSettings(next)
        if (refs.appliedScrollMode) {
            hostScope.launch {
                delay(140L)
                controller.restoreVisibleReadingAnchorJs()
                delay(90L)
                controller.clearVisibleReadingAnchorJs()
                onIsPinchingFontSizeChange(false)
            }
        } else {
            onIsPinchingFontSizeChange(false)
        }
    }
    wrapper.pullEnabled = {
        settingsProvider().readiumScrollMode &&
            settingsProvider().chapterPullToSwitch &&
            controller.isReady
    }
    wrapper.chapterProgressionSnapshot = { refs.chapterProgression }
    wrapper.jsAtTopSnapshot = { refs.jsAtTop }
    wrapper.jsAtBottomSnapshot = { refs.jsAtBottom }
    wrapper.gesturesBlocked = {
        gesturesBlockedProvider() || controller.selectionActive || controller.isDraggingSelectionHandle
    }
    wrapper.isSelectionActive = { controller.selectionActive }
    wrapper.isSelectionHandleDragging = {
        controller.isDraggingSelectionHandle || edgeScrollDirProvider() != 0
    }
    wrapper.onTouchSelectionDragEdge = { dir, prox, xf, yf ->
        if (dir != 0 && prox > 0f && settingsProvider().readiumScrollMode) {
            controller.isDraggingSelectionHandle = true
            onSelectionChanging()
            onTouchDragEdgeStart(dir, prox, xf, yf)
        } else if (edgeScrollFromTouchProvider() && edgeScrollDirProvider() != 0) {
            onTouchDragEdgeStop()
        }
    }
    wrapper.isTtsActive = isTtsActiveProvider
    wrapper.isTtsScreenLocked = isTtsScreenLockedProvider
    var ttsScrubMoveJob: Job? = null
    wrapper.onTtsTap = onToggleOverlay
    wrapper.onTtsScrubBegin = {
        controller.isTtsFingerScrubbing = true
        onBeginTtsScrub()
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
                onTtsScrubAtText(hit.first, hit.second)
            }
        }
    }
    wrapper.onTtsScrubEnd = {
        ttsScrubMoveJob?.cancel()
        ttsScrubMoveJob = null
        controller.isTtsFingerScrubbing = false
        controller.lastTtsScrubCommitMs = System.currentTimeMillis()
        onCommitTtsScrub()
    }
    wrapper.onUserTouchDown = {
        onUserTouchDownStopEdgeScroll()
        controller.cancelLanding()
        onDismissCover()
    }
    wrapper.onUserScrolled = {
        if (!controller.isDraggingSelectionHandle && edgeScrollDirProvider() == 0) {
            onClearTappedHandles()
            onContentScrolled()
        }
    }
    wrapper.onUserTouchUp = {
        if (edgeScrollDirProvider() != 0) onTouchDragEdgeStop()
        onScrollEdgeRefresh()
    }
    wrapper.onPinchHud = onPinchHud
    wrapper.onPullPrevious = {
        val index = chapterIndexProvider()
        if (index > 0) onChapterGesture(index - 1, true)
    }
    wrapper.onPullNext = {
        val index = chapterIndexProvider()
        if (index < chapterCountProvider() - 1) onChapterGesture(index + 1, false)
    }
    wrapper.swipeEnabled = {
        settingsProvider().readiumScrollMode && settingsProvider().chapterSwipeToSwitch
    }
    wrapper.canSwipePrevious = { chapterIndexProvider() > 0 }
    wrapper.canSwipeNext = { chapterIndexProvider() < chapterCountProvider() - 1 }
    wrapper.onHorizontalSwipeDrag = { visualDx ->
        hostScope.launch(start = CoroutineStart.UNDISPATCHED) { swipeOffsetX.snapTo(visualDx) }
    }
    wrapper.onHorizontalSwipeCancel = {
        hostScope.launch {
            swipeOffsetX.animateTo(
                0f,
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }
    wrapper.onSwipePrevious = {
        val index = chapterIndexProvider()
        if (index > 0) {
            val w = (wrapper.width.takeIf { it > 0 } ?: 1080).toFloat()
            hostScope.launch {
                onSkipNextCoverCapture()
                swipeOffsetX.animateTo(w * 0.34f, tween(95, easing = FastOutLinearInEasing))
                swipeAlpha.snapTo(0.25f)
                onChapterGesture(index - 1, false)
                swipeOffsetX.snapTo(-w * 0.14f)
                launch { swipeAlpha.animateTo(1f, tween(135)) }
                swipeOffsetX.animateTo(0f, tween(145, easing = FastOutSlowInEasing))
            }
        }
    }
    wrapper.onSwipeNext = {
        val index = chapterIndexProvider()
        if (index < chapterCountProvider() - 1) {
            val w = (wrapper.width.takeIf { it > 0 } ?: 1080).toFloat()
            hostScope.launch {
                onSkipNextCoverCapture()
                swipeOffsetX.animateTo(-w * 0.34f, tween(95, easing = FastOutLinearInEasing))
                swipeAlpha.snapTo(0.25f)
                onChapterGesture(index + 1, false)
                swipeOffsetX.snapTo(w * 0.14f)
                launch { swipeAlpha.animateTo(1f, tween(135)) }
                swipeOffsetX.animateTo(0f, tween(145, easing = FastOutSlowInEasing))
            }
        }
    }
}

@OptIn(ExperimentalReadiumApi::class)
internal suspend fun collectReadiumLocatorUpdates(
    nav: EpubNavigatorFragment,
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs,
    gestureFrameProvider: () -> ReadiumGestureFrameLayout?,
    normalizedChapterHrefsProvider: () -> List<String>,
    edgeScrollDirProvider: () -> Int,
    onLocatorEmitted: () -> Unit,
    onScrollEdgeRefresh: () -> Unit,
    onClearTappedHandles: () -> Unit,
    onContentScrolled: () -> Unit,
    onUpdateProgress: (total: Float, withinChapter: Float) -> Unit,
    onUpdateChapterIndex: (Int) -> Unit,
    currentChapterIndexProvider: () -> Int,
    onLocatorChanged: (progression: Float, chapterIndex: Int, locatorJson: String) -> Unit
) {
    var hasFirst = false
    var lastScrollProg = Double.NaN
    var lastChapterHref = ""
    var lastProgrammaticNavMs = System.currentTimeMillis()
    nav.currentLocator.collect { locator ->
        val wasFirst = !hasFirst
        hasFirst = true
        onLocatorEmitted()
        gestureFrameProvider()?.syncChildViews()
        onScrollEdgeRefresh()
        controller.onLocator(locator)
        val total = (locator.locations.totalProgression ?: 0.0).coerceIn(0.0, 1.0)
        val withinChapter = (locator.locations.progression ?: 0.0).coerceIn(0.0, 1.0)
        val hrefStr = locator.href.toString()
        val nowMs = System.currentTimeMillis()
        val chapterChanged = hrefStr != lastChapterHref
        if (chapterChanged) {
            refs.jsAtTop = false
            refs.jsAtBottom = false
        }
        if (controller.landingRequest != null || wasFirst || chapterChanged) {
            lastProgrammaticNavMs = nowMs
        } else {
            val frame = gestureFrameProvider()
            val userRecentlyTouchedCanvas = frame != null &&
                (frame.isTouchingCanvas || (nowMs - frame.lastCanvasTouchMs) < 1500L)
            val notProgrammatic =
                (nowMs - lastProgrammaticNavMs) > 350L &&
                (nowMs - controller.lastProgrammaticScrollMs) > 500L
            if (!lastScrollProg.isNaN() &&
                abs(withinChapter - lastScrollProg) > 0.002 &&
                notProgrammatic &&
                userRecentlyTouchedCanvas &&
                !controller.isDraggingSelectionHandle &&
                edgeScrollDirProvider() == 0
            ) {
                onClearTappedHandles()
                onContentScrolled()
            }
        }
        lastScrollProg = withinChapter
        lastChapterHref = hrefStr
        refs.chapterProgression = withinChapter
        onUpdateProgress(total.toFloat(), withinChapter.toFloat())
        refs.publication?.let { pub ->
            val sessionIndex = mapReadingOrderIndexToSessionIndex(
                normalizedChapterHrefsProvider(),
                pub,
                matchReadingOrderIndex(pub, locator.href.toString()),
                controller.cachedReadingOrderHrefs
            )
            if (sessionIndex >= 0) onUpdateChapterIndex(sessionIndex)
        }
        val locatorJson = runCatching { locator.toJSON().toString() }.getOrNull().orEmpty()
        onLocatorChanged(total.toFloat(), currentChapterIndexProvider(), locatorJson)
    }
}

internal suspend fun runReadiumScrollEdgeRefreshes(
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs,
    onMetrics: (scrollTopPx: Double, scrollHeightPx: Double, viewportHeightPx: Double) -> Unit
) {
    for (waitMs in longArrayOf(40L, 140L, 220L)) {
        delay(waitMs)
        refreshJsScrollEdges(controller, refs)?.let { (st, sh, ih) ->
            onMetrics(st, sh, ih)
        }
    }
}

internal suspend fun runReadiumCoverReveal(
    controller: ReadiumReaderController,
    emissionsAtCapture: Int,
    locatorEmissionsProvider: () -> Int,
    onStartFade: () -> Unit,
    onDismiss: () -> Unit
) {
    val deadline = System.currentTimeMillis() + 260L
    while (coroutineContext.isActive && System.currentTimeMillis() < deadline) {
        val painted = locatorEmissionsProvider() > emissionsAtCapture && controller.landingRequest == null
        if (painted) {
            val ready = controller.evaluateJs(
                "(function(){var el=document.scrollingElement||document.documentElement;" +
                    "return (document.readyState!=='loading'&&el.scrollHeight>0)?'ready':'wait';})()"
            )?.contains("ready") == true
            if (ready) break
        }
        delay(35L)
    }
    delay(30L)
    onStartFade()
    delay(100L)
    onDismiss()
}

internal fun createReadiumTapListener(
    controller: ReadiumReaderController,
    hostScope: CoroutineScope,
    gestureFrameProvider: () -> ReadiumGestureFrameLayout?,
    settingsProvider: () -> ReaderThemeSettings,
    highlightsProvider: () -> List<ReaderHighlightEntity>,
    hasActiveHighlightToolbarProvider: () -> Boolean,
    hasTappedHighlightHandlesProvider: () -> Boolean,
    onSetTappedHighlightHandles: (Pair<Offset, Offset>?) -> Unit,
    onClearLastSelectionKey: () -> Unit,
    onDismissActiveSelectionAndToolbar: () -> Unit,
    onHighlightTap: (ReaderHighlightEntity, Offset?, Float?) -> Unit,
    onToggleOverlay: () -> Unit,
    frameToRootAnchor: (Offset?) -> Offset?,
    frameToRootY: (Float?) -> Float?
): InputListener = object : InputListener {
    override fun onTap(event: TapEvent): Boolean {
        if (controller.selectionActive) {
            onDismissActiveSelectionAndToolbar()
            return true
        }
        val toolbarWasOpen = hasActiveHighlightToolbarProvider() || hasTappedHighlightHandlesProvider()
        if (!settingsProvider().readiumScrollMode && !toolbarWasOpen) {
            val frame = gestureFrameProvider()
            val frac = frame?.lastTapUpFraction ?: 0.5f
            val fresh = frame != null && System.currentTimeMillis() - frame.lastTapUpMs < 600L
            if (fresh && (frac < 0.15f || frac > 0.85f)) return true
        }
        val frame = gestureFrameProvider()
        val highlights = highlightsProvider()
        if (highlights.isNotEmpty() && frame != null && frame.width > 0 && frame.height > 0) {
            val tapX = event.point.x
            val tapY = event.point.y
            val fw = frame.width.toFloat()
            val fh = frame.height.toFloat()
            hostScope.launch {
                val hit = hitTestHighlightInJs(controller, tapX, tapY, fw, fh, tinyOnly = false)
                val hl = hit?.id?.let { id -> highlights.firstOrNull { it.id == id } }
                if (hl != null) {
                    onClearLastSelectionKey()
                    controller.selectionActive = false
                    if (hl.noteText.isNullOrBlank() && hl.imagePath.isNullOrBlank()) {
                        onSetTappedHighlightHandles(
                            if (hit.startTip != null && hit.endTip != null) hit.startTip to hit.endTip else null
                        )
                    } else {
                        onSetTappedHighlightHandles(null)
                    }
                    onHighlightTap(hl, frameToRootAnchor(hit.topAnchor), frameToRootY(hit.bottomY))
                } else if (toolbarWasOpen) {
                    onDismissActiveSelectionAndToolbar()
                } else {
                    onSetTappedHighlightHandles(null)
                    onToggleOverlay()
                }
            }
            return true
        }
        if (toolbarWasOpen) {
            onDismissActiveSelectionAndToolbar()
        } else {
            onToggleOverlay()
        }
        return true
    }
}

internal suspend fun applyReadiumLivePrefsUpdate(
    nav: EpubNavigatorFragment,
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs,
    settings: ReaderThemeSettings,
    effectiveBg: Color,
    layoutMetricsChanged: Boolean,
    isPinchingFontSize: Boolean
) {
    val shouldAnchorReflow = refs.appliedScrollMode && layoutMetricsChanged
    if (shouldAnchorReflow && !isPinchingFontSize) {
        controller.captureVisibleReadingAnchorJs()
    }
    if (shouldAnchorReflow) {
        controller.lastProgrammaticScrollMs = System.currentTimeMillis()
    }
    nav.submitPreferences(
        buildEpubPreferences(
            settings.copy(readiumScrollMode = refs.appliedScrollMode),
            isDarkBackground(effectiveBg, settings),
            cinematic = effectiveBg.alpha == 0f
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

internal fun wireReadiumSelectionBridgeCallbacks(
    controller: ReadiumReaderController,
    refs: ReadiumHostRefs,
    hostScope: CoroutineScope,
    gestureFrame: ReadiumGestureFrameLayout?,
    bridgeOnChangingRef: AtomicReference<() -> Unit>,
    bridgeOnDragEdgeRef: AtomicReference<(Int, Float, Float, Float, String, String) -> Unit>,
    bridgeOnChangedRef: AtomicReference<(String) -> Unit>,
    bridgeOnScrollProgRef: AtomicReference<(Double, Boolean, Boolean) -> Unit>,
    bridgeOnScrollMetricsRef: AtomicReference<(Double, Double, Double) -> Unit>,
    isScrollMode: () -> Boolean,
    edgeScrollDirProvider: () -> Int,
    edgeScrollFromTouchProvider: () -> Boolean,
    onSetEdgeScrollDir: (Int) -> Unit,
    onSetEdgeScrollParams: (prox: Float, xf: Float, yf: Float, movedEnd: String) -> Unit,
    onSetLastEdgeDragEventMs: (Long) -> Unit,
    onStopEdgeAutoScroll: (emitSettled: Boolean) -> Unit,
    onSelectionChanging: () -> Unit,
    onJsSelectionBridgeSeen: () -> Unit,
    onDecodedSelection: suspend (String) -> Unit,
    onUpdateChapterProgression: (Double) -> Unit,
    onLiveChapterProgression: (Double) -> Unit,
    onScrollMetrics: (st: Double, sh: Double, ih: Double) -> Unit
) {
    EmptySelectionActionModeCallback.onSelectionHandleReleased = {
        if (edgeScrollDirProvider() != 0 || controller.isDraggingSelectionHandle) {
            AppLogger.d("ReadiumEdgeScroll", "stop reason=action_mode_destroyed")
            onStopEdgeAutoScroll(false)
        }
    }
    val handleChanging: () -> Unit = {
        controller.isDraggingSelectionHandle = true
        onSelectionChanging()
    }
    val handleDragEdge: (Int, Float, Float, Float, String, String) -> Unit = { dir, prox, xf, yf, movedEnd, diag ->
        onSetLastEdgeDragEventMs(System.currentTimeMillis())
        val curDir = edgeScrollDirProvider()
        if (dir != 0 && prox > 0f && isScrollMode()) {
            controller.selectionActive = true
            controller.isDraggingSelectionHandle = true
            if (!edgeScrollFromTouchProvider()) {
                onSetEdgeScrollDir(dir)
                onSetEdgeScrollParams(prox, xf, yf, movedEnd)
            }
            if (curDir != dir) {
                AppLogger.d(
                    "ReadiumEdgeScroll",
                    "bridge edge dir=$dir prox=${"%.2f".format(prox)} xf=${"%.2f".format(xf)} yf=${"%.2f".format(yf)} end=$movedEnd $diag"
                )
            }
        } else if (curDir != 0 && !edgeScrollFromTouchProvider()) {
            AppLogger.d("ReadiumEdgeScroll", "stop reason=dir_zero $diag")
            onSetEdgeScrollDir(0)
            onSetEdgeScrollParams(0f, xf, yf, movedEnd)
        }
    }
    val handleChanged: (String) -> Unit = { payload ->
        onJsSelectionBridgeSeen()
        if (edgeScrollDirProvider() == 0) {
            controller.isDraggingSelectionHandle = false
            hostScope.launch { onDecodedSelection(payload) }
        }
    }
    val handleScrollProg: (Double, Boolean, Boolean) -> Unit = { liveProg, atTop, atBottom ->
        refs.jsAtTop = atTop
        refs.jsAtBottom = atBottom
        if (controller.landingRequest == null) {
            refs.chapterProgression = liveProg
            controller.chapterProgression = liveProg
            onUpdateChapterProgression(liveProg)
            onLiveChapterProgression(liveProg)
        }
    }
    bridgeOnChangingRef.set(handleChanging)
    bridgeOnDragEdgeRef.set(handleDragEdge)
    bridgeOnChangedRef.set(handleChanged)
    bridgeOnScrollProgRef.set(handleScrollProg)
    bridgeOnScrollMetricsRef.set(onScrollMetrics)
    gestureFrame?.onJsSelectionChanging = handleChanging
    gestureFrame?.onJsSelectionDragEdge = handleDragEdge
    gestureFrame?.onJsSelectionChanged = handleChanged
    gestureFrame?.onJsScrollProgress = handleScrollProg
    gestureFrame?.onJsScrollMetrics = onScrollMetrics
}
