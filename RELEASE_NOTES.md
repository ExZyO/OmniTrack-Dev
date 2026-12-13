### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Individual Rating Visibility Controls Everywhere:** Replaced the single rating toggle with two separate switches — **Hide My Rating on Posters** and **Hide Tracker Ratings on Posters** — available in **Poster Card Customization**, **Home Customizer**, and **Library Settings (Display)**. Both toggles apply across Home shelves, the Home Hero banner, Library, Discover, Details, History, and Groups.
- **Hide Progress Badge on Library Posters:** Added a **Progress Badge** toggle under **Library Settings (Display -> Overlay Badges)** so you can hide episode/chapter progress pills on dense Library grids (such as 5–6 items per row), and tightened dense-grid badge sizing when enabled.
- **Library Filter Scope Selector & Filtered Tab Indicator:** Added a **This Tab / All Categories** scope toggle right at the top of the Library Filter sheet so you can choose whether filters apply to just the active tab or all Library categories, plus a subtle accent dot next to any Library category tab that currently has filters active.
- **True Auto-Bind OFF Separation:** Turning **Auto-Bind Trackers** OFF now keeps newly added titles from Discover or Search completely unbound from all trackers (including TMDb and MDBList) until you manually link a tracker, while still loading episode lists, artwork, and metadata normally. Unlinking MDBList also leaves TMDb metadata intact.
- **Cleaner Details Pull-Down Pill:** Removed the thin white outline around the floating **Back** and **Refresh** pills when pulling down on Details pages.

## Technical Details

- **Independent Poster Rating Visibility (`PreferenceManager`, `OmniTrackApplication`, `MainActivity`, `MediaCard`, `NuvioRailPosterCard`, `HomeDashboardView`, `HomeCustomizerSheet`, `PosterCustomizationSheet`, `ChimanewLibrarySheet`, `DiscoverView`, `DetailSeriesContent`, `LibraryGroupDetailScreen`, `HistoryView`, `HomeScreen`):**
  - Added `HIDE_USER_POSTER_RATINGS` alongside `HIDE_UNRATED_POSTER_RATINGS` (tracker/community ratings) and exposed `LocalHideUserPosterRatings` at root `CompositionLocalProvider`.
  - Updated `MediaCard`, `NuvioRailPosterCard`, `HomeHeroRatingBadge`, `HomeDiscoverSearchShelf`, `MediaSummaryRail`, `DiscoverView`, `DetailSeriesContent`, `LibraryGroupDetailScreen`, `HistoryView`, and `LibraryListRow` to evaluate user and tracker ratings independently, and extracted `HomePosterRatingVisibilitySection` inside `HomeCustomizerSheet`.
- **Library Progress Badge Toggle, Filter Scope & Tab Indicator (`PreferenceManager`, `MediaCard`, `ChimanewLibrarySheet`, `HomeScreen`):**
  - Added `CHIMANEW_LIB_SHOW_PROGRESS_BADGE` (`showProgressBadge: Boolean = true`) to `ChimanewLibrarySettings` and gated `MediaCard`'s top-end progress overlay on it.
  - Added `updateAllTabsLibraryFilter(...)` and `resetAllTabsLibraryFilters()` in `PreferenceManager`, extracted `FilterScopeSelectorRow` in `ChimanewLibrarySheet`, and added `filteredTabKeys` accent dot rendering in `ChimanewLibraryGroupTabRow`.
- **Decoupled Tracker Binding Suppression (`PreferenceManager`, `HomeViewModel`, `DetailViewModel`, `MultiTrackerSheet`, `TrackerAccountsSheet`, `TrackerSyncEngine`):**
  - Added `UNBOUND_TRACKER_KEYS_JSON` (`Map<Long, Set<String>>` with `"*"` wildcard support) and `PreferenceManager.isTrackerUnbound(mediaId, trackerKey)` so catalog metadata IDs (`tmdbId`, `imdbId`, etc.) remain available for episode/artwork loading while tracker sync bindings stay suppressed when Auto-Bind is OFF or after Unbind/Unlink.
  - Guarded `MultiTrackerSheet` (`buildTrackerDef`), `TrackerSyncEngine` (`enqueueProgressUpdate`, `pushSingleTrackerInternal`, `pushSingleEpisodeWatched`, `syncSingleItemFromNuvioReturn`), and library-add entry points (`HomeViewModel.addMediaFromSearch`, `DetailViewModel.addToLibrary`).
- **Details Pull Indicator Polish (`DetailScreen`):**
  - Removed `.border(...)` from the floating pull-down **Back** / **Refresh** / **Refreshing** pill.
