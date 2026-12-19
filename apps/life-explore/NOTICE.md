# Third-party notices — Life Explore

This repository contains only Life Explore's own source code.
**No third-party code or binaries are bundled in it** — no Gecko,
no Xray/`libv2ray`, no AndroidX, no `.aar`/`.jar`/`.so`, no APKs.
At build time, `tools/fetch_third_party.py` downloads the pinned
artifacts below into `libs/` (git-ignored), verifying SHA-256.
Anyone who builds and especially anyone who **redistributes a built
APK** must comply with each component's licence. This file is a
summary, not legal advice; the upstream licence texts govern.

## Components fetched at build time

### Proxy core (both editions)

| Component | Version | Source | Licence |
|---|---|---|---|
| AndroidLibXrayLite (`libv2ray.aar`: `libv2ray.*` Java API + `libgojni.so`) | v26.12.11 | github.com/2dust/AndroidLibXrayLite releases | **LGPL-3.0** |
| Xray-core (the Go proxy core inside `libgojni.so`) | as bundled by AndroidLibXrayLite v26.12.11 | github.com/XTLS/Xray-core | **MPL-2.0** |
| Go runtime / gomobile bindings and Xray-core's Go dependencies (inside `libgojni.so`) | as bundled | respective upstream projects | BSD-3-Clause and other permissive licences; retain upstream notices |

Notes:

- Only `classes.jar` and `jni/arm64-v8a/libgojni.so` are taken from
  `libv2ray.aar`. Its bundled `geoip.dat` / `geosite.dat` data files
  are **not** copied into the APK.
- This codebase calls the `libv2ray.*` API; it does not copy code
  from v2rayNG. **v2rayNG itself is GPL-3.0** — do not copy its app
  code into this project unless you intend the result to be GPL-3.0.
  The library actually linked here, AndroidLibXrayLite, is LGPL-3.0,
  and Xray-core is MPL-2.0; neither is GPL, and no GPL code is in
  this repository.
- Redistributing an APK containing `libgojni.so` triggers LGPL-3.0
  duties for AndroidLibXrayLite (prominent notice, licence text,
  source availability for the library, and a way for users to
  relink/replace the library, e.g. by rebuilding with a modified
  `libv2ray.aar` using this build system) and MPL-2.0 duties for
  Xray-core (licence notice and source availability for MPL-covered
  files). Keep this NOTICE with any distribution and point users to
  the upstream sources above.

### WebView support (both editions)

| Component | Version | Source | Licence |
|---|---|---|---|
| AndroidX WebKit (`androidx.webkit`) | 1.11.0 | Google Maven (`dl.google.com/dl/android/maven2`) | Apache-2.0 |

### Gecko engine (gecko edition only)

| Component | Version | Source | Licence |
|---|---|---|---|
| GeckoView `geckoview-arm64-v8a` | 162.0.20261204170453 | Mozilla Maven (`maven.mozilla.org/maven2`), POM declares MPL-2.0 | **MPL-2.0** (plus notices for components inside Gecko; see the AAR/upstream) |

GeckoView's transitive dependencies are pinned in
`third-party/gecko-deps.tsv` (52 artifacts) and fetched from Google
Maven / Maven Central. By licence, per their POMs:

- **Apache-2.0**: all AndroidX artifacts (activity, annotation,
  arch.core, collection, concurrent, core, customview, exifinterface,
  fragment, interpolator, lifecycle, loader, profileinstaller,
  savedstate, startup, tracing, versionedparcelable, viewpager),
  AndroidX Media3 1.11.1 (common, container, database, datasource,
  decoder, exoplayer, exoplayer-hls, extractor), Kotlin stdlib
  2.4.21 / 1.9.0, kotlinx-coroutines 1.9.0, Guava 33.3.1-android
  (incl. failureaccess, listenablefuture), JetBrains annotations
  23.0.0, JSpecify 1.0.0, SnakeYAML 2.2.
- **Android SDK Licence (proprietary Google terms, not open
  source)**: Google Play Services base 18.7.2, basement 18.9.0,
  fido 21.3.1, tasks 18.3.2. These come in only as GeckoView
  dependencies. Redistributors must accept Google's terms for them;
  they cannot be relicensed, and a fully open-source build would
  need to drop or replace this dependency chain.

The Gecko manifest components merged into the APK are extracted from
the downloaded GeckoView AAR at build time; they are not copied into
this repository.

## What this means in practice

- **Source repository**: contains only own code; the repository
  licence applies to it. Merely referencing third-party APIs and
  download coordinates does not import their code.
- **Built APK**: is a combined work containing LGPL-3.0, MPL-2.0,
  Apache-2.0 and proprietary-terms components. Distributing it
  requires honouring all of them (notices/licence texts, MPL/LGPL
  source availability, LGPL relinking, Apache NOTICE retention,
  Google's Play Services terms). Shipping this NOTICE.md (or its
  contents) with the APK and linking the upstream sources is the
  minimum; get proper advice for commercial distribution.
- **Updates**: GeckoView and Xray-core are security-sensitive.
  Keep them current (see README) rather than redistributing stale
  pinned versions indefinitely.
