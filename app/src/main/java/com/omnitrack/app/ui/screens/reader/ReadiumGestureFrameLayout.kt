package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.graphics.Rect
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import com.omnitrack.app.data.reader.ReadiumParityLogic
import kotlin.math.roundToInt
import org.readium.r2.navigator.epub.EpubNavigatorFragment

internal class ReadiumGestureFrameLayout(context: Context) : FrameLayout(context) {

    var currentFontSizeSp: () -> Float = { 21f }
    var onPinchBegin: (() -> Unit)? = null
    var onPinchFontSize: ((Float) -> Unit)? = null
    var onPinchEnd: ((Float) -> Unit)? = null

    var pullEnabled: () -> Boolean = { false }
    var continuousScrollEnabled: () -> Boolean = { false }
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
    var onJsSelectionDragEdge: ((Int, Float, Float, Float, String, String) -> Unit)? = null
    var onJsScrollProgress: ((Double, Boolean, Boolean) -> Unit)? = null
    var isSelectionHandleDragging: () -> Boolean = { false }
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
        onScrollProg = { prog, atTop, atBottom -> onJsScrollProgress?.invoke(prog, atTop, atBottom) },
        onDragEdge = { dir, prox, xf, yf, movedEnd, diag ->
            onJsSelectionDragEdge?.invoke(dir, prox, xf, yf, movedEnd, diag)
        }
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
                onPinchBegin?.invoke()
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
    private var continuousEdgeAnchorY: Float = Float.NaN
    private var continuousEdgeDir: Int = 0 // -1 prev, +1 next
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
                continuousEdgeAnchorY = Float.NaN
                continuousEdgeDir = 0
                swipeLock = 0
                swipeThresholdHapticFired = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (swipeLock == 1) onHorizontalSwipeCancel?.invoke()
                pullTracking = false
                pullArmed = 0
                continuousEdgeAnchorY = Float.NaN
                continuousEdgeDir = 0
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
                    if (!pullScrollNotified && !isSelectionHandleDragging()) {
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
                val continuousMode = continuousScrollEnabled()
                if (continuousMode && pullEnabled() && swipeLock != 1 &&
                    kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.15f
                ) {
                    val prog = chapterProgressionSnapshot()
                    val atTopNow = jsAtTopSnapshot() ||
                        (wv != null && !wv.canScrollVertically(-1) && prog <= 0.03)
                    val atBottomNow = jsAtBottomSnapshot() ||
                        (wv != null && !wv.canScrollVertically(1) && prog >= 0.97)
                    val triggerPx = 28f * density
                    val now = System.currentTimeMillis()
                    val cooled = now - lastChapterGestureMs > 600L
                    when {
                        atTopNow && dy > 0f -> {
                            if (continuousEdgeDir != -1) {
                                continuousEdgeDir = -1
                                continuousEdgeAnchorY = event.y
                            } else if (cooled && (event.y - continuousEdgeAnchorY) >= triggerPx) {
                                lastChapterGestureMs = now
                                pullTracking = false
                                pullArmed = 0
                                continuousEdgeDir = 0
                                continuousEdgeAnchorY = Float.NaN
                                onPullPrevious?.invoke()
                            }
                        }
                        atBottomNow && dy < 0f -> {
                            if (continuousEdgeDir != 1) {
                                continuousEdgeDir = 1
                                continuousEdgeAnchorY = event.y
                            } else if (cooled && (continuousEdgeAnchorY - event.y) >= triggerPx) {
                                lastChapterGestureMs = now
                                pullTracking = false
                                pullArmed = 0
                                continuousEdgeDir = 0
                                continuousEdgeAnchorY = Float.NaN
                                onPullNext?.invoke()
                            }
                        }
                        else -> {
                            continuousEdgeDir = 0
                            continuousEdgeAnchorY = Float.NaN
                        }
                    }
                } else if (!continuousMode && pullEnabled() && swipeLock != 1 &&
                    !pullScrollMoved && (pullAtChapterStart || pullAtChapterEnd) &&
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
                continuousEdgeAnchorY = Float.NaN
                continuousEdgeDir = 0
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
                continuousEdgeAnchorY = Float.NaN
                continuousEdgeDir = 0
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
    /** Native Android WebView scroll fallback when JS window.scrollBy is throttled during handle drag. */
    internal fun scrollActiveWebViewByPx(dyPx: Int): Boolean {
        if (dyPx == 0) return false
        val wv = findCenteredShownWebView() ?: return false
        val dir = if (dyPx > 0) 1 else -1
        if (!wv.canScrollVertically(dir)) return false
        val before = wv.scrollY
        wv.scrollBy(0, dyPx)
        return wv.scrollY != before
    }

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
