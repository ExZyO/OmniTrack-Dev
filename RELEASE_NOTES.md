### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Note Pictures From Backups & No Duplicate Highlights:**
  - Importing `.mrpro` backups now reads inline picture references inside your notes, asks for photo access once if needed, saves those pictures safely inside OmniTrack, and strips raw image markup from the note text. Already-imported notes automatically upgrade and show their picture the next time you open the book (as long as photo access is allowed).
  - Deduplicated repeated bookmarks and highlights both during backup import and inside the Bookmarks, Highlights, and Notes tabs so re-importing never creates extra copies.
- **Merged Multi-Volume Table of Contents Fixed (e.g. COTE):**
  - Books merged from multiple volumes with mixed chapter formatting now load every single volume and chapter in the reading order, so tapping any chapter or part in the Table of Contents jumps right to the exact spot.
- **Faster, Complete In-Book Search & Active Word Highlighting:**
  - Removed the 300-match cap so searching large books returns every match (up to 50,000+), with a live spinning indicator and formatted match counts while searching.
  - Stepping with the bottom Search arrows is now instant inside the current chapter and preloads nearby chapters in the background.
  - The word you are currently on is highlighted in bright gold while every other match visible on screen gets a subtle soft gold tint.
- **Reliable Highlight, Bookmark & Note Stepping:**
  - Fixed the bottom jump bar repeatedly scrolling back to the same highlight in the same chapter; arrows now advance cleanly through each distinct highlight, bookmark, or note and remember verified positions for instant future jumps.
- **Discover Double-Tap Search Cursor:**
  - Double-tapping the Discover tab after returning from another tab now puts the text cursor at the end of your previous search word so you can backspace or keep typing right away.
- **Zero-Flash Details Back Gesture & Instant Swipe Read/Watch Buttons:**
  - Pulling down or swiping right to exit an entry no longer flashes the cover back on screen while closing.
  - Swiping between entries now shows the Read or Watch button immediately on the incoming screen with zero pop-in.
  - Strict visibility rules now guarantee that **Read** never appears on shows, movies, anime, games, or comics, and never appears on books or novels that have no EPUB file attached.
- **Per-Category & Per-Entry Episode/Chapter Layouts (Backed Up & Restored):**
  - Choose a default episode/chapter layout per media type (Anime, Shows, Manga, Novels, Comics, Movies) in Layout Settings, with a quick **Reset to Default** option.
  - Changing the layout button inside an entry pins that specific layout to just that entry without overwriting the rest of your library (long-press the layout button to reset back to your category default). Both preferences are included in `.omnibk` backups and restores.

## Technical Details

- **Backup Note Image Extraction, Healing & Deduplication (`AndroidManifest.xml`, `ReaderBackupImporter`, `ReaderBackupImportScreen`, `MediaRepository`, `ReaderNavigationScreen`, `OmniReaderScreen`):**
  - Added `READ_MEDIA_IMAGES` and `READ_EXTERNAL_STORAGE (maxSdkVersion=32)` permissions, plus runtime permission prompt in `ReaderBackupImportScreen` when `scanSummary.noteImageRefsCount > 0`.
  - Added `ReaderBackupLineParsers.extractNoteImageTag`, `ReaderBackupImporter.resolveAndCopyNoteImage` (direct path, zip entry, `MediaStore.Images`, persisted SAF tree fallback into private `reader_note_images/`), and `healExistingInlineNoteImages` on book open.
  - Added deduplication keys inside `readMrbooksDatabase`, `MediaRepository.bulkInsertImportedReaderData`, and `ReaderNavigationScreen`.
- **Namespace-Tolerant Merged EPUB Spine & TOC (`NativeEpubParser`, `EpubBookSession`, `OmniReaderScreen`):**
  - Added `NativeEpubParser.countOpfSpineItemsFromXml` / `countOpfSpineItems` to detect when strict XML parsing drops `<itemref xmlns="">` spine entries in merged EPUBs and fall back automatically to the namespace-tolerant `buildFromZip` path (also in `extractChapterTitlesFast`), increased nested TOC walk depth to 8, and added `resolveChapterIndexByHref`.
- **Search Engine Uncapped Results, Exact Occurrence Tracking & Dual-Tier Highlighting (`ReaderSearchEngine`, `ReaderAnnotationLocator`, `ReaderSearchScreen`, `ReaderJumpNavigatorBar`, `ReaderCanvasBlocks`, `OmniReaderOverlaysHost`, `OmniReaderScreen`):**
  - Raised search cap from 300 to 50,000, added `matchOccurrenceInChapter` / `charStartInChapter` across `ALL`/`AHEAD`/`BACKWARDS`, added inline searching spinner, and added `findSearchMatchesInText` + `locateSearchOccurrenceInBlocks` with smart-quote/NBSP 1:1 normalization.
  - Added 0ms same-chapter fast-path, adjacent-target chapter prefetching, and `SEARCH_MATCH_ACTIVE_GOLD` vs `SEARCH_MATCH_SECONDARY_GOLD` rendering.
  - Fixed stale jump closure in `stepJumpTo` and stopped re-resolving verified highlight blocks from block 0.
- **Discover Search Cursor & Details Transitions/Launch Rules (`DiscoverView`, `ExternalAppLauncher`, `DetailViewModel`, `DetailScreen`):**
  - Converted `DiscoverSearchHeaderAndFilters` search input to `TextFieldValue`, moving selection to `TextRange(text.length)` on `searchFocusTrigger` and focus regain.
  - Changed `stepBackOneLevel` to return `Boolean` (`exited`) so pull-down and swipe-right dismiss keep exiting `DetailScreen` translated/faded at `alpha = 0f` during NavHost `popExitTransition` (eliminating cover flash).
  - Added `ExternalAppLauncher.resolveDetailLaunchAction` + `isReadableBookType` (single source of truth across `DetailScreen` and `SiblingDetailPreview`) requiring an attached EPUB for Books/Novels/Fanfiction and never showing Read on non-book types.
  - Added `siblingEpubCache`, `previousLocalEpubFiles`, and `nextLocalEpubFiles` in `DetailViewModel` for instant Frame-0 launch buttons during horizontal sibling swipes.
- **Automated JVM Unit Tests (`ReaderEngineRulesTest`):**
  - Added unit tests for `extractNoteImageTag`, `countOpfSpineItemsFromXml`, 420-match search + occurrence indices (including curly/straight apostrophes), and `isReadableBookType`.
