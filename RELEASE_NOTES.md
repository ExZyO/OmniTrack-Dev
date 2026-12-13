### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Instant Book Opening & Smooth Cover Loading:** Large multi-hundred-chapter EPUBs now open almost immediately by loading only the chapter you are reading on demand, and embedded book cover art extracts rapidly for your Library posters instead of falling back to placeholders.
- **Upgraded Built-in Reader Experience & Cinematic Submenus:**
  - All reader submenus (Book Info, Contents, Bookmarks, Highlights, Art Gallery, Search, Font, and Auto-Scroll) now feature the same cinematic blurred cover backdrop as the Details page, while the reading screen itself stays pure OLED black with crisp white icons and text.
  - **Edge-to-Edge 2x5 Bottom Menu & Live Scrubber:** Dragging the progress bar moves through the book live, the top bar displays the book title (tap it to open Book Information) with a dedicated overflow menu, and the bottom menu spans edge to edge cleanly.
  - **HTML5 System Boxes, Tables & Clickable Links:** Styled scenario/status boxes, tables, and internal/external links (including bottom footnote popups) now render and work directly inside the reader.
  - **Chapter Pull-to-Switch & Pinch Zoom:** Pull past the end or start of a chapter to switch chapters cleanly (with a toggle for continuous scrolling in Font settings), and pinch-to-zoom adjusts font size in crisp 1.0 steps while the Font sheet offers both 1.0 and 0.1 sliders plus Text Justification.
  - **Highlights, Notes & Custom Colors:** Press and hold any paragraph to highlight with solid, underline, strikethrough, or wavy styles, pick from muted swatches or any custom color via the centered `+` button, or attach a note that dismisses automatically when you scroll away.
  - **6-Mode Auto-Scroll:** Choose from Scroll by Pixel, Scroll by Line, Scroll by Page, Rolling Blind by Pixel, Rolling Blind by Line, or Speed Read (RSVP) from a single clean mode dropdown with adjustable speed.
  - **Full-Screen Book Info, Collapsible Contents, Instant Search & Smooth Art Viewer:** Tap the book title for file details, word/character/page totals, time remaining, and daily reading history; browse collapsible hierarchical chapters, bookmarks, highlights, and a caption-free Art grid with **Select / Select All / Select None / Save (N)**; search ahead or backwards with Case Sensitive, Whole Word, and a dedicated **History** button; and zoom/pan illustrations smoothly with pinch, double-tap, swipe, and hold-to-save.
- **Smarter Library Folder Import, Sorting & Combined Books Toggle:**
  - **Smart Hybrid Folder Import:** Folders containing a single book import directly as a normal Books entry, while folders with multiple books or subfolders automatically create a Library Group (and nested subgroups for subfolders) with each ebook added as its own book entry.
  - **Fixed Folder Browser Sorting:** Sorting by Time, Location, or Filename now sorts both folders and the files inside them properly.
  - **Persistent Volume Expansion:** Expanding Local EPUB Volumes on a Details page stays open when you open the reader and return.
  - **Combine Books, Light Novels & Web Novels:** Added an optional toggle in Local Books settings to view Books, Light Novels, and Web Novels together under Books with quick subcategory filter chips.
- **Reliability & Privacy-Safe Crash Recovery:** Removed destructive database resets on upgrades, added automated test suites to every build, and added a privacy-safe crash recovery screen that strips personal paths and tokens before letting you copy a report, join Discord, or restart.

## Technical Details

- **Database Schema v34 & Safe Migrations (`OmniTrackDatabase`, `ReaderHighlightEntity`, `ReaderSessionEntity`, `LibraryGroupEntity`, `MediaRepository`):**
  - Removed `.fallbackToDestructiveMigration()`, enabled `exportSchema = true` with KSP `room.schemaLocation`, added `MIGRATION_33_34` (`reader_highlights`, `reader_sessions`, `library_groups.parentGroupId`), and exposed `ALL_MIGRATIONS`.
- **Lazy EPUB Session & HTML5 Block Parser (`EpubBookSession`, `EpubHtmlBlockParser`, `ReaderSearchEngine`, `ReadiumEpubEngine`, `NativeEpubParser`):**
  - Implemented `EpubSessionOpener` / `EpubBookSession` with 12-chapter LRU caching, adjacent chapter prefetch, and async background indexing for search, word/char totals, and reading-order illustrations.
  - Upgraded `NativeEpubParser.extractCoverOnlyFast` with a `ParcelFileDescriptor` + `ZipFile("/proc/self/fd/...")` Central Directory fast path (~5ms) before `ZipInputStream` fallback.
  - Added `EpubBlock.StyledBox`, `EpubBlock.Table`, `EpubTextSpan.linkHref`, footnote/anchor indexing, and `ReaderSearchEngine` (Ahead/Backwards/Case-Sensitive/Whole-Word).
- **Modular Reader v2 UI & Cinematic Backdrop (`ReaderCinematicBackdrop`, `ReaderBookInfoScreen`, `ReaderNavigationScreen`, `ReaderSelectionHighlightMenu`, `ReaderSearchScreen`, `ReaderAutoScrollEngine`, `ReaderTypographySheet`, `ReaderIllustrationViewer`, `OmniReaderScreen`, `ArtworkBackdrop`):**
  - Split Reader UI into dedicated single-responsibility composables using `ArtworkBackdrop` (updated to resolve local file paths via `ArtworkModelResolver.toCoilModel`), `NestedScrollConnection` chapter switching, and `detectTransformGestures` + `detectTapGestures` zoom/pan with `HorizontalPager(userScrollEnabled = scale <= 1.02f)`.
- **Smart Hybrid Import, Nested Groups & Shared Rules (`LocalBookTreeScanner`, `LocalBookPickerScreen`, `LibraryGroupDetailScreen`, `HomeScreen`, `LocalBooksSettingsScreen`, `DetailLocalEpubSection`, `MediaCard`, `DetailScreen`, `OmniTrackDisplayRules`):**
  - Implemented Smart Hybrid 1B import with nested `parentGroupId` subgroup chaining, fixed file-level sorting in `LocalBookPickerScreen`, persisted `DetailLocalEpubSection` expand state via `rememberSaveable`, wired `combineBooksAndNovels` tab merging + subcategory chips, and centralized rating/tracker/subcategory rules in `OmniTrackDisplayRules`.
- **Privacy-Safe Crash Recovery & Automated CI Tests (`CrashRedactor`, `CrashHandler`, `CrashRecoveryActivity`, `app/src/test`, `.github/workflows/build-apk.yml`):**
  - Installed an isolated `:crash` process recovery activity with token/email/path/URI redaction, added 4 JVM unit test suites (`SharedDisplayRulesTest`, `ReaderEngineRulesTest`, `DatabaseMigrationIntegrityTest`, `CrashRedactorTest`), and gated GitHub Actions APK builds on `./gradlew testDebugUnitTest`.
