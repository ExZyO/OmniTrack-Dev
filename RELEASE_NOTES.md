### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder browser, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on local device storage access, third-party apps, and varied EPUB formatting, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Built-in Pure-Black OLED EPUB Reader (Milestone 1):** Tap any linked EPUB to read directly inside OmniTrack's native scrolling OLED reader (toggleable in Local Books settings). Supports each book's bundled embedded fonts (TrueType, OpenType, and WOFF), smooth 2-finger pinch-to-zoom font resizing, a compact two-tier bottom status footer (chapter & book time left, chapter title & page count, overall book pages), top-right exact scroll-position bookmarking (ribbon hides automatically when you scroll away), and a smooth 3-row middle-tap control overlay.
- **Add Local Books (Storage Folder Browser):** New frameless OLED folder browser reachable from the Library top bar and Local Books settings, featuring search, Select All / None, and a collapsible Sort & Filter panel (Filename, Time, Location, format chips, typed Min File Size in KB/MB, and Ignore same book files in different folders). Main folder names become Library titles untouched by auto-metadata, and subfolders automatically become groups.
- **Direct Custom Theme, Book Info & Manual Progress Lock:** Adjust font size, line height, paragraph spacing, side margins, italic body text, and background/text colors live, toggle embedded EPUB fonts or pick a custom phone fonts folder, view Book Info (word count, file location, chapters, embedded fonts), choose per-book Progress Mode or Chapter Offset, and turn on **Lock Manual Progress** so auto-tracking never overwrites manual edits.
- **All Illustrations (Exact Book Order) & Full-Screen Swipeable Viewer:** Browse all illustrations in exact EPUB reading order (tap to jump straight to that spot, hold to open full-screen). Edge-to-edge full-screen viewer supports sharp high-resolution zooming, smooth panning, left/right swiping between illustrations, and press-and-hold for **Save Image** and **Save All Images in This EPUB** (also available in the All Illustrations header).
- **Pinning & File Info on Details:** Pin individual ebooks or subfolder groups inside a title's Local EPUB section, with word count and file path displayed under each file.

## Technical Details

- **Database v32 -> v33 (`OmniTrackDatabase`, `LocalEpubFileEntity`, `LocalEpubDao`, `ReaderBookmarkEntity`, `ReaderBookmarkDao`, `MediaRepository`):**
  - Added `MIGRATION_32_33` extending `local_epub_files` with `subfolderGroup`, `isPinned`, `wordCount`, `readablePath`, `readerChapterIndex`, `readerBlockIndex`, `readerScrollOffsetPx`, `readerProgressPercent`, `readerLastOpenedMs`, `progressMode`, `chapterOffset`, and `manualProgressLocked`, and creating `reader_bookmarks` with `epubUri`/`mediaId` indices.
- **Native EPUB Engine & MediaStore Exporter (`NativeEpubParser`, `ReaderImageExporter`, `LocalBookTreeScanner`):**
  - Implemented `NativeEpubParser` using `Jsoup` + disk-cached `ZipFile` with embedded `.ttf`/`.otf`/WOFF1 (`.woff` -> SFNT decompression) font extraction, `@font-face` CSS resolution, `<ruby>`/`<dl>` handling, exact reading-order illustration extraction, front/back-matter detection, and word counting.
  - Implemented `ReaderImageExporter` using Android `MediaStore` for single and batch `Pictures/OmniTrack/<BookTitle>/` exports, and `LocalBookTreeScanner` for SAF folder-tree discovery, duplicate detection, and metadata-safe Library importing.
- **Reader UI & Navigation (`OmniReaderScreen`, `ReaderThemeAndTocSheets`, `ReaderIllustrationViewer`, `LocalBookPickerScreen`, `PreferenceManager`, `OmniTrackNavigation`, `HomeScreen`, `LocalBooksSettingsScreen`, `DetailScreen`, `DetailLocalEpubSection`):**
  - Added `me.saket.telephoto:zoomable-image-coil3:0.15.1` for `ReaderIllustrationViewer` (`HorizontalPager` + `ZoomableAsyncImage` with long-press save sheet).
  - Added `ReaderThemeSettings` and `pinnedSubfolderGroups` in `PreferenceManager` and wired `Routes.LOCAL_BOOK_PICKER` and `Routes.READER` across Library, Local Books settings, and Details.
