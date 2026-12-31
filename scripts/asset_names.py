"""Shared runtime asset filenames from docs/ASSET_RENAME_GUIDE.md."""

from __future__ import annotations

from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
GUIDE = ROOT / "docs" / "ASSET_RENAME_GUIDE.md"
_ROWS = re.findall(
    r"^\| `([^`]+)` \| `([^`]+)` \|",
    GUIDE.read_text(encoding="utf-8"),
    re.MULTILINE,
)
ASSET_FILENAMES = dict(_ROWS)
if len(ASSET_FILENAMES) != 287 or len(set(ASSET_FILENAMES.values())) != 287:
    raise RuntimeError("Asset rename guide must define 287 unique source and target filenames")


def asset_filename(name: str) -> str:
    """Return the localized runtime filename, preserving non-runtime inputs."""
    return ASSET_FILENAMES.get(name, name)
