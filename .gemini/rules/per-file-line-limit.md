# OmniTrack Per-File Line Limit, ART JIT & Verification Rules

- **New Kotlin files:** Target **<= 400 lines**, with a hard cap of **600 lines** per file.
- **Oversized existing files** (e.g. `DetailScreen.kt`, `DetailViewModel.kt`, `HomeScreen.kt`, `HomeDashboardView.kt`, `ReadiumCanvasHost.kt`, `ReaderCanvasBlocks.kt`):
  - Never add large new composables, sheets, or subsystems inline into these files.
  - Extract new features or major edits into focused sibling files (e.g., `ReaderTypographyRenderer.kt`, `EpubCssCascadeEngine.kt`, `DetailHeroHeader.kt`) so individual composables stay well below Android ART's 16,384 DEX instruction JIT ceiling and compile quickly without multi-megabyte JIT stalls.
- **Concrete Verification Steps (Mandatory):** Every time a new feature or fix is added, ALWAYS include an explicit, step-by-step **How to Test & Verify** checklist in plain everyday language so the user has an actual concrete way to confirm 100% that it works on their device.
- **No third-party proprietary reader names or copied code:** Keep all code, comments, UI copy, and release notes strictly original and free of third-party reader app names.
