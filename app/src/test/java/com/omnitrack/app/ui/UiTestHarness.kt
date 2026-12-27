package com.omnitrack.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue

internal typealias OmniComposeRule =
    AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/**
 * Shared live-UI geometry, clipping, overlap, Android Back-gesture, and Roborazzi visual
 * screenshot helpers used by OmniTrack's automated UI test suites.
 */
internal object UiTestHarness {

    // Tall flagship phone (Galaxy S24 Ultra proportions: 412x915 dp, xxhdpi)
    const val PHONE_TALL = "w412dp-h915dp-xxhdpi"
    // Compact Android phone (360x740 dp, xxhdpi)
    const val PHONE_COMPACT = "w360dp-h740dp-xxhdpi"

    private val defaultRoborazziOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(
            changeThreshold = 0.01f
        ),
        recordOptions = RoborazziOptions.RecordOptions(
            resizeScale = 0.5
        )
    )

    fun OmniComposeRule.rootBounds(): DpRect {
        val dm = activity.resources.displayMetrics
        val density = dm.density.coerceAtLeast(1f)
        return DpRect(
            left = 0.dp,
            top = 0.dp,
            right = (dm.widthPixels / density).dp,
            bottom = (dm.heightPixels / density).dp
        )
    }

    /**
     * Asserts that [node] is displayed AND strictly inside the visible viewport without clipping
     * off the left, right, top, or bottom edges of the screen.
     */
    fun OmniComposeRule.assertWithinViewport(
        node: SemanticsNodeInteraction,
        label: String,
        toleranceDp: Float = 2f
    ): DpRect {
        node.assertIsDisplayed()
        val root = rootBounds()
        val b = node.getUnclippedBoundsInRoot()
        assertTrue("$label has zero width (${b.width})", b.width > 0.dp)
        assertTrue("$label has zero height (${b.height})", b.height > 0.dp)
        assertTrue("$label clips off left edge: left=${b.left}", b.left.value >= -toleranceDp)
        assertTrue("$label clips off top edge: top=${b.top}", b.top.value >= -toleranceDp)
        assertTrue(
            "$label clips off right edge: right=${b.right}, viewportWidth=${root.width}",
            b.right.value <= root.width.value + toleranceDp
        )
        assertTrue(
            "$label clips off bottom edge: bottom=${b.bottom}, viewportHeight=${root.height}",
            b.bottom.value <= root.height.value + toleranceDp
        )
        return b
    }

    /**
     * Asserts that [upper] sits cleanly above [lower] with zero vertical overlap
     * (e.g., Audiobook dock / Minimal Strip never overlaps the reader's bottom chapter stats bar).
     */
    fun assertNoVerticalOverlap(
        upper: DpRect,
        lower: DpRect,
        upperLabel: String,
        lowerLabel: String,
        toleranceDp: Float = 1f
    ) {
        assertTrue(
            "$upperLabel (bottom=${upper.bottom}) overlaps $lowerLabel (top=${lower.top})",
            upper.bottom.value <= lower.top.value + toleranceDp
        )
    }

    /**
     * Asserts that [node] spans at least [minFraction] of the full screen width (e.g., full-width Exit Book button).
     */
    fun OmniComposeRule.assertSpansWidth(
        node: SemanticsNodeInteraction,
        label: String,
        minFraction: Float = 0.75f
    ) {
        val root = rootBounds()
        val b = assertWithinViewport(node, label)
        val ratio = b.width.value / root.width.value.coerceAtLeast(1f)
        assertTrue(
            "$label should span >= ${(minFraction * 100).toInt()}% of width, was ${(ratio * 100).toInt()}%",
            ratio >= minFraction
        )
    }

    /**
     * Dispatches a real Android Back press / gesture through the Activity's OnBackPressedDispatcher.
     */
    fun OmniComposeRule.pressSystemBack() {
        runOnUiThread {
            activity.onBackPressedDispatcher.onBackPressed()
        }
        waitForIdle()
    }

    /**
     * Captures or verifies a visual screenshot baseline via Roborazzi (no-ops during plain testDebugUnitTest,
     * records during recordRoborazziDebug, verifies pixel diffs during verifyRoborazziDebug).
     */
    fun OmniComposeRule.captureOmniScreen(name: String) {
        waitForIdle()
        val roots = onAllNodes(isRoot())
        val target = if (roots.fetchSemanticsNodes().size > 1) roots.onLast() else roots.onFirst()
        target.captureRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions = defaultRoborazziOptions
        )
    }
}
