### BETA & EXPERIMENTAL WARNING — USE AT YOUR OWN RISK

**Moon+ Reader Pro sync, External Readers / Local EPUB library, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Because they rely on third-party apps, local device storage access, and external backup formats that vary across devices and app versions, they **may not work as expected and may be buggy**. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in v1.1.4 (User-Friendly)

- **Fixed Back Navigation Jumping to Home:** Navigating back from a title's Details page or nested Settings screens (such as External Apps -> Local Books -> Moon+ Reader) now returns directly to the tab you were on—Library, Settings, Discover, or History—instead of sending you back to Home.
- **Preserved Sub-Tabs, Search & Scroll Position Everywhere:** Library now remembers which category tab, search query, and exact scroll offset you were viewing, and Settings, Discover, and History preserve their exact scroll positions across back navigation and tab switches as well.
- **Note:** More bug fixes are planned for next week.

## Technical Details

- **ViewModel-Hoisted Navigation & Tab State (`HomeViewModel`, `HomeScreen`):**
  - Replaced the local `remember`-scoped `HomeScreenUiModalState` navigation properties and the racing `LaunchedEffect(currentNavDestination)` / `LaunchedEffect(Unit)` `rememberSaveable` restoration pair with ViewModel-backed state (`currentNavDestination`, `pendingLibraryTabKey`, `savedLibraryTabKey`, `savedLibraryPageIndex`, `isLibrarySearchVisible`, `librarySearchQuery`, `libraryDebouncedSearchQuery`) so popping back from any `NavHost` destination never resets `currentNavDestination` to `NavDestination.HOME`.
  - Initialized `HomeScreen`'s Library `rememberPagerState` directly at `resolvedInitialPage` from saved tab state so returning from `DetailScreen` or `LibraryGroupDetailScreen` keeps the exact sub-tab and its `tabGridStates` / `tabListStates` scroll offset intact.
- **Persistent Scroll States Across All Primary Tabs (`SettingsView`, `HistoryView`, `DiscoverView`):**
  - Hoisted `settingsScrollState`, `historyListState`, `discoverBrowseListState`, and `discoverGridState` inside `HomeViewModel` so navigating away from Settings sub-pages or opening Details from Discover or History preserves exact vertical scroll position.
  - Guarded `DiscoverBrowseFeedSection`'s `LaunchedEffect(selectedFilter, discoverSettings.layoutStyle)` with `discoverLastResetFilter` / `discoverLastResetLayout` comparison so popping back from `DetailScreen` no longer forces a reset to `scrollToItem(0)`.
- **Release Note:** Focused purely on Back navigation and scroll preservation; additional bug fixes will follow next week.
