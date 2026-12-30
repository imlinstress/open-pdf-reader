# Rebuilding Open PDF Reader v1.3.1

The published v1.3.0 and v1.3.1 APKs (`org.opensource.pdfreader`,
versionCode 16 / 17) are rebuilt from the working MuPDF-backed viewer rather
than from the clean-room Java sources in `app/`.

## Rebuild kit

Download `open-pdf-reader-v1.3.1-rebuild-kit.zip` from the
[v1.3.1 release](https://github.com/imlinstress/open-pdf-reader/releases/tag/v1.3.1).

It contains:
- `kit/decoded/` — complete apktool-decoded source tree of v1.3.1
- `kit/apktool.jar` — apktool 3.0.3
- `kit/build.sh` — rebuild + align + sign script
- `kit/README.md` — instructions

Requirements: `aapt2`, `zipalign`, `apksigner`, `keytool`, JDK, `apktool.jar`
(included).

```bash
unzip open-pdf-reader-v1.3.1-rebuild-kit.zip
cd kit
export KS_PASS='<your own keystore password>'
export KEYSTORE='/path/to/your.jks'   # optional
export KS_ALIAS='openpdfreader'
./build.sh open-pdf-reader-v1.3.1
```

Before building a new version, bump `versionCode` and `versionName` in
`decoded/apktool.yml` (and the About string in
`decoded/smali_classes9/org/opensource/pdfreader/feature/viewer/ViewerFullscreen.smali`).
Verify the resulting APK with `apksigner verify` and Android ART bytecode
verification before distributing.

## Signing keys

No signing keystores or passwords are committed or included in releases.
Embedded certificate/key strings inside APKs and source are unchanged. Only
the holder of the local signing key can publish in-place updates for a given
signing identity; a different key requires uninstalling the previous version.
