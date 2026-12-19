# Third-party components

No third-party binaries are redistributed in this source tree. The
components below must be fetched by whoever builds the app; each
keeps its own license, and redistributing a built APK means
complying with those licenses (in particular the LGPL notice/source
obligations for AndroidLibXrayLite).

| Component | Version used upstream | License | Used as | Where to get it |
|---|---|---|---|---|
| AndroidX WebKit (`androidx.webkit:webkit`) | 1.11.0 | Apache-2.0 | `libs/webkit-classes.jar` — WebView `ProxyController` override | Google Maven (`google()` repository), e.g. `https://dl.google.com/android/repository/addons_list-5.xml` / Maven Central mirror of `androidx.webkit:webkit:1.11.0` |
| AndroidLibXrayLite (2dust) | v26.12.11 | LGPL-3.0 (wrapper); bundles Xray-core, MPL-2.0 | `libs/libv2ray-classes.jar` + `app/src/main/jniLibs/arm64-v8a/libgojni.so` — embedded Xray core for node-link proxy profiles | `https://github.com/2dust/AndroidLibXrayLite/releases` (asset `libv2ray.aar`) |
| ZXing core (`com.google.zxing:core`) | 3.5.3 | Apache-2.0 | `libs/zxing-core-3.5.3.jar` — QR decoding for sign-in confirmation | Maven Central, `https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar` |

## Fetching them

### AndroidX WebKit 1.11.0

Download the AAR for `androidx.webkit:webkit:1.11.0` from Google
Maven, unzip it, and copy its `classes.jar` to
`libs/webkit-classes.jar`:

```sh
curl -LO https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.11.0/webkit-1.11.0.aar
unzip -p webkit-1.11.0.aar classes.jar > libs/webkit-classes.jar
```

### AndroidLibXrayLite (libv2ray.aar)

Download `libv2ray.aar` from the AndroidLibXrayLite releases page
(the upstream build used v26.12.11; use a release whose API matches
`libv2ray.Libv2ray` / `CoreController` as called from
`ProxyManager.java`). The AAR contains `classes.jar` and
`jni/arm64-v8a/libgojni.so`:

```sh
curl -LO https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.11/libv2ray.aar
unzip -p libv2ray.aar classes.jar > libs/libv2ray-classes.jar
mkdir -p app/src/main/jniLibs/arm64-v8a
unzip -p libv2ray.aar jni/arm64-v8a/libgojni.so \
  > app/src/main/jniLibs/arm64-v8a/libgojni.so
```

`libgojni.so` is a ~33 MiB gomobile-built binary; it is deliberately
not committed here. Only the arm64-v8a build is used, and the
geoip/geosite assets from the AAR are not needed (routing does not
use geo rules). If you skip this component entirely, build with
`LIFE_SKIP_XRAY=1` — node-link proxy profiles will fail at runtime,
everything else works. Note the Java side still needs
`libs/libv2ray-classes.jar` to compile.

### ZXing core 3.5.3

```sh
curl -L -o libs/zxing-core-3.5.3.jar \
  https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar
```

The upstream 2.0.24 build used the jar with SHA-256
`8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82`
(SHA-1 `ca1349214a356cd7958651b2d5a0e1f3811a9c4b`, matching the
checksum published on Maven Central).

Verify the checksums published with each upstream release before
using the binaries, and review the upstream licenses before
redistributing a built APK.
