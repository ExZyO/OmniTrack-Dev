package com.omnitrack.app.ui.components

import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Ensures edge-to-edge ModalBottomSheets and fullscreen sheets never place their top drag handle
 * (`---`) or header text underneath a phone's front camera punch-hole or status bar — in both
 * portrait (top cutout) and landscape (left/right cutout) orientations.
 */
fun Modifier.safeSheetInsets(): Modifier = this
    .statusBarsPadding()
    .displayCutoutPadding()

/**
 * Live Home/Discover shelf poster width chosen in Home Customizer so every shelf row
 * (Streaming Services, Top 10 Today, Taste-Matched, Curated Lists, Discover shelves, Addons)
 * renders at the exact custom poster size set by the user.
 */
val LocalHomeShelfPosterWidthDp = compositionLocalOf { 114.dp }
