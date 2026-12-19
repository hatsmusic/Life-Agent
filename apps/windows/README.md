# Bot Work — Windows desktop app (Electron)

A small Electron shell for Windows (win32 x64): it opens the Bot Work web
app in a desktop window with a persistent login session, native
camera/microphone/screen-share permission handling, an internal window
for external-app web versions and same-window links, and a native
download manager (progress / pause / resume / open / retry). The web UI
itself is served by the configured site; this repository is only the
desktop shell.

## Configuration

The production site is only a default; point the shell anywhere:

| Environment variable | Default | Meaning |
| --- | --- | --- |
| `BOTWORK_HOME_URL` | `https://botswork.me/` | Site loaded in the main window; its host is treated as in-app |
| `BOTWORK_UPDATE_URL` | `<home origin>/desktop-version.json` | Update manifest (`{version, notes, downloadUrl}`) |

OAuth sign-in hosts (GitHub, Google, Telegram, Cloudflare challenges)
stay inside the app; other explicit new-window links open in the system
browser.

## Layout

- `main.js` — Electron main process (windows, sessions, permissions,
  navigation policy, downloads, update check)
- `preload.js` — bridge exposed to the web app (`MLFProxy` /
  `BotWorkDesktop`: downloads + app version only)
- `preload-downloads.js`, `downloads.html` — download manager window
- `space-apps.js` — external-app web-version routing table
- `scripts/zip.js` — helper to zip an electron-packager output folder
- `icon.svg` — app icon source (see below)

## Build

Requirements: Node.js 20+ and npm. No runtime dependencies; Electron and
the packagers are devDependencies (see
[THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)).

```sh
npm install
npm start                 # run in development
npm run dist              # electron-builder --win zip --x64 -> dist-builder/
npm run dist:portable     # portable executable
```

Icon: only the vector source `icon.svg` is in the repository. For a
release build, generate `icon.ico` (256/128/64/48/32/16 px) from it with
any SVG→ICO tool and set `build.win.icon` in `package.json`; without it,
electron-builder falls back to the default Electron icon.

Builds are unsigned unless you configure your own Windows code-signing
certificate, so SmartScreen may warn on first run.

## License

MIT — see [LICENSE](LICENSE). Dependency licenses:
[THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
