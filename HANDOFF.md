# Handoff

> Generated: 2026-12-12T22:57:37Z  
> Project: OmniTrack / OmniTrack+ (`c:\Users\M7 Surface\Documents\Antigravity\Tracker`)  
> Session summary: Shipped smoothness/performance releases (`v1.1.2`, `v1.1.3`) and Back-navigation/scroll-preservation fix (`v1.1.4`) to Dev & Public, resolved Moon+ Reader Pro Google Drive SAF limitations via local FolderSync (`MoonSync`), ran a calibrated DEX bytecode audit for Android ART's 16,384-instruction ceiling, created a standalone ADB log capture script, and cataloged all remaining bugs, Chimanew Bridge improvements, and ART splits for the next release cycle.

---

## Goal

Maintain, bug-fix, and optimize **OmniTrack** (Public: `ExZyO/OmniTrack`, `com.omnitrack.app`) and **OmniTrack+** (Dev: `ExZyO/OmniTrack-Dev`, `com.omnitrack.plus` / `com.omnitrack.plus.debug`), an Android Jetpack Compose unified media tracker supporting Anime, Manga, Light Novels/Web Novels, Shows, Movies, Books, Comics, Visual Novels, Games, and Fanfiction.

The immediate next milestone is shipping the next Dev build (and then Public `v1.1.5` once the user verifies on device) containing:
1. All 3 remaining verified UI/artwork bugs (missing "Default" art option, "Use Cover" banner layout mismatch on Details, and Home/Discover `DailyCriticsPickCard` truncation).
2. Chimanew Bridge UX overhaul (`UntrackedChimanewSheet` visual context + optional auto-import toggle for new Chimanew library additions).
3. Sync, startup, and diagnostics polish (per-source artwork waterfall debug logs, Moon+ sync deduplication, skipping Chimanew checks on Moon+/local EPUB books, surfacing Moon+ folder read errors on Details pull-to-refresh).
4. Splitting the remaining methods above Android ART's 16,384 DEX instruction compiler ceiling (starting with `DetailViewModel.loadRecommendationsAndReviews` so Release hits **0** methods > 16,384, plus the 6 remaining Debug UI composables > 16,384).

---

## Project Details & Technical Stack

- **Workspace root:** `c:\Users\M7 Surface\Documents\Antigravity\Tracker`
- **Dev Repo (`origin`):** `https://github.com/ExZyO/OmniTrack-Dev.git`, branch `main` at `d8e9ee0` (`Latest release: v1.0.2-b328`). Pushes to `main` trigger `.github/workflows/build-apk.yml` which builds **both** Release (`OmniTrackPlus-<tag>.apk`) and Debug (`OmniTrackPlus-<tag>-debug.apk`), verifies `assets/dexopt/baseline.prof`, and publishes a GitHub Release.
- **Public Repo:** `https://github.com/ExZyO/OmniTrack.git`, branch `main` at `690759a` (`Latest release: v1.1.4`). Builds **Release only** (`OmniTrack-<tag>.apk` + `version.json`) on `push: tags: ["v*"]` or `workflow_dispatch`.
- **Android / Kotlin Stack (`gradle/libs.versions.toml` & `app/build.gradle.kts`):**
  - AGP `8.13.2`, Kotlin `2.1.10`, KSP `2.1.10-1.0.30`, Compile/Target SDK `35`, Min SDK `26`, Java `17`
  - Jetpack Compose BOM `2025.02.00`, Material 3 `1.3.1`, Navigation Compose `2.8.7`, Activity Compose `1.10.0`, Lifecycle `2.8.7`
  - Room `2.6.1` (SQLite WAL), DataStore Preferences `1.1.1`, WorkManager `2.10.0`
  - Coil 3 `3.1.0` (`coil-compose`, `coil-network-okhttp`, `coil-gif`), OkHttp `4.12.0`, Haze `1.3.1`, Media3 `1.5.1`, Jsoup `1.18.3`, Reorderable `2.4.3`, `kotlinx-collections-immutable` `0.3.8`, `androidx.profileinstaller` `1.4.1` (`app/src/main/baseline-prof.txt`)
- **Test Device:** Samsung Galaxy S24 Ultra (`SM-S928B`, `1440x3120`), connected via Wireless Debugging (`adb-R3CX501A84A-Dx3QYQ._adb-tls-connect._tcp`). `adb.exe` path: `"$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"`.
- **Standalone User Log Script:** `C:\Users\M7 Surface\Downloads\Capture_OmniTrack_Logs.bat` (auto-discovers `adb.exe` & Wireless Debugging mDNS, lets user pick Dev Debug / Dev Release / Public Release / Public Debug, maximizes & clears logcat, force-stops & cold-launches, saves PID-filtered UTF-8 `.txt` to Downloads with summary).
- **Moon+ Reader Pro Reference Assets:** `C:\Users\M7 Surface\Documents\Antigravity\Moon Reader` (contains APK & `decompiled_src` reference).

