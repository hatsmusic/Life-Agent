# Life for Android

Life is the Android client for [BotWork](https://botswork.me)
(package `me.botswork.app`, version 2.0.24 / versionCode 40 at the
time of this source drop). The main UI is the BotWork web frontend
running in a WebView; the native layer around it provides:

- native login (email/password + token session, injected into the
  WebView as a session cookie) with a persistent-session refresh
  loop: on cold start the app rotates its token and re-plants the
  session cookie, so a signed-in user is not asked for the password
  again just because the WebView cookie jar was cleared,
- optional biometric unlock (framework `BiometricPrompt`, API 28+,
  off by default) gating entry to the signed-in session,
- QR sign-in confirmation: scan the code shown on the website login
  page and confirm (or cancel) the browser sign-in from the app,
- a built-in browser panel for external links, with a link-routing
  policy (in-app vs. external apps such as Telegram),
- an in-app proxy (HTTP / SOCKS5, plus `vless://`, `ss://`,
  `trojan://` and `vmess://` node links and subscriptions via an
  embedded Xray core) applied to WebView traffic through AndroidX
  WebKit's `ProxyController`,
- downloads with a foreground service and install hand-off,
- an optional floating-assistant bubble (off by default),
- in-app update checks against a version manifest.

`ChatActivity.java` and `Markdown.java` are legacy native-chat
sources kept for reference; they are not declared in the manifest
and are not compiled into the app (see `build.sh`).

## Configuration

All service endpoints live in one file:
`app/src/main/java/me/botswork/app/AppConfig.java`. The defaults
point at the public BotWork service (`https://botswork.me`). To run
against your own deployment, change `BASE_URL` / `SERVICE_HOST`
there, plus the deep-link host in `AndroidManifest.xml` and the
shortcut URLs in `res/xml/shortcuts.xml` (XML cannot reference Java
constants), then rebuild.

Optional endpoints (store front, mirror/rescue entry, companion
browser download page) default to empty = disabled in this tree; set
them in `AppConfig` to enable the corresponding buttons.
`UPDATE_URL` can be set to `""` to disable update checks.

## Building

There is no Gradle build; `build.sh` drives `aapt2`, `javac` and
`d8` directly.

### Prerequisites

- JDK 17 (`JAVA_HOME` set, or `javac`/`keytool` on `PATH`)
- Android SDK with:
  - `platforms;android-34`
  - `build-tools;34.0.0`
  - `build-tools;35.0.0` (its D8 is required — the 34 D8 crashes on
    the libv2ray `go/Seq` classes)
- `zip` on `PATH`
- The three third-party jars and the Xray native library, which are
  **not** shipped in this repository (see [NOTICE.md](NOTICE.md)
  and [libs/README.md](libs/README.md)):
  - `libs/webkit-classes.jar` (AndroidX WebKit 1.11.0)
  - `libs/libv2ray-classes.jar` and
    `app/src/main/jniLibs/arm64-v8a/libgojni.so`
    (AndroidLibXrayLite, the version used upstream is v26.12.11)
  - `libs/zxing-core-3.5.3.jar` (ZXing core 3.5.3, QR decoding)

```sh
export ANDROID_HOME="$HOME/Android/Sdk"   # or ANDROID_SDK_ROOT
sdkmanager 'platforms;android-34' 'build-tools;34.0.0' 'build-tools;35.0.0'
# ... place the jars / .so as described in NOTICE.md ...
./build.sh
```

Without signing variables (below) this produces an unsigned,
zipaligned APK at `build/aligned.apk`. To build without the Xray
core at all (node-link proxy profiles will not work), use
`LIFE_SKIP_XRAY=1 ./build.sh`.

### Signing with your own key

Release signing keys are never part of this repository, and
`build.sh` never generates a keystore or writes a password to disk.
Create your own key once:

```sh
keytool -genkeypair -alias life -keyalg RSA -keysize 2048 \
  -validity 10000 -keystore life-release.keystore
```

Then pass it via the environment:

```sh
LIFE_KEYSTORE=life-release.keystore \
LIFE_KEY_ALIAS=life \
LIFE_KEYSTORE_PASSWORD='…' \
./build.sh        # -> Life-<version>.apk, verified with apksigner
```

`LIFE_KEY_PASSWORD` defaults to the keystore password. Keep the
keystore and passwords out of version control (`.gitignore` already
covers `*.keystore` / `*.jks`); losing the key means users cannot
upgrade in place. Note that an APK signed with your key will not
install over the official Life app (different signature) — uninstall
the official build first, or change the package name in
`AndroidManifest.xml` for your fork.

## Project layout

```
app/src/main/
  AndroidManifest.xml
  java/me/botswork/app/   30 Java sources (incl. AppConfig)
  res/                    layouts, values, shortcuts, vector icons
  jniLibs/arm64-v8a/      libgojni.so goes here (not shipped)
libs/                     third-party jars go here (not shipped)
assets/icon.svg           vector launcher mark (see below)
build.sh                  aapt2 + javac + d8 build, env-based signing
NOTICE.md                 third-party components and how to fetch them
```

The launcher icon in this tree is a vector approximation
(`res/drawable/ic_launcher_*.xml`, mirrored in `assets/icon.svg`);
the original raster artwork is not shipped. Replace it with your
own icon if you redistribute a fork.

minSdk 24, targetSdk 34, arm64-v8a only (the Xray core is shipped
for that ABI only).

## License

See the license file at the root of the repository this directory
belongs to. Third-party components keep their own licenses — see
[NOTICE.md](NOTICE.md).
