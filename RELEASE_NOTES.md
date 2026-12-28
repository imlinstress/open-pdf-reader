# Release Notes

Open PDF Reader (`org.opensource.pdfreader`) — clean-room, permissively licensed
Android PDF reader. Version tags follow `vX.Y.Z` and match `versionName`;
`versionCode` increments by 1 on every release.

---

## v1.1.2 — System PDF renderer (`versionCode 7`, 2026-12-28)

### Fixed
- Large / complex PDFs (reported with *Learn Docker in a Month of Lunches,
  Second Edition*, 490 pages, 15 MB) could display blank white pages in the
  viewer. Page rendering now uses Android's system
  `android.graphics.pdf.PdfRenderer` on a private seekable cache file instead
  of the bundled pdfium-android 1.9.0 native libraries, whose older PDFium
  build was unreliable with this file on Android 16.
- Removed the bundled `pdfium-android` and `support-util` dependencies and
  their native `.so` libraries from the APK, reducing size and eliminating the
  native crash risk.

### Artifact
- [open-pdf-reader-v1.1.2.apk](https://github.com/imlinstress/open-pdf-reader/releases/download/v1.1.2/open-pdf-reader-v1.1.2.apk)
- SHA-256: `ff6db5f8764f3f73ba975bd2bb52d6e6f40d18c50961c12174bb7a4b0c563d47`
- Signer certificate SHA-256:
  `8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`
- `apksigner verify`: passed

---

## v1.1.1 — Toolbar overlap fix (`versionCode 6`, 2026-12-27)

### Fixed
- The top toolbar (with the "More options" menu button) no longer covers the top
  of the displayed PDF page. The root layout is now a vertical `LinearLayout`:
  the 48 dp toolbar sits above the `PdfView` (weight 1) instead of overlaying it,
  so the whole page is visible with the toolbar shown. In full screen, hiding the
  toolbar lets the viewer expand to the full display height as before.

### Artifact
- [open-pdf-reader-v1.1.1.apk](https://github.com/imlinstress/open-pdf-reader/releases/download/v1.1.1/open-pdf-reader-v1.1.1.apk)
- SHA-256: `10d2fb7212745f22c228da61375df3a12913d82627e6db7afdbbc63c6cb3f925`
- Signer certificate SHA-256:
  `8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`
- `apksigner verify`: passed

---

## v1.1.0 — Full reader menu (`versionCode 5`, 2026-12-27)

### Added
- Complete "More options" menu matching the functionality of the PDF reader
  menu built on this device:
  - Full screen / Exit full screen
  - Night mode / Turn off night mode (inverted page rendering + dark canvas)
  - Theme (System / Light / Dark) for the toolbar and system status bar
  - Page layout: Continuous, Single page, Two-page view (facing pages)
  - Go to page (page number dialog)
  - Page thumbnails (grid picker, tap to jump)
  - Find in document (full-text search across all pages with result snippets)
  - Contents (PDF outline/bookmarks with nested indentation, tap to jump)
  - Bookmark this page / Remove bookmark and Bookmarks list
  - Read page aloud / Stop reading (Android TextToSpeech)
  - Print (Android system print service, feeding the original PDF bytes)
  - Share PDF (cache-only `PdfFileProvider`, `org.opensource.pdfreader.fileprovider`)
  - PDF to CSV (existing positioned-text export)
  - Open PDF, Licenses, About
- Persisted theme mode, night mode, and per-document bookmarks in
  `pdf_reader_prefs`.
- Fixed `goToPage` to honor the current layout (continuous, single, two-page).

### Artifact
- [open-pdf-reader-v1.1.0.apk](https://github.com/imlinstress/open-pdf-reader/releases/download/v1.1.0/open-pdf-reader-v1.1.0.apk)
- SHA-256: `45a7ab072a8cb1901bfebc4ef8418c3e18bb08e75bd157f588836b476f0fcb5e`
- Signer certificate SHA-256:
  `8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`
- `apksigner verify`: passed

---

## v1.0.3 — Blank-page rendering fix (`versionCode 4`, 2026-12-25)

### Fixed
- Large/paged documents (e.g. `images_1798196374989.pdf`, 33 pages of 3968x5612
  image scans) could show blank white pages even though the PDF loaded:
  - Render bitmaps are now capped to half the LRU cache budget so they are never
    evicted immediately after `cache.put()`.
  - Visible pages request their render on draw and during scroll/fling, not only
    on layout rebuild; evicted pages now redraw instead of staying blank.
  - Only pages actually visible are queued, and duplicate in-flight render tasks
    are suppressed.

### Artifact
- [open-pdf-reader-v1.0.3.apk](https://github.com/imlinstress/open-pdf-reader/releases/download/v1.0.3/open-pdf-reader-v1.0.3.apk)
- SHA-256: `b875c3e933a8249488fce6c4cd8c9ebf75e32091b9904ca468ef73e203d87b6b`
- Signer certificate SHA-256:
  `8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`
- `apksigner verify`: passed

---

## v1.0.2 — Base release (`versionCode 3`, 2026-12-25)

First public release. Clean-room implementation built from scratch; no code or
assets from `com.pdfreader.app`.

### Added
- PDF viewer with continuous scroll and single-page layouts, pan, fling, and
  pinch-to-zoom.
- Fullscreen mode that hides the app toolbar and system bars; a single tap
  briefly restores them so the app's own top-right menu button stays usable.
- Double-tap to fit the page's text width to the display width, removing white
  side margins (ink-bounds scan on the rendered page, clamped 1x–3x); double tap
  again to restore the previous zoom.
- PDF→CSV text export using positioned text extraction with column detection
  from horizontal gaps; output saved to `Download/OpenPdfReader/`.
- Menu: Full screen / Exit full screen, Continuous / Single page, Export CSV,
  Open another PDF, Licenses, About (version and licenses).
- In-app crash diagnostics written to `Download/OpenPdfReader/crash-*.log`.

### Fixed (Android 15/16 compatibility)
- `PdfiumCore.newDocument(ParcelFileDescriptor)` failed on Android 16 because
  `ParcelFileDescriptor.descriptor` was removed; PDFs are now loaded via
  `newDocument(byte[])` with a strong reference to the data for the document's
  lifetime.
- Bundled `android.support.v4.util.*` (`ArrayMap`, required by
  `com.shockwave.pdfium.PdfDocument`) from `support-compat:27.1.1`.
- Pages are opened with `openPage()` before width/height queries and rendering.
- Bundled PDFBox-Android's `assets/` (cmap and glyphlist resources) and
  initialize `PDFBoxResourceLoader` so CSV export works reliably.
- Catch `Throwable` in CSV export and log failures instead of terminating the
  app process.

### Artifact
- [open-pdf-reader-v1.0.2.apk](https://github.com/imlinstress/open-pdf-reader/releases/download/v1.0.2/open-pdf-reader-v1.0.2.apk)
- SHA-256: `ac6fbe097f7795066e923f84013ad47c058e5da3e70794eb6fbed91e54cd8e93`
- Signer certificate SHA-256:
  `8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`
- `apksigner verify`: passed

---

## Upcoming releases

### Planned roadmap (not yet released)
- **v1.2.0 (planned)** — remember last opened document and page position,
  configurable CSV column separator and export options, document metadata view.
- **Maintenance releases** — Android API compatibility fixes, dependency
  security updates, and rendering/performance improvements.

### Template for future release notes

Copy this block into `RELEASE_NOTES.md` above the previous release and use the
same text as the GitHub release body:

```markdown
## vX.Y.Z — Short title (`versionCode N`, YYYY-MM-DD)

### Added
- ...

### Changed
- ...

### Fixed
- ...

### Artifact
- [open-pdf-reader-vX.Y.Z.apk](https://github.com/imlinstress/open-pdf-reader/releases/download/vX.Y.Z/open-pdf-reader-vX.Y.Z.apk)
- SHA-256: `<sha256sum>`
- Signer certificate SHA-256: `<apksigner verify --print-certs>`
```

### Release checklist
1. Bump `--version-code` and `--version-name` in `build.sh`, the About dialog in
   `MainActivity.java`, and the header in `CrashLog.java`.
2. Run `./build.sh` and `apksigner verify --print-certs build/open-pdf-reader-signed.apk`.
3. Test on device: open a PDF from the picker, fullscreen chrome, double-tap fit
   width, About/Licenses, and PDF→CSV export.
4. Add the release notes to `RELEASE_NOTES.md` and update README's download link
   and SHA-256.
5. Tag `vX.Y.Z`, create a GitHub release with the signed APK attached, and mark
   it as latest.
6. Keep the same signing keystore so existing installs upgrade without
   uninstalling.
