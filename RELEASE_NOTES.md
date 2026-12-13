### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Instant In-Book Search & Full Art Gallery (No Duplicate Covers):**
  - Search now indexes text separately from image extraction, so even 550+ chapter books become searchable within seconds instead of waiting on every image.
  - All illustrations across the entire book now load cleanly in reading order in the Art tab, and duplicate book covers are automatically removed.
- **Accurate Imported Bookmarks & Highlights:**
  - Imported `.mrpro` bookmarks and highlights now automatically locate and lock onto the exact chapter, paragraph, and words in your EPUB — so highlights render visibly and tapping any bookmark or highlight jumps to the exact spot.
- **Smoother Gestures, Lag-Free Scrubber & Cleaner Controls:**
  - **Continuous Pinch-to-Zoom with Live Readout:** Pinching adjusts font size smoothly in one continuous gesture without resetting mid-pinch, displaying a crisp live font-size readout while pinching.
  - **Chapter Swipe & Pull (Both Toggleable):** Switch chapters with a clean left/right horizontal swipe OR a vertical pull past the start/end of a chapter (each independently toggleable in Reader Settings).
  - **Lag-Free Progress Scrubber & Edge-to-Edge Arrows:** Dragging the progress bar shows a smooth live chapter & percentage preview and jumps cleanly when you release, and the left/right chapter arrows now sit flush against the screen edges.
  - **Leaner Menus & Image Viewer:** Replaced the duplicate Info button in the bottom menu with **Name Replacement**, removed all duplicate options from the top 3-dot menu, removed the circle behind the `X` in the full-screen image viewer, and auto-hide both the `X` and counter whenever you zoom in.
- **Refined Popups, Scenario Boxes & Reader Theme:**
  - **Inline Speech-Bubble Footnote Popover:** Tapping footnote links now opens a warm pastel-yellow serif tooltip card with a bold header and downward pointer arrow.
  - **Minimalist Scenario Box:** Styled novel/system boxes now render as clean solid-black square cards with a thin gray border, centered bold serif header, and left-aligned details.
  - **Optional Cinematic Reader Canvas:** Added a toggle in Reader Settings to apply the blurred cover backdrop to the reading page (off by default for pure OLED black).
- **Contents, Bookmarks, Highlights & Art Upgrades:**
  - Added a **Global Reverse Order** icon button in the top bar (reversing Contents, Bookmarks, Highlights, and Art), inline search inside Bookmarks and Highlights, per-item Copy/Delete, and full TXT/HTML copy and file export.
- **Only-in-Backup Book Filter, Full Reader Settings, Complete `.omnibk` Backup & Tracker Binding:**
  - **Only in Imported Backup Filter:** Filter Add Local Books down to only EPUBs present in your imported `.mrpro` backup, plus a one-tap **Import Matching EPUBs From Folder** shortcut right inside Backup Import.
  - **Full Reader Settings & Complete Backup/Restore:** Every reader setting is now accessible inside OmniTrack Settings, and `.omnibk` backups now save and restore all reader bookmarks, highlights, notes, daily sessions, name replacement rules, pending positions, and reader preferences.
  - **History Logging & Smooth Exit Transition:** Reading a book now updates History and Currently Reading automatically, and closing the reader uses a smooth slide-and-fade transition.
  - **Automatic Multi-Tracker Metadata Binding:** Binding a local book to Hardcover, AniList, or other trackers automatically pulls and merges full online details (ratings side-by-side, richer synopsis, tags, relations, author, pages) while keeping your local title untouched and showing a small clean prompt asking whether to update the cover.

## Technical Details

- **Two-Pass Indexing & Cover Deduplication (`EpubBookSession`, `ReadiumEpubEngine`, `ReaderSearchScreen`):**
  - Decoupled fast regex plain-text + image-href discovery (`buildSearchAndStatsIndex`) from parallel `Semaphore(6)` background illustration extraction (`extractAllIllustrationsInBackground` -> `illustrationsFlow`), deduplicated covers by normalized `coverHref` and file size/stem, and expanded `%20`/space link matching in `ReadiumPublicationSource.resolveLink`.
- **Annotation Position Reconciliation & Export (`ReaderAnnotationLocator`, `ReaderAnnotationsExporter`, `ReaderNavigationScreen`):**
  - Added pure JVM-testable `ReaderAnnotationLocator` to reconcile imported `.mrpro` highlight/bookmark text against chapter blocks (with `±3` chapter and full-index fallback) and persist repaired `(chapterIndex, blockIndex, startOffset, endOffset)` coordinates in Room.
  - Added pure JVM-testable `ReaderAnnotationsExporter` (TXT & HTML) and upgraded `ReaderNavigationScreen` with global reverse ordering, Bookmarks/Highlights search, per-item Copy/Delete, and `CreateDocument` TXT/HTML export.
- **Modular Reader Split Below 16,384 JIT Ceiling (`OmniReaderScreen`, `ReaderCanvasBlocks`, `ReaderFootnotePopover`, `ReaderOverlayControls`, `ReaderIllustrationViewer`):**
  - Extracted block rendering, minimalist square `StyledBox`, pastel-yellow `ReaderFootnotePopover`, `ReaderTopBarOverlay`, `ReaderBottomControlsOverlay`, and `ReaderBottomStatusFooter` into dedicated files, dropping `OmniReaderScreen` well below Android's 16,384 Dalvik instruction optimization ceiling.
  - Fixed `pointerInput(Unit)` + `rememberUpdatedState` continuous pinch-to-zoom with live `pinchHudFontSize`, added single-finger horizontal swipe (`chapterSwipeToSwitch`), removed competing `detectVerticalDragGestures`, added `useCinematicReaderBackground`, and logged reading activity to `MediaItemEntity.lastUpdated` / `TrackingStatus.WATCHING`.
- **Backup Filter, `ReaderSettingsScreen`, Full `.omnibk` Dump & Multi-Tracker Enrichment (`PreferenceManager`, `LocalBookPickerScreen`, `ReaderBackupImportScreen`, `ReaderSettingsScreen`, `OmniTrackNavigation`, `OmniBackupModels`, `OmniBackupManager`, `DetailViewModel`, `DetailScreen`):**
  - Persisted `importedBackupBookKeys`, added `Routes.READER_SETTINGS`, `Routes.localBookPicker(onlyInBackup)`, and smooth slide+fade `Routes.READER` transitions.
  - Added `readerBookmarks`, `readerHighlights`, `readerSessions`, `readerReplaceRules`, and `readerPendingPositions` to `OmniDatabaseDump` and `OmniBackupManager` backup/restore.
  - Added `DetailViewModel.onManualTrackerBound` + `pendingTrackerCoverUrl` non-pill cover prompt on `DetailScreen`.
- **Automated JVM Unit Tests (`ReaderEngineRulesTest`):**
  - Added unit tests covering `ReaderAnnotationLocator` (exact block/offset reconciliation and backup filename matching) and `ReaderAnnotationsExporter` (TXT/HTML output).
