"""Rename the exact 287 web/public/assets files from the asset migration guide."""

from __future__ import annotations

from collections import Counter
import argparse
import os
from pathlib import Path
import uuid

from asset_names import ASSET_FILENAMES, ROOT

ASSETS = ROOT / "web" / "public" / "assets"
COUNTS = {"scenes": 18, "actors": 25, "npcs": 6, "icons": 163, "vfx": 64, "video": 11}


def layout() -> tuple[list[tuple[str, str]], Counter[str]]:
    rows: list[tuple[str, str]] = []
    counts: Counter[str] = Counter()
    for source, target in ASSET_FILENAMES.items():
        if source.endswith((".webm", ".mp4")):
            folder = "video"
        elif source.endswith(".webp"):
            folder = "scenes"
        elif source.startswith(("actor_", "avatar_", "monster_", "boss_", "sect_boss_")):
            folder = "actors"
        elif source.startswith("npc_"):
            folder = "npcs"
        elif source.startswith("vfx_"):
            folder = "vfx"
        elif source.startswith("icon_"):
            folder = "icons"
        else:
            raise ValueError(f"Unclassified mapped asset: {source}")
        rows.append((folder, target))
        counts[folder] += 1
    if dict(counts) != COUNTS:
        raise ValueError(f"Guide asset counts differ from the required inventory: {dict(counts)}")
    return rows, counts


def verify() -> None:
    rows, counts = layout()
    actual = {
        (file.parent.name, file.name)
        for file in ASSETS.glob("*/*")
        if file.is_file()
    }
    expected = set(rows)
    if actual != expected:
        raise ValueError(
            f"Runtime asset inventory differs. Missing={sorted(expected - actual)}, "
            f"extra={sorted(actual - expected)}"
        )
    print(f"PASS: {len(actual)} localized runtime assets, category counts {dict(counts)}")


def apply() -> None:
    rows, _ = layout()
    sources = [(ASSETS / folder / source, ASSETS / folder / target)
               for (folder, target), source in zip(rows, ASSET_FILENAMES)]
    if sum(old.is_file() for old, _ in sources) != 287:
        raise ValueError("Expected every original file to exist before any rename")
    conflicts = [str(new) for old, new in sources if new.exists()]
    if conflicts:
        raise ValueError(f"Rename targets already exist: {conflicts}")
    token = uuid.uuid4().hex
    staged: list[tuple[Path, Path]] = []
    try:
        for index, (old, new) in enumerate(sources):
            interim = old.with_name(f".asset-rename-{token}-{index:03d}")
            os.replace(old, interim)
            staged.append((interim, new))
        for interim, new in staged:
            os.replace(interim, new)
    except BaseException:
        for interim, new in reversed(staged):
            current = new if new.exists() else interim
            if current.exists():
                original = next(old for old, candidate in sources if candidate == new)
                os.replace(current, original)
        raise
    verify()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    operation = parser.add_mutually_exclusive_group(required=True)
    operation.add_argument("--apply", action="store_true", help="atomically rename all 287 runtime assets")
    operation.add_argument("--verify", action="store_true", help="verify the complete localized inventory")
    args = parser.parse_args()
    if args.apply:
        apply()
    else:
        verify()


if __name__ == "__main__":
    main()
