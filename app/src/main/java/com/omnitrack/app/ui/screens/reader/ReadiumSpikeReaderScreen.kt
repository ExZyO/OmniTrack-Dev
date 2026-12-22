package com.omnitrack.app.ui.screens.reader

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import com.omnitrack.app.data.reader.ReadiumEpubEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication

private const val READIUM_SPIKE_TAG = "omnitrack_readium_spike_navigator"

private data class TocEntry(val link: Link, val depth: Int)

private fun flattenToc(links: List<Link>, depth: Int = 0): List<TocEntry> =
    links.flatMap { link ->
        listOf(TocEntry(link, depth)) +
            if (depth < 5) flattenToc(link.children, depth + 1) else emptyList()
    }

/**
 * Phase 0 spike: Readium EpubNavigatorFragment (WebView + ReadiumCSS) behind the
 * "Reader Engine: Readium (Beta)" toggle. Formatting test only — no replace
 * rules, highlights, bookmarks, TTS, search, or position saving yet.
 * Native OmniReaderScreen remains the default and is untouched.
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
fun ReadiumSpikeReaderScreen(
    epubUri: String,
    mediaId: Long,
    onBack: () -> Unit,
    onFallbackToNative: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    var publication by remember { mutableStateOf<Publication?>(null) }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var barsVisible by remember { mutableStateOf(true) }
    var showToc by remember { mutableStateOf(false) }
    var progression by remember { mutableDoubleStateOf(0.0) }
    var locatorReady by remember { mutableStateOf(false) }
    var pendingTocLink by remember { mutableStateOf<Link?>(null) }

    // Quick-toggle panel state (spike only, not persisted).
    var scroll by remember { mutableStateOf(false) }
    var publisherStyles by remember { mutableStateOf(true) }
    var fontSize by remember { mutableDoubleStateOf(1.0) }
    var pageMargins by remember { mutableDoubleStateOf(1.0) }
    var theme by remember { mutableStateOf(Theme.DARK) }

    val containerId = remember { View.generateViewId() }
    val themeBgArgb = when (theme) {
        Theme.LIGHT -> android.graphics.Color.WHITE
        Theme.SEPIA -> android.graphics.Color.rgb(250, 244, 232)
        else -> android.graphics.Color.BLACK // OLED
    }

    fun currentPreferences() = EpubPreferences(
        theme = theme,
        // Theme.DARK alone renders dark gray; force true OLED black + light text.
        backgroundColor = if (theme == Theme.DARK) {
            ReadiumColor(android.graphics.Color.BLACK)
        } else null,
        textColor = if (theme == Theme.DARK) {
            ReadiumColor(0xFFE6E6E6.toInt())
        } else null,
        publisherStyles = publisherStyles,
        scroll = scroll,
        fontSize = fontSize,
        pageMargins = pageMargins
    )

    // Open local cached EPUB + Publication off the main thread. Never crash:
    // any failure lands in the error state with a way back to Native.
    LaunchedEffect(epubUri) {
        // Reset per-book state if epubUri changes in-place.
        publication = null
        navigator = null
        error = null
        progression = 0.0
        locatorReady = false
        pendingTocLink = null
        if (activity == null) {
            error = "Readium beta needs a FragmentActivity host."
            return@LaunchedEffect
        }
        val pub = withContext(Dispatchers.IO) {
            val file = ReadiumEpubEngine.localCachedEpubFile(context, epubUri)
                ?: return@withContext null
            ReadiumEpubEngine.openPublication(context, file)
        }
        if (pub == null) {
            error = "Could not open this EPUB with Readium. " +
                "Turn off Reader Engine: Readium (Beta) in Reader Settings to use the Native reader."
        } else {
            publication = pub
        }
    }

    // Host the navigator fragment once the Publication is open.
    LaunchedEffect(publication) {
        val pub = publication ?: return@LaunchedEffect
        val act = activity ?: return@LaunchedEffect
        runCatching {
            val fm = act.supportFragmentManager
            // Remove any restored/dummy fragment from process death first.
            fm.findFragmentByTag(READIUM_SPIKE_TAG)?.let { existing ->
                fm.beginTransaction().remove(existing).commitNowAllowingStateLoss()
            }
            fm.fragmentFactory = EpubNavigatorFactory(pub).createFragmentFactory(
                initialLocator = null,
                initialPreferences = currentPreferences()
            )
            val fragment = fm.fragmentFactory.instantiate(
                act.classLoader,
                EpubNavigatorFragment::class.java.name
            ) as EpubNavigatorFragment
            fm.beginTransaction()
                .add(containerId, fragment, READIUM_SPIKE_TAG)
                .commitNowAllowingStateLoss()
            // Edge taps / arrow keys via Readium adapter first: handles RTL
            // and vertical progression, and (handleTapsWhileScrolling=false
            // by default) lets scroll-mode taps fall through to the toggle
            // listener below instead of jumping chapters.
            fragment.addInputListener(
                DirectionalNavigationAdapter(fragment, animatedTransition = true)
            )
            fragment.addInputListener(object : InputListener {
                override fun onTap(event: TapEvent): Boolean {
                    barsVisible = !barsVisible
                    return true
                }
            })
            navigator = fragment
        }.onFailure {
            error = "Readium navigator failed to start: ${it.message ?: it.javaClass.simpleName}"
        }
    }

    // Track progression; first emission marks go() as safe (upstream bug #843:
    // calling go() before initial load freezes location tracking).
    LaunchedEffect(navigator) {
        val nav = navigator ?: return@LaunchedEffect
        nav.currentLocator.collect { locator ->
            progression = locator.locations.totalProgression ?: 0.0
            locatorReady = true
        }
    }

    LaunchedEffect(pendingTocLink, locatorReady, navigator) {
        val link = pendingTocLink ?: return@LaunchedEffect
        val nav = navigator ?: return@LaunchedEffect
        if (locatorReady) {
            nav.go(link, animated = false)
            pendingTocLink = null
        }
    }

    // Skip first fire per navigator: initialPreferences already applied via
    // createFragmentFactory, resubmitting would double-reflow on open.
    var appliedInitialPrefs by remember(navigator) { mutableStateOf(false) }
    LaunchedEffect(scroll, publisherStyles, fontSize, pageMargins, theme, navigator) {
        val nav = navigator ?: return@LaunchedEffect
        if (!appliedInitialPrefs) {
            appliedInitialPrefs = true
            return@LaunchedEffect
        }
        nav.submitPreferences(currentPreferences())
    }

    // Teardown order matters (upstream bug #835): detach/remove the navigator
    // fragment BEFORE closing the Publication, or in-flight WebView resource
    // requests can throw "zip file closed". Keyed on Unit + updated state so
    // intermediate state changes never trigger an early close.
    val latestPublication by rememberUpdatedState(publication)
    val latestActivity by rememberUpdatedState(activity)
    DisposableEffect(epubUri) {
        onDispose {
            val pub = latestPublication
            val act = latestActivity
            if (act != null) {
                runCatching {
                    val fm = act.supportFragmentManager
                    fm.findFragmentByTag(READIUM_SPIKE_TAG)?.let { existing ->
                        fm.beginTransaction().remove(existing).commitNowAllowingStateLoss()
                    }
                    // Reset factory so it never retains the closed Publication.
                    fm.fragmentFactory = ReadiumEpubEngine.createDummyNavigatorFactory()
                }
            }
            runCatching { pub?.close() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(themeBgArgb))
    ) {
        // Always present so the fragment container exists before the
        // Publication finishes opening. Background set before first paint
        // to avoid OLED white flashes.
        AndroidView(
            factory = { ctx ->
                FragmentContainerView(ctx).apply {
                    id = containerId
                    setBackgroundColor(themeBgArgb)
                }
            },
            update = { view ->
                view.setBackgroundColor(themeBgArgb)
            },
            modifier = Modifier.fillMaxSize()
        )

        when {
            error != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Text(
                        text = "Readium (Beta) couldn't open this book",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.padding(top = 8.dp))
                    Text(text = error.orEmpty(), color = Color(0xFFB8BCC6), fontSize = 14.sp)
                    Spacer(Modifier.padding(top = 16.dp))
                    Row {
                        TextButton(onClick = onFallbackToNative) {
                            Text("Open in Native Reader")
                        }
                        TextButton(onClick = onBack) { Text("Back") }
                    }
                }
            }
            publication == null -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            }
        }

        if (barsVisible && error == null) {
            // Overlay chrome only — never resize the WebView container.
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("‹ Back", color = Color.White) }
                Text(
                    text = publication?.metadata?.title?.takeIf { it.isNotBlank() }
                        ?: "Readium (Beta)",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(progression * 100).toInt()}%",
                    color = Color(0xFFB8BCC6),
                    fontSize = 12.sp
                )
                TextButton(onClick = { showToc = true }) {
                    Text("Contents", color = Color.White)
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { scroll = !scroll }) {
                        Text(if (scroll) "Mode: Scroll" else "Mode: Paginated", color = Color.White)
                    }
                    TextButton(onClick = { publisherStyles = !publisherStyles }) {
                        Text(
                            if (publisherStyles) "Publisher Styles: On" else "Publisher Styles: Off",
                            color = Color.White
                        )
                    }
                    TextButton(onClick = {
                        theme = when (theme) {
                            Theme.DARK -> Theme.LIGHT
                            Theme.LIGHT -> Theme.SEPIA
                            else -> Theme.DARK
                        }
                    }) {
                        Text(
                            "Theme: " + when (theme) {
                                Theme.LIGHT -> "Light"
                                Theme.SEPIA -> "Sepia"
                                else -> "OLED Dark"
                            },
                            color = Color.White
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Font", color = Color(0xFFB8BCC6), fontSize = 12.sp)
                    TextButton(onClick = { fontSize = (fontSize - 0.1).coerceAtLeast(0.5) }) {
                        Text("A−", color = Color.White)
                    }
                    Text(
                        text = "${(fontSize * 100).toInt()}%",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    TextButton(onClick = { fontSize = (fontSize + 0.1).coerceAtMost(2.5) }) {
                        Text("A+", color = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    Text("Margins", color = Color(0xFFB8BCC6), fontSize = 12.sp)
                    TextButton(onClick = { pageMargins = (pageMargins - 0.2).coerceAtLeast(0.2) }) {
                        Text("−", color = Color.White)
                    }
                    Text(
                        text = String.format("%.1f", pageMargins),
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    TextButton(onClick = { pageMargins = (pageMargins + 0.2).coerceAtMost(3.0) }) {
                        Text("+", color = Color.White)
                    }
                }
            }
        }
    }

    if (showToc) {
        val toc = remember(publication) {
            publication?.let { flattenToc(it.tableOfContents) }.orEmpty()
        }
        AlertDialog(
            onDismissRequest = { showToc = false },
            title = { Text("Contents") },
            text = {
                if (toc.isEmpty()) {
                    Text("No table of contents in this book.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
                        items(toc) { entry ->
                            Text(
                                text = entry.link.title?.takeIf { it.isNotBlank() }
                                    ?: entry.link.href.toString(),
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // Queued until first locator (bug #843 guard).
                                        pendingTocLink = entry.link
                                        showToc = false
                                    }
                                    .padding(
                                        start = (12 + entry.depth * 16).dp,
                                        top = 10.dp,
                                        bottom = 10.dp,
                                        end = 12.dp
                                    )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showToc = false }) { Text("Close") }
            }
        )
    }
}
