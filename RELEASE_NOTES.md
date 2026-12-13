### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Discord Community Popup & Settings Shortcut:** Added a one-time post-update prompt inviting you to join the OmniTrack Discord server to report bugs or share feedback, plus a standalone Discord icon at the very bottom of Settings.
- **Monochrome Default for Fresh Installs:** Brand-new installs now start with the Monochrome theme by default while leaving existing users' themes untouched.
- **Smoother Pull-Down & Rapid Details Swiping:** Fixed jumpiness during pull-down gestures on Details pages and sheets, simplified the pull indicator to a minimal "Back" / "Refresh" pill, and fixed fast consecutive horizontal swipes between Details pages occasionally getting dropped.
- **Fixed Artwork Picker "Default" Label:** Picking a cover from a specific source (such as MangaDex, Kitsu, or Bangumi) now keeps its real source label and active checkmark when reopening the picker, while preserving the original cover as "Default". Also fixed the Details "Use Cover" banner layout and Home/Discover Critics' Pick card text truncation.
- **Custom Entries Stay Strictly Custom:** Creating or editing custom entries across Web Novels, Light Novels, and every other category no longer auto-fills country of origin, ratings, or chapter counts from external sources.
- **Theme-Colored Icons & Group Name Polish:** Fixed icons staying white across Settings, External Apps, multi-select batch actions, and History menus when using colored themes, fixed Library Group names getting clipped on cards, and fixed missing item counts beside Library category tabs.
- **Smoother Scrolling & Performance Optimization:** Capped oversized image decodes at crisp 2048x2048 resolution, paced background image decoding to eliminate 2-second stutters, added clear per-tracker sync logs, and optimized every heavy screen so both Release and Debug builds stay cleanly below Android's optimization ceiling.

## Technical Details

- **Stationary-Coordinate Gesture Physics (`DetailScreen`, `InWindowSheetContainer`):**
  - Replaced `NestedScrollConnection` inside `graphicsLayer`-transformed containers (which caused a coordinate-space feedback loop and frame-to-frame oscillation during pull-down) with a stationary outer `PointerEventPass.Initial` closed-form `rawPull` tracker placed before `graphicsLayer`.
  - Changed horizontal swipe `pointerInput` key from `item?.id` to `Unit` with `pendingNavDir` immediate-commit handoff on `onDragStart` and guarded `LaunchedEffect(item?.id)` snap resets so rapid consecutive swipes never cancel mid-gesture.
  - Simplified the two-stage pull indicator pill to compact single-word `"Back"` / `"Refresh"` / `"Refreshing"` states.
- **Artwork Picker & Banner Preservation (`DetailScreen`, `ArtworkPickerBottomSheet`, `ArtworkWaterfallRepository`, `DetailViewModel`, `HomeViewModel`):**
  - Seeded `"Default"` cover candidates strictly from original `item.coverUrl` (never `customCoverPath`) and preserved original `coverUrl` / `bannerUrl` on custom artwork selection; updated `ArtworkPickerBottomSheet` `isCurrent` matching to compare lossless URLs and `currentCustomBannerPath`.
  - Added per-provider `ArtworkWaterfall` timing/count diagnostics and fixed `hasAuthenticDetailBanner` for `COVER_AS_BANNER` and `content:` URIs.
- **Custom Entry Enrichment Guard & Tracker Sync Logging (`DetailViewModel`, `HomeViewModel`, `TrackerSyncEngine`):**
  - Guarded all enrichment, hero rating prefetch, pull-to-refresh, and auto-sync entry points against `item.isCustomEntry` across all media types.
  - Added explicit `TrackerSync` push success/failure/skip log entries in `pushItemToTrackers`.
- **Image Pipeline & ART 16,384 DEX Instruction Optimization (`OmniTrackApplication`, 21 Composable/ViewModel splits):**
  - Configured Coil 3 `ImageLoader` with `maxBitmapSize(Size(2048, 2048))`, `decoderCoroutineContext = Dispatchers.IO.limitedParallelism(3)`, and `fetcherCoroutineContext = Dispatchers.IO.limitedParallelism(8)`.
  - Split `DetailViewModel.loadRecommendationsAndReviews` and all remaining >16,384 and near-limit Compose UI methods (`DetailFanficTrackingSection`, `CustomEntryEditorSheet`, `LibraryGroupDetailScreen`, `DetailCommentsSection`, `UserProfileSheet`, `LocalBooksSettingsScreen`, `FanficImportSheet`, and 11 near-limit screens) into focused private helpers.
- **Discord UI & Fresh-Install Theme Default (`DiscordInviteComponents`, `PreferenceManager`, `MainActivity`, `HomeScreen`, `SettingsView`):**
  - Added `HAS_SEEN_DISCORD_INVITE_PROMPT` one-time bottom sheet gating, standalone bottom-of-Settings Discord button, and `ensureDefaultThemeInitialized(isExistingInstall)` for fresh-install Monochrome default.
