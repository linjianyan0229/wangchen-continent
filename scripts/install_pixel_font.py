#!/usr/bin/env python3
"""Install the unmodified, complete upstream zh-Hans WOFF2 (no subsetting).

Use .local/pixel-venv/Scripts/python.exe and install fonttools[woff] in that
environment first. Run this script to install, or --verify-only to check the
existing files and current game copy without any network access or writes.
Only the selected font and its original licenses enter web/public/fonts;
the release ZIP is downloaded into a temporary directory and then removed.
"""
from __future__ import annotations

import argparse
from hashlib import sha256
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from urllib.request import Request, urlopen
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
VERSION = "2026.11.10"
COMMIT = "a38a5de9cc099ce28da3cab9f9411aa83cc7a3e9"
UPSTREAM = "https://github.com/TakWolf/fusion-pixel-font"
ARCHIVE = f"fusion-pixel-font-12px-monospaced-otf.woff2-v{VERSION}.zip"
ARCHIVE_URL = f"{UPSTREAM}/releases/download/{VERSION}/{ARCHIVE}"
ARCHIVE_SHA256 = "a7ac098e3515a8e0766a2e740000b9a10711252ca64c8e300983a3fbbaebd471"
FONT_NAME = "fusion-pixel-12px-monospaced-zh_hans.otf.woff2"
CSS_FAMILY = "Fusion Pixel"
# Exact bytes from the official release; licenses are not rewritten.
FILES = {
    FONT_NAME: (689044, "0e49529cca455fb1a2c3d7095a3e4f0478a9d43a52591d7d43c91658ae3ae5fd"),
    "OFL.txt": (4418, "bc518cf64b8032c07690f33cc270c35c179255a6ac8efa7c165ebae7e8f76a63"),
    "LICENSES/ark-pixel/OFL.txt": (4412, "3ab41567e68e3988ba1ef16dd2644eca95ca5648ea12e7d46e6287fc0bbe5aee"),
    "LICENSES/cubic-11/OFL.txt": (5364, "2b6e5938e5cffa0b9e183bd05f8c363e174e7ebed1a0556e2855fd1707fa2188"),
    "LICENSES/galmuri/LICENSE.txt": (4360, "86a3ee9495f942f0243f18c103da9faca27adb88142613edb8bb852e56c892c1"),
}
FACE = """@font-face {
  font-family: 'Fusion Pixel';
  src: url('/fonts/fusion-pixel-12px-monospaced-zh_hans.otf.woff2') format('woff2');
  font-style: normal;
  font-weight: 400;
  font-display: swap;
}"""


def check_bytes(name: str, data: bytes) -> None:
    size, digest = FILES[name]
    if len(data) != size or sha256(data).hexdigest() != digest:
        raise ValueError(f"{name}: upstream size/SHA-256 mismatch")


def is_han(cp: int) -> bool:
    return (0x3400 <= cp <= 0x9FFF or 0xF900 <= cp <= 0xFAFF
            or 0x20000 <= cp <= 0x3347F)


def coverage(path: Path) -> dict:
    try:
        from fontTools.ttLib import TTFont
    except ImportError:
        raise ValueError("Install fonttools[woff] into .local/pixel-venv to verify WOFF2 coverage") from None
    with TTFont(path) as font:
        if font.flavor != "woff2":
            raise ValueError("Installed font is not WOFF2")
        cmap = font.getBestCmap()
        if not cmap or len(cmap) != 37939:
            raise ValueError("Unexpected upstream cmap; expected the complete 37,939-character font")
        font_info = {
            "family": font["name"].getDebugName(1),
            "subfamily": font["name"].getDebugName(2),
            "version": font["name"].getDebugName(5),
            "mapped_characters": len(cmap),
        }
        if font_info["version"] != VERSION:
            raise ValueError("Unexpected internal font version")
        if any(cp not in cmap for cp in range(32, 127)):
            raise ValueError("Incomplete printable ASCII coverage")
        advances = [font["hmtx"].metrics[cmap[ord(c)]][0] for c in "0123456789"]
        if len(set(advances)) != 1:
            raise ValueError("Game numeric counters need equal-width digits")
    hanzi = set()
    punctuation = set()
    scanned = []
    for folder in ("web/src", "server/src/main/resources/game-data", "server/src/main/java"):
        for source in sorted((ROOT / folder).rglob("*")):
            if source.suffix not in {".vue", ".ts", ".css", ".json", ".java"}:
                continue
            text = source.read_text(encoding="utf-8")
            scanned.append(source.relative_to(ROOT).as_posix())
            hanzi.update(ord(c) for c in text if is_han(ord(c)))
            punctuation.update(ord(c) for c in text if 0x3000 <= ord(c) <= 0x303F
                               or 0xFF01 <= ord(c) <= 0xFF60)
    if not hanzi:
        raise ValueError("No game Hanzi found; check the repository root")
    missing = sorted((hanzi | punctuation) - cmap.keys())
    if missing:
        raise ValueError("Game copy has unsupported characters: "
                         + " ".join(f"{chr(cp)} U+{cp:04X}" for cp in missing))
    gb_hanzi = set()
    for high in range(0xB0, 0xF8):
        for low in range(0xA1, 0xFF):
            try:
                gb_hanzi.add(ord(bytes((high, low)).decode("gb2312")))
            except UnicodeDecodeError:
                pass
    gb_missing = sorted(gb_hanzi - cmap.keys())
    return {
        **font_info,
        "game_files_scanned": len(scanned),
        "game_hanzi_unique": len(hanzi),
        "game_hanzi_covered": len(hanzi & cmap.keys()),
        "game_cjk_punctuation_unique": len(punctuation),
        "game_missing": [],
        "digits_equal_advance": advances[0],
        "gb2312_hanzi_total": len(gb_hanzi),
        "gb2312_hanzi_covered": len(gb_hanzi & cmap.keys()),
        "gb2312_hanzi_missing": "".join(chr(cp) for cp in gb_missing),
        "coverage_scope": "All Hanzi and CJK punctuation in current frontend sources, game-data JSON and Java sources; future player names may need the system fallback.",
    }


