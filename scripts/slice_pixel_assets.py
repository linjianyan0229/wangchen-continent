#!/usr/bin/env python3
"""Slice the original pixel assets and expansions through v0.2.6.

Run from the repository root on Windows (no activation or global install needed)::

    python -m venv .local/pixel-venv
    .local/pixel-venv/Scripts/python.exe -m pip install Pillow==12.0.0
    .local/pixel-venv/Scripts/python.exe scripts/slice_pixel_assets.py

Paths default to this script's repository, independent of the working directory.
Repeated runs overwrite only named outputs; unrelated files are untouched.
NEAREST preserves sprite pixels and binary alpha. Scenes may optionally use
--scene-resample lanczos. Actor tolerance is Euclidean RGB distance, capped at 28,
and is always measured against the four original corner colors, never neighbors.
Per-sprite caps preserve background-adjacent hair, boots, robes and wolf fur.
"""

from __future__ import annotations

import argparse
from collections import deque
from pathlib import Path
import sys

from asset_names import asset_filename

try:
    from PIL import Image, features
except ImportError:
    raise SystemExit(
        "Pillow is required. Create .local/pixel-venv, then run its Python with "
        "-m pip install Pillow==12.0.0 (see this script's docstring)."
    ) from None


REPO_ROOT = Path(__file__).resolve().parents[1]
SCENE_SIZE = (1280, 720)
ICON_SIZE = (128, 128)
ACTOR_SIZE = (256, 256)
AVATAR_SIZE = (96, 96)
SCENE_SOURCES = {
    "scene-cave-idle": (2720, 1530),
    "scene-explore-wild": (2720, 1530),
    "scene-mist-bamboo": (1344, 756),
    "scene-crimson-ridge": (1344, 756),
    "scene-secret-sword-tomb": (1344, 756),
    "scene-market-street": (1344, 756),
    "scene-sect-hall": (1344, 756),
    "scene-alchemy-room": (1344, 756),
    "scene-ranking-hall": (1344, 756),
    "scene-thunder-abyss": (2720, 1530),
    "scene-void-star-sea": (2720, 1530),
}
SCENE_NAMES = tuple(SCENE_SOURCES)
# Row-major order is the exact (row, column) mapping in the execution plan.
ICON_NAMES = (
    "icon_spirit_stone",
    "icon_elixir_hp",
    "icon_elixir_mp",
    "icon_elixir_breakthrough",
    "icon_equip_jade_sword",
    "icon_equip_bronze_mirror",
    "icon_skill_scroll",
    "icon_talisman",
    "icon_mat_spirit_herb",
    "icon_storage_bag",
    "icon_sect_token",
    "icon_secret_key",
    "icon_alchemy_furnace",
    "icon_skill_sword_qi",
    "icon_skill_thunder",
    "icon_skill_qi_shield",
)
# V01 Opt-2 exact zero-based (row, column): (0,0), (0,1), (1,0), (1,1).
EXTRA_ICON_NAMES = (
    "icon_rank_trophy",
    "icon_elixir_tonic",
    "icon_book_azure",
    "icon_book_thunder",
)
V02_ATLASES = (
    ("sprites/sprites-v02-icons-2x4.jpg", 2, 4, (
        "icon_equip_wind_pendant", "icon_equip_azure_jade", "icon_equip_ember_orb", "icon_equip_sword_box",
        "icon_mail_scroll", "icon_sect_vein", "icon_market_scale", "icon_alchemy_pillbox")),
    ("sprites/sprites-v02-alchemy-1x4.jpg", 1, 4, (
        "icon_mat_spirit_dew", "icon_mat_earth_ember", "icon_mat_monster_core", "icon_badge_alchemist_jr")),
)
V025_ATLASES = (
    ("sprites/sprites-v025-elixirs-mats-2x4.jpg", 2, 4, tuple("icon_" + n for n in (
        "elixir_hp_medium", "elixir_mp_medium", "elixir_thunder_ward", "elixir_yuanying",
        "elixir_huashen", "elixir_dujie", "mat_thunder_wood", "mat_star_sand"))),
    ("sprites/sprites-v025-equips-items-2x4.jpg", 2, 4, tuple("icon_" + n for n in (
        "equip_frost_armor", "equip_thunder_spear", "equip_tribulation_jade", "equip_nine_nether_seal",
        "equip_chaos_lotus_lamp", "equip_nine_heavens_sword", "item_lightning_talisman", "item_substitute_doll"))),
    ("sprites/sprites-v025-skills-keys-2x4.jpg", 2, 4, tuple("icon_" + n for n in (
        "cult_purple_star", "cult_chaos_sutra", "skill_frost_prison", "skill_fire_lotus",
        "skill_star_aegis", "key_thunder_palace", "key_dragon_ruin", "key_chaos_gate"))),
    ("sprites/sprites-v025-system-1x4.jpg", 1, 4, tuple("icon_" + n for n in (
        "mat_dragon_marrow", "recycle_furnace", "tribulation_cloud", "escape_ward"))),
)
V025_ICONS = tuple(n for *_, names in V025_ATLASES for n in names)
V025_ACTORS = ("monster_thunder_leopard", "monster_flame_wyrm", "monster_void_sword_spirit")
V026_ATLASES = (
    ("sprites/sprites-v026-attr-elixirs-2x4.jpg", 2, 4, tuple("icon_" + n for n in (
        "elixir_perm_hp", "elixir_perm_mp", "elixir_perm_atk", "elixir_perm_def",
        "elixir_perm_spd", "elixir_battle_def", "elixir_battle_spd", "elixir_battle_berserk"))),
)
V026_NPCS = ("npc_herbalist_lin", "npc_sword_vagrant", "npc_bamboo_maiden",
            "npc_market_merchant", "npc_fire_forger", "npc_star_astrologer")
