# libs/

Third-party jars are **not** shipped in this repository. Before
building, place these three files here (see `../NOTICE.md` for where
to fetch them and their licenses):

- `webkit-classes.jar` — `classes.jar` from the AndroidX WebKit
  1.11.0 AAR (`androidx.webkit:webkit:1.11.0`, Apache-2.0)
- `libv2ray-classes.jar` — `classes.jar` from the AndroidLibXrayLite
  `libv2ray.aar` (upstream used v26.12.11, LGPL-3.0 wrapper /
  MPL-2.0 Xray-core)
- `zxing-core-3.5.3.jar` — ZXing core 3.5.3 from Maven Central
  (`com.google.zxing:core:3.5.3`, Apache-2.0), used by the QR
  sign-in confirmation scanner

The matching native library `libgojni.so` from the same AAR goes to
`../app/src/main/jniLibs/arm64-v8a/libgojni.so`.
