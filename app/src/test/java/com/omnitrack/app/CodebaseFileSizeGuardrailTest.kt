package com.omnitrack.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Enforces the 800-line hard cap on all new and <=800-line Kotlin source files,
 * and enforces a strict no-grow ratchet on the remaining legacy oversized files
 * until each is split below 800 lines.
 */
class CodebaseFileSizeGuardrailTest {

    private companion object {
        const val HARD_LINE_CAP = 800

        // Shrinking ratchet of legacy files still above 800 lines.
        // Never raise a number here; split files below 800 and remove them from this map.
        val LEGACY_OVERSIZED_BASELINES: Map<String, Int> = mapOf(
            "com/omnitrack/app/data/chimanew/ChimanewBridgeManager.kt" to 1200,
            "com/omnitrack/app/data/enrichment/BookEnrichmentSource.kt" to 1323,
            "com/omnitrack/app/data/enrichment/ComicEnrichmentSource.kt" to 851,
            "com/omnitrack/app/data/enrichment/GameEnrichmentSource.kt" to 827,
            "com/omnitrack/app/data/enrichment/HardcoverApiClient.kt" to 987,
            "com/omnitrack/app/data/enrichment/IgdbApiClient.kt" to 852,
            "com/omnitrack/app/data/enrichment/ReleaseCalendarRepository.kt" to 1103,
            "com/omnitrack/app/data/enrichment/VisualNovelEnrichmentSource.kt" to 1062,
            "com/omnitrack/app/data/reader/EpubBookSession.kt" to 2005,
            "com/omnitrack/app/data/reader/EpubCssCascadeEngine.kt" to 1148,
            "com/omnitrack/app/data/reader/EpubHtmlBlockParser.kt" to 1645,
            "com/omnitrack/app/data/reader/NativeEpubParser.kt" to 2314,
            "com/omnitrack/app/data/reader/ReaderAnnotationLocator.kt" to 941,
            "com/omnitrack/app/data/reader/ReaderBackupImporter.kt" to 1498,
            "com/omnitrack/app/data/reader/ReaderSearchEngine.kt" to 889,
            "com/omnitrack/app/data/reader/ReadiumXhtmlTransformer.kt" to 814,
            "com/omnitrack/app/data/reader/tts/FishPregenCoordinator.kt" to 1601,
            "com/omnitrack/app/data/reader/tts/ModalTtsSessionDriver.kt" to 874,
            "com/omnitrack/app/data/reader/tts/ReaderTtsController.kt" to 1677,
            "com/omnitrack/app/data/sync/TrackerAccountVerifier.kt" to 1325,
            "com/omnitrack/app/ui/components/ApiKeyConfigSheet.kt" to 936,
            "com/omnitrack/app/ui/components/ArtworkPickerBottomSheet.kt" to 1606,
            "com/omnitrack/app/ui/components/BackupRestoreSheet.kt" to 805,
            "com/omnitrack/app/ui/components/DiagnosticsSheet.kt" to 804,
            "com/omnitrack/app/ui/components/FanficImportTabSections.kt" to 821,
            "com/omnitrack/app/ui/components/FanficWebViewSheet.kt" to 894,
            "com/omnitrack/app/ui/components/MediaCard.kt" to 1206,
            "com/omnitrack/app/ui/components/MultiSelectBatchBar.kt" to 946,
            "com/omnitrack/app/ui/components/SettingsVisualPreviews.kt" to 1095,
            "com/omnitrack/app/ui/components/TrackerAccountsSheet.kt" to 1058,
            "com/omnitrack/app/ui/navigation/OmniTrackNavigation.kt" to 893,
            "com/omnitrack/app/ui/screens/audiobook/AudiobookPlayerSheets.kt" to 992,
            "com/omnitrack/app/ui/screens/detail/DetailScreen.kt" to 1922,
            "com/omnitrack/app/ui/screens/detail/components/AnimeCharacterSheet.kt" to 1280,
            "com/omnitrack/app/ui/screens/detail/components/CrossMediumEditionsSection.kt" to 1073,
            "com/omnitrack/app/ui/screens/detail/components/DetailLocalEpubSection.kt" to 1031,
            "com/omnitrack/app/ui/screens/detail/components/DetailSeriesContent.kt" to 957,
            "com/omnitrack/app/ui/screens/detail/components/MultiTrackerSheet.kt" to 1300,
            "com/omnitrack/app/ui/screens/detail/components/SeasonMergeCustomizeSheet.kt" to 1054,
            "com/omnitrack/app/ui/screens/detail/components/VnRoutePhotoPickerSheet.kt" to 836,
            "com/omnitrack/app/ui/screens/detail/components/VolumeChapterDetailSheet.kt" to 1022,
            "com/omnitrack/app/ui/screens/home/HomeScreen.kt" to 1137,
            "com/omnitrack/app/ui/screens/home/views/DiscoverCustomizerSheet.kt" to 853,
            "com/omnitrack/app/ui/screens/home/views/DiscoverView.kt" to 844,
            "com/omnitrack/app/ui/screens/home/views/HistoryView.kt" to 1064,
            "com/omnitrack/app/ui/screens/home/views/HomeCustomizerSheet.kt" to 1381,
            "com/omnitrack/app/ui/screens/home/views/HomeDashboardView.kt" to 822,
            "com/omnitrack/app/ui/screens/home/views/ReleaseCalendarSheet.kt" to 832,
            "com/omnitrack/app/ui/screens/reader/FishPregenEnqueueSheet.kt" to 992,
            "com/omnitrack/app/ui/screens/reader/OmniReaderLoadedContent.kt" to 1218,
            "com/omnitrack/app/ui/screens/reader/OmniReaderScreen.kt" to 969,
            "com/omnitrack/app/ui/screens/reader/ReaderCanvasBlockItems.kt" to 1256,
            "com/omnitrack/app/ui/screens/reader/ReaderCanvasDrawHelpers.kt" to 1148,
            "com/omnitrack/app/ui/screens/reader/ReaderCanvasHost.kt" to 1225,
            "com/omnitrack/app/ui/screens/reader/ReaderNavigationScreen.kt" to 1631,
            "com/omnitrack/app/ui/screens/reader/ReaderSearchScreen.kt" to 931,
            "com/omnitrack/app/ui/screens/reader/ReaderSelectionHighlightMenu.kt" to 1196,
            "com/omnitrack/app/ui/screens/reader/ReaderSelectionLayoutRegistry.kt" to 1023,
            "com/omnitrack/app/ui/screens/reader/ReaderSideEffectsHost.kt" to 830,
            "com/omnitrack/app/ui/screens/reader/ReaderTtsFishApiPanel.kt" to 1294,
            "com/omnitrack/app/ui/screens/reader/ReaderTtsModalPanel.kt" to 932,
            "com/omnitrack/app/ui/screens/reader/ReadiumCanvasEffects.kt" to 861,
            "com/omnitrack/app/ui/screens/reader/ReadiumCanvasHost.kt" to 2375,
            "com/omnitrack/app/ui/screens/settings/ArtworkPriorityScreen.kt" to 909,
            "com/omnitrack/app/ui/screens/settings/LocalBooksSettingsSections.kt" to 842,
        )
    }

    private fun resolveMainKotlinRoot(): File {
        val candidates = listOf(File("src/main/java"), File("app/src/main/java"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/java from ${File(".").absolutePath}")
    }

    @Test
    fun allSourceFiles_respect800LineCapAndLegacyNoGrowRatchet() {
        val root = resolveMainKotlinRoot()
        val violations = mutableListOf<String>()

        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .forEach { file ->
                val rel = file.relativeTo(root).invariantSeparatorsPath
                val lineCount = file.readLines(Charsets.UTF_8).size
                val allowedCap = LEGACY_OVERSIZED_BASELINES[rel] ?: HARD_LINE_CAP
                if (lineCount > allowedCap) {
                    val reason = if (rel in LEGACY_OVERSIZED_BASELINES) {
                        "grew past legacy ceiling $allowedCap"
                    } else {
                        "exceeded $HARD_LINE_CAP-line hard cap"
                    }
                    violations.add("$rel: $lineCount lines ($reason)")
                }
            }

        assertTrue(
            "File-size guardrail violations:\n" + violations.joinToString("\n"),
            violations.isEmpty()
        )
    }
}
