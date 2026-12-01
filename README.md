# OmniTrack+ (Dev Channel)

**OmniTrack+** is the active development build of **OmniTrack** (`ExZyO/OmniTrack`) — an open-source universal media tracker for Android built with Jetpack Compose, Room SQLite, and Coil 3. Because it uses its own app ID (`com.omnitrack.plus`), **OmniTrack+** can be installed side-by-side alongside the public [**OmniTrack**](https://github.com/ExZyO/OmniTrack) release on the same phone with zero conflicts.

## Features

- **10 Media Verticals in One App**: Anime, Manga, Comics, Light & Web Novels, Fanfiction, Books, TV Shows, Movies, Games, and Visual Novels — hide or reorder any category globally to fit your library.
- **Universal Multi-Tracker Sync**: Enter status, progress, 0.1-precision ratings, dates, and notes once in Universal Mode and sync in parallel across **AniList**, **MyAnimeList**, **Bangumi**, **Comick**, **Trakt.tv**, **SIMKL**, **TMDb**, **Steam**, **VNDB**, and **Hardcover** (with edition-aware page syncing), plus CSV/XML imports (Goodreads, StoryGraph, Letterboxd, MAL XML).
- **Multi-Group Folders & In-Group Controls**: Organize franchises, sagas, and series across all 10 media types inside visual stacked folder cards, place the same title into multiple groups, customize global default or per-group layouts (Grid/List, columns, badges), filter & sort inside any group, multi-select for batch actions, and reorder entries cleanly.
- **Season Ratings, Combine Editions & Custom Order**: Rate individual seasons with a 0.1-precision slider and personal notes, link Manga, Anime, Light Novel, Book, or Game adaptations together in a dedicated 2-tab linking sheet, rename edition labels, and drag to customize edition order.
- **Curated Discover & Gemini 4 AI Search**: Daily Critics' Pick, Browse by Streaming Service with official logos, Top 10 Today numbered rails, Taste-Matched suggestions (`Because You Liked`), curated spotlight lists, a swipe-card Discovery Queue, and descriptive AI search powered by **Gemini 4** (`gemini-4-hydrogen` default).
- **Where to Watch, Awards & Author Profiles**: Regional streaming service logos (Netflix, Crunchyroll, Disney+, Prime, Apple TV+, Max & more) with automatic country detection + searchable country selector, Wikidata & OMDb Awards & Honors, and tappable author/creator profiles.
- **Visual Novels**: Character routes & endings with custom route photos (pinch-to-zoom & drag reframing), spoiler masking, playtime tracking, and VNDB metadata.
- **Games**: Playtime steppers, completion tiers, platform tags, DLC/sub-entries, and Steam/IGDB metadata.
- **Fanfiction & Web Novels**: Chapter checklists, update checks, cross-site mirror linking, and in-app WebView reading across **AO3**, **FanFiction.net**, **SpaceBattles**, **Sufficient Velocity**, **Questionable Questing**, and **Wattpad**.
- **Books & Comics**: Format/publisher filters, reading quotes, edition page matching, and issue/volume tracking.
- **Up Next Calendar & Discord / Telegram Alerts**: Instant cached 14-day schedule + interactive Month calendar grid, plus background Discord webhook & Telegram bot release pings every 6 hours.
- **Custom Artwork & Framing**: Multi-source lossless cover & banner waterfall with persistent hero logo caching, interactive pinch-to-zoom banner reframing, and separate Cover & Banner priorities per medium.
- **Guided Setup, Backups, Library Repair & In-App Updates**: First-run setup guide with quick Restore shortcut, one-file `.omnibk` backup/restore (with optional password protection), Library Health Check & Safe Repair, and automatic GitHub Releases update checks with SHA-256 verification.

## Installation

1. Open the [**OmniTrack+ Dev Releases**](https://github.com/ExZyO/OmniTrack-Dev/releases/latest) page (or [**OmniTrack Public Releases**](https://github.com/ExZyO/OmniTrack/releases/latest) for stable builds).
2. Download the latest `OmniTrackPlus-v*.apk` release build (or `*-debug.apk` if you want ADB diagnostics).
3. Install the APK on Android 8.0+ (API 26+).

## Verification & Trust

- **Reproducible CI Builds**: All release APKs are compiled directly from this public repository via GitHub Actions.
- **SHA-256 Checksums**: Every release publishes the exact SHA-256 hash in `version.json` and the release notes, and OmniTrack's built-in updater verifies the SHA-256 checksum automatically before installing.
- **Malware Scanning**: Public milestone releases are scanned via VirusTotal, with scan links posted on the release page.

## Building & OAuth Configuration

OAuth client credentials are injected via `local.properties` or GitHub Actions Secrets (`ANILIST_CLIENT_ID`, `TRAKT_CLIENT_ID`, `TRAKT_CLIENT_SECRET`, `MAL_CLIENT_ID`, `SIMKL_CLIENT_ID`, `SIMKL_CLIENT_SECRET`, `BANGUMI_CLIENT_ID`, `BANGUMI_CLIENT_SECRET`, `COMICK_CLIENT_ID`). All OAuth redirect callbacks use the `omnitrack://auth/<service>` deep-link scheme.

## Privacy, Personal Keys & Disclaimers

- **Local-First & Zero Telemetry**: OmniTrack contains no analytics SDKs, ads, or crash trackers. See [PRIVACY.md](PRIVACY.md) for full details.
- **Personal API Keys**: Optional keys for metadata or AI providers (such as TMDb, OMDb, MDBList, IGDB, KLIPY, Comic Vine, and Google Gemini) stay on your device and are only sent to the providers you enable.
- **Hosts No Media**: OmniTrack is a personal library tracker and discovery client only — it does not host, stream, upload, or distribute copyrighted media files.
- **TMDB Notice**: This product uses the TMDB API but is not endorsed or certified by TMDB.

## Credits & Acknowledgments

OmniTrack draws inspiration from and integrates with these open-source projects and community services:

- [**Chimanew**](https://github.com/ExZyO/Chimanew) — library display/filter sheet organization, navigation concepts, and Compose/Coil performance optimizations.
- [**NuvioMobile**](https://github.com/tapframe/NuvioStreaming) — hero carousel crossfade/parallax scroll motion, clear title logos, and visual polish concepts.
- [**Dantotsu Comments DB**](https://dantotsu-comment-db.vercel.app/docs.html) — community discussion backend (posted using your AniList account under Dantotsu's 10 Community Rules).
- **Tracking & Metadata Services**: AniList, MyAnimeList, Kitsu, MangaUpdates, Bangumi, VNDB, RanobeDB, Hardcover, Open Library, Goodreads, Apple Books, Google Books, TMDB, TVMaze, SeriesGraph, OMDb, MDBList, Wikidata, IGDB, Steam, Comic Vine, Metron, Google Gemini, and KLIPY.

## License

OmniTrack is free software licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) for details.
