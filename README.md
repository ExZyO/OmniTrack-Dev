# OmniTrack

**OmniTrack** is an open-source, AMOLED-first universal media tracker for Android built with Jetpack Compose, Room SQLite, and Coil 3. Track everything you watch, read, and play in one fast, customizable library.

## Features

- **10 Media Verticals in One App**: Anime, Manga, Comics, Light & Web Novels, Fanfiction, Books, TV Shows, Movies, Games, and Visual Novels — hide or reorder any category globally to fit your library.
- **Universal Multi-Tracker Sync**: Enter status, progress, 0.1-precision ratings, dates, and notes once in Universal Mode and sync in parallel across **AniList**, **MyAnimeList**, **Bangumi**, **Comick**, **Trakt.tv**, **SIMKL**, **TMDb**, **Steam**, **VNDB**, and **Hardcover**, plus CSV/XML imports (Goodreads, Letterboxd, MAL XML).
- **Rich Vertical-Specific & Cross-Medium Tracking**:
  - **Library Groups & Collections**: Organize franchises, sagas, and series across all 10 media types inside visual stacked folder cards with customizable layouts, fast search, drag-to-reorder entries, and optional post-add organization prompts.
  - **Season Ratings & Notes + Combine Editions**: Rate individual seasons with a 0.1-precision slider and personal notes, link Manga, Anime, Light Novel, Book, or Game adaptations together, and drag to customize edition order.
  - **Where to Watch & Awards**: Regional streaming service logos (Netflix, Crunchyroll, Disney+, Prime, Apple TV+, Max & more) with automatic country detection + searchable country selector, plus Wikidata & OMDb Awards & Honors with a browsable winners list.
  - **Visual Novels**: Character routes & endings with custom route photos (pinch-to-zoom & drag reframing), spoiler masking, playtime tracking, and VNDB metadata.
  - **Games**: Playtime steppers, completion tiers, platform tags, DLC/sub-entries, and Steam/IGDB metadata.
  - **Fanfiction & Web Novels**: Chapter checklists, update checks, cross-site mirror linking, and in-app WebView reading across **AO3**, **FanFiction.net**, **SpaceBattles**, **Sufficient Velocity**, **Questionable Questing**, and **Wattpad**.
  - **Books & Comics**: Format/publisher filters, reading quotes, and issue/volume tracking.
- **Curated Discover & Swipe Queue**: Daily Critics' Pick, Browse by Streaming Service with official logos, Top 10 Today numbered rails, Taste-Matched suggestions (`Because You Liked`), curated spotlight lists (Under 90 Min, Hidden Gems, Limited Series, By Decade), and a swipe-card Discovery Queue — every section toggleable in Discover settings.
- **Up Next Calendar & Discord / Telegram Alerts**: Instant cached 14-day schedule + interactive Month calendar grid, plus background Discord webhook & Telegram bot release pings every 6 hours.
- **Custom Artwork & Framing**: Multi-source lossless cover & banner waterfall with interactive pinch-to-zoom banner reframing and separate Cover & Banner priorities per medium.
- **Performance Mode**: Pure AMOLED themes, hardware-accelerated image pipelines, and optional Performance Mode toggles for smooth scrolling on mid-range devices.
- **Encrypted Backups, Library Repair & In-App Updates**: One-file `.omnibk` backup/restore, Library Health Check & Safe Repair (preserving custom entries & artwork), and automatic GitHub Releases update checks with SHA-256 verification.

## Installation

1. Open the [**GitHub Releases**](https://github.com/ExZyO/OmniTrack/releases/latest) page.
2. Download the latest `OmniTrack-v*.apk` release build (or `*-debug.apk` if you want ADB diagnostics).
3. Install the APK on Android 8.0+ (API 26+).

## Building & OAuth Configuration

OAuth client credentials are injected via `local.properties` or GitHub Actions Secrets (`ANILIST_CLIENT_ID`, `TRAKT_CLIENT_ID`, `TRAKT_CLIENT_SECRET`, `MAL_CLIENT_ID`, `SIMKL_CLIENT_ID`, `SIMKL_CLIENT_SECRET`, `BANGUMI_CLIENT_ID`, `BANGUMI_CLIENT_SECRET`, `COMICK_CLIENT_ID`). All OAuth redirect callbacks use the `omnitrack://auth/<service>` deep-link scheme.

## Privacy, BYOK & Disclaimers

- **Bring Your Own Key (BYOK)**: OmniTrack ships without hardcoded third-party metadata keys for optional services such as TMDb, OMDb, MDBList, IGDB, KLIPY, and Comic Vine. Personal API keys and tracker tokens stay on your device.
- **Hosts No Media**: OmniTrack is a personal library tracker and discovery client only — it does not host, stream, upload, or distribute copyrighted media files.
- **TMDB Notice**: This product uses the TMDB API but is not endorsed or certified by TMDB.

## Credits & Acknowledgments

OmniTrack draws inspiration from and integrates with these open-source projects and community services:

- [**Dantotsu Comments DB**](https://dantotsu-comment-db.vercel.app/docs.html) — community discussion backend (posted using your AniList account under Dantotsu's 10 Community Rules).
- [**NuvioMobile**](https://github.com/tapframe/NuvioStreaming) — hero carousel crossfade/parallax scroll motion, clear title logos, and visual polish concepts.
- [**Aniyomi**](https://github.com/aniyomiorg/aniyomi) / Tachiyomi / Mihon ecosystem — library display/filter sheet organization and Compose/Coil performance optimizations.

## License

OmniTrack is free software licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) for details.
