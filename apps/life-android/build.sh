#!/bin/bash
# Life Android build — manual aapt2 / javac / d8 pipeline, no Gradle.
#
# Prerequisites (see README.md):
#   - JDK 17 (JAVA_HOME, or javac/keytool on PATH)
#   - Android SDK (ANDROID_HOME or ANDROID_SDK_ROOT) with
#     platforms;android-34, build-tools;34.0.0 and build-tools;35.0.0
#     (D8 from 35 is required: the 34 D8 crashes on the libv2ray
#     go/Seq classes)
#   - Third-party jars in libs/ and the Xray native library in
#     app/src/main/jniLibs/arm64-v8a/ — neither is shipped in this
#     repository; fetch them as described in NOTICE.md / libs/README.md.
#
# Signing is opt-in via environment variables; nothing is generated
# and no password is ever written to disk by this script:
#   LIFE_KEYSTORE           path to your keystore
#   LIFE_KEY_ALIAS          key alias (default: life)
#   LIFE_KEYSTORE_PASSWORD  keystore password
#   LIFE_KEY_PASSWORD       key password (default: keystore password)
# Without LIFE_KEYSTORE the build stops at an unsigned, zipaligned
# APK (build/aligned.apk) that you can sign yourself.
#
# Set LIFE_SKIP_XRAY=1 to build without libgojni.so (node-link proxy
# profiles will then fail at runtime; everything else works).
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
APP="$ROOT/app/src/main"
BUILD="$ROOT/build"

ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$ANDROID_HOME" ]; then
  echo "error: set ANDROID_HOME (or ANDROID_SDK_ROOT) to your Android SDK" >&2
  exit 1
fi
if [ -n "${JAVA_HOME:-}" ]; then
  PATH="$JAVA_HOME/bin:$PATH"
fi
export PATH

BT34="$ANDROID_HOME/build-tools/34.0.0"
BT35="$ANDROID_HOME/build-tools/35.0.0"
AAPT2="$BT34/aapt2"
D8="$BT35/d8"
[ -x "$D8" ] || D8="$BT34/d8"
ZIPALIGN="$BT34/zipalign"
APKSIGNER="$BT34/apksigner"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
for tool in "$AAPT2" "$D8" "$ZIPALIGN" "$APKSIGNER" "$ANDROID_JAR"; do
  if [ ! -e "$tool" ]; then
    echo "error: missing $tool" >&2
    echo "install: sdkmanager 'platforms;android-34' 'build-tools;34.0.0' 'build-tools;35.0.0'" >&2
    exit 1
  fi
done
command -v javac >/dev/null || { echo "error: javac not found (install JDK 17, set JAVA_HOME)" >&2; exit 1; }
command -v zip >/dev/null || { echo "error: zip not found" >&2; exit 1; }

for jar in libs/webkit-classes.jar libs/libv2ray-classes.jar libs/zxing-core-3.5.3.jar; do
  if [ ! -f "$ROOT/$jar" ]; then
    echo "error: missing $jar — see libs/README.md and NOTICE.md" >&2
    exit 1
  fi
done
NATIVE_LIB="$APP/jniLibs/arm64-v8a/libgojni.so"
if [ ! -f "$NATIVE_LIB" ] && [ "${LIFE_SKIP_XRAY:-0}" != "1" ]; then
  echo "error: missing $NATIVE_LIB" >&2
  echo "fetch libv2ray.aar from AndroidLibXrayLite (see NOTICE.md), or" >&2
  echo "build without the Xray core: LIFE_SKIP_XRAY=1 ./build.sh" >&2
  exit 1
fi

# Version comes from the manifest, never hard-coded here.
VERSION_NAME=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$APP/AndroidManifest.xml" | head -n1)
VERSION_CODE=$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' "$APP/AndroidManifest.xml" | head -n1)
echo "== Life $VERSION_NAME (versionCode $VERSION_CODE) =="

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "== 1. aapt2 compile resources =="
"$AAPT2" compile --dir "$APP/res" -o "$BUILD/compiled.zip"