V026_ICONS = tuple(n for *_, names in V026_ATLASES for n in names)
EXPANSION_ICONS = V025_ICONS + V026_ICONS
ALL_ICONS = ICON_NAMES + EXTRA_ICON_NAMES + tuple(n for *_, names in V02_ATLASES for n in names) + EXPANSION_ICONS
ACTOR_NAMES = (
    "actor_cultivator_cyan",
    "actor_cultivator_white",
    "actor_cultivator_elder",
    "monster_demon_wolf",
    "monster_stone_golem",
    "monster_spirit_deer",
)
ACTOR_TOLERANCE_CAPS = (12, 12, 10, 10, 12, 28)
MEDITATE_ACTOR_NAMES = tuple(f"{name}_meditate" for name in ACTOR_NAMES[:3])
ALL_ACTORS = ACTOR_NAMES + MEDITATE_ACTOR_NAMES + V025_ACTORS
# Reviewed against the JPEG on light/dark/checkered backgrounds. Higher
# tolerances eat the cyan boots, white cultivator's hair and elder's black robe.
MEDITATE_TOLERANCE_CAPS = (8, 10, 8)
V026_VFX_GROUPS = {
    "vfx-frost-prison-1x4": ("frost_prison_cast", "frost_prison_release", "frost_prison_impact", "frost_prison_end"),
    "vfx-fire-lotus-1x4": ("fire_lotus_cast", "fire_lotus_release", "fire_lotus_impact", "fire_lotus_end"),
    "vfx-star-aegis-1x4": ("star_aegis_cast", "star_aegis_release", "star_aegis_impact", "star_aegis_end"),
    "vfx-v026-monster-skills-1x4": ("leopard_thunder_dash", "wyrm_flame_breath", "sword_spirit_rain", "monster_star_shield"),
    "vfx-v026-elixir-use-1x4": ("elixir_great_heal", "elixir_great_mana", "elixir_stat_burst", "elixir_iron_ward"),
}
VFX_GROUPS = {
    "vfx-sword-qi-1x4": ("sword_qi_cast", "sword_qi_release", "sword_qi_impact", "sword_qi_end"),
    "vfx-thunder-1x4": ("thunder_cast", "thunder_release", "thunder_impact", "thunder_end"),
    "vfx-qi-shield-1x4": ("shield_cast", "shield_aura", "shield_block", "shield_end"),
    "vfx-heal-elixir-1x4": ("talisman_cast", "heal_aura", "mana_aura", "buff_aura"),
    "vfx-monster-skills-1x4": ("wolf_howl_cast", "wolf_claw_slash", "golem_rock_slam", "deer_sword_wave"),
    "vfx-hit-feedback-1x4": ("basic_slash", "hit_spark", "heavy_hit", "flee_smoke"),
}
V025_VFX_GROUPS = dict(VFX_GROUPS)
VFX_GROUPS.update(V026_VFX_GROUPS)
VFX_NAMES = tuple(f"vfx_{name}" for group in VFX_GROUPS.values() for name in group)
VFX_SOLID = {"vfx_thunder_release", "vfx_talisman_cast", "vfx_golem_rock_slam", "vfx_flee_smoke"}
SOURCE_SPECS = tuple(
    (f"scenes/{name}.jpg", size) for name, size in SCENE_SOURCES.items()
) + (
    ("sprites/sprites-icons-4x4.jpg", (2048, 2048)),
    ("sprites/sprites-actors-2x3.jpg", (2048, 2048)),
    ("sprites/sprites-actors-meditate-1x3.jpg", (1344, 756)),
    ("sprites/sprites-icons-extra-2x2.jpg", (1024, 1024)),
) + tuple((path, (1344, 756)) for path, *_ in V02_ATLASES) + tuple((f"vfx/{name}.jpg", (1344, 756)) for name in V025_VFX_GROUPS) + tuple((path, (2720, 1530)) for path, *_ in V025_ATLASES) + (("sprites/sprites-v025-monsters-1x3.jpg", (2720, 1530)),) + tuple((path, (2720, 1530)) for path, *_ in V026_ATLASES) + tuple((f"sprites/{name}.jpg", (2720, 1530)) for name in ("sprites-v026-npcs-a-1x3", "sprites-v026-npcs-b-1x3")) + tuple((f"vfx/{name}.jpg", (2720, 1530)) for name in V026_VFX_GROUPS)
# The source is logically 2x3, but the wolf's tail extends beyond x=682.
# Shift only the shared lower-row boundary to x=720, in the empty gap before
# the golem. This keeps the complete tail without importing it into the golem.
ACTOR_CELL_OVERRIDES = {
    3: (0, 1024, 720, 2048),
    4: (720, 1024, 1365, 2048),
}
# Head positions within each tightly cropped cultivator, excluding the weapons
# and flowing sleeves that make the whole-sprite midpoint a poor portrait anchor.
PORTRAIT_FOCUS_X = (0.51, 0.56, 0.60)


