# jniLibs/arm64-v8a/

`libgojni.so` (the gomobile-built Xray core from AndroidLibXrayLite,
~33 MiB) is **not** shipped in this repository. Fetch
`libv2ray.aar` from https://github.com/2dust/AndroidLibXrayLite/releases
(upstream used v26.12.11) and extract `jni/arm64-v8a/libgojni.so`
into this directory before building — see `../../../../../NOTICE.md`.

Alternatively build without it: `LIFE_SKIP_XRAY=1 ./build.sh`
(node-link proxy profiles will not work in that APK).
