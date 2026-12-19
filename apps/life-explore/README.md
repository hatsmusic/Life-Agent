# Life Explore

An Android browser with two editions built from one codebase:

- **Lite** — system WebView engine only, minSdk 24, small APK.
- **Gecko** — system WebView **and** GeckoView, selectable in settings
  (with a per-page "open in the other engine" fallback), minSdk 26,
  much larger APK because it embeds the Gecko engine.

Both editions use the same package name (`me.lifebrowser.app`). Signed
with the same key, either edition installs over the other and keeps
bookmarks, history, sessions and logins.

Features include: multiple tabs with session restore, bookmarks
(including a persistent bookmarks page with HTML import/export),
history, downloads, find-in-page, desktop mode, text sizing, reader
mode and translation hand-off (WebView engine), incognito tabs
(true isolation on the Gecko engine), light/dark themes with
site theme-color support, link routing that opens links in the
built-in browser first (external browser is always an explicit
choice), and an optional in-app proxy.

## In-app proxy

The proxy is **bring-your-own**: no proxy servers, nodes or
subscriptions are bundled or provided. Users can configure an
HTTP/SOCKS5 proxy or paste their own node link
(`vless://`, `vmess://`, `trojan://`, `ss://`) or subscription URL.
Node links run on the Xray core (see below); plain HTTP/SOCKS5
upstreams use a small local forwarding proxy in this codebase.
Proxy credentials entered by the user stay on the device
(encrypted at rest) and are never sent anywhere except to the
proxy the user configured.

## Third-party components (not bundled)

This repository contains only Life Explore's own source code.
Third-party binaries are **downloaded at build time** into `libs/`
(git-ignored) and are not part of this repository:

| Component | Version | Used for | Licence |
|---|---|---|---|
| AndroidLibXrayLite (`libv2ray.aar`) | v26.12.11 | Xray core for node-link proxying | LGPL-3.0 (wrapper) |
| Xray-core (inside the above) | via v26.12.11 | proxy protocols | MPL-2.0 |
| AndroidX WebKit | 1.11.0 | WebView proxy override etc. | Apache-2.0 |
| GeckoView (arm64-v8a) | 162.0.20261204170453 | Gecko edition engine | MPL-2.0 |
| GeckoView transitive deps | see `third-party/gecko-deps.tsv` | AndroidX, Media3, Kotlin, Guava, Play Services, … | mostly Apache-2.0; Play Services under the Android SDK Licence |

See [NOTICE.md](NOTICE.md) for the full list, sources, and what
redistributing a built APK obliges you to do. In particular, the
LGPL-3.0/MPL-2.0 components keep their own licences: building an APK
does not relicense them, and distributing an APK means complying
with those licences (notices, source availability, relinking, …).

## Building

Prerequisites:

- JDK 17
- Android SDK with `build-tools;34.0.0` and `platforms;android-34`
  (set `ANDROID_HOME` or `ANDROID_SDK_ROOT`)
- `python3`, `zip`, `unzip`, `curl`-free network access for the
  fetch step (it uses Python's standard library)

No Gradle is used; `build.sh` drives `aapt2`, `javac`, `d8`,
`zipalign` and `apksigner` directly.

```sh
# 1. Fetch pinned third-party artifacts (SHA-256 verified) into libs/
python3 tools/fetch_third_party.py lite     # or: gecko

# 2. Build (unsigned unless signing env vars are set, see below)
./build.sh lite     # -> LifeExplore-2.1.9-unsigned.apk
./build.sh gecko    # -> LifeExplore-2.1.9-gecko-unsigned.apk
```

The fetch script downloads from Google Maven, Mozilla Maven, Maven
Central and the AndroidLibXrayLite GitHub release, and refuses any
artifact whose SHA-256 does not match the pinned value. Mirrors can
be used via `WEBKIT_URL`, `LIBV2RAY_URL` and `GECKOVIEW_URL`, but
they must serve byte-identical artifacts.

Notes:

- Only `arm64-v8a` native libraries are packaged.
- GeckoView ships roughly monthly with security fixes. To update,
  bump `GECKO_VER` in `build.sh`, refresh
  `third-party/gecko-deps.tsv` from the new GeckoView POM, update
  the pinned SHA-256 in `tools/fetch_third_party.py`, and rebuild.
  Do not ship a stale GeckoView.
- Launcher PNGs for API 24–25 are generated at build time from the
  vector/SVG sources (`assets/icon.svg`,
  `app/src/main/res/drawable/ic_launcher_*.xml`) by
  `tools/generate_launcher_icons.py`; no PNGs are committed.

## Signing with your own key

Create your own keystore (keep it and its passwords out of git):

```sh
keytool -genkeypair -v -keystore life-explore.keystore \
  -alias life-explore -keyalg RSA -keysize 2048 -validity 10000
```

Then build signed:

```sh
KEYSTORE_PATH=/path/to/life-explore.keystore \
KEYSTORE_ALIAS=life-explore \
KEYSTORE_PASSWORD='…' KEY_PASSWORD='…' \
./build.sh lite
```

Sign both editions with the same key if you want them to install
over each other. An APK signed with a different key cannot update
an installed copy; users would have to uninstall first (losing
app data).

## Configuration

Deployment-specific values live in
`app/src/main/java/me/lifebrowser/app/AppConfig.java` and can be
overridden at build time via environment variables:

| Variable | Default | Meaning |
|---|---|---|
| `OWN_DOMAIN` | `botswork.me` | Own site domain: built-in-first link handling and optional proxy bypass. `""` disables. |
| `UPDATE_BASE_URL` | `` | Base URL serving `version.json` + update APKs. `""` disables update checks. |
| `COMPANION_PACKAGE` | `me.botswork.app` | Companion app offered as an explicit link target. |
| `COMPANION_NAME` | `Life` | Companion app display name in menus. |
| `VERSION_CODE` / `VERSION_NAME` | `24` / `2.1.9` | APK version. |

Forks should point `UPDATE_BASE_URL` at their own hosting (or
disable it) and sign with their own key, so their users are not
offered updates signed by someone else. The update checker only
accepts APK URLs under `UPDATE_BASE_URL`, and Android itself will
refuse an update signed with a different key.

`version.json` format:

```json
{
  "versionCode": 25,
  "versionName": "2.2.0",
  "changelog": "What changed",
  "apkUrl": "https://example.com/life-browser/LifeExplore-2.2.0.apk",
  "geckoApkUrl": "https://example.com/life-browser/LifeExplore-2.2.0-gecko.apk"
}
```

## Layout

```
app/src/main/java/me/lifebrowser/app/   own Java sources (no Gradle)
app/src/main/res/                      resources (vector icons only)
app/src/main/AndroidManifest.xml
assets/icon.svg                        launcher mark source
build.sh                               manual aapt2/javac/d8 build
tools/fetch_third_party.py             pinned third-party downloads
tools/generate_launcher_icons.py       legacy launcher PNG generation
third-party/gecko-deps.tsv             pinned GeckoView dependencies
NOTICE.md                              third-party licences & duties
libs/                                  downloaded artifacts (git-ignored)
```

## Licence

Life Explore's own code is covered by the licence in the repository
root. Third-party components fetched at build time are **not**
covered by that licence; see [NOTICE.md](NOTICE.md).