### Dual-Repo Promotion Rules (Dev -> Public)
These **5 Dev-vs-Public files** MUST NEVER be overwritten with Dev branding when promoting to `ExZyO/OmniTrack`:
1. `app/build.gradle.kts` (`com.omnitrack.plus` / `"OmniTrack+"` vs `com.omnitrack.app` / `"OmniTrack"`)
2. `.github/workflows/build-apk.yml` (Dev triggers on `main` push, Release+Debug; Public triggers on `v*` tag push, Release only, fallback `TAG="v1.1.4"`)
3. `README.md`
4. `.github/ISSUE_TEMPLATE/config.yml`
5. `version.json` (Dev only; Public generates `version.json` inside CI release assets)

**Exact Public promotion workflow:**
```powershell
git -c http.sslBackend=openssl fetch https://github.com/ExZyO/OmniTrack.git main
git checkout -B public-v1.1.5 FETCH_HEAD
git checkout main -- RELEASE_NOTES.md <exact changed source files>
# Bump fallback TAG="v1.1.4" -> TAG="v1.1.5" in Public .github/workflows/build-apk.yml
git diff --stat FETCH_HEAD   # MUST touch zero Dev-only branding files!
# Commit with message "OmniTrack v1.1.5\n\n<RELEASE_NOTES.md>", tag v1.1.5
git -c http.sslBackend=openssl push https://github.com/ExZyO/OmniTrack.git public-v1.1.5:main
git -c http.sslBackend=openssl push https://github.com/ExZyO/OmniTrack.git v1.1.5
git checkout main
git branch -D public-v1.1.5
```

---

## Current State

### Working (Completed & Verified in This Session)
- **`v1.1.2` (Smoothness & Coil Bounds):** Unconditional bounded Coil 3 decoding (`Scale.FILL` + `Precision.INEXACT` via `ArtworkRequestHelper`, TMDb `w1280` cap for Home/Discover hero backdrops while keeping `/original/` on Details & Fullscreen viewer), `@Immutable` `HomeDashboardState` + `HomeHeroCarouselSection`, `androidx.profileinstaller` + `baseline-prof.txt`. Verified **0** `GraphicBufferAllocator` 4K spikes in ADB logcat.
- **`v1.1.3` (Startup Lock, Composable Splits, Hardcover 429 Pacing):**
  - Parallel `NetworkClient.getClient(...).cache?.initialize()` warmup in `OmniTrackApplication.onCreate()` eliminated the 228–239 ms 13-thread `okhttp3.internal.cache.DiskLruCache.initialize()` stall.
  - Split oversized composables (`DiscoverView` 26,938 -> split, `DetailScreen$14` 20,512 -> split, `HomeScreen`, `HomeDashboardView`) and added `DetailScreenKt**` to `baseline-prof.txt`.
  - Serialized Hardcover calls in `NetworkPacer` (`Semaphore(1)`, `1150 ms`, `notifyHardcoverRateLimited`), added HTTP `429` `Retry-After` single retry in `HardcoverApiClient.executeGraphQl`, serialized `CoverAutoHealManager` (`Semaphore(1)` + `250 ms` spacing), and batched Room writes via 2-second debounced `MediaDao.updateMediaList`.
  - Verified on real Release APK (`dev_b325_release_logcat.txt`): **0** `GraphicBufferAllocator`, **0** `Long monitor contention`, **0** `exceeds compiler`, **0** `Davey` / dropped frames, **0** `http=429`, `ProfileInstaller: Installing profile for com.omnitrack.plus`.
- **`v1.1.4` (Back Navigation & Scroll Position Preservation — commits `121ce87` / `d8e9ee0` Dev, `690759a` Public):**
  - Hoisted `currentNavDestination`, `pendingLibraryTabKey`, `savedLibraryTabKey`, `savedLibraryPageIndex`, `isLibrarySearchVisible`, `librarySearchQuery`, `libraryDebouncedSearchQuery`, `discoverBrowseListState`, `discoverGridState`, `historyListState`, and `settingsScrollState` into `HomeViewModel`.
  - Removed the racing `savedDestName` `LaunchedEffect`s in `HomeScreen.kt`.
  - Guarded `DiscoverBrowseFeedSection`'s `LaunchedEffect(selectedFilter, discoverSettings.layoutStyle)` with `discoverLastResetFilter` / `discoverLastResetLayout` so returning from Details no longer calls `scrollToItem(0)`.
  - Confirmed fixed on device (`omnitrack_diagnostics_20261208_132239 - Copy.txt`).
