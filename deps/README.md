# Pinned third-party dependencies

The binary dependency artifacts are not committed to this repository. Run
`./scripts/fetch-deps.sh` to download and verify them (SHA-256 pinned) before
running `./build.sh`.

| Artifact | Version | License | Origin |
|---|---|---|---|
| `pdfium-android-1.9.0.aar` | 1.9.0 | Apache-2.0 (PDFium: BSD-3-Clause) | Maven Central `com.github.barteksc` |
| `pdfbox-android-2.0.27.0.aar` | 2.0.27.0 | Apache-2.0 | Maven Central `com.tom-roush` |
| `bcprov-jdk15to18-1.72.jar` | 1.72 | Bouncy Castle License (MIT-style) | Maven Central `org.bouncycastle` |
| `bcpkix-jdk15to18-1.72.jar` | 1.72 | Bouncy Castle License (MIT-style) | Maven Central `org.bouncycastle` |
| `bcutil-jdk15to18-1.72.jar` | 1.72 | Bouncy Castle License (MIT-style) | Maven Central `org.bouncycastle` |
| `support-compat-27.1.1.aar` | 27.1.1 | Apache-2.0 | Google Maven `com.android.support` |

Only `android/support/v4/util/*` (29 classes, including `ArrayMap`) is extracted
from `support-compat-27.1.1.aar` into `support_min/support-util.jar` to satisfy
`com.shockwave.pdfium.PdfDocument`.

See [NOTICE](../NOTICE) and `app/assets/` for full license texts.
