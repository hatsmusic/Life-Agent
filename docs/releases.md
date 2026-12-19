# Release policy (open-core)

A GitHub Release does not require the whole product to be open source.
Life-Agent uses releases under an open-core model:

- **Source in this repository** is MIT-licensed open source.
- **Binary artifacts** attached to a release (APK, desktop installer,
  archives) may contain closed components listed in
  [../NOTICE.md](../NOTICE.md). The release notes state exactly which
  parts are open and which are not; closed parts are never described
  as open source.
- **Visibility follows the repository.** Artifacts on this public
  repository are public. Anything not ready for public distribution is
  released from a private repository or the product's own update
  channel instead, never attached here "temporarily".

## Before publishing any artifact

1. Secret scan the artifact and its build tree (keys, tokens, signing
   material, production endpoints, user data). A single hit blocks the
   release.
2. Record the SHA-256 checksum in the release notes.
3. State the signing identity where the platform supports signing
   (for Android: the certificate fingerprint users can verify against
   previous versions for overwrite installs).
4. List third-party components included in the binary with their
   licenses, and honour any source-offer obligations those licenses
   impose (copyleft components are not bundled without compliance).
5. Write release notes in user language: what changed, what is open
   source in this release, what remains closed, and how to verify the
   download.

## Versioning

Releases are tagged `vMAJOR.MINOR.PATCH`. Pre-release builds are
marked as such and are not promoted to the stable update channel.