def install(output: Path, archive: Path | None) -> None:
    with TemporaryDirectory(prefix="wangchen-fusion-pixel-") as temp:
        if archive is None:
            request = Request(ARCHIVE_URL, headers={"User-Agent": "Wangchen-Pixel-Font-Installer"})
            with urlopen(request, timeout=90) as response:
                data = response.read()
            archive = Path(temp) / ARCHIVE
            archive.write_bytes(data)
        else:
            data = archive.read_bytes()
        if sha256(data).hexdigest() != ARCHIVE_SHA256:
            raise ValueError("Official release archive SHA-256 mismatch")
        with ZipFile(archive) as release:
            selected = {name: release.read(name) for name in FILES}
        for name, data in selected.items():
            check_bytes(name, data)
        # Validate the font before touching public outputs.
        candidate = Path(temp) / FONT_NAME
        candidate.write_bytes(selected[FONT_NAME])
        report = coverage(candidate)
        for name, data in selected.items():
            target = output / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
        metadata = {
            "project": "Fusion Pixel Font", "upstream": UPSTREAM,
            "release": VERSION, "commit": COMMIT,
            "release_url": f"{UPSTREAM}/releases/tag/{VERSION}",
            "archive_url": ARCHIVE_URL, "archive_sha256": ARCHIVE_SHA256,
            "license": "SIL Open Font License 1.1",
            "upstream_license_url": f"{UPSTREAM}/blob/{COMMIT}/LICENSE-OFL",
            "upstream_coverage_url": f"{UPSTREAM}/blob/{COMMIT}/docs/info-12px-monospaced.md",
            "modified": False, "subsetted": False, "css_family": CSS_FAMILY,
            "files": {name: {"bytes": size, "sha256": digest}
                      for name, (size, digest) in FILES.items()},
            "verified_coverage_at_install": report,
        }
        (output / "SOURCE.json").write_text(
            json.dumps(metadata, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        notice = f"""# Fusion Pixel 12px / 简体中文像素字体

Official release: {UPSTREAM}/releases/tag/{VERSION}
Pinned commit: {COMMIT}
Font license: SIL Open Font License 1.1. The unchanged OFL.txt and all three
LICENSES/ notices from the release are included. This permits self hosting,
embedding and commercial use under the OFL; retain these notices.

This is the complete upstream zh-Hans monospaced file, not a game-text subset.
It contains {report['mapped_characters']:,} mapped characters and occupies
689,044 bytes (672.9 KiB). Current game Hanzi and CJK punctuation all pass.
The upstream font covers 6,727/6,763 GB2312 Hanzi; the 36 missing rare Hanzi
are listed in SOURCE.json. Do not describe it as complete GB2312 coverage.
Use the system fallback for unsupported future player names or emoji.

Recommended integration (this file does not modify frontend styles):

```css
{FACE}

/* Apply in the frontend's existing styles. */
font-family: 'Fusion Pixel', 'PingFang SC', 'Microsoft YaHei', monospace;
font-variant-numeric: tabular-nums;
```

The internal family is 'Fusion Pixel 12px Mono zh-Hans'; the web alias above
is 'Fusion Pixel'. Native pixel size is 12px; 12px/24px/36px preserve integer
pixel scaling. Only regular 400 is shipped; synthetic bold is optional.

Reinstall with scripts/install_pixel_font.py, or verify offline with
scripts/install_pixel_font.py --verify-only using .local/pixel-venv Python.
The local Python environment needs fonttools[woff]. SOURCE.json records exact
source URLs, version, font/archive/license SHA-256 values and coverage.
"""
        (output / "NOTICE.md").write_text(notice, encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=ROOT / "web/public/fonts")
    parser.add_argument("--archive", type=Path, help="Use a local, hash-checked official release ZIP")
    parser.add_argument("--verify-only", action="store_true")
    args = parser.parse_args()
    try:
        if not args.verify_only:
            install(args.output_dir, args.archive)
        for name in FILES:
            check_bytes(name, (args.output_dir / name).read_bytes())
        report = coverage(args.output_dir / FONT_NAME)
        print(json.dumps(report, ensure_ascii=False, indent=2))
        print(f"Verified WOFF2: {FONT_NAME}, {FILES[FONT_NAME][0]:,} bytes")
    except (OSError, ValueError) as error:
        print(f"Font install/verification failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    raise SystemExit(main())
