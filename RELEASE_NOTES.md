### BETA & EXPERIMENTAL WARNING -- USE AT YOUR OWN RISK

**Built-in EPUB Reader, Local Books folder import, Moon+ Reader Pro sync, Nuvio quick-launch, and Chimanew integration** are **Beta / Experimental** features. Please create a full `.omnibk` backup before enabling them and **use them at your own risk**.

## What's New in OmniTrack+ Dev (User-Friendly)

- **Fixed "Permission Denial" When Opening Local EPUBs:** Fixed a navigation link bug that altered storage file addresses on the way into the built-in EPUB reader and triggered an Android permission error. Opening EPUBs from both the new Local Books folder browser and manually linked books now loads cleanly, and books inside already-granted folders can also recover access automatically if an old single-file permission expired.
- **Built-in OLED EPUB Reader (Milestone 1):** Pure-black scrolling reader with embedded font support, 2-finger pinch-to-zoom font resizing, top-right exact scroll-position bookmarking, custom theming, All Illustrations gallery with full-screen swipe/zoom & hold-to-save (single or all images), and SAF storage folder tree picker with subfolder grouping and pinning.

## Technical Details

- **Lossless Reader Route URI Transport (`OmniTrackNavigation`):**
  - Replaced `Uri.encode` + manual `Uri.decode` (which double-decoded SAF `%3A`/`%2F` document IDs after Navigation's automatic parameter decode) with URL-safe Base64 round-trip encoding in `Routes.reader` and the `Routes.READER` destination.
- **SAF Tree Permission Fallback (`NativeEpubParser`):**
  - Added `resolveReadableUri` and `openReadableStream` to fall back to `DocumentsContract.buildDocumentUriUsingTree` against persisted folder tree grants in `contentResolver.persistedUriPermissions` whenever a direct `/document/...` URI lacks an active individual grant.