def load_rgb(path: Path, expected_size: tuple[int, int]) -> Image.Image:
    with Image.open(path) as source:
        if source.size != expected_size:
            raise ValueError(
                f"{path}: expected {expected_size}, got {source.size}; "
                "refusing to cut a misaligned atlas"
            )
        return source.convert("RGB")


def load_sources(source_dir: Path) -> dict[str, Image.Image]:
    """Preflight every input before writing even one output."""
    missing = [name for name, _ in SOURCE_SPECS if not (source_dir / name).is_file()]
    if missing:
        raise ValueError(
            f"Missing {len(missing)} required source image(s) under {source_dir}:\n  "
            + "\n  ".join(missing)
            + "\nRestore the original JPEGs listed in docs/PIXEL_ASSETS.md; "
            "no assets were written."
        )
    return {name: load_rgb(source_dir / name, size) for name, size in SOURCE_SPECS}


def grid_cell(
    atlas: Image.Image, rows: int, columns: int, index: int
) -> Image.Image:
    row, column = divmod(index, columns)
    if not 0 <= row < rows:
        raise ValueError("Grid index is outside the atlas")
    # Integer boundaries cover every source pixel exactly once, even though
    # 2048 / 3 is fractional (actor columns are 682, 683 and 683 pixels wide).
    return atlas.crop(
        (
            column * atlas.width // columns,
            row * atlas.height // rows,
            (column + 1) * atlas.width // columns,
            (row + 1) * atlas.height // rows,
        )
    )


