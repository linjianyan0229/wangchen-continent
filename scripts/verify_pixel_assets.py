#!/usr/bin/env python3
"""Read-only QA for 27 assets, flood-fill safety and source-specific details.

Run after slice_pixel_assets.py using .local/pixel-venv/Scripts/python.exe.
--report writes an optional JSON report; --preview-dir writes inspection PNGs.
Neither option changes public assets. Font verification is separate:
scripts/install_pixel_font.py --verify-only (requires fonttools[woff]).
"""
from __future__ import annotations

import argparse
from collections import deque
from hashlib import sha256
import json
from pathlib import Path
import sys

from PIL import Image, ImageDraw
import slice_pixel_assets as slicer

# Reviewed in the original JPEG: dark boots/hair/robes, wolf rear leg, and
# golem joints. The old 28/12 tolerances deleted these actual subject details.
# Coordinates are relative to actor_cell, before trimming or downsampling.
DARK_DETAIL_PATCHES = {
    0: ((295, 900), (300, 910)),
    1: ((380, 460), (435, 510)),
    2: ((195, 700), (150, 775), (425, 815)),
    3: ((470, 485), (464, 497), (479, 506), (464, 518)),
    4: ((450, 350), (470, 370), (440, 405)),
}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def verify_flood_safety() -> None:
    # An enclosed patch with exactly the same RGB as the outer background
    # must survive; only its edge-connected counterpart may be cleared.
    bg = (21, 27, 34)
    cell = Image.new("RGB", (48, 48), bg)
    draw = ImageDraw.Draw(cell)
    draw.rectangle((7, 7, 40, 40), fill=(90, 120, 140))
    draw.rectangle((12, 12, 35, 35), fill=bg)
    draw.rectangle((18, 18, 29, 29), fill=(22, 25, 30))
    result = slicer.remove_external_background(cell, 28, trim=False)
    alpha = result.getchannel("A")
    require(alpha.getpixel((0, 20)) == 0, "Flood-fill did not clear connected background")
    require(alpha.getpixel((15, 15)) == 255, "Flood-fill globally removed enclosed background-colored detail")
    require(alpha.getpixel((22, 22)) == 255, "Flood-fill erased enclosed dark subject detail")
    require(result.getpixel((22, 22))[:3] == cell.getpixel((22, 22)), "Flood-fill recolored dark detail")
    # RGB gradient must not let a neighbor-relative fill walk into foreground.
    gradient = Image.new("RGB", (64, 32), bg)
    ImageDraw.Draw(gradient).rectangle((5, 5, 58, 26), fill=(90, 120, 140))
    for x in range(20):
        gradient.putpixel((x, 16), (21 + 3 * x, 27 + 3 * x, 34 + 3 * x))
    stable = slicer.remove_external_background(gradient, 28, trim=False)
    require(stable.getpixel((14, 16))[3] == 255, "Flood-fill drifted beyond its fixed corner seeds")


def connected_border_transparency(alpha: Image.Image) -> int:
    width, height = alpha.size
    values = alpha.tobytes()
    visited = bytearray(len(values))
    queue = deque()
    def enqueue(index: int) -> None:
        if not visited[index] and not values[index]:
            visited[index] = 1
            queue.append(index)
    for x in range(width):
        enqueue(x)
        enqueue((height - 1) * width + x)
    for y in range(height):
        enqueue(y * width)
        enqueue(y * width + width - 1)
    count = 0
    while queue:
        index = queue.popleft()
        count += 1
        x = index % width
        if x:
            enqueue(index - 1)
        if x + 1 < width:
            enqueue(index + 1)
        if index >= width:
            enqueue(index - width)
        if index + width < len(values):
            enqueue(index + width)
    return count


