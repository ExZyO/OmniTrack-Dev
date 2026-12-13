### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Inline Home & Discover Catalog Reordering:** Reorder every Home and Discover shelf (including individual catalog addon shelves) together in one unified drag-to-reorder list, with the separate Home catalog addon section removed.
- **Link Local EPUBs to Fanfiction:** Fanfiction entries now support linking local EPUB files to open directly in your external reader while keeping all per-chapter web links intact.
- **Per-Category Library Filters:** Each Library tab (Manga, Anime, Shows, Movies, Books, etc.) now saves its own independent filters, and Library Settings clearly shows which tab your filters apply to.
- **Single-Episode & Single-Chapter Mark Watched/Read:** Long-pressing any episode or chapter on Details now lets you mark only that single episode or chapter as watched/read (or unwatched/unread) without changing earlier ones. Trackers that support individual episodes (Trakt, SIMKL, MDBList, and Bangumi for Anime/Shows) update just that single episode, while sequential-only trackers (AniList and MyAnimeList) only sync when watched episodes have no gaps so earlier unwatched episodes are never falsely marked watched.
- **Hide Ratings on Unrated Posters:** Added a toggle in Poster Customization and Library Settings to hide poster ratings across Home, Library, Discover, Details, History, and Groups on any title you have not rated yourself.
- **Auto-Bind Toggle & Unbind All Trackers:** Added an Auto-Bind Trackers toggle in Tracker Accounts so opening Details will not silently re-link trackers when disabled, plus Unbind All Trackers buttons both per entry and across your entire library (keeping all local progress, ratings, notes, and files untouched). Also fixed unlinking MDBList on individual entries.
- **Per-Entry Clear Cache:** Added Clear Entry Cache in the Details options menu to wipe cached title logos, artwork, and metadata for just that single entry and immediately reload fresh art without touching any custom cover or banner you picked manually.
- **Auto-Pull & Auto-Push Tracker Controls:** Added separate Auto-Pull from Trackers and Auto-Push to Trackers switches in Tracker Accounts while keeping manual sync buttons available anytime.
- **Full-Resolution Single Cover Viewer & Privacy-Safe Debug Logging:** Opening a single cover full-screen before picking artwork now loads at full resolution (up to 4096x4096), and Debug builds now log safe network request summaries (method, redacted URL with keys/tokens scrubbed, status, and timing, with zero headers, cookies, or bodies).

## Technical Details

- **Unified Shelf Reordering (`PreferenceManager`, `HomeCustomizerSheet`, `HomeDashboardView`):**
  - Added `HOME_UNIFIED_SHELF_ORDER` persistence and `resolveUnifiedHomeShelfIds(...)` to merge built-in Home rows and individual addon catalog shelves (`"addon:<id>"`) into a single drag-to-reorder list and removed the separate Home addon shelves section.
- **Fanfiction Local EPUB Linking (`DetailScreen`, `DetailLocalEpubSection`, `ExternalAppLauncher`, `DetailViewModel`, `LocalEpubScanner`):**
  - Enabled `DetailLocalEpubSection` for `MediaType.FANFICTION` (`showOnlineLinkButton = false` to preserve per-chapter web links), added `MediaType.FANFICTION` to `ExternalAppLauncher` EPUB launch and `getLocalEpubMoveTargets`, and excluded `FANFICTION` from `unlinkOnlineMetadataForLocalEpubs`.
- **Per-Tab Library Filters & Unrated Poster Rating Hiding (`PreferenceManager`, `MainActivity`, `HomeScreen`, `ChimanewLibrarySheet`, `PosterCustomizationSheet`, `MediaCard`, `NuvioRailPosterCard`, `HomeDashboardView`, `DiscoverView`, `DiscoverEnhancements`, `DetailSeriesContent`, `LibraryGroupDetailScreen`, `HistoryView`, `TmdbEntityBrowseScreen`):**
  - Added `CategoryLibraryFilterState` and `PER_TAB_LIBRARY_FILTERS_JSON` map in `PreferenceManager` so `HomeScreen` overlays per-tab status, tri-state filters, categories, trackers, groups-only, and local-EPUB-only filters per tab key (including during search tab counts).
  - Provided `LocalHideUnratedPosterRatings` at root `MainActivity` and gated poster/card/list score badges everywhere on `isUserRated` when enabled.
- **Single-Episode / Single-Chapter Watch & Safe Per-Tracker Sync (`EpisodeWatchedActionSheet`, `DetailSeriesContent`, `DetailFanficTrackingSection`, `DetailViewModel`, `DetailScreen`, `TrackerSyncEngine`):**
  - Added `onToggleSingleOnly` to `EpisodeWatchedActionSheet`, extracted `FanficChapterSingleActionDialog` in `DetailFanficTrackingSection`, fixed `useProgressAsWatchedTruth` to prefer explicit `EpisodeProgressEntity` rows, and added `DetailViewModel.toggleSingleEpisodeWatched` / `toggleSingleFanficChapterRead`.
  - Added `TrackerSyncEngine.pushSingleEpisodeWatched(...)` supporting per-episode Trakt, SIMKL, MDBList, and Bangumi PATCH updates while gating scalar trackers (`AniList`, `MAL`) on contiguous watched prefixes; fixed `pushSimkl` and `pushBangumi` to respect explicit watched rows.
- **Tracker Automation Controls, Unbind All & Per-Entry Cache Clear (`PreferenceManager`, `DetailViewModel`, `TrackerSyncEngine`, `MediaRepository`, `EnrichmentRepository`, `MultiTrackerSheet`, `TrackerAccountsSheet`, `DetailScreen`):**
  - Added `TRACKER_AUTO_BIND_ENABLED`, `TRACKER_AUTO_PULL_ENABLED`, and `TRACKER_AUTO_PUSH_ENABLED` toggles in extracted `TrackerAutomationControlsSection`, guarded all 9 silent auto-bind sites, auto-pull entry points, and automatic push paths.
  - Added `DetailViewModel.unbindAllTrackers()` and `MediaRepository.unbindAllTrackersInLibrary()`, fixed `MultiTrackerSheet` MDBList unlink, and added `EnrichmentRepository.clearCachesForItem(...)` + `DetailViewModel.clearEntryCache(context)` wired to `DetailOptionsMenuBottomSheet`.
- **Full-Res Single Cover Viewer & Sanitized Debug HTTP Logging (`FullScreenCoverViewerDialog`, `NetworkClient`):**
  - Applied `.maxBitmapSize(Size(4096, 4096))` inside `FullScreenCoverViewerDialog` and added a `BuildConfig.DEBUG`-only OkHttp interceptor in `NetworkClient` that scrubs sensitive query parameters to `REDACTED` and never logs headers or bodies.
