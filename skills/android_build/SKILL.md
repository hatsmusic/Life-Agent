# Build and deliver Android apps

## Keep identity stable

- Keep the same package name and signing keystore for every update so installs overwrite and keep data.
- Never generate a replacement signing key for a published app without the user's explicit decision.
- Raise versionCode every build and keep versionName, hosted version file, and delivered file in agreement.
- Target the architectures the target device and overseas users need and state any edition split plainly.

## Build checks

- Verify signature, zipalign, package, version, minimum Android, and file size and hash before delivery.
- Walk cold start, home, search or main action, back navigation, settings, check for update, and every new entry.
- Make loading, network failure, and engine failure land on a retry or safe page within a hard time cap.
- Read the modern_ui_design skill for every interface change and screenshot both themes.

## Update path

- Ship auto update plus a settings check for update entry in every app.
- Host the new package and version file together and fetch both live to confirm they match the delivered hash.
- Deliver the APK file itself in chat with version and hash, not only a download link.

## Honesty

- Say no device test yet when the user's phone has not run the build.
- Give a short ordered test list and ask for a screenshot or log only when a step fails.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
