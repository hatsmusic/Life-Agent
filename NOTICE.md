# NOTICE — open-core boundary

Life-Agent follows an **open-core** model. This file draws the line so
nothing closed is ever presented as open source.

## Open source (MIT, see LICENSE)

Everything in this repository: documentation, the skills under
`skills/`, the self-developed tools under `tools/`, and the client
application source under `apps/` (Life, Life Explore, the Cloud Space
shell, and the Windows shell). Per-app NOTICE files list third-party
components and their licenses; those components are fetched from
upstream at build time and are not vendored here. The Cloud Space
virtual-space engine and the production host UI coupled to it are not
in this repository (see `apps/cloud-space/NOTICE`).

## Not open source

The following are **not** covered by the MIT license and their source
is not in this repository:

- Production server code and configuration
- The store, payment, and supply integrations
- Telegram bot operations and collaboration-bridge infrastructure
- Signing keys, credentials, tokens, and user data

These parts may be provided as a hosted service or as binary release
artifacts (for example Android APK or desktop installers attached to a
GitHub Release). Using those binaries does not grant source rights to
the closed parts.

## Third-party components

Third-party engines and libraries (for example browser engines or
virtual-space engines used by companion apps) remain under their own
licenses. They are referenced as external dependencies, never vendored
into this repository, and each release lists the third-party components
it contains with their licenses.

## Release artifacts

Every release artifact is secret-scanned before publishing and ships
with a SHA-256 checksum. Where a platform supports code signing, the
signing identity is stated in the release notes. See
[docs/releases.md](docs/releases.md).
