#!/usr/bin/env bash
# Download and verify the pinned third-party dependency artifacts
# used by build.sh. All are permissively licensed (see NOTICE).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
mkdir -p deps/support_min deps/support_27_extract deps/support_compat_extract

fetch() {
    local url="$1" dest="$2" expected="$3" actual
    if [ -f "$dest" ]; then
        actual="$(sha256sum "$dest" | awk '{print $1}')"
        if [ "$actual" = "$expected" ]; then
            echo "cached: $dest"
            return 0
        fi
        echo "checksum mismatch for $dest; re-downloading" >&2
    fi
    echo "fetching: $dest"
    curl -fL --retry 3 -o "$dest" "$url"
    actual="$(sha256sum "$dest" | awk '{print $1}')"
    if [ "$actual" != "$expected" ]; then
        echo "ERROR: SHA-256 mismatch for $dest (got $actual, expected $expected)" >&2
        exit 1
    fi
}

MAVEN="https://repo1.maven.org/maven2"
GOOGLE="https://dl.google.com/dl/android/maven2"

fetch "$MAVEN/com/github/barteksc/pdfium-android/1.9.0/pdfium-android-1.9.0.aar" \
    deps/pdfium-android-1.9.0.aar \
    2992e86cce9ad5576e9c47a99cc2ba8cb75777016944ad30fbed3d7b8f6caf3f

fetch "$MAVEN/com/tom-roush/pdfbox-android/2.0.27.0/pdfbox-android-2.0.27.0.aar" \
    deps/pdfbox-android-2.0.27.0.aar \
    30277f879cfd571db2a137582c95516a0d4ea6778e945519bc58ca93d57d88c7

fetch "$MAVEN/org/bouncycastle/bcprov-jdk15to18/1.72/bcprov-jdk15to18-1.72.jar" \
    deps/bcprov-jdk15to18-1.72.jar \
    ea66ea8a450810b2193e8bf9a7ad3e46307c9896224c0f407d1b7d96ba1221cc

fetch "$MAVEN/org/bouncycastle/bcpkix-jdk15to18/1.72/bcpkix-jdk15to18-1.72.jar" \
    deps/bcpkix-jdk15to18-1.72.jar \
    d9b97477b72499bcee02f5a906510810257ff36a94bf69fbca0b1e65e7ffdb6e

fetch "$MAVEN/org/bouncycastle/bcutil-jdk15to18/1.72/bcutil-jdk15to18-1.72.jar" \
    deps/bcutil-jdk15to18-1.72.jar \
    d92184bdeb3105a11ad9e36acbd66b5f8eed091b08b9c8f3e2549e42b7f131f1

fetch "$GOOGLE/com/android/support/support-compat/27.1.1/support-compat-27.1.1.aar" \
    deps/support-compat-27.1.1.aar \
    880ce01ff5be42b233ff8ec0c61cefb7dc3dc9500fea9e24423214813ac27ea2

# Extract only android/support/v4/util/* (ArrayMap and its helpers)
# needed by pdfium-android's PdfDocument.
if [ ! -f deps/support_min/support-util.jar ]; then
    echo "extracting: deps/support_min/support-util.jar"
    unzip -oq deps/support-compat-27.1.1.aar classes.jar -d deps/support_compat_extract
    (cd deps/support_compat_extract && unzip -oq classes.jar 'android/support/v4/util/*' \
        && zip -q -r ../support_min/support-util.jar android)
fi
# Jar timestamps vary by zip implementation, so verify the expected classes.
count="$(unzip -Z1 deps/support_min/support-util.jar | grep -c '\.class$')"
if [ "$count" != "29" ] || ! unzip -Z1 deps/support_min/support-util.jar | grep -q '^android/support/v4/util/ArrayMap\.class$'; then
    echo "ERROR: support-util.jar contents unexpected ($count classes)" >&2
    exit 1
fi

echo "All dependencies verified."
