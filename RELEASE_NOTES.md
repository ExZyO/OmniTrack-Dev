### BETA & EXPERIMENTAL WARNING — USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in v1.1.3 (User-Friendly)

- **Faster Cold Launch & Zero Startup Cache Stalls:** Pre-warmed the network response cache in the background at app startup so initial data and cover requests start right away without stalling behind each other.
- **Smoother Discover, Details & Home Navigation:** Broke up oversized screen layouts across Home, Discover, Library, and title Details pages so Android compiles and optimizes every major screen cleanly without frame drops or sluggish transitions.
- **Quiet, Steady Cover Auto-Healing:** Paced automatic Hardcover cover repairs and batched library updates so background artwork fixes no longer hit rate limits or trigger extra refreshes while scrolling.

## Technical Details

- **Parallel OkHttp `DiskLruCache` Startup Initialization:**
  - Updated `OmniTrackApplication.onCreate()` to call `NetworkClient.getClient(this@OmniTrackApplication).cache?.initialize()` inside its own parallel `Dispatchers.IO` warmup coroutine wrapped in `runCatching`, eliminating the 228–239 ms monitor contention previously blocking startup worker threads.
- **Composable Refactoring Under ART's 16,384-Instruction Limit & Baseline Profile Update:**
  - Extracted top-level `@Composable` sections, `LazyListScope` helpers, state holders, and modal hosts across `DiscoverView` (`26,938` -> split cleanly below threshold), `DetailScreen` (`DetailScreen$14` `20,512` -> `DetailScrollBody`, section builders, headers, and modal hosts), `HomeScreen`, and `HomeDashboardView` so ART and Profgen AOT-compile all hot paths cleanly with zero `Method exceeds compiler instruction limit` warnings.
  - Added `HSPLcom/omnitrack/app/ui/screens/detail/DetailScreenKt**;->**(**)` to `app/src/main/baseline-prof.txt`.
- **Hardcover Rate Limiting & Debounced Batch Room Cover Healing:**
  - Tightened `NetworkPacer` (`hardcoverSemaphore = Semaphore(1)`, `HARDCOVER_MIN_INTERVAL_MS = 1150L`, `notifyHardcoverRateLimited`) and added HTTP `429` `Retry-After` single-retry handling in `HardcoverApiClient.executeGraphQl`.
  - Added `MediaDao.updateMediaList` / `MediaRepository.updateMediaList` and updated `CoverAutoHealManager` to serialize heals (`healSemaphore = Semaphore(1)` with `250 ms` spacing) and persist updates through a `2,000 ms` debounced `flushPendingDbHeals` Room batch write so background healing does not thrash `allMedia` mid-scroll.