def verify_source_actors(source: Path, output: Path) -> dict:
    atlas = slicer.load_rgb(source / "sprites/sprites-actors-2x3.jpg", (2048, 2048))
    checks = {}
    for index, name in enumerate(slicer.ACTOR_NAMES):
        cell = slicer.actor_cell(atlas, index)
        raw = slicer.remove_external_background(
            cell, slicer.ACTOR_TOLERANCE_CAPS[index], clear_edge_fragments=True, trim=False)
        alpha = raw.getchannel("A")
        bounds = alpha.getbbox()
        require(bounds is not None, f"{name}: empty source silhouette")
        require(bounds[0] > 0 and bounds[1] > 0 and bounds[2] < cell.width
                and bounds[3] < cell.height, f"{name}: clipped at source crop boundary")
        for x, y in DARK_DETAIL_PATCHES.get(index, ()):
            patch = raw.crop((x - 1, y - 1, x + 2, y + 2))
            require(patch.getchannel("A").getextrema() == (255, 255),
                    f"{name}: damaged dark detail at source {x},{y}")
            require(patch.convert("RGB").tobytes() ==
                    cell.crop((x - 1, y - 1, x + 2, y + 2)).tobytes(),
                    f"{name}: recolored dark detail at {x},{y}")
        # Beyond the nominal 682px grid boundary, the full tail must survive.
        if index == 3:
            tail = alpha.crop((683, 260, 710, 450))
            require(tail.histogram()[255] > 50, "Wolf tail was clipped by the nominal grid")
        tight = raw.crop(bounds)
        expected = slicer.fit_canvas(tight, slicer.ACTOR_SIZE, bottom=True)
        with Image.open(output / "actors" / f"{name}.png") as actual:
            require(actual.convert("RGBA").tobytes() == expected.tobytes(),
                    f"{name}: saved sprite differs from verified source pixels")
        # Guard against the bright single-pixel JPEG speck or leftover grid
        # fragment that formerly made the golem crop artificially 634px wide.
        if index == 4:
            require(540 <= tight.width <= 565 and 520 <= tight.height <= 545,
                    "Golem contains a neighboring sprite or residual margin")
        checks[name] = {
            "rgb_tolerance": slicer.ACTOR_TOLERANCE_CAPS[index],
            "source_crop_size": list(cell.size),
            "source_alpha_bbox": list(bounds),
            "source_tight_size": list(tight.size),
            "protected_dark_patches": len(DARK_DETAIL_PATCHES.get(index, ())),
        }
    return checks


