#!/usr/bin/env python3
"""Read-only QA for v0.2.6 assets, flood-fill safety and source-specific details.

Run after slice_pixel_assets.py using .local/pixel-venv/Scripts/python.exe.
--report writes an optional JSON report; --preview-dir writes inspection PNGs.
Neither option changes public assets. Font verification is separate:
scripts/install_pixel_font.py --verify-only (requires fonttools[woff]).
Use --scene-resample lanczos when verifying a matching optional Lanczos build.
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
# Coordinates are relative to each 448x756 meditation cell. These 3x3
# patches were reviewed in the JPEG; tolerance 28 destroys them.
MEDITATE_DARK_DETAIL_PATCHES = {
    0: ((235, 265), (285, 525), (260, 540), (200, 550)),
    1: ((260, 265), (180, 325), (300, 390)),
    2: ((80, 420), (140, 460), (240, 475), (285, 490)),
}
MEDITATE_SOURCE_BOUNDS = (
    (89, 200, 439, 558), (52, 207, 396, 557), (23, 199, 359, 560),
)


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
    # JPEG speck cleanup must retain diagonally attached dark pixels and
    # enclosed details, clearing only tiny detached exterior flecks.
    specks = Image.new("RGB", (48, 48), bg)
    draw = ImageDraw.Draw(specks)
    draw.rectangle((10, 10, 37, 37), fill=(90, 120, 140))
    draw.rectangle((16, 16, 31, 31), fill=bg)
    for point in ((3, 3), (9, 9), (22, 22)):
        specks.putpixel(point, (20, 20, 22))
    cleaned = slicer.remove_external_background(
        specks, 8, trim=False, clear_external_specks=True)
    require(cleaned.getpixel((3, 3))[3] == 0, "Exterior JPEG speck survived")
    require(cleaned.getpixel((9, 9))[3] == 255, "Diagonal silhouette detail was removed")
    require(cleaned.getpixel((22, 22))[3] == 255, "Enclosed dark speck was removed")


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


def verify_vfx(sources: dict[str, Image.Image], output: Path) -> dict:
    solid = Image.new("RGB", (48, 48), (0, 0, 0))
    draw = ImageDraw.Draw(solid)
    draw.rectangle((8, 8, 39, 39), fill=(100, 80, 70))
    draw.rectangle((15, 15, 32, 32), fill=(2, 3, 4))
    # A non-black corner must not become a seed.
    solid.putpixel((0, 0), (100, 80, 70))
    cut = slicer.remove_external_background(solid, 24, fixed_seed=(0, 0, 0), trim=False)
    require(cut.getpixel((0, 24))[3] == 0, "VFX black exterior survived")
    require(cut.getpixel((20, 20)) == (2, 3, 4, 255), "VFX enclosed shadow was erased/recolored")
    require(cut.getpixel((0, 0))[3] == 255, "VFX used corner color instead of fixed black")
    glow = Image.new("RGB", (8, 8))
    glow.putpixel((3, 3), (100, 50, 20))
    converted = slicer.vfx_subject(glow, "vfx_hit_spark").getpixel((0, 0))
    require(converted[3] == round(90 * 255 / 245), "VFX brightness alpha formula changed")
    require(converted[0] == 255 and converted[1] > 50, "VFX RGB was not unpremultiplied")
    checks = {}
    for group, names in slicer.VFX_GROUPS.items():
        for index, suffix in enumerate(names):
            name = f"vfx_{suffix}"
            expected = slicer.make_vfx(slicer.grid_cell(sources[f"vfx/{group}.jpg"], 1, 4, index), name)
            with Image.open(output / "vfx" / slicer.asset_filename(f"{name}.png")) as actual:
                require(actual.tobytes() == expected.tobytes(), f"{name}: incorrect source column or alpha mode")
            checks[name] = {"column": index, "mode": "solid BFS" if name in slicer.VFX_SOLID else "glow alpha"}
    return checks


def verify_source_actors(sources: dict[str, Image.Image], output: Path) -> dict:
    atlas = sources["sprites/sprites-actors-2x3.jpg"]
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
        with Image.open(output / "actors" / slicer.asset_filename(f"{name}.png")) as actual:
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


def verify_meditating_actors(sources: dict[str, Image.Image], output: Path) -> dict:
    atlas = sources["sprites/sprites-actors-meditate-1x3.jpg"]
    checks = {}
    for index, name in enumerate(slicer.MEDITATE_ACTOR_NAMES):
        cell = slicer.grid_cell(atlas, 1, 3, index)
        raw = slicer.remove_external_background(
            cell, slicer.MEDITATE_TOLERANCE_CAPS[index],
            trim=False, clear_external_specks=True)
        alpha = raw.getchannel("A")
        bounds = alpha.getbbox()
        require(bounds == MEDITATE_SOURCE_BOUNDS[index],
                f"{name}: clipped silhouette or residual source margin: {bounds}")
        for x, y in MEDITATE_DARK_DETAIL_PATCHES[index]:
            box = (x - 1, y - 1, x + 2, y + 2)
            require(alpha.crop(box).getextrema() == (255, 255),
                    f"{name}: damaged dark hair/boots/robe at {x},{y}")
            require(raw.crop(box).convert("RGB").tobytes() == cell.crop(box).tobytes(),
                    f"{name}: recolored dark detail at {x},{y}")
        # Inspect the entire source perimeter, not just four transparent corners.
        for edge in ((0, 0, cell.width, 1), (0, cell.height - 1, cell.width, cell.height),
                     (0, 0, 1, cell.height), (cell.width - 1, 0, cell.width, cell.height)):
            require(alpha.crop(edge).getextrema() == (0, 0),
                    f"{name}: residual background at source cell edge")
        expected = slicer.fit_canvas(raw.crop(bounds), slicer.ACTOR_SIZE, bottom=True)
        with Image.open(output / "actors" / slicer.asset_filename(f"{name}.png")) as actual:
            require(actual.convert("RGBA").tobytes() == expected.tobytes(),
                    f"{name}: saved sprite differs from reviewed source pixels")
        checks[name] = {
            "rgb_tolerance": slicer.MEDITATE_TOLERANCE_CAPS[index],
            "source_crop_size": list(cell.size), "source_alpha_bbox": list(bounds),
            "protected_dark_patches": len(MEDITATE_DARK_DETAIL_PATCHES[index]),
        }
    return checks


def verify_icons_and_scenes(sources: dict[str, Image.Image], output: Path,
                           scene_resample: str) -> None:
    for source_name, rows, columns, names in (
        *slicer.V02_ATLASES,
        ("sprites/sprites-icons-4x4.jpg", 4, 4, slicer.ICON_NAMES),
        ("sprites/sprites-icons-extra-2x2.jpg", 2, 2, slicer.EXTRA_ICON_NAMES),
    ):
        for index, name in enumerate(names):
            expected = slicer.trim_icon_margin(
                slicer.grid_cell(sources[source_name], rows, columns, index)
            ).resize(slicer.ICON_SIZE, Image.Resampling.NEAREST)
            with Image.open(output / "icons" / slicer.asset_filename(f"{name}.png")) as actual:
                require(actual.convert("RGB").tobytes() == expected.tobytes(),
                        f"{name}: wrong atlas row/column, frame trim or resampling")
    resample = Image.Resampling.NEAREST if scene_resample == "nearest" else Image.Resampling.LANCZOS
    for name in slicer.SCENE_NAMES:
        expected = sources[f"scenes/{name}.jpg"].resize(slicer.SCENE_SIZE, resample)
        with Image.open(output / "scenes" / slicer.asset_filename(f"{name}.webp")) as actual:
            require(actual.convert("RGB").tobytes() == expected.tobytes(),
                    f"{name}: wrong scene, resampling or non-lossless WebP")


def verify_bindings(data_dir: Path, output: Path, sources: dict[str, Image.Image]) -> dict:
    regions = json.loads((data_dir / "regions.json").read_text(encoding="utf-8"))
    items = json.loads((data_dir / "items.json").read_text(encoding="utf-8"))
    expected_regions = {
        "wild_bluestone": f"scenes/{slicer.asset_filename('scene-explore-wild.webp')}",
        "mist_bamboo": f"scenes/{slicer.asset_filename('scene-mist-bamboo.webp')}",
        "crimson_ridge": f"scenes/{slicer.asset_filename('scene-crimson-ridge.webp')}",
        "secret_sword_tomb": f"scenes/{slicer.asset_filename('scene-secret-sword-tomb.webp')}",
        "thunder_abyss": f"scenes/{slicer.asset_filename('scene-thunder-abyss.webp')}",
        "void_star_sea": f"scenes/{slicer.asset_filename('scene-void-star-sea.webp')}",
        "secret_thunder_palace": "scenes/紫霄雷宫.webp",
        "secret_dragon_ruin": "scenes/赤炎龙墟.webp",
        "secret_chaos_gate": "scenes/混沌仙墟.webp",
        "nine_heavens_ruin": "scenes/九霄仙墟.webp",
    }
    expected_items = {
        **{code: slicer.asset_filename(f"icon_{code}.png") for code in (
            "mat_spirit_dew", "mat_earth_ember", "mat_monster_core", "equip_wind_pendant",
            "equip_azure_jade", "equip_ember_orb", "equip_sword_box",
        )},
        "elixir_minor_tonic": slicer.asset_filename("icon_elixir_tonic.png"),
        "book_azure_cultivation": slicer.asset_filename("icon_book_azure.png"),
        "book_thunder_skill": slicer.asset_filename("icon_book_thunder.png"),
    }
    by_region = {entry["code"]: entry for entry in regions}
    by_item = {entry["code"]: entry for entry in items}
    for code, background in expected_regions.items():
        entry = by_region.get(code, {})
        require(entry.get("background") == background, f"{code}: wrong background binding")
        require(entry.get("exploreStaminaCost") == 1, f"{code}: exploreStaminaCost must be 1")
        require((output / background).is_file(), f"{code}: missing bound background {background}")
    for code, icon in expected_items.items():
        require(by_item.get(code, {}).get("icon") == icon, f"{code}: wrong icon binding")
        require((output / "icons" / icon).is_file(), f"{code}: missing bound icon {icon}")
    skills = json.loads((data_dir / "skills.json").read_text(encoding="utf-8"))
    monsters = json.loads((data_dir / "monsters.json").read_text(encoding="utf-8"))
    icons = {path.name for path in (output / "icons").glob("*.png")}
    for entry in items + skills:
        icon = entry.get("icon")
        require(isinstance(icon, str) and icon in icons and (output / "icons" / icon).is_file(),
                f"{entry['code']}: missing or unknown icon {icon}")
    # Monster portraits include their folder, unlike item and skill icon names.
    portraits = {entry["code"]: entry.get("portrait") for entry in monsters}
    for code in portraits:
        portrait = f"actors/{slicer.asset_filename(code + '.png')}"
        require(portraits.get(code) == portrait, f"{code}: expected portrait {portrait}")
        require((output / portrait).is_file(), f"{code}: missing portrait {portrait}")
    require(len(slicer.V025_ICONS) == 28 and len(slicer.V025_ACTORS) == 3, "Wrong v0.2.5 expansion counts")
    require(len(slicer.V026_ICONS) == 8 and len(slicer.V026_NPCS) == 6
            and len(slicer.V026_VFX_GROUPS) == 5, "Wrong v0.2.6 expansion counts")
    for atlas_index, atlas in enumerate(("sprites-v026-npcs-a-1x3", "sprites-v026-npcs-b-1x3")):
        names = slicer.V026_NPCS[atlas_index * 3:(atlas_index + 1) * 3]
        for index, name in enumerate(names):
            expected = slicer.expansion_sprite(slicer.grid_cell(sources[f"sprites/{atlas}.jpg"], 1, 3, index), slicer.ACTOR_SIZE, bottom=True)
            with Image.open(output / "npcs" / slicer.asset_filename(f"{name}.png")) as actual:
                require(actual.tobytes() == expected.tobytes(), f"{name}: wrong source atlas cell/alpha")
    for code, portrait in {
        "npc_herbalist_lin": f"npcs/{slicer.asset_filename('npc_herbalist_lin.png')}", "npc_sword_vagrant": f"npcs/{slicer.asset_filename('npc_sword_vagrant.png')}",
        "npc_bamboo_maiden": f"npcs/{slicer.asset_filename('npc_bamboo_maiden.png')}", "npc_market_merchant": f"npcs/{slicer.asset_filename('npc_market_merchant.png')}",
        "npc_fire_forger": f"npcs/{slicer.asset_filename('npc_fire_forger.png')}", "npc_star_astrologer": f"npcs/{slicer.asset_filename('npc_star_astrologer.png')}",
    }.items():
        for event in json.loads((data_dir / "events.json").read_text(encoding="utf-8")):
            if event.get("npcCode") == code:
                require(event.get("npcPortrait") == portrait and (output / portrait).is_file(), f"{code}: missing event portrait binding")
    return {"regions": expected_regions, "items": {i["code"]: i["icon"] for i in items},
            "skills": {s["code"]: s["icon"] for s in skills}, "monsters": portraits, "exploreStaminaCost": 1}


def preview_assets(output: Path, folder: Path) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    for ground, color in (("light", (222, 214, 189)), ("dark", (20, 28, 35))):
        sheet = Image.new("RGB", (1024, 1680), color)
        for index, name in enumerate(slicer.VFX_NAMES):
            x, y = index % 4 * 256, index // 4 * 280
            with Image.open(output / "vfx" / slicer.asset_filename(f"{name}.png")) as sprite:
                sheet.paste(sprite, (x, y), sprite)
            ImageDraw.Draw(sheet).text((x + 3, y + 258), name.removeprefix("vfx_"), fill=(90, 110, 120))
        sheet.save(folder / f"vfx-{ground}.png")
    actor_rows = (len(slicer.ALL_ACTORS) + 2) // 3
    for ground in ("checker", "light", "dark"):
        color = {"checker": (120, 140, 145), "light": (222, 214, 189),
                 "dark": (31, 43, 47)}[ground]
        canvas = Image.new("RGB", (1536, actor_rows * 540), color)
        draw = ImageDraw.Draw(canvas)
        for index, name in enumerate(slicer.ALL_ACTORS):
            x, y = index % 3 * 512, index // 3 * 540
            if ground == "checker":
                for yy in range(y, y + 512, 16):
                    for xx in range(x, x + 512, 16):
                        if ((xx - x) // 16 + (yy - y) // 16) % 2:
                            draw.rectangle((xx, yy, xx + 15, yy + 15), fill=(176, 188, 191))
            with Image.open(output / "actors" / slicer.asset_filename(f"{name}.png")) as sprite:
                enlarged = sprite.convert("RGBA").resize((512, 512), Image.Resampling.NEAREST)
                canvas.paste(enlarged, (x, y), enlarged)
            draw.text((x + 4, y + 518), name, fill="white")
        canvas.save(folder / f"actors-{ground}.png")
    icons = Image.new("RGB", (768, ((len(slicer.ALL_ICONS) + 3) // 4) * 216), (35, 45, 48))
    draw = ImageDraw.Draw(icons)
    for index, name in enumerate(slicer.ALL_ICONS):
        x, y = index % 4 * 192, index // 4 * 216
        with Image.open(output / "icons" / slicer.asset_filename(f"{name}.png")) as icon:
            enlarged = icon.convert('RGBA').resize((192, 192), Image.Resampling.NEAREST)
            icons.paste(enlarged, (x, y), enlarged)
        draw.text((x + 2, y + 194), name.removeprefix("icon_"), fill="white")
    icons.save(folder / "icons.png")
    avatars = Image.new("RGB", (576, 216), (130, 150, 155))
    for index, name in enumerate(slicer.ACTOR_NAMES[:3]):
        name = name.replace("actor_", "avatar_", 1)
        with Image.open(output / "actors" / slicer.asset_filename(f"{name}.png")) as avatar:
            enlarged = avatar.resize((192, 192), Image.Resampling.NEAREST)
            avatars.paste(enlarged, (index * 192, 0), enlarged)
        ImageDraw.Draw(avatars).text((index * 192 + 2, 196), name, fill="white")
    avatars.save(folder / "avatars.png")
    scenes = Image.new("RGB", (1280, ((len(slicer.SCENE_NAMES) + 1) // 2) * 380), (35, 45, 48))
    for index, name in enumerate(slicer.SCENE_NAMES):
        with Image.open(output / "scenes" / slicer.asset_filename(f"{name}.webp")) as scene:
            x, y = index % 2 * 640, index // 2 * 380
            scenes.paste(scene.convert("RGB").resize((640, 360), Image.Resampling.NEAREST), (x, y))
            ImageDraw.Draw(scenes).text((x + 3, y + 362), name, fill="white")
    scenes.save(folder / "scenes.png")
    # Same original-image anchor and 31% height as the live scene canvas.
    for name in slicer.MEDITATE_ACTOR_NAMES:
        with Image.open(output / "scenes" / slicer.asset_filename("scene-cave-idle.webp")) as scene:
            cave = scene.convert("RGBA")
        with Image.open(output / "actors" / slicer.asset_filename(f"{name}.png")) as sprite:
            side = round(720 * .31)
            actor = sprite.resize((side, side), Image.Resampling.NEAREST)
            cave.alpha_composite(actor, (round(1280 * .619 - side / 2), round(720 * .725 - side)))
        cave.convert("RGB").save(folder / f"cave-{name}.png")


def verify(source: Path, output: Path, data_dir: Path, scene_resample: str = "nearest") -> dict:
    sources = slicer.load_sources(source)
    verify_flood_safety()
    import encode_scene_videos as media
    specs = slicer.asset_specs() + [(media.POSTER, slicer.SCENE_SIZE, False)]
    missing = [name for name, _, _ in specs if not (output / name).is_file()]
    require(not missing, "Missing output image(s): " + ", ".join(missing)
            + "; run scripts/slice_pixel_assets.py first")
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
            if name.startswith("actors/") and size == slicer.ACTOR_SIZE:
                for y in range(size[1]):
                    require(alpha.crop((0, y, size[0], y + 1)).histogram()[0] > 0,
                            f"{name}: full-width opaque band")
                for x in range(size[0]):
                    require(alpha.crop((x, 0, x + 1, size[1])).histogram()[0] > 0,
                            f"{name}: full-height opaque band")
            outer = connected_border_transparency(alpha)
            if name.startswith("actors/"):
                require(outer / zero_count >= 0.97, f"{name}: unexpected enclosed alpha damage")
            entry.update(alpha_bbox=list(alpha.getbbox()), transparent_pixels=zero_count,
                         border_connected_transparent_pixels=outer, hidden_rgb_zero=True)
        files.append(entry)
        print(f"PASS {name}: {size[0]}x{size[1]}, {entry['bytes']:,} bytes; {status}")
    actor_checks = verify_source_actors(sources, output)
    meditate_checks = verify_meditating_actors(sources, output)
    verify_icons_and_scenes(sources, output, scene_resample)
    for source_name, rows, columns, names in (*slicer.V025_ATLASES, *slicer.V026_ATLASES):
        for index, name in enumerate(names):
            expected = slicer.expansion_sprite(slicer.grid_cell(sources[source_name], rows, columns, index), slicer.ICON_SIZE)
            with Image.open(output / 'icons' / slicer.asset_filename(f'{name}.png')) as actual:
                require(actual.tobytes() == expected.tobytes(), f'{name}: wrong expansion atlas cell/alpha')
                left, top, right, bottom = actual.getchannel("A").getbbox()
                require(min(left, top, actual.width - right, actual.height - bottom) >= 6,
                        f"{name}: missing transparent margin for rarity frame")
    for index, name in enumerate(slicer.V025_ACTORS):
        expected = slicer.expansion_sprite(slicer.grid_cell(sources['sprites/sprites-v025-monsters-1x3.jpg'], 1, 3, index), slicer.ACTOR_SIZE, bottom=True)
        with Image.open(output / 'actors' / slicer.asset_filename(f'{name}.png')) as actual:
            require(actual.tobytes() == expected.tobytes(), f'{name}: wrong monster atlas cell/alpha')
    vfx_checks = verify_vfx(sources, output)
    for stem in media.LIMITS:
        for ext in ('webm', 'mp4'):
            path = output / 'video' / slicer.asset_filename(f'{stem}.{ext}')
            media.verify_video(path)
            files.append({'path': 'video/' + path.name, 'bytes': path.stat().st_size,
                          'size': [1280, 720], 'sha256': sha256(path.read_bytes()).hexdigest()})
    bindings = verify_bindings(data_dir, output, sources)
    return {"passed": True,
            "counts": {"videos": len(media.LIMITS) * 2, "posters": 1, "scenes": len(slicer.SCENE_NAMES),
                       "icons": len(slicer.ALL_ICONS),
                       "actors": len(slicer.ALL_ACTORS),
                       "avatars": len(slicer.PORTRAIT_FOCUS_X), "vfx": len(slicer.VFX_NAMES)},
            "total_bytes": sum(f["bytes"] for f in files),
            "checks": ["file format and size", "binary alpha", "transparent corners",
                       "bottom centered actors", "zero hidden RGB", "no opaque rectangular bands",
                       "border-connected transparency", "source crop boundaries",
                       "protected dark detail patches", "complete wolf tail",
                       "synthetic enclosed dark detail and fixed-seed flood tests",
                       "exterior speck cleanup preserves diagonal/enclosed details",
                       "exact icon grid mapping and decorative frames",
                       "lossless scene pixels", "item and skill icons, monster portraits, region backgrounds and exploration costs"],
            "actor_source_checks": actor_checks, "meditate_source_checks": meditate_checks,
            "vfx_checks": vfx_checks,
            "counts_by_expansion": {"v025_icons": len(slicer.V025_ICONS), "v026_icons": len(slicer.V026_ICONS), "v026_npcs": len(slicer.V026_NPCS), "vfx_frames": len(slicer.VFX_NAMES)},
            "bindings": bindings, "scene_resample": scene_resample,
            "sources": [{"path": name, "size": list(size),
                         "sha256": sha256((source / name).read_bytes()).hexdigest()}
                        for name, size in slicer.SOURCE_SPECS],
            "files": files}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, default=slicer.REPO_ROOT / "assets/pixel")
    parser.add_argument("--output-dir", type=Path, default=slicer.REPO_ROOT / "web/public/assets")
    parser.add_argument("--data-dir", type=Path,
                        default=slicer.REPO_ROOT / "server/src/main/resources/game-data")
    parser.add_argument("--scene-resample", choices=("nearest", "lanczos"), default="nearest")
    parser.add_argument("--report", type=Path)
    parser.add_argument("--preview-dir", type=Path)
    args = parser.parse_args()
    try:
        report = verify(args.source_dir, args.output_dir, args.data_dir, args.scene_resample)
        if args.report:
            args.report.parent.mkdir(parents=True, exist_ok=True)
            args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        if args.preview_dir:
            preview_assets(args.output_dir, args.preview_dir)
        print(f"Verified {len(report['files'])} assets, {report['total_bytes']:,} bytes; "
              "flood safety, dark detail regressions and data bindings passed")
    except (OSError, ValueError) as error:
        print(f"Asset verification failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    raise SystemExit(main())
