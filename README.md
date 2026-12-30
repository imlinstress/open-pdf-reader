# Open PDF Reader

A clean-room, open-source PDF reader for Android, written from scratch with no
code, patches, or assets taken from `com.pdfreader.app`. All third-party
dependencies are permissively licensed (MIT / Apache-2.0 / BSD-3-Clause /
Bouncy Castle License), so the project can be published and distributed freely
with the notices in [NOTICE](NOTICE) and [LICENSE](LICENSE).

## Download

**[Download v1.3.1 (latest APK)](https://github.com/imlinstress/open-pdf-reader/releases/download/v1.3.1/open-pdf-reader-v1.3.1.apk)**

- Package: `org.opensource.pdfreader`
- `versionCode 17` / `versionName 1.3.1` (previous: [v1.3.0](https://github.com/imlinstress/open-pdf-reader/releases/tag/v1.3.0))
- minSdk 26 (Android 8.0), targetSdk 36
- SHA-256: `927fc2ef4febef68b9a7d7c3283696213575f4cfb65dba073e956335944a463a`
- [All releases](https://github.com/imlinstress/open-pdf-reader/releases) · [Rebuild kit & instructions](REBUILD.md)

Install the APK directly on Android (allow installation from your file manager
or browser). This is a separate app from `com.pdfreader.app`, with its own
package name and signing key, so both can be installed side by side.

## Features

- Open PDFs from the file picker, `ACTION_VIEW`, or `ACTION_SEND`
- Page layouts: Continuous, Single page, Two-page view
- Night mode (inverted page rendering) and Theme (System / Light / Dark)
- Pan, fling, and pinch-to-zoom
- Double tap: fit the page's text width to the display width (removes white side
  margins by scanning the rendered bitmap's ink bounds, clamped 1x-3x); double tap
  again restores the previous zoom
- Full screen: hides the app toolbar and system bars; one tap on the document
  briefly brings them back (3.5 s) so the app's own top-right menu button is usable
- Full "More options" menu: Full screen / Exit full screen, Night mode /
  Turn off night mode, Theme (System/Light/Dark), Page layout (Continuous /
  Single page / Two-page view), Go to page, Page thumbnails, Find in document,
  Contents, Bookmark this page / Remove bookmark, Bookmarks, Read page aloud /
  Stop reading, Print, Share PDF, PDF to CSV, Open PDF, Licenses, About
- Print via Android's system print service; share PDF via a cache-only
  `ContentProvider` (`org.opensource.pdfreader.fileprovider`)
- PDF text to CSV export using positioned text extraction (columns detected from
  horizontal gaps); saved to `Download/OpenPdfReader/`
- On-device crash diagnostics written to `Download/OpenPdfReader/crash-*.log`

## Privacy

No network access, no ads, no analytics, no account. PDFs, printed/shared copies,
and exported CSV files stay on your device. The app only reads the PDF you choose
and writes CSV/crash logs to public `Download/OpenPdfReader/`.

## Dependencies (all permissive)

| Component | License | Purpose |
|---|---|---|
| PDFBox-Android 2.0.27.0 | Apache-2.0 | Positioned text extraction for CSV; ships cmap/glyphlist assets |
| Bouncy Castle 1.72 | Bouncy Castle License (MIT-style) | PDFBox crypto dependency |
| Android platform `android.graphics.pdf.PdfRenderer` | Apache-2.0 | System PDF rendering (no bundled native PDF library) |
| This app's code | MIT | Viewer UI and gestures |

The clean-room Java sources in this repository use only permissive components.
The published v1.3.x APKs are rebuilt from the MuPDF-backed viewer and are
GPL-3.0-or-later (including MuPDF under AGPL-3.0 or an Artifex commercial
license); see [REBUILD.md](REBUILD.md) and the in-app "Licenses" screen.

## Build from source

Requirements: JDK 17+ (21 recommended), Android SDK platform 34 (`android.jar`),
`aapt2`, `d8`, `zipalign`, `apksigner`, `keytool`, `zip`, `python3`, `curl`.

```bash
./scripts/fetch-deps.sh   # download and verify pinned dependency artifacts
./build.sh
```

Output: `build/open-pdf-reader-signed.apk` (`org.opensource.pdfreader`,
minSdk 26, targetSdk 34).

For the published v1.3.x APKs and their apktool rebuild kit, see
[REBUILD.md](REBUILD.md).

Dependency artifacts are pinned with SHA-256 in `scripts/fetch-deps.sh` and are
not committed to the repository. The build signs with a local keystore at
`~/.signing-keys/open-pdf-reader.jks`; keystores are **not** included in this repo.
Set `KEYSTORE`, `KS_ALIAS`, and `KS_PASS` in the environment to use your own
release key before distributing independently.

## Releases

See [RELEASE_NOTES.md](RELEASE_NOTES.md) for notes on the current base release,
the release checklist for upcoming versions, and the planned roadmap.

## License

MIT — see [LICENSE](LICENSE). Third-party notices are in [NOTICE](NOTICE).