- **Moon+ Reader Pro Sync (User Setup):** User configured **FolderSync** (`To left folder`: Google Drive `/Books/.Moon+/` -> Local `/storage/emulated/0/Sync/MoonSync/`, 30-min interval, encryption OFF) and linked `Internal Storage -> Sync -> MoonSync` in OmniTrack. Verified in `omnitrack_dev_debug_20261208_181221.txt`: zero `docs.storage` errors, unpacked `.mrpro` / `mrbooks.db`, `"Applied Moon+ organization: 42 items -> Categories, 15 items across 9 groups -> Library Groups (allLocal=63)"`.
- **Workspace Hygiene:** Clean `main` working tree (`d8e9ee0`). All local Gradle caches (`%USERPROFILE%\.gradle`, `.gradle`, `build`, `app\build`) deleted.

### Broken / Remaining Backlog (Verified Root Causes)

1. **Artwork Picker — "Default" Option Disappears After Manual Selection**
   - `DetailViewModel.updateCover` (`app/src/main/java/com/omnitrack/app/ui/screens/detail/DetailViewModel.kt:6471-6495`) overwrites **both** `coverUrl = newCoverUrl` AND `customCoverPath = newCoverUrl`, permanently destroying the original source cover URL. Calling `resetCover` (`DetailViewModel.kt:6564-6575`) only clears `customCoverPath = null`, leaving the overwritten URL stuck as the new "default".
   - `ArtworkWaterfallRepository.mergeAndEmit` (`app/src/main/java/com/omnitrack/app/data/artwork/ArtworkWaterfallRepository.kt:204-208`) replaces `"Default"` in `accumulated[cand.url]` whenever any online provider returns the same URL (`if (prev == null || (cand.sourceName != "Default" && prev.sourceName == "Default"))`).

2. **Details Page — "Use Cover" Banner Forces Big-Cover UI (No Banner) While Home Hero Shows It**
   - `DetailScreen.hasAuthenticDetailBanner` (`app/src/main/java/com/omnitrack/app/ui/screens/detail/DetailScreen.kt:4516-4526`) returns `normBanner != normEffCover && normBanner != normItemCover`.
   - When the user taps **Use Cover** in the Banners tab (`ArtworkPickerBottomSheet.kt:870-871` calls `onBannerSelected(currentCoverUrl)`) or sets `artworkRole = "COVER_AS_BANNER"`, `backdropTargetUrl` equals `effectiveCover`/`item.coverUrl`, so `hasAuthenticDetailBanner` returns `false` and `DetailScreen` drops into centered big-cover UI with no banner. Meanwhile `ArtworkModelResolver.preferredBanner` (`ArtworkModelResolver.kt:109-118`) returns `customBannerPath` / `preferredCover` unconditionally, so Home Hero displays it.

3. **Home & Discover — `"Daily Critics' Pi..."` and Title Truncation**
   - `DiscoverEnhancements.kt:285-323` (`DailyCriticsPickCard`, rendered on both Discover and Home via `HomeDashboardView.kt:1313`) squeezes a middle `Column(Modifier.weight(1f))` between a `74.dp` poster and the `+ Library` / `Open` button.
   - Line 290 clamps `"DAILY CRITICS' PICK · ${mediumLabel.uppercase()}"` (`letterSpacing = 1.sp`) to `maxLines = 1, overflow = TextOverflow.Ellipsis` alongside the star rating, truncating to `"DAILY CRITICS' Pi..."`.
   - Line 316 clamps `item.title` to `maxLines = 1, overflow = TextOverflow.Ellipsis`, truncating titles mid-word.

4. **Chimanew Bridge — "Unlinked in OmniTrack" Sheet UX & Optional Auto-Import**
   - `UntrackedChimanewSheet` (`app/src/main/java/com/omnitrack/app/ui/screens/detail/components/ChimanewBridgeSheets.kt:212-340`) only shows `"${current.title} · Ch. ${current.highestChapterRead.toInt()} read"` (`maxLines = 1`) and a pre-filled search box—it does **not** render `current.coverUrl`, `current.sourceName`, `current.totalChapters`, `current.categories`, or a browsable list/selector of untracked entries.
   - `ChimanewBridgeManager.applyParsedLibrary` (`app/src/main/java/com/omnitrack/app/data/chimanew/ChimanewBridgeManager.kt:430-515`) puts all unmatched Chimanew titles into `untrackedEntries`; user wants an optional toggle in Chimanew Bridge settings (`ChimanewBridgeSettingsScreen.kt` + `PreferenceManager.chimanewBridgeSettings`) to automatically add new Chimanew library titles straight into OmniTrack with their progress, total chapters, status, and categories.

