### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Much Faster, Buffer-Free Read Aloud:**
  - Switched the default built-in voice to **Andrew (US)** (the exact same Andrew voice on the fast standard server, responding in ~1 second instead of dropping/stalling on the Multilingual server) and kept **Andrew Multilingual** pinned right in your Favorites for 1-tap switching. Existing installs automatically migrate once — any voice you pick manually afterward is always kept.
  - Added dedicated fast retries and a longer timeout for Multilingual voices (plus 4-way parallel lookahead buffering) so **Andrew Multilingual** stays as smooth and reliable as the server allows, with a subtle `"Slower server"` note next to Multilingual voices in the picker.
  - Upgraded lookahead buffering so up to 4 sentences download in parallel and 6 sentences stay buffered ahead without duplicate requests, keeping playback flowing smoothly even on rapid sentences.
  - Enlarged the continuous audio buffer and stopped emptying it between sentences so transitions have zero pauses or stutters.
  - Smoother live word highlighting while reading aloud by streamlining the main reader screen so Android can optimize it cleanly.
  - Built-in Read Aloud diagnostic traces are now automatically included in OmniTrack's regular Debug Log Export so any future audio or voice issue shows exact timings right away.
- **Built-in Read Aloud (Zero-Delay Voices + System Voices):**
  - Tap **Speak** in the bottom reader bar to start listening right from where you are reading.
  - Switch anytime between **Built-in Edge-TTS** (natural voices with background buffering ahead so playback flows smoothly from sentence to sentence without awkward pauses) and **Android System TTS** (such as Google Speech Services or any voice pack installed on your phone).
  - Live **Volume**, **Pitch(Tone)**, and **Speed** sliders (with `-`, `+`, and a quick Speed reset button) sit directly in the bottom Read Aloud bar so you can adjust them while listening without reopening another menu.
  - Full 8-button control row along the bottom: **Stop**, **Previous Page**, **Previous Sentence**, **Pause/Play**, **Next Sentence**, **Next Page**, **Android TTS Settings**, and **More (`...`)**.
  - Active sentences highlight in deep teal with a brighter teal highlight tracking the active word, and the page gently scrolls along as you listen.
  - Open **Voices & Engine** by tapping the voice name at the top of the bar (search voices, filter by language/gender, preview, and star favorites) or **Read Aloud Options** (`...`) for chunk splitting (Paragraph, Comma, Full Stop, Page), Speaking Interval, Sleep Timer, Confirm Before Speaking, Disable AudioFocus, Swipe Pauses & Resumes, and **TTS Character Filters** (search, add/delete, regex option, import/export, and apply across both voice engines).
  - All Read Aloud settings and Character Filters are also available inside **Built-in Reader Settings** and are included in full app backups.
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

- **Read Aloud Buffering, Underrun & JIT Fixes (`PreferenceManager`, `EdgeTtsClient`, `PcmAudioPipeline`, `ReaderTtsController`, `ReaderTtsScreens`, `ReaderTtsOverlayDock`, `ReaderJumpNavigatorBar`, `OmniReaderScreen`):**
  - Changed default Edge-TTS voice from `en-US-AndrewMultilingualNeural` to `en-US-AndrewNeural` (`Andrew (US)`, ~1.0s reliable response) with a one-time `ttsVoiceMigratedV2` migration in `PreferenceManager.readerThemeSettings`, keeping `en-US-AndrewMultilingualNeural` pinned in `ttsFavoriteVoices` and labeled `" · Slower server"` in `ReaderTtsScreens`.
  - Replaced sequential prefetch + duplicate consumer fetch in `ReaderTtsController.beginEdgePlayback` with deduplicated `inFlightChunks: ConcurrentHashMap<Int, Deferred<DecodedEdgeChunk?>>`, `Semaphore(4)` true 4-way parallel fetching, and a 6-chunk lookahead window (`Buffered x/6`).
  - Removed stray trailing `Z` on `X-Timestamp` in `EdgeTtsClient.synthesizeOnce`, added Multilingual-specific timeouts/retries (`26_000L` + `[150, 300, 500, 800]ms` vs `12_000L` + `[250, 600]ms`), and added full `AppLogger` (`ReaderTTS` tag) timing/error traces across `EdgeTtsClient`, `PcmAudioPipeline`, and `ReaderTtsController`.
  - Increased `PcmAudioPlayer` ring buffer to `maxOf(minBuf * 3, (sampleRate * channels * 2) / 3)` and removed the trailing `playbackHeadPosition >= totalFrames` drain loop so `AudioTrack` stays continuously fed with zero `restartIfDisabled` underruns.
  - Extracted `ReaderJumpBarHost` (into `ReaderJumpNavigatorBar.kt`) and `ReaderTtsDockHost` (into `ReaderTtsOverlayDock.kt`) to drop `OmniReaderScreen` well below ART's 16,384 DEX instruction JIT ceiling (was 19,586).