def preview_assets(output: Path, folder: Path) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    for ground in ("checker", "light", "dark"):
        color = {"checker": (120, 140, 145), "light": (222, 214, 189),
                 "dark": (31, 43, 47)}[ground]
        canvas = Image.new("RGB", (1536, 1080), color)
        draw = ImageDraw.Draw(canvas)
        for index, name in enumerate(slicer.ACTOR_NAMES):
            x, y = index % 3 * 512, index // 3 * 540
            if ground == "checker":
                for yy in range(y, y + 512, 16):
                    for xx in range(x, x + 512, 16):
                        if ((xx - x) // 16 + (yy - y) // 16) % 2:
                            draw.rectangle((xx, yy, xx + 15, yy + 15), fill=(176, 188, 191))
            with Image.open(output / "actors" / f"{name}.png") as sprite:
                enlarged = sprite.convert("RGBA").resize((512, 512), Image.Resampling.NEAREST)
                canvas.paste(enlarged, (x, y), enlarged)
            draw.text((x + 4, y + 518), name, fill="white")
        canvas.save(folder / f"actors-{ground}.png")
    icons = Image.new("RGB", (768, 864), (35, 45, 48))
    draw = ImageDraw.Draw(icons)
    for index, name in enumerate(slicer.ICON_NAMES):
        x, y = index % 4 * 192, index // 4 * 216
        with Image.open(output / "icons" / f"{name}.png") as icon:
            icons.paste(icon.resize((192, 192), Image.Resampling.NEAREST), (x, y))
        draw.text((x + 2, y + 194), name.removeprefix("icon_"), fill="white")
    icons.save(folder / "icons.png")
    avatars = Image.new("RGB", (576, 216), (130, 150, 155))
    for index, name in enumerate(slicer.ACTOR_NAMES[:3]):
        name = name.replace("actor_", "avatar_", 1)
        with Image.open(output / "actors" / f"{name}.png") as avatar:
            enlarged = avatar.resize((192, 192), Image.Resampling.NEAREST)
            avatars.paste(enlarged, (index * 192, 0), enlarged)
        ImageDraw.Draw(avatars).text((index * 192 + 2, 196), name, fill="white")
    avatars.save(folder / "avatars.png")
    scenes = Image.new("RGB", (1280, 1440))
    for index, name in enumerate(slicer.SCENE_NAMES):
        with Image.open(output / "scenes" / f"{name}.webp") as scene:
            scenes.paste(scene.convert("RGB"), (0, index * 720))
    scenes.save(folder / "scenes.png")


def verify(source: Path, output: Path) -> dict:
    verify_flood_safety()
    specs = [(f"scenes/{n}.webp", slicer.SCENE_SIZE, False) for n in slicer.SCENE_NAMES]
    specs += [(f"icons/{n}.png", slicer.ICON_SIZE, False) for n in slicer.ICON_NAMES]
    specs += [(f"actors/{n}.png", slicer.ACTOR_SIZE, True) for n in slicer.ACTOR_NAMES]
    specs += [(f"actors/{n.replace('actor_', 'avatar_', 1)}.png", slicer.AVATAR_SIZE, True)
              for n in slicer.ACTOR_NAMES[:3]]
    files = []
    for name, size, transparent in specs:
        path = output / name
        status = slicer.verify_output(path, size, transparent)
        entry = {"path": name, "size": list(size), "bytes": path.stat().st_size,
                 "sha256": sha256(path.read_bytes()).hexdigest()}
        if transparent:
            with Image.open(path) as saved:
                rgba = saved.convert("RGBA")
            alpha = rgba.getchannel("A")
            zero_count = alpha.histogram()[0]
            require(all(pixel[:3] == (0, 0, 0) for pixel in rgba.getdata() if pixel[3] == 0),
                    f"{name}: hidden RGB may leak a dark rectangle under filtering")
            # Every full sprite row/column must expose background somewhere;
            # this catches a retained opaque rectangular source cell.
            if size == slicer.ACTOR_SIZE:
                for y in range(size[1]):
                    require(alpha.crop((0, y, size[0], y + 1)).histogram()[0] > 0,
                            f"{name}: full-width opaque band")
                for x in range(size[0]):
                    require(alpha.crop((x, 0, x + 1, size[1])).histogram()[0] > 0,
                            f"{name}: full-height opaque band")
            outer = connected_border_transparency(alpha)
            require(outer / zero_count >= 0.97, f"{name}: unexpected enclosed alpha damage")
            entry.update(alpha_bbox=list(alpha.getbbox()), transparent_pixels=zero_count,
                         border_connected_transparent_pixels=outer, hidden_rgb_zero=True)
        files.append(entry)
        print(f"PASS {name}: {size[0]}x{size[1]}, {entry['bytes']:,} bytes; {status}")
    actor_checks = verify_source_actors(source, output)
    return {"passed": True, "counts": {"scenes": 2, "icons": 16, "actors": 6, "avatars": 3},
            "total_bytes": sum(f["bytes"] for f in files),
            "checks": ["file format and size", "binary alpha", "transparent corners",
                       "bottom centered actors", "zero hidden RGB", "no opaque rectangular bands",
                       "border-connected transparency", "source crop boundaries",
                       "protected dark detail patches", "complete wolf tail",
                       "synthetic enclosed dark detail and fixed-seed flood tests"],
            "actor_source_checks": actor_checks, "files": files}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, default=slicer.REPO_ROOT / "assets/pixel")
    parser.add_argument("--output-dir", type=Path, default=slicer.REPO_ROOT / "web/public/assets")
    parser.add_argument("--report", type=Path)
    parser.add_argument("--preview-dir", type=Path)
    args = parser.parse_args()
    try:
        report = verify(args.source_dir, args.output_dir)
        if args.report:
            args.report.parent.mkdir(parents=True, exist_ok=True)
            args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        if args.preview_dir:
            preview_assets(args.output_dir, args.preview_dir)
        print(f"Verified 27 assets, {report['total_bytes']:,} bytes; flood safety and dark detail regressions passed")
    except (OSError, ValueError) as error:
        print(f"Asset verification failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    raise SystemExit(main())
