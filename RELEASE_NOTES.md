### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Name Replacement (Per-Book & Global):** Replace character names, honorifics, or phrases across a single book or your entire library with optional case-sensitive and regular-expression matching, plus instant text list import and export. Replaced text also works seamlessly inside in-book search.
- **Full Reader Backup Importer (`.mrpro`):** Import reading positions, bookmarks, highlights, notes, reading history, and name-replacement rules from a `.mrpro` backup file. Any data for books not yet in your Library is safely vaulted and attached automatically the moment you add or open those books later.
- **Faster Library Covers, Global Folder Sorting & Native Subgroup Cards:**
  - **Global Sorting in Add Local Books:** Sorting by Time, Location, or Filename now sorts top-level folders and books together from newest to oldest or alphabetically and scrolls cleanly back to the top.
  - **Much Faster Book Cover Extraction:** Embedded EPUB covers now load directly without streaming entire book files, updating Library posters quickly in batches.
  - **Native Library Subgroup Cards:** Nested subgroups inside a Library Group now appear as full native group cards (grid or list) with 2x2 cover collages and total item counts instead of plain pill buttons.
- **General HTML5 & Book Stylesheet Formatting Upgrade:**
  - Automatically renders styled scenario/status boxes, tables, bulleted and numbered lists, blockquotes with subtle left borders, clickable internal/external links, and footnote popups without hardcoding any book-specific rules.
  - Now reads book-level and per-chapter stylesheets for italics, bold, underline, strikethrough, superscript, subscript, small-caps, non-neutral accent text colors, inherited centered titles, and right-aligned sections (such as letters and dates), while stripping invisible blank spacer paragraphs and automatically keeping repeated chapter emblems out of the Art Gallery.
- **Built-in Reader Polish & Bug Fixes:**
  - **Step-by-Step Back Navigation:** Pressing Back closes only the open popup, sheet, or menu one step at a time instead of exiting the book immediately.
  - **Reliable Pull-to-Switch Chapters:** Pulling past the bottom or top of a chapter switches cleanly to the next or previous chapter, including on short single-screen chapters.
  - **Exact Illustration Opening:** Tapping any illustration inside a chapter always opens that exact image in the full-screen viewer.
  - **Instant-Hide Bookmark Icon & Bookmarks Button:** Scrolling slightly immediately hides the top-right bookmark indicator until you return to that exact spot, and tapping **Bookmarks** in the bottom menu now opens your Bookmarks list directly.
  - **Zero-Lag Font, Line Spacing & Margin Sliders:** Dragging typography sliders now updates the page instantaneously at full smoothness and saves when you lift your finger.
  - **Word-Range Highlights & Speech-Bubble Notes:** Long-pressing a paragraph lets you select exact words or phrases with a live highlighted preview, pick styles and colors, or edit/delete existing highlights; tapping a note shows a clean floating pastel-yellow speech-bubble card that dismisses automatically when you scroll.

## Technical Details

- **Database Schema v35 (`OmniTrackDatabase`, `MIGRATION_34_35`, `ReaderReplaceRuleEntity`, `ReaderPendingPositionEntity`, `MediaRepository`):**
  - Added `reader_replace_rules` and `reader_pending_positions` tables, `reassignEpubUri` / `upsertAll` DAO operations for bookmarks, highlights, and reading sessions, and automatic pending-vault claiming via `claimPendingReaderDataForBook`.
- **Name Replacement & `.mrpro` Importer (`ReaderTextReplacer`, `ReaderBackupImporter`, `ReaderNameReplacementScreen`, `ReaderBackupImportScreen`, `OmniTrackNavigation`):**
  - Implemented pure JVM-testable `ReaderTextReplacer` (per-book + global scope ordering, safe regex compilation, `#->#` import/export) and `ReaderBackupImporter` using Android `ZipFile` + read-only `SQLiteDatabase` (`mrbooks.db`, `positions10.xml`, `names_replacement`, `*.epub.r`, `tts_filter`).
- **Fast SAF Cover Extraction, Global Picker Sort & Native Subgroup Cards (`NativeEpubParser`, `LocalBookTreeScanner`, `LocalBookPickerScreen`, `LibraryGroupDetailScreen`, `HomeScreen`):**
  - Added `org.apache.commons:commons-compress:1.27.1` so `extractCoverViaFastZipFd` reads SAF `ParcelFileDescriptor`s via `SeekableByteChannel` in ~3-5ms per EPUB with `Semaphore(6)` concurrency and 16-item batched DB updates.
  - Fixed global folder/file sorting and `LazyColumn` scroll-to-top in `LocalBookPickerScreen`, and replaced subgroup pills with `LibraryGroupGridCard` / `LibraryGroupListRow` + recursive descendant counts.
- **General HTML5/CSS Typography Engine & Reader Fixes (`EpubHtmlBlockParser`, `EpubBookSession`, `OmniReaderScreen`, `ReaderTypographySheet`, `ReaderSelectionHighlightMenu`):**
  - Expanded `CssClassStyleInfo` and `EpubHtmlBlockParser` to parse external `.css` and per-chapter `<style>` rules for `font-style`, `font-weight`, `text-decoration`, `vertical-align`, `font-variant`, `font-size` scaling, non-neutral accent `color`, inherited `text-align` (`center`/`right`/`left`/`justify`), `<fieldset>`, `<aside epub:type="footnote">`, `<blockquote>`, `<ul>`/`<ol>`/`<li>`, `\u00A0` blank-spacer trimming, and generic 3+-chapter repeated-icon filtering.
  - Wired `BackHandler`, `onPreScroll` + `onPostScroll` + 1-screen vertical drag chapter switching, `viewerIllustrationPath` exact lookup, `<= 60px` bookmark matching, `liveReaderSettings` + `onCommitSettings`, and word-range `RangeSlider` + `ReaderNotePopupCard` editing in `OmniReaderScreen`.
- **Automated JVM Unit Tests (`ReaderReplacementAndImportTest`, `ReaderEngineRulesTest`, `DatabaseMigrationIntegrityTest`):**
  - Added unit tests covering Name Replacement, `.mrpro` parsing, CSS-class typography/colors/inherited alignment/`&nbsp;` stripping, HTML5 `<fieldset>`/links/footnotes/icons, and contiguous DB migrations through version 35.
