# Third-party dependencies

This app's own source is MIT-licensed (see LICENSE). It has **no runtime
npm dependencies**; the packages below are build-time devDependencies only
and are not vendored in this repository (`node_modules/` is git-ignored).
Install them with `npm install`; each package ships its own license file.

| Package | Declared range | Role | License |
| --- | --- | --- | --- |
| electron | ^38.0.0 | Desktop runtime (Chromium + Node.js) | MIT (Electron); Chromium and other bundled components under their own licenses (BSD-style etc.), shipped in the Electron distribution as `LICENSE` / `LICENSES.chromium.html` |
| electron-builder | ^26.0.0 | Packaging (zip/portable targets) | MIT |
| electron-packager | ^17.1.2 | Fallback packaging | BSD-2-Clause |

Notes:

- A packaged build redistributes the Electron/Chromium runtime binaries;
  keep the `LICENSE` and `LICENSES.chromium.html` files Electron ships
  alongside the executable when redistributing a build.
- Transitive dependencies of the tools above are installed by npm and
  carry their own licenses in `node_modules/<pkg>/LICENSE*`; run
  `npm ls` / a license checker on your installed tree for the exact set
  that matches your lockfile.
- The web content the shell loads (the configured home URL and any sites
  opened in internal windows) is not part of this repository and remains
  under its operators' terms.
