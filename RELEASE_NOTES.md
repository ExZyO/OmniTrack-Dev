### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Accurate Bound Tracker Count on Details Pages:** Fixed an issue where the **Trackers** counter bar on a Details page (and the *"Mirrored to Trackers"* note label) still counted background catalog IDs as bound even when **Auto-Bind Trackers** was OFF or trackers were unlinked. It now matches the Trackers menu accurately and updates immediately when binding or unbinding trackers.
- **Safer TMDb Tracker Unlinking:** Unlinking TMDb from an entry's Trackers menu now keeps episode lists, artwork, and Where to Watch info working normally while stopping TMDb tracker syncing.

## Technical Details

- **Details Bound Tracker Counter & Reactive Suppression (`DetailScreen`, `DetailPersonalNotesSection`, `MultiTrackerSheet`, `PreferenceManager`):**
  - Updated `DetailTrackingStatsRow` (`DetailScreen.kt`) and `DetailPersonalNotesSection` to observe `PreferenceManager.unboundTrackerKeys` reactively and exclude suppressed tracker keys (including `"*"` wildcard suppression when Auto-Bind is OFF) when calculating `boundCount` and `hasLinkedTrackers`.
  - Added `"IGDB"` and `"OPENLIBRARY"` to `PreferenceManager.ALL_TRACKER_SYNC_KEYS` so wildcard expansion on manual single-tracker bind keeps all other trackers suppressed.
  - Updated `MultiTrackerSheet` to include `unboundMap` in `trackers` and `allEligibleUniversalKeys` `remember(...)` keys for immediate UI recomposition, and updated `"TMDB"` unlink in `buildTrackerDef` to preserve catalog `tmdbId` while marking `"TMDB"` unbound.