def trim_icon_margin(icon: Image.Image) -> Image.Image:
    """Trim only surrounding dark-gray rows/columns; keep the ornamental frame.

    JPEG makes a nominally solid #1B1D1E margin slightly noisy. A dark neutral
    pixel has no channel above 64 and a channel spread of at most 24. Pixels
    within the resulting bounding box are preserved, including the dark frame
    recesses and icon background. There is no global recoloring or alpha key.
    """
    foreground = bytes(
        0 if max(pixel) <= 64 and max(pixel) - min(pixel) <= 24 else 255
        for pixel in icon.getdata()
    )
    bounds = Image.frombytes("L", icon.size, foreground).getbbox()
    if bounds is None:
        raise ValueError("Icon cell contains only dark-gray background")
    return icon.crop(bounds)


def actor_cell(atlas: Image.Image, index: int) -> Image.Image:
    if index in ACTOR_CELL_OVERRIDES:
        return atlas.crop(ACTOR_CELL_OVERRIDES[index])
    return grid_cell(atlas, 2, 3, index)


def remove_external_background(
    cell: Image.Image, tolerance: int = 28, *, clear_edge_fragments: bool = False,
    trim: bool = True, clear_external_specks: bool = False,
    fixed_seed: tuple[int, int, int] | None = None,
) -> Image.Image:
    """Make only edge-connected background transparent using four-way BFS.

    All four edges seed the queue when their pixels are close to one of the
    four corner colors. Dark enclosed details are never visited from inside
    the subject, and fixed seeds prevent gradual drift into foreground colors.
    """
    if not 0 <= tolerance <= 28:
        raise ValueError("Actor background tolerance must be between 0 and 28")
    rgb = cell.convert("RGB")
    width, height = rgb.size
    pixels = rgb.tobytes()
    seeds = tuple(
        dict.fromkeys(
            rgb.getpixel(point)
            for point in (
                (0, 0),
                (width - 1, 0),
                (0, height - 1),
                (width - 1, height - 1),
            )
        )
    )
    if fixed_seed is not None:
        seeds = (fixed_seed,)
    limit = tolerance * tolerance
    visited = bytearray(width * height)
    alpha = bytearray(b"\xff") * (width * height)
    queue: deque[int] = deque()
    color_matches: dict[tuple[int, int, int], bool] = {}

    def enqueue(index: int) -> None:
        if visited[index]:
            return
        visited[index] = 1
        offset = index * 3
        color = (pixels[offset], pixels[offset + 1], pixels[offset + 2])
        if color not in color_matches:
            red, green, blue = color
            color_matches[color] = any(
                (red - r) ** 2 + (green - g) ** 2 + (blue - b) ** 2 <= limit
                for r, g, b in seeds
            )
        if color_matches[color]:
            alpha[index] = 0
            queue.append(index)

    for x in range(width):
        enqueue(x)
        enqueue((height - 1) * width + x)
    for y in range(height):
        enqueue(y * width)
        enqueue(y * width + width - 1)
    while queue:
        index = queue.popleft()
        x = index % width
        if x:
            enqueue(index - 1)
        if x + 1 < width:
            enqueue(index + 1)
        if index >= width:
            enqueue(index - width)
        if index + width < len(alpha):
            enqueue(index + width)

    if clear_edge_fragments:
        clear_small_edge_fragments(alpha, width, height)
    if clear_external_specks:
        clear_tiny_external_specks(alpha, width, height)
    result = rgb.convert("RGBA")
    result.putalpha(Image.frombytes("L", rgb.size, bytes(alpha)))
    bounds = result.getchannel("A").getbbox()
    if bounds is None:
        raise ValueError("Flood-fill removed the entire actor cell")
    return result.crop(bounds) if trim else result


