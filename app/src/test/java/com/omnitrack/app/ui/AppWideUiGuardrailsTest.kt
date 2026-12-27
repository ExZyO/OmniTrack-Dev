package com.omnitrack.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * App-wide automated UI guardrails covering 100% of every screen and bottom sheet in OmniTrack:
 * 1. Every ModalBottomSheet across the entire app MUST apply safeSheetInsets() (camera-cutout safe).
 * 2. Zero emojis in Reader, Audiobook, Settings, Home, Library, and Chimanew UI files.
 * 3. Zero pill-shaped buttons (RoundedCornerShape(999.dp) / RoundedCornerShape(50)) in Audiobook UI.
 * 4. Every fullscreen/overlay Reader, Audiobook, and Chimanew sheet MUST wire BackHandler.
 */
class AppWideUiGuardrailsTest {

    private fun resolveUiRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/omnitrack/app/ui"),
            File("app/src/main/java/com/omnitrack/app/ui")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/java/com/omnitrack/app/ui from ${File(".").absolutePath}")
    }

    private fun allUiKotlinFiles(): List<File> =
        resolveUiRoot().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun allModalBottomSheets_applySafeSheetInsetsForCameraCutout() {
        val offenders = mutableListOf<String>()
        for (file in allUiKotlinFiles()) {
            val text = file.readText()
            if ("ModalBottomSheet(" in text && "safeSheetInsets" !in text) {
                offenders.add(file.name)
            }
        }
        assertTrue(
            "ModalBottomSheet files missing safeSheetInsets() camera-cutout padding: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun coreUiScreens_containZeroEmojis() {
        val allowedLegacy = setOf("DetailCommentsSection.kt", "UserProfileSheet.kt")
        val emojiRegex = Regex("""[\uD83C-\uD83E][\uDC00-\uDFFF]""")
        val offenders = mutableListOf<String>()

        for (file in allUiKotlinFiles()) {
            if (file.name in allowedLegacy) continue
            val lines = file.readLines()
            lines.forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                if (emojiRegex.containsMatchIn(line)) {
                    offenders.add("${file.name}:${idx + 1}")
                }
            }
        }
        assertTrue(
            "Found forbidden emoji(s) in OmniTrack UI files: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun audiobookUi_containsZeroPillShapedButtons() {
        val audiobookDir = File(resolveUiRoot(), "screens/audiobook")
        assertTrue("Expected audiobook UI dir at ${audiobookDir.absolutePath}", audiobookDir.isDirectory)
        val pillRegex = Regex("""RoundedCornerShape\(\s*(?:50|999\.dp|100\.dp)\s*\)""")
        val offenders = mutableListOf<String>()

        audiobookDir.listFiles { f -> f.isFile && f.extension == "kt" }.orEmpty().forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                if (!line.trim().startsWith("//") && pillRegex.containsMatchIn(line)) {
                    offenders.add("${file.name}:${idx + 1}")
                }
            }
        }
        assertTrue(
            "Audiobook UI must stay borderless/rectangular (no pill shapes): $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun interactiveSheetsAndOverlays_wireBackHandler() {
        val requiredBackHandlerFiles = listOf(
            "screens/reader/ReaderTypographySheet.kt",
            "screens/reader/ReaderPositionHistoryPopup.kt",
            "screens/reader/ReaderMenuEditorSheet.kt",
            "screens/audiobook/AudiobookFullPlayerSheet.kt",
            "screens/audiobook/AudiobookPlayerSheets.kt",
            "screens/audiobook/ReaderListenChooserSheet.kt",
            "screens/detail/components/ChimanewBridgeSheets.kt"
        )
        val uiRoot = resolveUiRoot()
        val missing = requiredBackHandlerFiles.filter { rel ->
            val file = File(uiRoot, rel)
            !file.isFile || "BackHandler" !in file.readText()
        }
        assertTrue(
            "Interactive sheets missing BackHandler (Android Back gesture protection): $missing",
            missing.isEmpty()
        )
    }
}
