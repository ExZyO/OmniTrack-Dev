package com.omnitrack.app.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.omnitrack.app.data.audiobook.AudiobookChapter
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSleepUiState
import com.omnitrack.app.data.chimanew.UntrackedChimanewEntry
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.ui.UiTestHarness.PHONE_TALL
import com.omnitrack.app.ui.UiTestHarness.assertNoVerticalOverlap
import com.omnitrack.app.ui.UiTestHarness.assertWithinViewport
import com.omnitrack.app.ui.UiTestHarness.captureOmniScreen
import com.omnitrack.app.ui.UiTestHarness.pressSystemBack
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.screens.audiobook.AudiobookAudioFxSheet
import com.omnitrack.app.ui.screens.audiobook.AudiobookCompactDock
import com.omnitrack.app.ui.screens.audiobook.AudiobookFullPlayerSheet
import com.omnitrack.app.ui.screens.audiobook.AudiobookMinimalStrip
import com.omnitrack.app.ui.screens.audiobook.AudiobookSleepTimerSheet
import com.omnitrack.app.ui.screens.detail.components.UntrackedChimanewSheet
import com.omnitrack.app.ui.screens.reader.ReaderBottomStatusFooter
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OmniTrackTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE_TALL)
class Wave1AudiobookAndAppUiVisualTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun samplePlayerState() = AudiobookPlayerUiState(
        audiobookUri = "content://sample/dune.m4b",
        title = "Dune",
        author = "Frank Herbert",
        isPlaying = true,
        positionMs = 420_000L,
        durationMs = 7_200_000L,
        chapters = listOf(
            AudiobookChapter(0, "Chapter 1: Arrakis", 0L, 1_200_000L),
            AudiobookChapter(1, "Chapter 2: Gom Jabbar", 1_200_000L, 2_400_000L)
        ),
        currentChapterIndex = 0,
        playbackSpeed = 1.25f
    )

    private fun sampleSettings(style: AudiobookPlayerStyle) = AudiobookSettings(
        playerStyle = style,
        useCinematicBackdrop = false
    )

    @Test
    fun compactDock_doesNotOverlapReaderFooter_andSleepIconOpensSleepTimer() {
        var sleepOpened = false
        var expanded = false

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    ReaderBottomStatusFooter(
                        chapterTitle = "Chapter 1: Arrakis",
                        chMinsLeft = 12,
                        bookMinsLeft = 480,
                        curChPage = 4,
                        chPages = 22,
                        currentPage = 4,
                        totalPages = 850,
                        backgroundColor = AmoledBlack,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .testTag("reader_footer")
                    )
                    AudiobookCompactDock(
                        state = samplePlayerState(),
                        settings = sampleSettings(AudiobookPlayerStyle.COMPACT_DOCK),
                        onTogglePlayPause = {},
                        onSkipBack = {},
                        onSkipForward = {},
                        onPrevChapter = {},
                        onNextChapter = {},
                        onCycleSpeed = {},
                        onOpenSleep = { sleepOpened = true },
                        onExpand = { expanded = true },
                        bottomFooterClearanceDp = 44.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .testTag("compact_dock")
                    )
                }
            }
        }

        val dockBounds = rule.assertWithinViewport(rule.onNodeWithTag("compact_dock"), "Compact dock")
        val footerBounds = rule.assertWithinViewport(rule.onNodeWithTag("reader_footer"), "Reader bottom footer")
        // Verify compact dock visual bar sits cleanly above the footer text
        val sleepBounds = rule.assertWithinViewport(rule.onNodeWithContentDescription("Sleep Timer"), "Compact dock Sleep icon")
        assertNoVerticalOverlap(sleepBounds, footerBounds, "Compact dock controls", "Reader bottom footer")
        rule.captureOmniScreen("wave1_audiobook_compact_dock_with_footer")

        rule.onNodeWithContentDescription("Sleep Timer").performClick()
        assertTrue("Tapping Night/Sleep icon on Compact Dock must open Sleep Timer", sleepOpened)
        assertFalse("Tapping Night/Sleep icon must NOT expand full player", expanded)
        assertTrue(dockBounds.height.value > 0f)
    }

    @Test
    fun minimalStrip_closeIsOnLeft_playPauseIsOnRight_andClearsFooter() {
        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    ReaderBottomStatusFooter(
                        chapterTitle = "Chapter 1: Arrakis",
                        chMinsLeft = 12,
                        bookMinsLeft = 480,
                        curChPage = 4,
                        chPages = 22,
                        currentPage = 4,
                        totalPages = 850,
                        backgroundColor = AmoledBlack,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .testTag("reader_footer")
                    )
                    AudiobookMinimalStrip(
                        state = samplePlayerState(),
                        settings = sampleSettings(AudiobookPlayerStyle.MINIMAL_STRIP),
                        onTogglePlayPause = {},
                        onSkipBack = {},
                        onSkipForward = {},
                        onPrevChapter = {},
                        onNextChapter = {},
                        onExpand = {},
                        onStopAndClose = {},
                        bottomFooterClearanceDp = 44.dp,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }

        val closeBounds = rule.assertWithinViewport(rule.onNodeWithContentDescription("Close audiobook player"), "Minimal Strip close")
        val pauseBounds = rule.assertWithinViewport(rule.onNodeWithContentDescription("Pause"), "Minimal Strip pause")
        val footerBounds = rule.assertWithinViewport(rule.onNodeWithTag("reader_footer"), "Reader bottom footer")

        assertTrue(
            "Close button (${closeBounds.left}) must sit left of Play/Pause (${pauseBounds.left})",
            closeBounds.left < pauseBounds.left
        )
        assertNoVerticalOverlap(pauseBounds, footerBounds, "Minimal Strip controls", "Reader bottom footer")
        rule.captureOmniScreen("wave1_audiobook_minimal_strip_with_footer")
    }

    @Test
    fun audiobookFullPlayerSheet_allControlsVisibleAndBackCollapses() {
        var collapsed = false

        rule.setContent {
            OmniTrackTheme {
                AudiobookFullPlayerSheet(
                    state = samplePlayerState(),
                    settings = sampleSettings(AudiobookPlayerStyle.FULL_SHEET),
                    bookmarks = emptyList(),
                    isInsideReader = false,
                    onCollapse = { collapsed = true },
                    onTogglePlayPause = {},
                    onSkipBack = {},
                    onSkipForward = {},
                    onPrevChapter = {},
                    onNextChapter = {},
                    onSeekChapterFraction = {},
                    onUndoJump = {},
                    onSetSpeed = {},
                    onSetSkipSilence = {},
                    onSetVoiceBoostDb = {},
                    onSetNightLeveling = {},
                    onSetUsePerBookProfile = {},
                    onSetChapterSyncOffset = {},
                    onSetSyncMode = {},
                    onUpdateSettings = {},
                    onStartSleepMinutes = {},
                    onStartSleepEndOfChapter = {},
                    onExtendSleep = {},
                    onCancelSleep = {},
                    onJumpToChapter = {},
                    onAddBookmark = {},
                    onJumpToBookmark = {},
                    onDeleteBookmark = {},
                    onStopAndClose = {},
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Dune"), "Full player book title")
        rule.assertWithinViewport(rule.onNodeWithText("Chapters"), "Full player Chapters action")
        rule.assertWithinViewport(rule.onNodeWithText("Sleep"), "Full player Sleep action")
        rule.captureOmniScreen("wave1_audiobook_full_player_oled")

        rule.pressSystemBack()
        assertTrue("Android Back must collapse AudiobookFullPlayerSheet", collapsed)
    }

    @Test
    fun audiobookAudioFxSheet_fullscreenVisibleAndBackDismisses() {
        var fxDismissed = false

        rule.setContent {
            OmniTrackTheme {
                AudiobookAudioFxSheet(
                    state = samplePlayerState(),
                    settings = sampleSettings(AudiobookPlayerStyle.FULL_SHEET),
                    onDismiss = { fxDismissed = true },
                    onSetSpeed = {},
                    onSetSkipSilence = {},
                    onSetVoiceBoostDb = {},
                    onSetNightLeveling = {},
                    onSetUsePerBookProfile = {},
                    onUpdateSettings = {}
                )
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Speed & Audio FX"), "Audio FX title")
        rule.captureOmniScreen("wave1_audiobook_audio_fx_oled")
        rule.pressSystemBack()
        assertTrue("Android Back must dismiss Audio FX sheet", fxDismissed)
    }

    @Test
    fun audiobookSleepTimerSheet_presetsVisibleAndBackDismisses() {
        var sleepDismissed = false

        rule.setContent {
            OmniTrackTheme {
                AudiobookSleepTimerSheet(
                    sleepState = AudiobookSleepUiState(isActive = true, remainingMs = 900_000L),
                    settings = sampleSettings(AudiobookPlayerStyle.FULL_SHEET),
                    onDismiss = { sleepDismissed = true },
                    onStartMinutes = {},
                    onStartEndOfChapter = {},
                    onExtend = {},
                    onCancel = {},
                    onUpdateSettings = {}
                )
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Sleep Timer"), "Sleep Timer title")
        rule.assertWithinViewport(rule.onNodeWithText("30m"), "Sleep Timer 30m preset")
        rule.captureOmniScreen("wave1_audiobook_sleep_timer_oled")
        rule.pressSystemBack()
        assertTrue("Android Back must dismiss Sleep Timer sheet", sleepDismissed)
    }

    @Test
    fun untrackedChimanewSheet_filtersLiveAndBackReturnsToBrowseAll() {
        var dismissed = false
        val entries = listOf(
            UntrackedChimanewEntry(1L, "Berserk", "MangaDex", 374.0, 380, null, listOf("Seinen")),
            UntrackedChimanewEntry(2L, "Vagabond", "MangaDex", 200.0, 327, null, listOf("Historical")),
            UntrackedChimanewEntry(3L, "Vinland Saga", "Comick", 150.0, 215, null, listOf("Action")),
            UntrackedChimanewEntry(4L, "Monster", "Comick", 40.0, 162, null, listOf("Thriller")),
            UntrackedChimanewEntry(5L, "Kingdom", "MangaSee", 500.0, 810, null, listOf("Historical")),
            UntrackedChimanewEntry(6L, "Pluto", "MangaDex", 25.0, 65, null, listOf("Sci-Fi"))
        )

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    UntrackedChimanewSheet(
                        entries = entries,
                        onLinkMatch = { _, _ -> },
                        onTrackOffline = {},
                        onSkip = {},
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Unlinked Chimanew Manga (6)"), "Chimanew header")
        rule.assertWithinViewport(rule.onNodeWithText("Berserk"), "Chimanew Berserk row")
        rule.captureOmniScreen("wave1_chimanew_untracked_browse_all")

        // Filter bar appears when >= 4 entries and narrows list live
        rule.onNodeWithText("Filter by title, source, or category...").performTextInput("Berserk")
        rule.onAllNodesWithText("Berserk").onLast().assertIsDisplayed()
        rule.onNodeWithText("Vagabond").assertDoesNotExist()

        // Tapping an entry switches to Link One; Back must return to Browse All (not dismiss whole sheet!)
        rule.onAllNodesWithText("Berserk").onLast().performClick()
        rule.onNodeWithText("Browse All").assertIsDisplayed()
        rule.pressSystemBack()
        rule.onNodeWithText("Link One").assertIsDisplayed()
        assertFalse("Back from Link One must return to Browse All instead of closing sheet", dismissed)
    }

    @Test
    fun libraryMediaCard_rendersCleanlyWithoutClipping() {
        var clicked = false
        val summary = MediaCardSummary(
            id = 42L,
            title = "Lord of the Mysteries",
            coverUrl = "",
            mediaType = MediaType.NOVEL,
            status = TrackingStatus.IN_PROGRESS,
            currentProgress = 571.0,
            totalProgress = 1432.0,
            userRating = 9.5f,
            isFavorite = true
        )

        rule.setContent {
            OmniTrackTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AmoledBlack)
                        .padding(24.dp),
                    contentAlignment = Alignment.TopStart
                ) {
                    MediaCard(
                        item = summary,
                        onCardClick = { clicked = true },
                        onQuickProgress = {},
                        modifier = Modifier
                            .size(width = 132.dp, height = 218.dp)
                            .testTag("media_card")
                    )
                }
            }
        }

        rule.assertWithinViewport(rule.onNodeWithTag("media_card"), "Library MediaCard")
        rule.assertWithinViewport(rule.onNodeWithText("Lord of the Mysteries"), "MediaCard title")
        rule.captureOmniScreen("wave1_library_media_card")

        rule.onNodeWithTag("media_card").performClick()
        assertTrue("Tapping MediaCard must invoke onCardClick", clicked)
    }
}