- **Built-in Read Aloud / Dual-Engine TTS (`EdgeTtsDrm`, `EdgeTtsClient`, `PcmAudioPipeline`, `ReaderTtsSegmenter`, `ReaderTtsController`, `ReaderTtsOverlayDock`, `ReaderTtsScreens`, `PreferenceManager`, `AndroidManifest.xml`, `ReaderCanvasBlocks`, `OmniReaderOverlaysHost`, `OmniReaderScreen`, `ReaderSettingsScreen`):**
  - Implemented pure JVM-testable `EdgeTtsDrm` (`Sec-MS-GEC` v2 CS64 + SHA-256 token generation, HTTP `Date` clock-skew correction, MUID, SSML builder), `EdgeTtsClient` (OkHttp WebSocket synthesis with `WordBoundary` timings and 7-day cached voice list + fallback voices), `PcmAudioPipeline` (leading/trailing dead-air PCM trimming with fade margins, in-memory `MediaExtractor` + `MediaCodec` MP3→PCM decoding, and persistent single `AudioTrack` output for 0ms chunk transitions and live volume updates).
  - Implemented `ReaderTtsSegmenter` (`PARAGRAPH`, `COMMA`, `FULL_STOP`, `PAGE` modes, abbreviation handling, 1:1 `displayText` offsets with `speakText`-only pronunciation filters) and `ReaderTtsController` (rolling 4-chunk RAM lookahead buffer with `Semaphore(2)`, Android System `TextToSpeech` with `UtteranceProgressListener`, AudioFocus toggle, `PARTIAL_WAKE_LOCK`, Sleep Timer, swipe-to-pause/resume via `interactionSource.collectIsDraggedAsState()`, voice preview, and auto chapter advance).
  - Added 14 default-valued TTS fields to `ReaderThemeSettings` (automatically persisted and backed up via `OmniBackupManager`), `WAKE_LOCK` permission and `TTS_SERVICE` `<queries>` intent in `AndroidManifest.xml`.
  - Added `ReaderTtsOverlayDock` (live Volume/Pitch(Tone)/Speed sliders with `-`/`+`/Reset and 8-icon edge-to-edge transport row), `ReaderTtsVoicePickerScreen`, `ReaderTtsOptionsScreen`, `ReaderTtsCharFiltersDialog` (reusing `ReaderReplaceRuleEntity` with `isTtsFilter = true`), deep teal (`#0E5E5D`) sentence + `#1B8F8C` word highlighting across `Heading`, `Paragraph`, and `ReaderStyledBoxBlock`, and full `READ ALOUD (TTS)` section in `ReaderSettingsScreen`.
  - Added JVM unit tests covering `EdgeTtsDrm.generateSecMsGecV2` reference vectors, `PcmAudioPipeline.trimSilencePcm`, and `ReaderTtsSegmenter` modes/abbreviations/filters.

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
