### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Per-Category & Per-Entry Episode/Chapter Layouts (Backed Up & Restored):**
  - Choose a default episode/chapter layout per media type (Anime, Shows, Manga, Novels, Comics, Movies) in Layout Settings, with a quick **Reset to Default** option.
  - Changing the layout button inside an entry pins that specific layout to just that entry without overwriting the rest of your library (long-press the layout button to reset back to your category default). Both preferences are included in `.omnibk` backups and restores.
- **Smoother Details Pull-Down, Instant Sibling Swipes & Refined Reader Chapter Swipes:**
  - Fixed Details pull-down-to-close gliding all the way down and fading out smoothly instead of cutting off abruptly.
  - Side-to-side swipes on Details now complete briskly and pre-render the top Back and Options buttons on the incoming entry so controls never pop in late.
  - Horizontal left/right chapter swipes in the Reader now give a gentle tactile click the moment you pass the switch threshold, glide smoothly forward into a quick fade transition, and land cleanly at the start of the chapter (while vertical pull-up still lands at the bottom of the previous chapter).
- **Cleaner Progress Unit Switching (Books & Novels):**
  - Removed the extra Pages / Chapters / Volumes pill rows on Details. Long-press the existing **Pages / Chapters / Volumes** tab (on Books) or the **Chapters / Volumes** heading (on Novels) to switch units cleanly.
  - Added a matching unit selector directly inside the **Add Manual Entry** and **Edit Entry** forms for Books and Novels.
- **Zero-Freeze Backup Import Filter, Working In-Book Search & Zero-Flash Art Gallery:**
  - Filtering your local books folder against an imported backup is now instant (eliminated the ~50-second freeze).
  - Fixed in-book search silently failing on large EPUBs — search now indexes and jumps right to the exact matching paragraph.
  - Fixed the Art gallery flashing, reloading, or swapping chapter icons with illustrations, and fixed 1-finger swiping between images in the full-screen viewer.
  - In the Art tab, tapping an illustration opens the full-screen viewer, while long-pressing opens a quick menu to jump directly to that page in the book or save the image.
- **In-Page Text Selection, Anchored Note/Footnote Bubbles & Instant Custom Highlight Colors:**
  - Long-pressing any word selects it directly on the reading page with draggable blue start/end handles and a compact 3-tier toolbar right above or below the text.
  - Picking a custom highlight color and tapping **Apply** now saves and applies immediately.
  - Note and footnote speech bubbles now anchor directly above or below the exact tapped word or symbol with the pointer aligned right to it, and small footnote markers like `*`, `1`, or `2` now resolve properly with a much larger, easier-to-tap area.
  - Long book footnotes open in a scrollable light-yellow overlay card with a bold title and blue **OPEN** button (tapping either the note number or **OPEN** jumps directly to where the note lives in the book), while keeping book footnotes completely separate from your personal Notes tab.
  - Pressing Back after jumping via a footnote, Table of Contents, search, bookmark, highlight, or progress bar now shows a dark modal list of your recent reading positions (timestamp, page ratio, and text preview) so you can return in one tap or tap **Exit** to close the book.
  - Tapping a sentence with a highlight now only opens the highlight menu when you actually tap the highlighted letters themselves (not non-highlighted words or blank space).
  - Notes now highlight only the exact selected letters, support **attaching pictures**, and include a **"Highlight this word everywhere in this book"** toggle so the note appears on every occurrence across the entire book.
- **Dedicated Notes Tab, Full Highlights, Fast Draggable Scrollbar & Hold-to-Export Copy:**
  - Added a dedicated **Notes** tab alongside Contents, Bookmarks, Highlights, and Art, with search, reverse order, picture previews, and full untruncated text on both Highlights and Notes.
  - Added a smooth draggable fast scrollbar along the right edge of Contents, Bookmarks, Highlights, Notes, and Art.
  - Holding any Copy button now lets you choose **Copy as TXT**, **Copy as HTML**, **Export as TXT**, or **Export as HTML**.
- **More Reliable Gestures, Cleaner Reader Controls & Tracker Binding Polish:**
  - Fixed pulling past the start or end of a chapter to switch chapters reliably.
  - Moved the pinch-to-zoom font-size indicator to the bottom, removed the duplicate percentage while scrubbing, made the bottom reading stats crisp white, and made scenario boxes hollow so they blend naturally with OLED black, Cinematic cover, or any custom background.
  - Fixed imported bookmarks and highlights landing off by a few chapters or not scrolling inside the same chapter.
  - Unified Auto-Scroll and reading settings between OmniTrack Settings and the in-reader bottom menus (including the 100–900 WPM pace slider, mode picker, and words-per-flash control) and centered the Book font option.
  - Expanded tracker binding search results so long titles and metadata are no longer cut off on one line, and included note pictures in `.omnibk` backups and restores.