echo "== 2. aapt2 link (minSdk 24, targetSdk 34) =="
"$AAPT2" link -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  -o "$BUILD/unsigned.apk" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --java "$BUILD/gen" \
  --auto-add-overlay \
  "$BUILD/compiled.zip"

echo "== 3. javac =="
# ChatActivity.java / Markdown.java are legacy native-chat sources kept
# for reference; they are not declared in the manifest and are not
# part of the shipped app, so they are excluded here.
find "$BUILD/gen" -name "*.java" > "$BUILD/sources.txt"
find "$APP/java" -name "*.java" \
  ! -name "ChatActivity.java" ! -name "Markdown.java" >> "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 \
  -cp "$ANDROID_JAR:$ROOT/libs/webkit-classes.jar:$ROOT/libs/libv2ray-classes.jar:$ROOT/libs/zxing-core-3.5.3.jar" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== 4. d8 dex =="
jar --create --file "$BUILD/classes.jar" -C "$BUILD/classes" .
"$D8" --release --output "$BUILD/dex" --lib "$ANDROID_JAR" \
  "$BUILD/classes.jar" "$ROOT/libs/webkit-classes.jar" "$ROOT/libs/libv2ray-classes.jar" \
  "$ROOT/libs/zxing-core-3.5.3.jar"

echo "== 5. assemble APK =="
cp "$BUILD/unsigned.apk" "$BUILD/unsigned-with-dex.apk"
zip -j "$BUILD/unsigned-with-dex.apk" "$BUILD/dex/classes.dex" >/dev/null
if [ -f "$NATIVE_LIB" ]; then
  # Xray core native lib (arm64-v8a only; geoip/geosite assets are not
  # used — routing does not use geo rules). Path must be lib/<abi>/.
  mkdir -p "$BUILD/native/lib/arm64-v8a"
  cp "$NATIVE_LIB" "$BUILD/native/lib/arm64-v8a/"
  (cd "$BUILD/native" && zip -r "$BUILD/unsigned-with-dex.apk" lib >/dev/null)
else
  echo "warning: building WITHOUT libgojni.so (LIFE_SKIP_XRAY=1);"
  echo "         node-link proxy profiles will not work in this APK"
fi

echo "== 6. zipalign =="
"$ZIPALIGN" -f -p 4 "$BUILD/unsigned-with-dex.apk" "$BUILD/aligned.apk"

if [ -z "${LIFE_KEYSTORE:-}" ]; then
  echo "== 7. signing skipped (LIFE_KEYSTORE not set) =="
  echo "unsigned APK: $BUILD/aligned.apk"
  echo "sign it with your own key, e.g.:"
  echo "  keytool -genkeypair -alias life -keyalg RSA -keysize 2048 \\"
  echo "    -validity 10000 -keystore life-release.keystore"
  echo "  LIFE_KEYSTORE=life-release.keystore LIFE_KEY_ALIAS=life \\"
  echo "    LIFE_KEYSTORE_PASSWORD=... ./build.sh"
  echo "BUILD OK (unsigned)"
  exit 0
fi

echo "== 7. apksigner sign =="
: "${LIFE_KEYSTORE_PASSWORD:?set LIFE_KEYSTORE_PASSWORD}"
OUT="$ROOT/Life-$VERSION_NAME.apk"
"$APKSIGNER" sign --ks "$LIFE_KEYSTORE" \
  --ks-key-alias "${LIFE_KEY_ALIAS:-life}" \
  --ks-pass "pass:$LIFE_KEYSTORE_PASSWORD" \
  --key-pass "pass:${LIFE_KEY_PASSWORD:-$LIFE_KEYSTORE_PASSWORD}" \
  --out "$OUT" "$BUILD/aligned.apk"

echo "== 8. verify =="
"$APKSIGNER" verify --verbose --print-certs "$OUT"
BADGING=$("$AAPT2" dump badging "$OUT" | sed -n '1p'); echo "$BADGING"
echo "$BADGING" | grep -q "versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" \
  || { echo "VERSION MISMATCH: manifest vs APK badging" >&2; exit 1; }
ls -lh "$OUT"
sha256sum "$OUT" 2>/dev/null || shasum -a 256 "$OUT"
echo "BUILD OK"
