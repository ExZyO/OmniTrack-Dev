### BETA & EXPERIMENTAL WARNING — USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in v1.1.2 (User-Friendly)

- **Buttery-Smooth Home, Library & Discover Scrolling:** Fixed oversized 4K image decoding on small Home Hero, Continue Tracking, Up Next, Group mosaic, Calendar, Library, and Discover cards so scrolling stays smooth without memory spikes or mid-scroll stutters.
- **Full-Quality Details & Cover Viewer Preserved:** Home and grid cards decode at sharp screen-matched sizes without color banding, while opening any title's Details page or fullscreen cover viewer continues to load full original artwork quality.
- **Faster App Startup & Mid-Range Device Optimization:** Eliminated startup image-cache stalls and bundled an ahead-of-time optimization profile so Home scrolling, database queries, and artwork loading run smoothly right from install on mid-range and flagship devices alike.
- **Cleaner Home Layout Updates:** Split and stabilized the Home dashboard layout so updating one shelf or hero slide no longer triggers heavy work across unrelated rows.

## Technical Details

- **Bounded Coil 3 Artwork Sizing (`Scale.FILL` + `Precision.INEXACT`):**
  - Added `ArtworkRequestHelper` (`buildBoundedArtworkRequest`, `rememberBoundedArtworkRequest`, `computeHeroBannerBoundsPx`) and `LosslessCoverMapper.toHeroBackdropUrl` / `ArtworkModelResolver.toHeroBackdropModel` (`w1280` cap for TMDb Home/Discover backdrops).
  - Applied unconditional bounded `Scale.FILL` + `Precision.INEXACT` decoding and `preferGridThumbnail = true` across Home Hero pre-warming and layers, `MainActivity` cold-start slide-0 preload, `ContinueTrackingCard` (Card, Wide, and Poster modes), `UpNextCalendarCard`, `UpNextCompactRow`, Continue Action Sheet thumbnail, `LibraryGroupComponents` mosaic tiles, `ReleaseCalendarSheet`, `DiscoverView`, `DiscoverEnhancements`, `MediaCard`, `NuvioRailPosterCard`, and `HomeScreen` list rows, while keeping `DetailScreen` and `FullScreenCoverViewerDialog` on full `/original/` resolution and `Bitmap.Config.HARDWARE`.
- **Home Dashboard Composable Refactor & Stability:**
  - Added `kotlinx-collections-immutable` (`0.3.8`) and `HomeDashboardState.kt` (`@Immutable` `HomeDashboardUiState`, `@Immutable` `HomeDiscoverHighlightsState`, `@Stable` `HomeDashboardActions`), annotated nested Home/Discover models with `@Immutable`, removed `HomeViewModel` and `PreferenceManager` from `HomeDashboardView` / `HomeHeroCarouselSection`, and extracted `HomeHeroCarouselSection` with immutable collection types to eliminate mid-scroll 15 MB ART JIT stalls (`t9.b5.j`).
- **Parallel Startup Cache Warmup & Baseline Profile:**
  - Warmed up `CoverCache` and Coil's `DiskCache` (`DiskLruCache.initialize()`) in a dedicated parallel `Dispatchers.IO` coroutine in `OmniTrackApplication.onCreate()` to eliminate 120–137 ms startup monitor contention.
  - Added `androidx.profileinstaller` (`1.4.1`) and `app/src/main/baseline-prof.txt` (`HomeDashboard**;->**(**)**`) covering startup, Room DAOs, `CoverCache`, Coil 3 decoding, and Home/Library/Discover Compose hot paths (verified non-empty `assets/dexopt/baseline.prof` inside the release APK).
