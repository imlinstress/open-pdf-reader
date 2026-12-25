#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

ANDROID_JAR="${ANDROID_JAR:-/data/data/com.termux/files/home/android-sdk/platforms/android-34/android.jar}"
AAPT2="${AAPT2:-/data/data/com.termux/files/usr/bin/aapt2}"
D8="${D8:-/data/data/com.termux/files/usr/bin/d8}"
ZIPALIGN="${ZIPALIGN:-/data/data/com.termux/files/usr/bin/zipalign}"
APKSIGNER="${APKSIGNER:-/data/data/com.termux/files/usr/bin/apksigner}"
KEYSTORE="${KEYSTORE:-$ROOT/keystore/open-pdf-reader.jks}"
KS_ALIAS="${KS_ALIAS:-openpdfreader}"
KS_PASS="${KS_PASS:-openpdfreader123}"

rm -rf build
mkdir -p build/gen build/classes build/apk build/deps/pdfium build/deps/pdfbox

echo "[1/6] Compiling resources..."
"$AAPT2" compile --dir app/res -o build/res.zip
"$AAPT2" link -o build/base.apk -I "$ANDROID_JAR" \
    --manifest app/AndroidManifest.xml -R build/res.zip --auto-add-overlay \
    --java build/gen --min-sdk-version 26 --target-sdk-version 34 \
    --version-code 3 --version-name 1.0.2

echo "[2/6] Extracting dependency classes..."
unzip -oq deps/pdfium-android-1.9.0.aar classes.jar -d build/deps/pdfium
unzip -oq deps/pdfbox-android-2.0.27.0.aar classes.jar -d build/deps/pdfbox

echo "[3/6] Compiling Java..."
CP="$ANDROID_JAR:build/deps/pdfium/classes.jar:build/deps/pdfbox/classes.jar:deps/support_min/support-util.jar"
for jar in deps/bc*-1.72.jar; do CP="$CP:$jar"; done
javac -source 8 -target 8 -encoding UTF-8 -classpath "$CP" -d build/classes \
    $(find build/gen app/java -name '*.java')

echo "[4/6] Dexing..."
(cd build/classes && zip -q -r ../classes.jar .)
"$D8" --min-api 26 --lib "$ANDROID_JAR" --output build/apk \
    build/classes.jar build/deps/pdfium/classes.jar build/deps/pdfbox/classes.jar \
    deps/support_min/support-util.jar deps/bc*-1.72.jar

echo "[5/6] Packaging APK..."
python3 scripts/pack.py
"$ZIPALIGN" -f -p 4 build/unsigned.apk build/aligned.apk

echo "[6/6] Signing..."
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -v -keystore "$KEYSTORE" -alias "$KS_ALIAS" \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass "$KS_PASS" -keypass "$KS_PASS" \
        -dname "CN=Open PDF Reader, OU=Local, O=Open Source, L=NA, ST=NA, C=US"
fi
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
    --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
    --v1-signing-enabled true --v2-signing-enabled true \
    --out build/open-pdf-reader-signed.apk build/aligned.apk
"$APKSIGNER" verify build/open-pdf-reader-signed.apk

echo "Built: $ROOT/build/open-pdf-reader-signed.apk"
