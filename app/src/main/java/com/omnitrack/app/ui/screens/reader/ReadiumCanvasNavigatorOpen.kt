package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.CustomFontFolderLoader
import com.omnitrack.app.data.reader.ReaderTypographyPolicy
import com.omnitrack.app.data.reader.ReadiumEpubEngine
import com.omnitrack.app.data.reader.ReadiumSafeCloser
import com.omnitrack.app.data.reader.ReadiumTransformConfig
import com.omnitrack.app.util.AppLogger
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator

@OptIn(ExperimentalReadiumApi::class)
internal suspend fun openAndAttachReadiumNavigator(
    act: FragmentActivity?,
    appContext: Context,
    epubUri: String,
    containerId: Int,
    refs: ReadiumHostRefs,
    controller: ReadiumReaderController,
    hostScope: CoroutineScope,
    hostSelectionBridge: OmniTrackSelectionBridge,
    navigatorListener: EpubNavigatorFragment.Listener,
    tapListener: InputListener,
    gestureFrameProvider: () -> ReadiumGestureFrameLayout?,
    normalizedChapterHrefsProvider: () -> List<String>,
    settingsProvider: () -> ReaderThemeSettings,
    effectiveBgProvider: () -> androidx.compose.ui.graphics.Color,
    rulesProvider: () -> List<CompiledReplaceRule>,
    initialLocatorJsonProvider: () -> String?,
    initialChapterIndexProvider: () -> Int,
    highlightsProvider: () -> List<ReaderHighlightEntity>,
    hasActiveHighlightToolbarProvider: () -> Boolean,
    hasTappedHighlightHandlesProvider: () -> Boolean,
    onSetTappedHighlightHandles: (Pair<androidx.compose.ui.geometry.Offset, androidx.compose.ui.geometry.Offset>?) -> Unit,
    onHighlightTap: (ReaderHighlightEntity, androidx.compose.ui.geometry.Offset?, Float?) -> Unit,
    onToggleOverlay: () -> Unit,
    onDismissActiveSelectionAndToolbar: () -> Unit,
    onClearLastSelectionKey: () -> Unit,
    frameToRootAnchor: (androidx.compose.ui.geometry.Offset?) -> androidx.compose.ui.geometry.Offset?,
    frameToRootY: (Float?) -> Float?,
    onResetProgressForNewBook: (Int) -> Unit,
    onCaptureCover: () -> Unit,
    onSetNavigatorState: (EpubNavigatorFragment?) -> Unit,
    onSetError: (String?) -> Unit,
    onSetLoading: (Boolean) -> Unit
) {
    if (act == null) {
        onErrorAndStop(onSetError, onSetLoading, "Readium beta needs a FragmentActivity host.")
        return
    }
    val sameBook = refs.currentEpubUri == epubUri
    val liveLocatorJson = if (sameBook) controller.currentLocatorJson() else null
    val preserveLocatorJson = liveLocatorJson ?: initialLocatorJsonProvider()
    if (!sameBook) {
        controller.reset()
        onResetProgressForNewBook(initialChapterIndexProvider())
    }
    refs.currentEpubUri = epubUri

    if (refs.publication != null) {
        delay(300L)
    }

    if (sameBook && refs.navigator != null && settingsProvider().readiumScrollMode) {
        onCaptureCover()
    }
    teardownReadiumHost(refs, controller)
    onSetNavigatorState(null)
    onSetError(null)
    onSetLoading(true)

    val currentSettings = settingsProvider()
    val effectiveBg = effectiveBgProvider()
    val customFontCss = CustomFontFolderLoader.buildReadiumFontFaceCss(
        context = appContext,
        folderUriStr = currentSettings.customFontFolderUri,
        selectedFontName = currentSettings.overrideFontName,
        hiddenFamilies = currentSettings.hiddenCustomFontFamilies
    )
    val transformConfig = ReadiumTransformConfig(
        replaceRules = rulesProvider(),
        lineHeight = currentSettings.lineHeightMultiplier.toDouble(),
        usePublisherLineHeight = currentSettings.usePublisherLineHeight,
        textAlignMode = ReaderTypographyPolicy.alignmentMode(currentSettings),
        hyphenationMode = ReaderTypographyPolicy.hyphenationMode(currentSettings),
        paragraphIndentMode = ReaderTypographyPolicy.indentMode(currentSettings),
        darkTheme = isDarkBackground(effectiveBg, currentSettings),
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
        transparentBackground = effectiveBg.alpha == 0f,
        selectionColorArgb = currentSettings.customHighlightColorArgb
    )
    val publication = withContext(Dispatchers.IO) {
        val file = ReadiumEpubEngine.localCachedEpubFile(appContext, epubUri)
            ?: return@withContext null
        ReadiumEpubEngine.openPublication(appContext, file, transformConfig)
    }
    if (!coroutineContext.isActive) {
        publication?.let { ReadiumSafeCloser.closeDeferred(it, delayMs = 500L) }
        return
    }
    if (publication == null) {
        val detail = ReadiumEpubEngine.lastOpenError?.takeIf { it.isNotBlank() }
            ?.let { " ($it)" }.orEmpty()
        onErrorAndStop(
            onSetError,
            onSetLoading,
            "Could not open this EPUB with Readium$detail. Tap below to switch to the Native reader."
        )
        return
    }
    refs.publication = publication

    runCatching {
        val fm = act.supportFragmentManager
        listOf(READIUM_CANVAS_TAG, READIUM_SPIKE_TAG).forEach { tag ->
            fm.findFragmentByTag(tag)?.let { existing ->
                fm.beginTransaction().remove(existing).commitNowAllowingStateLoss()
            }
        }
        val parsedLocator = preserveLocatorJson
            ?.let { json -> runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull() }
        val matchedParsedRoIdx = parsedLocator?.let { locator ->
            val roIdx = matchReadingOrderIndex(publication, locator.href.toString())
            val matchesChapter = liveLocatorJson != null ||
                mapReadingOrderIndexToSessionIndex(
                    normalizedChapterHrefsProvider(),
                    publication,
                    roIdx
                ) == initialChapterIndexProvider()
            roIdx.takeIf { matchesChapter && it >= 0 }
        }
        val initialLocator = if (parsedLocator != null && matchedParsedRoIdx != null) {
            val roLink = publication.readingOrder.getOrNull(matchedParsedRoIdx)
            val anchored = roLink?.let { publication.locatorFromLink(it) }
            if (anchored != null && anchored.href != parsedLocator.href) {
                anchored.copy(locations = parsedLocator.locations, text = parsedLocator.text)
            } else {
                parsedLocator
            }
        } else {
            publication.readingOrder
                .getOrNull(
                    mapSessionIndexToReadingOrderIndexNearest(
                        normalizedChapterHrefsProvider(),
                        publication,
                        initialChapterIndexProvider(),
                        direction = 1
                    )
                )
                ?.let { link -> publication.locatorFromLink(link) }
        }

        val liveSettings = settingsProvider()
        val liveBg = effectiveBgProvider()
        refs.appliedScrollMode = liveSettings.readiumScrollMode
        fm.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
            initialLocator = initialLocator,
            initialPreferences = buildEpubPreferences(
                liveSettings,
                isDarkBackground(liveBg, liveSettings),
                cinematic = liveBg.alpha == 0f
            ),
            listener = navigatorListener,
            configuration = EpubNavigatorFragment.Configuration().apply {
                selectionActionModeCallback = EmptySelectionActionModeCallback
                decorationTemplates = buildOmniTrackDecorationTemplates(
                    isDarkCanvas = isDarkBackground(liveBg, liveSettings)
                )
                AppLogger.d("ReadiumEdgeScroll", "registerJavascriptInterface OmniTrackSelectionBridge")
                registerJavascriptInterface("OmniTrackSelectionBridge") { _ -> hostSelectionBridge }
                shouldApplyInsetsPadding = false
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
            override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
                gestureFrameProvider()?.syncViewTree(v, styleRoot = true)
                v.post { gestureFrameProvider()?.syncViewTree(v, styleRoot = true) }
            }

            override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
                f.view?.let { gestureFrameProvider()?.syncViewTree(it, styleRoot = true) }
            }
        }
        runCatching {
            fragment.childFragmentManager.registerFragmentLifecycleCallbacks(childCallbacks, true)
            refs.childFragmentLifecycleCallbacks = childCallbacks
        }
        if (!liveSettings.readiumScrollMode) {
            fragment.addInputListener(DirectionalNavigationAdapter(fragment, animatedTransition = true))
        }
        fragment.addInputListener(tapListener)
        runCatching {
            fragment.addDecorationListener(
                "omnitrack-highlights",
                object : DecorableNavigator.Listener {
                    override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                        val fallbackId = event.decoration.id
                            .removePrefix("hl-note-")
                            .removePrefix("hl-")
                            .substringBefore("-")
                            .toLongOrNull()
                        val frame = gestureFrameProvider()
                        val pt = event.point
                        if (frame != null && pt != null && frame.width > 0 && frame.height > 0) {
                            val fw = frame.width.toFloat()
                            val fh = frame.height.toFloat()
                            hostScope.launch {
                                val hit = hitTestHighlightInJs(controller, pt.x, pt.y, fw, fh, tinyOnly = false)
                                if (hit == null) {
                                    if (controller.selectionActive || hasActiveHighlightToolbarProvider() || hasTappedHighlightHandlesProvider()) {
                                        onDismissActiveSelectionAndToolbar()
                                    } else {
                                        onToggleOverlay()
                                    }
                                    return@launch
                                }
                                val winnerId = hit.id
                                val hl = highlightsProvider().firstOrNull { it.id == winnerId } ?: return@launch
                                val fallbackBounds = if (hit.topAnchor == null) {
                                    resolveHighlightAnchorInJs(controller, winnerId, fw, fh)
                                } else null
                                val anchorTop = frameToRootAnchor(hit.topAnchor ?: fallbackBounds?.first)
                                val anchorBot = frameToRootY(hit.bottomY ?: fallbackBounds?.second)
                                onClearLastSelectionKey()
                                controller.selectionActive = false
                                onSetTappedHighlightHandles(
                                    if (hl.noteText.isNullOrBlank() && hl.imagePath.isNullOrBlank() && hit.startTip != null && hit.endTip != null) {
                                        hit.startTip to hit.endTip
                                    } else null
                                )
                                onHighlightTap(hl, anchorTop, anchorBot)
                            }
                            return true
                        }
                        val hl = fallbackId?.let { id -> highlightsProvider().firstOrNull { it.id == id } } ?: return false
                        onHighlightTap(hl, null, null)
                        return true
                    }
                }
            )
        }
        refs.navigator = fragment
        gestureFrameProvider()?.syncChildViews()
        controller.attach(fragment, publication)
        onSetNavigatorState(fragment)
    }.onFailure {
        teardownReadiumHost(refs, controller)
        onSetNavigatorState(null)
        onSetError("Readium navigator failed to start: " + (it.message ?: it.javaClass.simpleName))
    }
    onSetLoading(false)
}

private fun onErrorAndStop(
    onSetError: (String?) -> Unit,
    onSetLoading: (Boolean) -> Unit,
    message: String
) {
    onSetError(message)
    onSetLoading(false)
}
