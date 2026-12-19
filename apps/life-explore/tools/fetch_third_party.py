#!/usr/bin/env python3
"""Download pinned third-party artifacts into libs/ (git-ignored).

Nothing third-party is bundled in this repository. This script fetches
the exact artifacts the build was developed against and verifies each
one against a pinned SHA-256 before use:

  lite + gecko:
    - AndroidX WebKit 1.11.0 AAR            (Google Maven)
    - AndroidLibXrayLite v26.12.11          (2dust GitHub release,
      libv2ray.aar: Xray-core via gomobile; see NOTICE.md)
  gecko only:
    - GeckoView arm64-v8a 162.0.20261204170453 AAR (Mozilla Maven)
    - its transitive dependencies listed in third-party/gecko-deps.tsv
      (Google Maven / Maven Central)

Usage:
    python3 tools/fetch_third_party.py [lite|gecko]   # default: lite

Set LIBV2RAY_URL / GECKOVIEW_URL / WEBKIT_URL to use a mirror; the
SHA-256 check still applies, so a mirror must serve identical bytes.
"""
import hashlib
import os
import pathlib
import sys
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
LIBS = ROOT / "libs"

PINNED = {
    "webkit": (
        os.environ.get(
            "WEBKIT_URL",
            "https://dl.google.com/dl/android/maven2/androidx/webkit/"
            "webkit/1.11.0/webkit-1.11.0.aar",
        ),
        LIBS / "webkit-1.11.0.aar",
        "4801af58afed7f7f88f5a0216d3f8cafb00473475eba44974e48f957179dd110",
    ),
    "libv2ray": (
        os.environ.get(
            "LIBV2RAY_URL",
            "https://github.com/2dust/AndroidLibXrayLite/releases/"
            "download/v26.12.11/libv2ray.aar",
        ),
        LIBS / "libv2ray.aar",
        "228e169a49c44a7f49474c8eff900201c035f2e1abe16088dfeeaee491544d20",
    ),
    "geckoview": (
        os.environ.get(
            "GECKOVIEW_URL",
            "https://maven.mozilla.org/maven2/org/mozilla/geckoview/"
            "geckoview-arm64-v8a/162.0.20261204170453/"
            "geckoview-arm64-v8a-162.0.20261204170453.aar",
        ),
        LIBS / "gecko" / "geckoview-arm64-v8a-162.0.20261204170453.aar",
        "fcb06c7671f47759748b4789ce654a18c0c0d556d554a888fe50721b73e247bd",
    ),
}

REPOS = {
    "google": "https://dl.google.com/dl/android/maven2/",
    "central": "https://repo1.maven.org/maven2/",
}


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def fetch(url, dest, expected_sha256):
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.exists() and sha256(dest) == expected_sha256:
        print("ok (cached)  ", dest.relative_to(ROOT))
        return
    print("downloading  ", url)
    tmp = dest.with_suffix(dest.suffix + ".part")
    req = urllib.request.Request(url, headers={"User-Agent": "life-explore-fetch"})
    with urllib.request.urlopen(req) as resp, open(tmp, "wb") as out:
        while True:
            chunk = resp.read(1 << 20)
            if not chunk:
                break
            out.write(chunk)
    actual = sha256(tmp)
    if actual != expected_sha256:
        tmp.unlink()
        raise SystemExit(
            "SHA-256 mismatch for %s\n  expected %s\n  actual   %s\n"
            "Refusing to use it." % (url, expected_sha256, actual)
        )
    tmp.replace(dest)
    print("ok           ", dest.relative_to(ROOT))


def extract_classes_jar(aar, jar):
    """Extract classes.jar from an AAR; skip AARs that have none."""
    with zipfile.ZipFile(aar) as z:
        if "classes.jar" not in z.namelist():
            return False
        jar.parent.mkdir(parents=True, exist_ok=True)
        jar.write_bytes(z.read("classes.jar"))
    return True


def fetch_gecko_deps():
    tsv = ROOT / "third-party" / "gecko-deps.tsv"
    deps = LIBS / "gecko" / "deps"
    for line in tsv.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#") or line.startswith("coordinate\t"):
            continue
        coordinate, packaging, repo, expected = line.split("\t")
        group, artifact, version = coordinate.split(":")
        ext = "aar" if packaging == "aar" else "jar"
        name = "%s-%s.%s" % (artifact, version, ext)
        url = "%s%s/%s/%s/%s" % (
            REPOS[repo], group.replace(".", "/"), artifact, version, name)
        if packaging == "aar":
            dest = deps / "aar" / name
            fetch(url, dest, expected)
            extract_classes_jar(dest, deps / ("%s-%s.jar" % (artifact, version)))
        else:
            fetch(url, deps / name, expected)


def main():
    edition = sys.argv[1] if len(sys.argv) > 1 else "lite"
    if edition not in ("lite", "gecko"):
        raise SystemExit("usage: fetch_third_party.py [lite|gecko]")
    for key in ("webkit", "libv2ray"):
        url, dest, digest = PINNED[key]
        fetch(url, dest, digest)
    extract_classes_jar(LIBS / "webkit-1.11.0.aar", LIBS / "webkit-classes.jar")
    extract_classes_jar(LIBS / "libv2ray.aar", LIBS / "libv2ray-classes.jar")
    if edition == "gecko":
        url, dest, digest = PINNED["geckoview"]
        fetch(url, dest, digest)
        fetch_gecko_deps()
    print("third-party artifacts ready in libs/ (not part of this repo)")


if __name__ == "__main__":
    main()
