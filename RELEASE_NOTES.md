### What's New (User-Friendly)
- **Refined Next Episode Jump Button & Scroll Position:**
  - Restyled the **Next** episode jump button in vertical episode layouts to match the clean, borderless frosted header button style (matching the **Posters** toggle).
  - Adjusted the jump scroll landing so your next unwatched episode stops cleanly below the floating title/logo header bar instead of sliding behind it.

### Technical Details
- **Vertical Episode Jump Button Styling & Top-Bar Scroll Clearance (`DetailSeriesContent.kt`, `DetailScreen.kt`):**
  - Updated the `"Next: E$nextEpNum"` header button in `DetailSeriesContent` to match the `Posters` toggle styling (`RoundedCornerShape(8.dp)`, `Color.White.copy(alpha = 0.08f)`, `.padding(horizontal = 10.dp, vertical = 5.dp)`, white `SemiBold` `11.5.sp` text, no border).
  - Computed `verticalJumpTopClearancePx` in `DetailScreen` (`WindowInsets.statusBars.getTop(density) + 72.dp.roundToPx()`) and passed `scrollOffset = -verticalJumpTopClearancePx` to `lazyListState.animateScrollToItem(...)` inside `onJumpToVerticalEpisodeOffset` so the target episode card clears the floating top bar and clearart logo.