5. **Sync, Startup & Diagnostics Polish**
   - **Per-source artwork debug logs:** `ArtworkWaterfallRepository.searchArtworkCandidates` (`ArtworkWaterfallRepository.kt:243-480`) catches exceptions/timeouts silently with zero `AppLogger` lines, so live Debug logcats cannot verify which art sources succeeded, returned empty, or timed out.
   - **Moon+ sync 3x duplication:** `omnitrack_dev_debug_20261208_181221.txt` showed `MoonReaderSyncParser.syncFromMoonFolder` firing 3 times within ~6 seconds (`18:12:11`, `18:12:14`, `18:12:16`)—needs coalescing/in-flight deduplication (e.g., `NetworkPacer.coalesce` or cooldown mutex).
   - **Skip Chimanew on Moon+ / local EPUB novels:** `DetailViewModel.pullToRefreshDetails` (`DetailViewModel.kt:7002`) & `autoSyncOnDetailsOpen` query Chimanew for all `MediaType.NOVEL` entries even when imported from Moon+ Reader / local EPUBs (skip when entry has local EPUBs and `chimanewMangaId == null`).
   - **Surface Moon+ folder read errors on pull-to-refresh:** `DetailViewModel.pullToRefreshDetails` (`DetailViewModel.kt:7048-7086`) ignores `MoonSyncResult.sourceSummary` when `matchedBooks == 0`, silently toasting `"Up to date"` on folder read errors.
   - **Coil `DiskLruCache` 243 ms startup check:** `OmniTrackApplication.kt:66-72` already warms `diskCache?.openSnapshot(...)` in parallel, though `dev_b326_bugs_logcat.txt` saw one `waiters=0` `243 ms` contention on `coil3.disk.DiskLruCache.initialize()`. Verify if moving/sequencing warmup eliminates it or if it's minor.
   - *(Optional Public Moon+ convenience discussed, not yet committed by user: persistent single-file `books.sync`/`cloud.backup` link via `OpenDocument`, and/or native WebDAV/Dropbox sync.)*

6. **Android ART 16,384 DEX Instruction Limit Splits (Calibrated `v1.0.2-b328` DEX Audit)**
   - **Release APK OVER 16,384 (1 method total):**
     - `Lq9/q6;->invokeSuspend` (`16,880` units, `regs=193`) = `DetailViewModel$loadRecommendationsAndReviews$1.invokeSuspend` (`20,508` in Debug).
     - Only 2 other Release methods `>= 10,000`: `Lr9/r5;->a` (`13,955`) and `Lr9/xd;->d` (`10,811`).
   - **Debug APK OVER 16,384 (6 additional UI composables):**
     - `DetailFanficTrackingSectionKt.DetailFanficTrackingSection` (`29,882`)
     - `UserProfileSheetKt$UserProfileSheet$5.invoke` (`23,980`)
     - `LocalBooksSettingsScreenKt.LocalBooksSettingsScreen` (`18,552` — logged repeatedly in live Debug captures)
     - `CustomEntryEditorSheetKt$CustomEntryEditorSheet$1.invoke` (`17,916`)
     - `FanficImportSheetKt$FanficImportSheet$5$1.invoke` (`16,948`)
     - `DetailCommentsSectionKt.DetailCommentsSection` (`16,624`)
   - **Debug Near-Limit Watchlist (`12,000–15,800`, passes in Release today):**
     - `VolumeChapterDetailSheet$8` (`15,744`), `VisualPresentationScreen` (`15,440`), `LibraryGroupDetailScreen` (`15,128`), `PosterCustomizationSheet$1` (`15,121`), `DetailGameTrackingSection` (`14,820`), `DetailVnRoutesSection` (`14,596`), `ChimanewLibrarySheet$13$4` (`13,872`), `DetailComicTrackingSection` (`13,484`), `DetailBookTrackingSection` (`12,668`), `MediaCard` (`12,420`), `BackupRestoreSheet$4` (`12,405`).
   - **Debug Lower Watchlist (`10,000–11,500`):**
     - `DetailGenresTagsSection` (`11,431`), `DiscoverSearchHeaderAndFilters` (`11,397`), `GameEntryDetailSheet$2` (`11,364`), `HistoryView` (`11,214`), `VnRouteDetailSheet$2` (`11,062`), `ReleaseCalendarScreen` (`10,825`), `HomeCustomizerSheet$3` (`10,663`), `TrackerSyncEngine$importTraktLibrary$3` (`10,324`), `ChimanewBridgeSettingsScreen` (`10,317`), `ContinueTrackingCard` (`10,106`).

---

## Files in Play