def clear_tiny_external_specks(alpha: bytearray, width: int, height: int) -> None:
    """Clear only detached 1-2px JPEG flecks exposed to exterior transparency.

    Used only for the new meditation atlas. Eight-connected silhouette pixels
    and enclosed dark details survive; there is no erosion or RGB replacement.
    """
    exterior = bytearray(len(alpha))
    queue: deque[int] = deque()

    def enqueue(index: int) -> None:
        if not alpha[index] and not exterior[index]:
            exterior[index] = 1
            queue.append(index)

    for x in range(width):
        enqueue(x)
        enqueue((height - 1) * width + x)
    for y in range(height):
        enqueue(y * width)
        enqueue(y * width + width - 1)
    while queue:
        index = queue.popleft()
        x = index % width
        if x:
            enqueue(index - 1)
        if x + 1 < width:
            enqueue(index + 1)
        if index >= width:
            enqueue(index - width)
        if index + width < len(alpha):
            enqueue(index + width)

    visited = bytearray(len(alpha))
    for seed, value in enumerate(alpha):
        if not value or visited[seed]:
            continue
        visited[seed] = 1
        queue.append(seed)
        component: list[int] = []
        count = 0
        exposed = False
        while queue:
            index = queue.popleft()
            count += 1
            if count <= 2:
                component.append(index)
            x, y = index % width, index // width
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    if (dx or dy) and 0 <= x + dx < width and 0 <= y + dy < height:
                        neighbor = (y + dy) * width + x + dx
                        exposed |= bool(exterior[neighbor])
                        if alpha[neighbor] and not visited[neighbor]:
                            visited[neighbor] = 1
                            queue.append(neighbor)
        if count <= 2 and exposed:
            for index in component:
                alpha[index] = 0


def clear_small_edge_fragments(alpha: bytearray, width: int, height: int) -> None:
    """Discard tiny cut-off neighbors at a source grid boundary.

    Only components connected to a cell edge and smaller than 0.5% of the cell
    are removed. Main silhouettes and detached particles away from cell edges
    remain intact. This is spatial cleanup, not a global color replacement.
    """
    visited = bytearray(len(alpha))
    limit = len(alpha) // 200
    edges = list(range(width)) + list(range((height - 1) * width, height * width))
    for y in range(1, height - 1):
        edges.extend((y * width, y * width + width - 1))
    for seed in edges:
        if not alpha[seed] or visited[seed]:
            continue
        visited[seed] = 1
        queue = deque([seed])
        component = []
        count = 0
        while queue:
            index = queue.popleft()
            count += 1
            if count <= limit:
                component.append(index)
            x, y = index % width, index // width
            # Eight-way connectivity preserves diagonally attached pixel art.
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    if (dx or dy) and 0 <= x + dx < width and 0 <= y + dy < height:
                        neighbor = (y + dy) * width + x + dx
                        if alpha[neighbor] and not visited[neighbor]:
                            visited[neighbor] = 1
                            queue.append(neighbor)
        if count <= limit:
            for index in component:
                alpha[index] = 0


def fit_canvas(
    image: Image.Image, size: tuple[int, int], *, bottom: bool = False
) -> Image.Image:
    """Keep the aspect ratio and hard pixel/alpha edges on a fixed canvas."""
    scale = min(size[0] / image.width, size[1] / image.height)
    scaled_size = (
        min(size[0], max(1, round(image.width * scale))),
        min(size[1], max(1, round(image.height * scale))),
    )
    scaled = image.resize(scaled_size, Image.Resampling.NEAREST)
    # Nearest downsampling can miss the last narrow toe/hoof at the source
    # boundary. Re-trim sampled alpha before placing the visible pixels.
    sampled_bounds = scaled.getchannel("A").getbbox()
    if sampled_bounds is None:
        raise ValueError("Resizing removed all visible sprite pixels")
    scaled = scaled.crop(sampled_bounds)
    canvas = Image.new("RGBA", size, (0, 0, 0, 0))
    left = (size[0] - scaled.width) // 2
    top = size[1] - scaled.height if bottom else (size[1] - scaled.height) // 2
    # Composite also clears the JPEG RGB hidden beneath fully transparent
    # pixels, so consumers cannot expose a dark rectangle when filtering.
    canvas.alpha_composite(scaled, (left, top))
    return canvas