## Technical Details

- **Per-Category & Per-Entry Layouts, Gestures & Progress Unit UX (`PreferenceManager`, `EpisodeLayoutSheet`, `DetailScreen`, `DetailSeriesContent`, `DetailBookTrackingSection`, `DetailComicTrackingSection`, `CustomEntryEditorSheet`, `HomeScreen`, `OmniReaderScreen`):**
  - Added `CATEGORY_EPISODE_LAYOUT_MODES_JSON`, `PER_ENTRY_EPISODE_LAYOUT_MODES_JSON`, and `PreferenceManager.resolveEpisodeLayoutMode(...)` (auto-included in `.omnibk` DataStore dump/restore), category scope chips in `EpisodeLayoutSheet`, per-entry pinning on layout button tap, and long-press reset to category default.
  - Replaced abrupt pull-down dismiss with smooth `pullDismissProgress` slide/scale/fade-out (`210ms`), switched horizontal sibling commit animation to `tween(175ms)`, and pre-rendered top Back/More controls inside `SiblingDetailPreview`.
  - Added threshold haptic tick + forward glide/fade `swipeAlpha` transition for horizontal reader chapter swipes (`scrollToBottom = false`).
  - Removed redundant unit pill rows and replaced with `combinedClickable` long-press `DropdownMenu` on Books/Novels, plus unit selector inside `CustomEntryEditorSheet` persisted via `setEntryProgressUnit`.
- **O(1) Backup Filter, Zero-Backtracking HTML Stripper & Zero-Flash Art (`ReaderAnnotationLocator`, `LocalBookPickerScreen`, `EpubBookSession`):**
  - Precompiled `NON_ALNUM_REGEX` in `ReaderBackupLineParsers` and added `buildBackupStemSet` / `matchesBackupSets` for O(1) filtering in `LocalBookPickerScreen`.
  - Replaced backtracking `<script>/<style>` regex with linear O(N) `EpubBookSession.stripHtmlToPlainTextFast` to prevent `StackOverflowError` during indexing.
  - Skipped decorative icons/duplicate covers in `loadChapter`, emitted a single stable reading-order `illustrationsFlow` after Pass 1 with deterministic paths and `resolvedZipHref`, and added on-demand `ensureIllustrationFile`.
- **Database v36 & Note Image Backup (`ReaderHighlightEntity`, `OmniTrackDatabase`, `OmniBackupManager`, `DatabaseMigrationIntegrityTest`):**
  - Bumped Room schema to version 36 with `MIGRATION_35_36` adding `imagePath TEXT` and `applyToEntireBook INTEGER NOT NULL DEFAULT 0` to `reader_highlights`.
  - Added `reader_note_images/` archiving and restoration in `OmniBackupManager`.
- **In-Place Selection, Anchored Popovers, Gestures & 5-Tab Navigation (`ReaderCanvasBlocks`, `ReaderSelectionHighlightMenu`, `ReaderFootnotePopover`, `ReaderOverlayControls`, `ReaderIllustrationViewer`, `ReaderFastScrollbar`, `ReaderNavigationScreen`, `OmniReaderScreen`, `MultiTrackerSheet`):**
  - Replaced `RangeSlider` selection with `ActiveInPlaceSelection`, `TextLayoutResult` hit-testing, draggable `SelectionPentagonHandle` controls, and `ReaderSelectionToolbar` where `CustomHighlightColorDialog` immediately persists the highlight.
  - Anchored `ReaderFootnotePopover` and `ReaderNotePopupCard` via `BoxWithConstraints` + `IntOffset` aligned to `anchorOffset.x`.
  - Made `EpubBlock.StyledBox` transparent inside (`Color.Transparent`), added `PointerEventPass.Final` vertical boundary pull tracking, moved `pinchHudFontSize` to `Alignment.BottomCenter`, added `scrollTriggerNonce`, and made `ReaderIllustrationViewer` only consume pointers when `pressedCount >= 2 || scale > 1.02f`.
  - Added `ReaderFastScrollbar`, 5-tab `ReaderNavigationScreen` with dedicated Notes tab, untruncated text, holdable `HoldableCopyIconButton`, and expanded `SearchAndRebindBottomSheet` `maxLines` in `MultiTrackerSheet`.
- **Automated JVM Unit Tests (`ReaderEngineRulesTest`, `DatabaseMigrationIntegrityTest`):**
  - Added unit tests for imported bookmark header stripping, word-boundary `findBookWideHighlightRanges`, O(1) `matchesBackupSets`, `EpubBookSession.stripHtmlToPlainTextFast`, inline-anchor footnote extraction (`extractFootnoteFromHtml`), and contiguous migration chain to v36.
