### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Full Multi-Volume Table of Contents (e.g. COTE):**
  - Merged multi-volume books that contain individual volume tables alongside a master table now automatically pick the full master Table of Contents showing every volume and chapter in hierarchy instead of stopping at a single volume.
- **Active Chapter Indicator in Table of Contents (Expanded & Collapsed):**
  - Opening the Table of Contents now jumps straight to your current chapter and clearly marks it with a bright gold bar and highlight.
  - Every parent volume/section leading to your chapter is also highlighted when expanded, and when collapsed it stays highlighted and shows a compact `"Reading: ..."` line underneath so you never lose track of where you are.
- **Formatted Styled Boxes & Full Text Selection Inside Boxes:**
  - Cards and rules boxes built from nested sections (like COTE exam/token rule cards) now display with proper headers, bold labels, nested indentation, and clean framing, while side-border translator notes render with a sleek left accent bar.
  - You can now long-press, drag selection handles across box boundaries, highlight, underline, add notes, and search inside styled boxes just like regular paragraphs.
- **Persistent Instant Book Search & Faster Jump Bar:**
  - Each book now saves a lightweight searchable index on disk the first time you scan it, so repeat opens restore word counts, search data, and illustration lists almost instantly without re-reading the entire EPUB.
  - Whole-word searches narrow thousands of chapters in milliseconds, and regular searches run in parallel across processor cores with much faster response while typing.
  - Stepping through Bookmarks, Highlights, Notes, and Search results with the bottom jump bar arrows is now much faster and smoother: unpositioned imported items are resolved in the background once the index loads, same-chapter search steps reuse cached positions, repaired bookmarks and highlights are remembered, and rapid taps no longer skip or repeat.

## Technical Details

- **Master NCX Selection & Active TOC Path (`NativeEpubParser`, `EpubBookSession`, `ReaderNavigationScreen`):**
  - Added `NativeEpubParser.countTocNodes`, `resolvePreferredNcxHref`, and `resolveCandidateNcxHrefs` so `buildFromZip` and `extractChapterTitlesFast` inspect `<spine toc="...">` first (selecting `OEBPS/toc.ncx` with 1,049 navPoints over per-volume `b*_toc.ncx` files in merged Calibre EPUBs) and compare total node counts between EPUB3 `nav` and NCX to pick the fuller hierarchy.
  - Added `NativeEpubParser.ActiveTocPath` and `resolveActiveTocPath`, choosing the deepest exact `chapterIndex` match (or nearest preceding node for intermediate spine files) and surfacing `ancestorKeys` + `activeNodeTitle`.
  - Updated `ReaderNavigationScreen` Contents tab to highlight exact rows, active ancestor branches, collapsed active parent rows (with `"Reading: ..."` subtitle), and auto-scroll to the active item on tab open.
- **Nested `StyledBox` Parsing & Unified In-Place Selection (`NativeEpubParser`, `EpubHtmlBlockParser`, `ReaderAnnotationLocator`, `ReaderCanvasBlocks`):**
  - Added `EpubBlock.Paragraph.indentLevel`, `EpubBlock.StyledBox.isLeftBorderOnly`, and `EpubBlock.StyledBox.combinedPlainText()` as the single source of truth for offsets across rendering, selection, search, and annotation lookup.
  - Updated `CssClassStyleInfo` / `EpubHtmlBlockParser.extractBoxTitleAndParagraphs` to walk nested `<div>` / `<ul>` / `<ol>` structures preserving header titles, bold/inline spans, and indentation levels, and flagging `border-left`-only callouts (e.g. `.translator-note`).
  - Replaced unselectable `StyledBox` rendering with `ReaderStyledBoxBlock`, rendering one unified `AnnotatedString` with per-line `ParagraphStyle` (alignment + `TextIndent`), links, highlights, dual-tier search matches, wavy underlines, `ReaderSelectionLayoutRegistry` registration, and full multi-paragraph long-press drag selection.
- **Persistent SQLite FTS4 Search Index & Parallel SIMD Search (`BookSearchIndexStore`, `ReaderSearchEngine`, `EpubBookSession`, `EpubHtmlBlockParser`, `ReaderSearchScreen`, `OmniReaderOverlaysHost`):**
  - Added `BookSearchIndexStore` (`book_search_v1.db` per book cache dir) storing `chapters_data`, `chapters_fts` (`fts4`, `unicode61`), `illustrations_data`, and `index_meta` for instant warm loads and 1–3ms FTS4 candidate narrowing (`buildFtsPrefixQuery`).
  - Added cached `normalizedLower()` and `probeNormalizedLower()` on `SearchableChapterBlock`, `candidateChapterIndices` filtering, ART SIMD case-sensitive `indexOf` fast-path for case-insensitive queries, and `ReaderSearchEngine.searchFast` parallel chunking.
  - Eliminated double `Jsoup.parse` in `EpubBookSession.loadChapter` via optional `preParsedDoc`, raised chapter LRU cache from 12 to 24, and memoized replacement-rule-transformed chapters in `ReaderSearchScreen`.
- **Fast, Race-Free Jump Bar (`ReaderJumpNavigatorBar`, `OmniReaderScreen`):**
  - Added `bookmarkId` to `ReaderJumpTarget`, live `activeJumpSession` reads in prev/next lambdas, cached per-chapter search occurrence hits (`chapterSearchHitsCache`), FTS4-accelerated `jumpToAnnotationAndRepair` + adjacent prefetching, background batch reconciliation of unpositioned imported bookmarks/highlights, 0ms same-chapter fast-path at block 0, and persistence for repaired bookmarks.
- **Automated JVM Unit Tests (`ReaderEngineRulesTest`):**
  - Added tests for `resolvePreferredNcxHref` / `resolveCandidateNcxHrefs`, `resolveActiveTocPath` (nested exact + intermediate spine fallback), nested `<div>` / `.translator-note` `StyledBox` parsing + 1:1 `combinedPlainText()` locator offsets, and `BookSearchIndexStore.buildFtsPrefixQuery` + `candidateChapterIndices`.
