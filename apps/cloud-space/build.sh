#!/bin/bash
# Cloud Space shell build — manual aapt2/javac/d8, no Gradle.
# Requires: JDK 17 (JAVA_HOME) and Android SDK with build-tools 34 + platform android-34 (ANDROID_HOME).
# Optional signing via environment only (never commit a keystore or passwords):
#   KEYSTORE_PATH=/path/to/release.keystore KEY_ALIAS=cloudspace \
#   STORE_PASS=... KEY_PASS=... ./build.sh
# Without KEYSTORE_PATH the output is an unsigned (aligned) APK.
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17 installation}"
: "${ANDROID_HOME:?set ANDROID_HOME to an Android SDK installation}"
BT="${BUILD_TOOLS_VERSION:-34.0.0}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/$BT:$PATH"
AAPT2="$ANDROID_HOME/build-tools/$BT/aapt2"
D8="$ANDROID_HOME/build-tools/$BT/d8"
ZIPALIGN="$ANDROID_HOME/build-tools/$BT/zipalign"
APKSIGNER="$ANDROID_HOME/build-tools/$BT/apksigner"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
APP="$PWD/app/src/main"
BUILD="$PWD/build"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"
OUT="$PWD/CloudSpace-$VERSION_NAME.apk"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"
"$AAPT2" compile --dir "$APP/res" -o "$BUILD/compiled.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest "$APP/AndroidManifest.xml" \
  -o "$BUILD/unsigned.apk" --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java "$BUILD/gen" --auto-add-overlay "$BUILD/compiled.zip"
find "$BUILD/gen" -name "*.java" > "$BUILD/sources.txt"
for f in MainActivity BrowserActivity AdminReceiver InstallReceiver; do
  echo "$APP/java/me/botswork/cloudspace/$f.java" >> "$BUILD/sources.txt"
done
javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"
jar --create --file "$BUILD/classes.jar" -C "$BUILD/classes" .
"$D8" --release --output "$BUILD/dex" --lib "$ANDROID_JAR" "$BUILD/classes.jar"
cp "$BUILD/unsigned.apk" "$BUILD/with-dex.apk"
zip -j "$BUILD/with-dex.apk" "$BUILD/dex/classes.dex" >/dev/null
"$ZIPALIGN" -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"
if [ -n "${KEYSTORE_PATH:-}" ]; then
  : "${KEY_ALIAS:?set KEY_ALIAS when signing}"
  : "${STORE_PASS:?set STORE_PASS when signing}"
  "$APKSIGNER" sign --ks "$KEYSTORE_PATH" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$STORE_PASS" --key-pass "pass:${KEY_PASS:-$STORE_PASS}" \
    --out "$OUT" "$BUILD/aligned.apk"
  "$APKSIGNER" verify --verbose --print-certs "$OUT"
else
  cp "$BUILD/aligned.apk" "$OUT"
  echo "WARNING: unsigned APK (set KEYSTORE_PATH/KEY_ALIAS/STORE_PASS to sign)"
fi
"$AAPT2" dump badging "$OUT" | head -8
ls -lh "$OUT"; sha256sum "$OUT"; echo "BUILD OK"
