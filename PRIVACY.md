# Privacy Policy for OmniTrack

OmniTrack is designed as a **local-first, privacy-respecting** personal media tracker.

## 1. Zero Analytics or Advertising
- OmniTrack contains **no analytics SDKs, telemetry, advertising networks, or tracking pixels**.
- We do not operate a central OmniTrack backend server and never collect, sell, or view your library, ratings, notes, or activity.

## 2. On-Device Data Storage
All of your personal data is stored locally on your Android device inside the app's private storage:
- Tracked titles, status, episode/chapter/page progress, ratings, dates, notes, routes, and Library Groups.
- Custom cover and banner artwork images.
- Your tracker account logins/tokens and any optional personal keys (such as TMDb, OMDb, MDBList, IGDB, Comic Vine, or Google Gemini).
- Optional `.omnibk` backup archives exported by you to a location of your choice (optionally password-encrypted with AES-256).

## 3. Third-Party Services You Connect
OmniTrack only communicates over HTTPS with external services needed to display metadata or sync accounts you explicitly connect or use:
- **Trackers & Cloud Sync**: AniList, MyAnimeList, Bangumi, Comick, Trakt.tv, SIMKL, TMDb, Steam, VNDB, and Hardcover (only when signed in/bound).
- **Metadata, Artwork & Discovery**: TMDB, TVMaze, OMDb, MDBList, SeriesGraph, Wikidata, IGDB, Open Library, Goodreads, Apple Books, Google Books, RanobeDB, MangaUpdates, Kitsu, Comic Vine, Metron, KLIPY, Fanart.tv, and Google Gemini (only when enabled or searched).
- **Community Comments & Notifications**: Dantotsu Comments DB (when viewing/posting episode or chapter discussions via AniList), and your own Discord Webhook or Telegram Bot (when configured for release alerts).
- **Updates**: GitHub Releases (`github.com` / `api.github.com`) when checking for new versions.

Each external service handles requests according to its own privacy policy.

## 4. Deleting Your Data
Uninstalling OmniTrack or clearing its app data permanently removes all locally stored library entries, artwork, settings, and tokens. To revoke access from connected online trackers, disconnect them in Settings or revoke the app from that service's website.

## 5. Contact
If you have questions about privacy or security, please open an issue on the [OmniTrack GitHub Repository](https://github.com/ExZyO/OmniTrack/issues).
