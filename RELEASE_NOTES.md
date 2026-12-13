### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Moon+ Reader Pro sync, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Built-in "Read" Button by Default:** When the built-in reader is enabled by default, Details pages for local books now show a clean **Read** (or **Read Vol. X**) button instead of *"Read in Moon+ Reader"*, even if external app buttons are turned off. Tap to open in OmniTrack's built-in reader, or press and hold to open in an external reader.
- **Instant Local Book Import & Zero UI Freezes:** Fixed the multi-second screen freeze and slow importing inside the **Add Local Books** folder browser:
  - Importing selected ebooks now finishes almost instantly instead of copying and parsing every chapter of every book upfront—covers load smoothly in the background right afterward, and exact word counts populate automatically when you open a book.
  - Stopped the old background folder auto-scanner from firing behind the scenes when you return from picking a folder in **Add Local Books**, eliminating memory spikes and unwanted auto-imports.
  - Made folder scanning much faster by reading book subfolders in parallel, and flattened the picker list so scrolling and tapping **Select All** stay smooth even with huge folders.
- **Fixed "Permission Denial" When Opening Local EPUBs:** Fixed a navigation link bug that altered storage file addresses on the way into the built-in EPUB reader, and added an automatic folder permission fallback for older linked books.

## Technical Details

- **Instant Batch Import & Background Cover Extraction (`LocalBookTreeScanner`, `NativeEpubParser`):**
  - Removed synchronous full-EPUB disk copies and Jsoup chapter word-count parsing from `importSelectedBooks`; preloaded existing library items and EPUB rows once into hash maps and batched `upsertLocalEpubs` in chunks of 250.
  - Added `NativeEpubParser.extractCoverOnlyFast` streaming only `META-INF/container.xml`, the `.opf` manifest, and the single cover entry via `ZipInputStream` (6 MB cap) on a bounded 2-worker background scope after import returns.
  - Parallelized `scanRootFolderTree` top-level directory traversal across 6 concurrent `Dispatchers.IO` workers and added a `LocalBookTreeScanner.isBusy` guard in `HomeViewModel.onAppResumed`.
- **Zero-Freeze Flattened Picker & Isolated Folder Preference (`LocalBookPickerScreen`, `PreferenceManager`):**
  - Stored the manual picker folder in dedicated `LocalBooksSettings.pickerFolderUri` / `pickerFolderName` fields instead of `folders` so returning from `OpenDocumentTree` never triggers `LocalEpubScanner.autoScanNewEpubsSilently`.
  - Flattened `LocalBookPickerScreen`'s `LazyColumn` into keyed/typed `PickerListRow` items (`FolderHeader`, `SubGroupHeader`, `FileRow`, `FolderDivider`) and marshaled throttled progress callbacks onto `Dispatchers.Main.immediate`.
- **Lossless Reader Route URI Transport (`OmniTrackNavigation`, `NativeEpubParser`):**
  - Switched `Routes.reader` URI arguments to URL-safe Base64 round-trip encoding and added persisted SAF tree-URI fallback resolution in `NativeEpubParser.resolveReadableUri`.