def make_avatar(actor: Image.Image, focus_x: float) -> Image.Image:
    # Crop from the original full-resolution transparent sprite, not the small
    # 256px output. The upper 48% includes hair, face, neck and shoulders.
    side = max(1, round(actor.height * 0.48))
    center = round(actor.width * focus_x)
    portrait = actor.crop((center - side // 2, 0, center - side // 2 + side, side))
    return fit_canvas(portrait, AVATAR_SIZE)


def vfx_subject(cell: Image.Image, name: str) -> Image.Image:
    """Glow unpremultiplication or fixed-black exterior BFS; never key dark interiors."""
    if name in VFX_SOLID:
        return remove_external_background(cell, 24, fixed_seed=(0, 0, 0))
    rgb = cell.convert("RGB")
    bounds = Image.frombytes("L", rgb.size, bytes(
        255 if max(pixel) > 12 else 0 for pixel in rgb.getdata()
    )).getbbox()
    if bounds is None:
        raise ValueError(f"{name}: empty glow cell")
    tight = rgb.crop(bounds)
    rgba = bytearray()
    for pixel in tight.getdata():
        alpha = max(0, min(255, round((max(pixel) - 10) * 255 / 245)))
        rgba.extend((*[min(255, round(channel * 255 / alpha)) if alpha else 0
                       for channel in pixel], alpha))
    return Image.frombytes("RGBA", tight.size, bytes(rgba))


def make_vfx(cell: Image.Image, name: str) -> Image.Image:
    canvas = Image.new("RGBA", (256, 256))
    canvas.alpha_composite(fit_canvas(vfx_subject(cell, name), (236, 236)), (10, 10))
    return canvas


def expansion_sprite(cell: Image.Image, size: tuple[int, int], *, bottom: bool = False) -> Image.Image:
    # Fixed corner seeds remove only exterior background, preserving pale details
    # enclosed in the subject. Reserve an icon safety margin for rarity frames.
    subject = remove_external_background(cell, 28, clear_edge_fragments=True, clear_external_specks=True)
    if bottom:
        return fit_canvas(subject, size, bottom=True)
    canvas = Image.new("RGBA", size)
    canvas.alpha_composite(fit_canvas(subject, (size[0] - 12, size[1] - 12)), (6, 6))
    return canvas


def asset_specs() -> list[tuple[str, tuple[int, int], bool]]:
    """The complete named output inventory; never glob/delete public assets."""
    specs = [(f"scenes/{asset_filename(name + '.webp')}", SCENE_SIZE, False) for name in SCENE_NAMES]
    specs += [(f"icons/{asset_filename(name + '.png')}", ICON_SIZE, name in EXPANSION_ICONS)
              for name in ALL_ICONS]
    specs += [(f"actors/{asset_filename(name + '.png')}", ACTOR_SIZE, True)
              for name in ALL_ACTORS]
    specs += [(f"actors/{asset_filename(name.replace('actor_', 'avatar_', 1) + '.png')}", AVATAR_SIZE, True)
              for name in ACTOR_NAMES[:3]]
    specs += [(f"vfx/{asset_filename(name + '.png')}", (256, 256), True) for name in VFX_NAMES]
    specs += [(f"npcs/{asset_filename(name + '.png')}", ACTOR_SIZE, True) for name in V026_NPCS]
    return specs


def verify_output(path: Path, size: tuple[int, int], transparent: bool) -> str:
    """Reopen each saved file and fail the run on invalid dimensions/alpha."""
    with Image.open(path) as saved:
        saved.load()
        expected_format = "WEBP" if path.suffix == ".webp" else "PNG"
        if saved.format != expected_format or saved.size != size:
            raise ValueError(f"{path}: unexpected format/size {saved.format}/{saved.size}")
        if not transparent:
            if saved.convert("RGBA").getchannel("A").getextrema() != (255, 255):
                raise ValueError(f"{path}: an opaque asset has transparent pixels")
            return "opaque"
        if saved.mode != "RGBA":
            raise ValueError(f"{path}: transparent assets must be RGBA")
        alpha = saved.getchannel("A")
        histogram = alpha.histogram()
        if path.parent.name == "vfx":
            bounds = alpha.getbbox()
            foreground = size[0] * size[1] - histogram[0]
            if bounds is None or foreground < 100 or not histogram[0] or alpha.getextrema()[1] < 100:
                raise ValueError(f"{path}: empty or invalid VFX foreground/alpha")
            if min(bounds[:2]) < 10 or max(bounds[2:]) > 246:
                raise ValueError(f"{path}: missing 10px transparent safety border")
            solid_names = {asset_filename(f"{name}.png").removesuffix(".png") for name in VFX_SOLID}
            solid = path.stem in solid_names
            if solid == bool(any(histogram[1:255])):
                raise ValueError(f"{path}: wrong solid/glow alpha mode")
            return f"{'solid BFS' if solid else 'glow alpha'}; foreground={foreground / 65536:.1%}"
        if not histogram[0] or not histogram[255] or any(histogram[1:255]):
            raise ValueError(f"{path}: expected visible pixels and binary transparency")
        # Portrait shoulders legitimately extend through the bottom corners.
        corners = ((0, 0), (size[0] - 1, 0))
        if size == ACTOR_SIZE:
            corners += ((0, size[1] - 1), (size[0] - 1, size[1] - 1))
        if any(alpha.getpixel(point) for point in corners):
            raise ValueError(f"{path}: background remains at a canvas corner")
        if size == ACTOR_SIZE:
            bounds = alpha.getbbox()
            if bounds is None or bounds[3] != size[1]:
                raise ValueError(f"{path}: actor is not anchored to the bottom")
            if abs(bounds[0] - (size[0] - bounds[2])) > 2:
                raise ValueError(f"{path}: actor is not horizontally centered")
        return f"alpha=0/255; transparent={histogram[0] / (size[0] * size[1]):.1%}"


def build_assets(
    source_dir: Path, output_dir: Path, tolerance: int, scene_resample: str
) -> list[Path]:
    if not features.check("webp"):
        raise ValueError("This Pillow installation does not support WebP encoding")
    # Validate all inputs before creating any outputs.
    sources = load_sources(source_dir)
    icons = sources["sprites/sprites-icons-4x4.jpg"]
    extra_icons = sources["sprites/sprites-icons-extra-2x2.jpg"]
    actors = sources["sprites/sprites-actors-2x3.jpg"]
    meditating = sources["sprites/sprites-actors-meditate-1x3.jpg"]
    for folder in ("scenes", "icons", "actors", "vfx", "npcs"):
        (output_dir / folder).mkdir(parents=True, exist_ok=True)
    outputs: list[tuple[Path, tuple[int, int], bool]] = []
    resample = (
        Image.Resampling.NEAREST if scene_resample == "nearest"
        else Image.Resampling.LANCZOS
    )
    for name in SCENE_NAMES:
        source = sources[f"scenes/{name}.jpg"]
        path = output_dir / "scenes" / asset_filename(f"{name}.webp")
        source.resize(SCENE_SIZE, resample).save(
            path, format="WEBP", lossless=True, method=6
        )
        outputs.append((path, SCENE_SIZE, False))
    for index, name in enumerate(ICON_NAMES):
        icon = trim_icon_margin(grid_cell(icons, 4, 4, index))
        # The decorative frames are square to within JPEG sampling noise.
        path = output_dir / "icons" / asset_filename(f"{name}.png")
        icon.resize(ICON_SIZE, Image.Resampling.NEAREST).save(path, optimize=True)
        outputs.append((path, ICON_SIZE, False))
    for index, name in enumerate(EXTRA_ICON_NAMES):
        icon = trim_icon_margin(grid_cell(extra_icons, 2, 2, index))
        path = output_dir / "icons" / asset_filename(f"{name}.png")
        icon.resize(ICON_SIZE, Image.Resampling.NEAREST).save(path, optimize=True)
        outputs.append((path, ICON_SIZE, False))
    for source, rows, columns, names in V02_ATLASES:
        for index, name in enumerate(names):
            icon = trim_icon_margin(grid_cell(sources[source], rows, columns, index))
            path = output_dir / "icons" / asset_filename(f"{name}.png")
            icon.resize(ICON_SIZE, Image.Resampling.NEAREST).save(path, optimize=True)
            outputs.append((path, ICON_SIZE, False))
    for source, rows, columns, names in V025_ATLASES:
        for index, name in enumerate(names):
            icon = expansion_sprite(grid_cell(sources[source], rows, columns, index), ICON_SIZE)
            path = output_dir / "icons" / asset_filename(f"{name}.png")
            icon.save(path, optimize=True)
            outputs.append((path, ICON_SIZE, True))
    for source, rows, columns, names in V026_ATLASES:
        for index, name in enumerate(names):
            icon = expansion_sprite(grid_cell(sources[source], rows, columns, index), ICON_SIZE)
            path = output_dir / "icons" / asset_filename(f"{name}.png")
            icon.save(path, optimize=True)
            outputs.append((path, ICON_SIZE, True))
    for atlas_name, names in (("sprites/sprites-v026-npcs-a-1x3", V026_NPCS[:3]), ("sprites/sprites-v026-npcs-b-1x3", V026_NPCS[3:])):
        atlas = sources[atlas_name + ".jpg"]
        for index, name in enumerate(names):
            npc = expansion_sprite(grid_cell(atlas, 1, 3, index), ACTOR_SIZE, bottom=True)
            path = output_dir / "npcs" / asset_filename(f"{name}.png")
            npc.save(path, optimize=True)
            outputs.append((path, ACTOR_SIZE, True))
    for index, name in enumerate(V025_ACTORS):
        actor = expansion_sprite(grid_cell(sources["sprites/sprites-v025-monsters-1x3.jpg"], 1, 3, index), ACTOR_SIZE, bottom=True)
        path = output_dir / "actors" / asset_filename(f"{name}.png")
        actor.save(path, optimize=True)
        outputs.append((path, ACTOR_SIZE, True))
    for index, name in enumerate(ACTOR_NAMES):
        actor = remove_external_background(
            actor_cell(actors, index),
            min(tolerance, ACTOR_TOLERANCE_CAPS[index]),
            clear_edge_fragments=True,
        )
        path = output_dir / "actors" / asset_filename(f"{name}.png")
        fit_canvas(actor, ACTOR_SIZE, bottom=True).save(path, optimize=True)
        outputs.append((path, ACTOR_SIZE, True))
        if index < len(PORTRAIT_FOCUS_X):
            avatar_name = name.replace("actor_", "avatar_", 1)
            path = output_dir / "actors" / asset_filename(f"{avatar_name}.png")
            make_avatar(actor, PORTRAIT_FOCUS_X[index]).save(path, optimize=True)
            outputs.append((path, AVATAR_SIZE, True))
    for index, name in enumerate(MEDITATE_ACTOR_NAMES):
        actor = remove_external_background(
            grid_cell(meditating, 1, 3, index),
            min(tolerance, MEDITATE_TOLERANCE_CAPS[index]),
            clear_external_specks=True,
        )
        path = output_dir / "actors" / asset_filename(f"{name}.png")
        fit_canvas(actor, ACTOR_SIZE, bottom=True).save(path, optimize=True)
        outputs.append((path, ACTOR_SIZE, True))
    for group, names in VFX_GROUPS.items():
        for index, suffix in enumerate(names):
            name = f"vfx_{suffix}"
            path = output_dir / "vfx" / asset_filename(f"{name}.png")
            make_vfx(grid_cell(sources[f"vfx/{group}.jpg"], 1, 4, index), name).save(path, optimize=True)
            outputs.append((path, (256, 256), True))
    for path, size, transparent in outputs:
        report = verify_output(path, size, transparent)
        print(
            f"{path.relative_to(output_dir).as_posix()}: "
            f"{size[0]}x{size[1]}, {report}, {path.stat().st_size:,} bytes"
        )
    print(f"Verified {len(outputs)} files in {output_dir}")
    return [path for path, _, _ in outputs]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--source-dir", type=Path, default=REPO_ROOT / "assets" / "pixel"
    )
    parser.add_argument(
        "--output-dir", type=Path, default=REPO_ROOT / "web" / "public" / "assets"
    )
    parser.add_argument(
        "--tolerance", type=int, choices=range(29), default=28,
        metavar="0..28", help="maximum Euclidean RGB distance to a corner color",
    )
    parser.add_argument(
        "--scene-resample", choices=("nearest", "lanczos"), default="nearest"
    )
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    try:
        build_assets(
            args.source_dir.resolve(), args.output_dir.resolve(),
            args.tolerance, args.scene_resample,
        )
    except (OSError, ValueError) as error:
        print(f"Asset slicing failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    raise SystemExit(main())
