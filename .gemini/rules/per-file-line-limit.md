# OmniTrack Per-File Line Limit & ART JIT Architecture Rule

- **New Kotlin files:** Target **<= 400 lines**, with a hard cap of **600 lines** per file.
- **Oversized existing files** (e.g. `DetailScreen.kt`, `DetailViewModel.kt`, `HomeScreen.kt`, `HomeDashboardView.kt`, `ReadiumCanvasHost.kt`, `ReaderCanvasBlocks.kt`):
  - Never add large new composables, sheets, or subsystems inline into these files.
  - Extract new features or major edits into focused sibling files (e.g., `ReaderTypographyRenderer.kt`, `EpubCssCascadeEngine.kt`, `DetailHeaderSections.kt`) so individual composables stay well below Android ART's 16,384 DEX instruction JIT ceiling and compile quickly without multi-megabyte JIT stalls.
- **No third-party proprietary reader names or copied code:** Keep all code, comments, UI copy, and release notes strictly original and free of third-party reader app names.
