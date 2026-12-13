### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Moon+ Reader Pro sync, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Upgraded EPUB Engine Under the Hood:** Powered the built-in OLED reader with a battle-tested open-source EPUB engine underneath our pure native scrolling screen—giving you rock-solid compatibility with messy/quirky EPUB 2 & EPUB 3 files, nested tables of contents, and publisher-obfuscated embedded fonts while keeping instant native 120Hz scrolling and animations.
- **Built-in "Read" Button by Default:** Details pages for local books now show a clean **Read** (or **Read Vol. X**) button instead of *"Read in Moon+ Reader"* when the built-in reader is the default, even if external app buttons are turned off. Tap to read directly inside OmniTrack, or press and hold to open in an external reader.
- **Instant Local Book Import & Zero UI Freezes:** Fixed the multi-second freeze and slow importing inside **Add Local Books**—selected books now import almost immediately, covers extract quietly in the background without copying full EPUBs, the old background auto-scanner no longer hijacks picked folders, folder scanning runs in parallel, and scrolling / **Select All** stay smooth even with huge folders.
- **Fixed "Permission Denial" When Opening Local EPUBs:** Fixed a navigation link bug that altered storage file addresses on the way into the built-in reader, and added an automatic folder permission fallback for older linked books.

## Technical Details

- **Hybrid Readium 3.1.2 Core Engine (`ReadiumEpubEngine`, `NativeEpubParser`, `app/build.gradle.kts`, `gradle/libs.versions.toml`):**
  - Added `org.readium.kotlin-toolkit:readium-shared:3.1.2`, `readium-streamer:3.1.2`, and `coreLibraryDesugaring` (`desugar_jdk_libs:2.1.4`).
  - Implemented `ReadiumEpubEngine` (`AssetRetriever` + `DefaultPublicationParser` + `PublicationOpener`) backing `EpubContainerSource` as the primary parser in `NativeEpubParser.parseEpub` (handling EPUB 2/3 reading order, nested Nav/NCX TOCs, metadata, and automatic IDPF/Adobe font de-obfuscation before native WOFF1-to-SFNT conversion) with automatic `ZipFile` fallback.
- **Built-in Default Read Action (`DetailScreen`):**
  - Observed `readerThemeSettings` reactively to display `"Read"` / `"Read Vol. X"` by default for entries with linked local EPUBs regardless of `showExternalLaunchButton`, opening the built-in reader on tap and external reader on long-press.
- **Instant Batch Import, Flattened Picker & Lossless Reader URIs (`LocalBookTreeScanner`, `LocalBookPickerScreen`, `OmniTrackNavigation`, `PreferenceManager`, `HomeViewModel`):**
  - Isolated picker folder storage (`pickerFolderUri` / `pickerFolderName`), parallelized folder traversal (6 workers), batched DB upserts with 2-worker streaming `ZipInputStream` background cover extraction (`extractCoverOnlyFast`), flattened `LazyColumn` rows (`PickerListRow`), and switched `Routes.reader` URI arguments to URL-safe Base64 with SAF tree-URI fallback.
