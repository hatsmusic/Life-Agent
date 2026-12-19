# Cloud Space (Android shell)

Cloud Space creates an isolated Android space (managed / work profile) so
apps and their data stay separate from the main profile: list and launch
space apps, import APKs or already-installed packages into the space,
check/import Google Mobile Services components the user already has, and
open links in a small built-in browser. No root required.

> **Scope of this repository:** this is only the project's own shell layer
> (4 Java files + resources + build script), MIT-licensed. The third-party
> virtualization engine used by the production build is **not** included;
> see [NOTICE](NOTICE) for the exact boundary, the engine's license, and
> how to obtain it from upstream.

## Layout

- `app/src/main/java/me/botswork/cloudspace/` — `MainActivity`,
  `BrowserActivity`, `AdminReceiver`, `InstallReceiver`
- `app/src/main/AndroidManifest.xml`, `app/src/main/res/` — manifest,
  themes, strings, vector launcher icon, device-admin declaration
- `build.sh` — manual `aapt2`/`javac`/`d8` build (no Gradle)

## Build

Requirements: JDK 17 and an Android SDK with build-tools 34.0.0 and
platform android-34. No third-party dependencies.

```sh
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh                                  # unsigned aligned APK
VERSION_CODE=2 VERSION_NAME=1.0.1 ./build.sh
```

To sign with your own keystore, pass it via the environment (never commit
a keystore or passwords):

```sh
KEYSTORE_PATH=/path/to/release.keystore KEY_ALIAS=cloudspace \
STORE_PASS='...' KEY_PASS='...' ./build.sh
```

Output: `CloudSpace-<version>.apk` in this directory
(package `me.botswork.cloudspace`, minSdk 26, targetSdk 34).

## Notes

- Creating a managed profile depends on the device/OEM policy; some
  devices refuse it. Apps that detect a managed profile may decline to run.
- Google apps are proprietary and are not bundled or redistributed; the
  shell only imports copies already on the user's device or files the
  user picked themselves.
- Links open in the built-in browser by default (configurable in-app).

## License

MIT — see [LICENSE](LICENSE). Third-party boundary: see [NOTICE](NOTICE).