| File | Why It Matters |
|------|---------------|
| `app/src/main/java/com/omnitrack/app/ui/screens/detail/DetailViewModel.kt` | `updateCover` (`:6471`) overwrites `coverUrl`; `pullToRefreshDetails` (`:6985-7090`) runs Chimanew on Moon+ novels & hides Moon+ errors; `loadRecommendationsAndReviews` (`20,508` Debug / `16,880` Release) is the sole Release method > 16,384 |
| `app/src/main/java/com/omnitrack/app/ui/screens/detail/DetailScreen.kt` | `hasAuthenticDetailBanner` (`:4516-4526`) rejects `COVER_AS_BANNER` / cover-matching custom banners; `ArtworkPickerBottomSheet` call site (`:3715-3778`) |
| `app/src/main/java/com/omnitrack/app/ui/components/ArtworkPickerBottomSheet.kt` | Banners tab "Use Cover" button (`:870-886`) calls `onBannerSelected(currentCoverUrl)`; `"Default"` cover filter logic (`:300-312`) |
| `app/src/main/java/com/omnitrack/app/data/artwork/ArtworkWaterfallRepository.kt` | `mergeAndEmit` (`:192-214`) overwrites `"Default"` key on URL collision; `launchProvider` (`:243-480`) needs per-source `AppLogger` logging |
| `app/src/main/java/com/omnitrack/app/data/artwork/ArtworkModelResolver.kt` | `preferredBanner` (`:109-118`) handles `COVER_AS_BANNER` for Home Hero (reference for aligning Details behavior) |
| `app/src/main/java/com/omnitrack/app/ui/screens/home/views/DiscoverEnhancements.kt` | `DailyCriticsPickCard` (`:281-355`) clamps header badge (`:290`) and title (`:316`) to `maxLines = 1` |
| `app/src/main/java/com/omnitrack/app/ui/screens/detail/components/ChimanewBridgeSheets.kt` | `UntrackedChimanewSheet` (`:212-340`) needs cover/source/chapters/categories display and browsable list UX |
| `app/src/main/java/com/omnitrack/app/ui/screens/settings/ChimanewBridgeSettingsScreen.kt` | Settings UI for adding optional auto-import toggle + `UntrackedChimanewSheet` callbacks (`:484-587`) |
| `app/src/main/java/com/omnitrack/app/data/chimanew/ChimanewBridgeManager.kt` | `applyParsedLibrary` (`:430-529`) routes unmatched Chimanew entries to `untrackedEntries`; add optional auto-import path here |
| `app/src/main/java/com/omnitrack/app/data/localbooks/MoonReaderSyncParser.kt` | `syncFromMoonFolder` (`:212-391`) needs concurrent-call deduplication/coalescing; `parseMrproZip` (`:575-660`) |
| `app/src/main/java/com/omnitrack/app/ui/screens/settings/LocalBooksSettingsScreen.kt` | `LocalBooksSettingsScreen` (`18,552` Debug) exceeds ART 16k limit; split into section composables |
| `app/src/main/java/com/omnitrack/app/OmniTrackApplication.kt` | Parallel startup warmups (`CoverCache`, Coil `DiskCache`, OkHttp `DiskLruCache` at `:63-80`) |
| `app/src/main/java/com/omnitrack/app/ui/screens/home/HomeViewModel.kt` | Hoisted nav destination & scroll states shipped in `v1.1.4` (`:210-232`) |
| `app/src/main/java/com/omnitrack/app/ui/screens/home/HomeScreen.kt` | Delegates `HomeScreenUiModalState` nav/tab/search state to `HomeViewModel` (`v1.1.4`) |
| `app/src/main/java/com/omnitrack/app/ui/screens/home/views/DiscoverView.kt` | Uses hoisted `discoverGridState` / `discoverBrowseListState` + guarded reset (`v1.1.4`) |
| `app/src/main/java/com/omnitrack/app/ui/screens/home/views/HistoryView.kt` | Uses hoisted `historyListState` (`v1.1.4`) |
| `app/src/main/java/com/omnitrack/app/ui/screens/home/views/SettingsView.kt` | Uses hoisted `settingsScrollState` (`v1.1.4`) |
| `app/src/main/java/com/omnitrack/app/data/network/NetworkPacer.kt` | Per-provider semaphores + Hardcover `1150 ms` / `429` cooldown (`v1.1.3`) |
| `app/src/main/java/com/omnitrack/app/data/enrichment/HardcoverApiClient.kt` | Single-retry `Retry-After` handling on HTTP `429` (`v1.1.3`) |
| `app/src/main/java/com/omnitrack/app/data/artwork/CoverAutoHealManager.kt` | `Semaphore(1)` + `250 ms` spacing + 2-second debounced `updateMediaList` batch Room persist (`v1.1.3`) |
| `app/src/main/baseline-prof.txt` | Profgen baseline profile rules (includes `HomeScreenKt**`, `HomeDashboard**`, `DiscoverViewKt**`, `DetailScreenKt**`) |
| `RELEASE_NOTES.md` | Release notes for GitHub Releases (must have User-Friendly + Technical Details + Beta warning, no emojis) |
| `.github/workflows/build-apk.yml` | Dev CI workflow (differs from Public's tag-triggered workflow) |
| `app/build.gradle.kts` | Dev branding (`com.omnitrack.plus` / `OmniTrack+`); differs from Public (`com.omnitrack.app` / `OmniTrack`) |
| `C:\Users\M7 Surface\Downloads\Capture_OmniTrack_Logs.bat` | User's standalone double-click ADB log capture utility |

---

## What Has Been Tried (and Why It Failed / Environment Gotchas)

### 1. Local Gradle Builds (`./gradlew`)
- **What:** Running Gradle locally to verify Kotlin compilation.
- **Why it failed / ruled out:** User explicitly prohibits building APKs locally or keeping Gradle caches on disk (`%USERPROFILE%\.gradle`, `.gradle`, `build`, `app\build`). All builds MUST run on GitHub Actions CI. Use Python string/comment-aware brace-balance checks locally before pushing.

### 2. Plain `git push` / `git fetch` on Windows
- **What:** Running `git push origin main` or `git fetch` directly.
- **Why it failed:** Windows `schannel` TLS backend fails with `fatal: unable to access 'https://github.com/...': schannel: SEC_E_UNTRUSTED_ROOT (0x80090325)`.
- **Fix:** Always pass `-c http.sslBackend=openssl` (e.g. `git -c http.sslBackend=openssl push origin main`). This keeps full TLS certificate validation using Git's OpenSSL CA bundle (never disable `sslVerify`).

### 3. Restoring Active Tab in `HomeScreen` via `rememberSaveable` + `LaunchedEffect`
- **What:** Saving `currentNavDestination` into `savedDestName` via `LaunchedEffect(modalState.currentNavDestination)` and restoring in `LaunchedEffect(Unit)`.
- **Why it failed:** When `Routes.HOME` recomposed after popping back from `Detail` or `Settings` sub-screens, `remember { HomeScreenUiModalState() }` initialized to `HOME`, and `LaunchedEffect(modalState.currentNavDestination)` ran **before** `LaunchedEffect(Unit)` in the same frame, overwriting `savedDestName` to `"HOME"`.
- **Fix (shipped in `v1.1.4`):** Hoisted active tab and scroll states directly into `HomeViewModel`.

### 4. Linking Google Drive `.Moon+` Folder via MiXplorer / Samsung My Files
- **What:** Picking a Google Drive `.Moon+` folder through MiXplorer/My Files in Local Books settings.
- **Why it failed:** Android logged `E ActivityThread: Failed to find provider info for com.google.android.apps.docs.storage` on every `contentResolver.query`, causing `MoonReaderSyncParser.syncFromMoonFolder` to abort with 0 books matched. Also confirmed via Google OAuth policy: free `drive.file` scope does NOT grant folder-level read access to files created by other apps, and `drive.readonly` requires a paid annual CASA security audit (`$500–$5,400+/yr`).
- **Fix:** User now uses **FolderSync** (`To left folder`: Drive `/Books/.Moon+/` -> `/storage/emulated/0/Sync/MoonSync/`, encryption OFF). Also note: never link a folder containing an 11 GB `.mrpro` archive because `ZipInputStream` scans linearly.

### 5. PowerShell 5.1 & ADB Environment Gotchas
- Shell is **Windows PowerShell 5.1**: no `&&` or `||` (use `;` and `$?`); `Select-String -Path "...\**\*.kt"` does **not** recurse (use `Get-ChildItem -Path ... -Recurse -Filter *.kt | Select-String`); avoid complex inline `python -c "..."` quoting (use `@' ... '@ | python -` heredoc).
- `adb` is not on default `PATH`; use `"$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"`.
- **Debug vs Release testing:** Use **Debug + Wireless Debugging** (`com.omnitrack.plus.debug`) for readable names, API/source checks, and compiler-limit warnings; use **Release** (`com.omnitrack.plus`) for real R8 + Profgen AOT frame timings (Debug's `-Xcheck:jni` exaggerates `Davey!` frame times 2–3x).

---

## Current Best Theory

All remaining bugs have **already been root-caused in code** (zero guesswork needed) and can be fixed cleanly in 3 modular batches before a single Dev CI push:
- **Batch 1 (UI & Artwork Bugs + Art Source Logging):** Low-risk, surgical edits to `DetailViewModel.kt`, `DetailScreen.kt`, `ArtworkPickerBottomSheet.kt`, `ArtworkWaterfallRepository.kt`, and `DiscoverEnhancements.kt`.
- **Batch 2 (Chimanew Bridge UX + Moon+ Sync Polish):** Overhaul `UntrackedChimanewSheet` (following Frameless Pure-AMOLED Editorial grammar — show cover, source, chapters, categories, and a browsable list), add optional auto-import toggle in `ChimanewBridgeSettingsScreen` + `ChimanewBridgeManager` + `PreferenceManager`, coalesce `MoonReaderSyncParser.syncFromMoonFolder`, skip Chimanew on local-EPUB/Moon+ novels without `chimanewMangaId`, and surface Moon+ folder errors on pull-to-refresh.
- **Batch 3 (ART 16,384-Instruction Splits):** Split `DetailViewModel.loadRecommendationsAndReviews` first (brings Release APK to **0** methods > 16,384!), then split the 6 Debug > 16,384 UI composables (`DetailFanficTrackingSection`, `UserProfileSheet`, `LocalBooksSettingsScreen`, `CustomEntryEditorSheet`, `FanficImportSheet`, `DetailCommentsSection`). Re-verify with the Python DEX bytecode scanner on the CI-built `v1.0.2-b<next>` APKs.

---

## Next Steps

1. **Ask the user which batch(es) to start with** (or start Batch 1 right away if they say "fix everything" / "start"):
   - **Batch 1 — Remaining UI & Artwork Fixes + Art Source Logs:**
     - `DetailViewModel.kt:6471-6495` (`updateCover`): stop overwriting `coverUrl = newCoverUrl`; only set `customCoverPath = newCoverUrl` (preserving original `coverUrl` so `Default` and `resetCover` always work).
     - `ArtworkWaterfallRepository.kt:204-208` (`mergeAndEmit`): keep `"Default"` intact (or track `defaultCoverUrl` separately in `ArtworkPickerBottomSheet`) so online providers returning the same URL don't erase the `"Default"` card.
     - `DetailScreen.kt:4516-4526` (`hasAuthenticDetailBanner`): return `true` when `item.artworkRole == "COVER_AS_BANNER"` or when `item.customBannerPath` is explicitly set (non-blank, `!= "NONE"`). Also check `ArtworkPickerBottomSheet.kt:870-879` so Banners tab "Use Cover" sets `COVER_AS_BANNER` cleanly (or works identically with both).
     - `DiscoverEnhancements.kt:281-355` (`DailyCriticsPickCard`): remove `maxLines = 1` truncation on the `"DAILY CRITICS' PICK · <MEDIUM>"` eyebrow and `item.title` (allow wrapping / rework header + action button placement so neither clips on phone widths).
     - `ArtworkWaterfallRepository.kt:243-480` (`launchProvider`): add concise `AppLogger.d("ArtworkWaterfall", ...)` per-provider logs (provider name, candidate count, timeout/error) for live Wireless Debugging verification.
   - **Batch 2 — Chimanew Bridge UX + Moon+ Sync Polish:**
     - `ChimanewBridgeSheets.kt:212-340` (`UntrackedChimanewSheet`): redesign using Frameless Pure-AMOLED Editorial grammar to show cover thumbnail (`current.coverUrl`), source name (`current.sourceName`), progress (`highestChapterRead` / `totalChapters`), categories (`current.categories`), and a browsable selector/list of untracked titles instead of a blind search bar.
     - `PreferenceManager` + `ChimanewBridgeSettingsScreen.kt` + `ChimanewBridgeManager.kt:430-529`: add an optional setting (default OFF or user-chosen) to auto-import new Chimanew library titles into OmniTrack with chapters, total chapters, status, and categories.
     - `MoonReaderSyncParser.kt:212-391`: coalesce concurrent `syncFromMoonFolder` calls (in-flight lock/dedup + short cooldown) so startup/resume doesn't run 3x in 6 seconds.
     - `DetailViewModel.kt:7001-7089`: skip Chimanew check on `MediaType.NOVEL` entries that have linked local EPUBs and no `chimanewMangaId`; surface `MoonSyncResult.sourceSummary` error message in `pullToRefreshDetails` when folder reading fails instead of `"Up to date"`.
   - **Batch 3 — Android ART 16,384-Instruction Splits:**
     - Split `DetailViewModel.loadRecommendationsAndReviews` (`DetailViewModel.kt`) into per-media-type helper methods -> verify **0** Release methods > 16,384.
     - Split the 6 Debug > 16,384 composables (`DetailFanficTrackingSection`, `UserProfileSheet`, `LocalBooksSettingsScreen`, `CustomEntryEditorSheet`, `FanficImportSheet`, `DetailCommentsSection`) into top-level section composables.
2. **Pre-push local verification (NO Gradle):** Run a Python string/comment-aware brace-balance check (`depth == 0`) on all modified `.kt` files.
3. **Commit & push to Dev (`origin main`) via OpenSSL:**
   ```powershell
   git add <explicit files — NEVER add HANDOFF.md!>
   git commit -m "..."
   git -c http.sslBackend=openssl push origin main
   ```
   If the user asks for the diff file, run:
   ```powershell
   git show HEAD --output="C:\Users\M7 Surface\Downloads\commit_diff.txt"
   ```
4. **Watch Dev CI (`gh run watch <id> --exit-status`)** and, after Batch 3, download the CI-built Debug & Release APKs to artifact `scratch/` and re-run the Python DEX `code_item.insns_size` parser to confirm **0** Release methods > 16,384 and **0** Debug methods > 16,384 (then delete `scratch/`).
5. **Verify on device** using Wireless Debugging / `Capture_OmniTrack_Logs.bat`, and only after user confirms, promote clean `v1.1.5` to Public (`ExZyO/OmniTrack`) with dual User-Friendly + Technical Details `RELEASE_NOTES.md` (no emojis).

---

## Key Constraints, Rules & Style Guidelines

- **Communication Style (`user_global` — STRICT):** Always write chat updates, changelogs, feature summaries, bug explanations, and progress reports in **plain, everyday, non-technical user-experience language** (what the user sees, taps, and experiences). Do **NOT** include file paths, class/function/variable names, commit hashes, line numbers, or developer jargon in chat replies unless the user explicitly asks for technical details.
- **`RELEASE_NOTES.md` Exception:** Must include **BOTH** a detailed **User-Friendly** section and a detailed **Technical Details** section, keep the `### BETA & EXPERIMENTAL WARNING — USE AT YOUR OWN RISK` header at the top, and **NEVER include emojis** in `RELEASE_NOTES.md` or commit messages.
- **UI Design Grammar (Memory `#3`):** Strict **Frameless Pure-AMOLED Editorial** style: `#000000` canvas, borderless horizontal underline tabs (`2dp` `AccentGold` active bar), flat hairline list rows (`0.5dp` white 8% dividers), quiet borderless `8dp` translucent buttons (white 8% fill), `AccentGold` (`#E2B747`) primary accent, `AccentJade` (`#22D37C`) ONLY for watched/library checkmarks. Never use pill/capsule chips, boxed row cards, or random blue/rainbow accents.
- **Interactive HTML Previews (Memory `#4`):** Offer interactive HTML previews before major new UI screens; work in phases; hold off on pushing/building until requested.
- **Zero Local Builds:** NEVER run `./gradlew` locally and never leave `.gradle`, `build`, `app/build`, or `%USERPROFILE%\.gradle` on disk. Use GitHub Actions CI exclusively.
- **GitHub Secrets Pre-Notice (Memory `#7`):** Always notify the user with exact setup instructions and wait BEFORE pushing/building whenever a feature needs a new GitHub Secret or OAuth Client ID.
- **Permanent Code Quality Rules (Memories `#6`, `#8`, `#9`, `#10`):**
  - Never truncate badge/eyebrow labels or titles to `maxLines = 1` inside narrow card columns (`#8`).
  - Always persist active tab and scroll positions across Back navigation in `HomeViewModel` / `rememberSaveable` (`#6`, `#9`).
  - Keep every `@Composable` and `ViewModel` method well under ART's 16,384 DEX instruction ceiling (`#10`).
- **Scratch File Hygiene:** `HANDOFF.md` is NOT in `.gitignore`. **NEVER `git add -A` while `HANDOFF.md` exists in the repo root** — either delete `HANDOFF.md` once this new session has read it or stage files explicitly.

---

## Memory Pointers

Persistent Memory MCP (`persistent-memory_persistent-memory`) records for project `tracker` (and global):
- **`#11`** — *Next Week Bug Fixes and ART Optimization Todo List* (complete backlog including Chimanew Bridge UX & auto-import)
- **`#10`** — *Keep Composables and Methods Under ART 16k Instruction Limit*
- **`#9`** — *Preserve Active Tab and Scroll Position on Back Navigation*
- **`#8`** — *Never Truncate Labels or Titles on Tight Cards*
- **`#7`** — *Always notify user before building when adding new GitHub Secrets or OAuth Client IDs* (global)
- **`#6`** — *Settings Nested Back-Navigation Persistence Rule*
- **`#4`** — *OmniTrack Communication & Phase Workflow*
- **`#3`** — *OmniTrack Frameless Pure-AMOLED UI Grammar*

Useful memory lookups at session start:
- `list_recent_memories(limit=15)`
- `search_memories(query="todo")`
