package com.omnitrack.app.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.height
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ReaderMenuAction
import com.omnitrack.app.data.reader.ReaderMenuLayoutConfig
import com.omnitrack.app.ui.UiTestHarness.PHONE_COMPACT
import com.omnitrack.app.ui.UiTestHarness.PHONE_TALL
import com.omnitrack.app.ui.UiTestHarness.assertSpansWidth
import com.omnitrack.app.ui.UiTestHarness.assertWithinViewport
import com.omnitrack.app.ui.UiTestHarness.captureOmniScreen
import com.omnitrack.app.ui.UiTestHarness.pressSystemBack
import com.omnitrack.app.ui.UiTestHarness.rootBounds
import com.omnitrack.app.ui.screens.audiobook.ReaderListenChooserSheet
import com.omnitrack.app.ui.screens.reader.ReaderMenuEditorSheet
import com.omnitrack.app.ui.screens.reader.ReaderPositionHistoryPopup
import com.omnitrack.app.ui.screens.reader.ReaderTopBarOverlay
import com.omnitrack.app.ui.screens.reader.ReaderTypographySheet
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OmniTrackTheme
import org.junit.Assert.assertEquals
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
class Wave1ReaderUiVisualTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun readerTopBarAndOverflowMenu_rendersUnclippedWithManyItems() {
        var menuOpen by mutableStateOf(true)
        val fullOverflow = ReaderMenuLayoutConfig.STANDARD.copy(
            overflowActions = ReaderMenuAction.entries.map { it.key }
        )

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    ReaderTopBarOverlay(
                        visible = true,
                        bookTitle = "The Way of Kings",
                        keepScreenAwake = true,
                        showOverflowMenu = menuOpen,
                        onToggleOverflowMenu = { menuOpen = it },
                        onBack = {},
                        onOpenBookInfo = {},
                        onToggleKeepScreenAwake = {},
                        onOpenReaderSettings = {},
                        menuLayout = fullOverflow,
                        showReadiumSwitch = true
                    )
                }
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("The Way of Kings"), "Reader top bar title")
        rule.assertWithinViewport(rule.onNodeWithContentDescription("Menu"), "Reader 3-dot button")
        rule.captureOmniScreen("wave1_reader_top_bar_overflow")
    }

    @Test
    fun readerTypographySheet_oledThemeVisibleAndBackDismissesWithoutExitingBook() {
        var dismissed = false
        var latestSettings by mutableStateOf(ReaderThemeSettings(useCinematicBackdrop = false))

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    ReaderTypographySheet(
                        coverModel = null,
                        settings = latestSettings,
                        embeddedFontNames = listOf("Bookerly", "Literata"),
                        onUpdateSettings = { latestSettings = it },
                        onPickCustomFontFolder = {},
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Typography & Reading"), "Typography title")
        rule.captureOmniScreen("wave1_reader_typography_oled")

        rule.pressSystemBack()
        assertTrue("Android Back must dismiss ReaderTypographySheet", dismissed)
    }

    @Test
    fun readerJumpHistoryPopup_emptyStateAndFullWidthExitBookAndBackDismisses() {
        var dismissed = false
        var exited = false

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    ReaderPositionHistoryPopup(
                        history = emptyList(),
                        onSelectPosition = {},
                        onExitReader = { exited = true },
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Exit Book"), "Exit Book button")
        rule.assertSpansWidth(rule.onNodeWithText("Exit Book", useUnmergedTree = false), "Exit Book button", minFraction = 0.70f)
        rule.onNodeWithText("Close").assertDoesNotExist()
        rule.captureOmniScreen("wave1_reader_jump_history_empty")

        rule.pressSystemBack()
        assertTrue("Android Back must dismiss Jump History popup", dismissed)
        assertFalse("Back gesture should not trigger Exit Book", exited)
    }

    @Test
    fun listenChooser_compactWithOneBook_andBackDismisses() {
        var dismissed = false
        val singleAudio = listOf(sampleAudiobook(1))

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    ReaderListenChooserSheet(
                        currentReaderChapterIndex = 2,
                        ttsActive = false,
                        activeAudiobookUri = null,
                        isAudiobookPlaying = false,
                        linkedVolumes = singleAudio,
                        allScannedAudiobooks = singleAudio,
                        useCinematicBackdrop = false,
                        coverModel = null,
                        onDismiss = { dismissed = true },
                        onStartOrFocusTts = {},
                        onStopTts = {},
                        onPlayAudiobook = {},
                        onAddAudiobookFiles = {},
                        onLinkExistingAudiobook = {},
                        onUnlinkAudiobook = {}
                    )
                }
            }
        }

        rule.assertWithinViewport(rule.onNodeWithText("Listen & Read Aloud"), "Listen sheet title")
        rule.assertWithinViewport(rule.onNodeWithText("Book 1 Audio"), "Linked audiobook row")
        rule.captureOmniScreen("wave1_reader_listen_chooser_compact")

        rule.pressSystemBack()
        assertTrue("Android Back must dismiss Listen & Read Aloud sheet", dismissed)
    }

    @Test
    fun listenChooser_expandsFullHeightWithManyAudiobooks() {
        val tenVolumes = (1..10).map { sampleAudiobook(it) }

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    ReaderListenChooserSheet(
                        currentReaderChapterIndex = 0,
                        ttsActive = false,
                        activeAudiobookUri = tenVolumes.first().uri,
                        isAudiobookPlaying = true,
                        linkedVolumes = tenVolumes,
                        allScannedAudiobooks = tenVolumes,
                        useCinematicBackdrop = false,
                        coverModel = null,
                        onDismiss = {},
                        onStartOrFocusTts = {},
                        onStopTts = {},
                        onPlayAudiobook = {},
                        onAddAudiobookFiles = {},
                        onLinkExistingAudiobook = {},
                        onUnlinkAudiobook = {}
                    )
                }
            }
        }

        val titleBounds = rule.assertWithinViewport(rule.onNodeWithText("Listen & Read Aloud"), "Fullscreen Listen title")
        val root = rule.rootBounds()
        assertTrue(
            "When 6+ audiobooks exist, Listen sheet should expand to top of screen (title top=${titleBounds.top}, viewport=${root.height})",
            titleBounds.top.value < root.height.value * 0.25f
        )
        rule.captureOmniScreen("wave1_reader_listen_chooser_fullscreen")
    }

    @Test
    @Config(qualifiers = PHONE_COMPACT)
    fun readerMenuEditor_fullscreenUnclippedOnCompactPhoneAndBackDismisses() {
        var dismissed = false
        var saved: ReaderMenuLayoutConfig? = null

        rule.setContent {
            OmniTrackTheme {
                ReaderMenuEditorSheet(
                    currentConfig = ReaderMenuLayoutConfig.STANDARD,
                    coverModel = null,
                    useCinematicBackdrop = false,
                    onSave = { saved = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        rule.assertWithinViewport(rule.onAllNodesWithText("Edit Reader Menu")[0], "Menu editor title")
        rule.assertWithinViewport(rule.onNodeWithText("Save Layout"), "Menu editor Save button")
        rule.captureOmniScreen("wave1_reader_menu_editor_compact")

        rule.onNodeWithText("Save Layout").performClick()
        assertEquals(ReaderMenuLayoutConfig.STANDARD.normalized(), saved)

        rule.pressSystemBack()
        assertTrue("Android Back must dismiss ReaderMenuEditorSheet", dismissed)
    }

    private fun sampleAudiobook(index: Int) = LocalAudiobookEntity(
        uri = "content://sample/audiobook_$index.m4b",
        fileName = "Book_$index.m4b",
        displayTitle = "Book $index Audio",
        author = "Sample Author",
        durationMs = 3_600_000L * index,
        positionMs = 600_000L,
        sortOrder = index
    )
}
