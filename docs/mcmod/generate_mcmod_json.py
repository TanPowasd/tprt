#!/usr/bin/env python3
"""离线一键生成 MC百科（mcmod.cn）1.20.1 Forge 批量导入 JSON 提交包。

基于模组源码资源（assets/tprt 与 data/**/tags/items）及本地 Gradle 缓存的
原版/Forge 基础贴图，生成严格对齐 1.20.1 Forge IconRenderer 与 Effect Export
真实格式的：
- tprt.json（27 项常规物品/工具/熔融桶，NDJSON）
- tprt_effect.json（9 项带贴图状态效果，JSON 数组）
- tprt-1.0.4.6-mcmod-json.zip（可直接上传至收录帖的压缩包）
- 投稿模板-批量添加资料JSON收纳帖.txt（可直接复制回帖的提交文案）
"""

from __future__ import annotations

import argparse
import base64
import io
import json
import re
import sys
import zipfile
from collections import defaultdict
from pathlib import Path
from typing import Any

from PIL import Image, ImageDraw

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent.parent
RESOURCES = REPO_ROOT / "src" / "main" / "resources"
ASSETS = RESOURCES / "assets" / "tprt"
DATA = RESOURCES / "data"

FORMAT_CODE_RE = re.compile(r"§[0-9a-fk-orA-FK-OR]")

# (registerName, maxStacksSize, kind, source_spec)
# kind: "item" | "bucket" | "tool"
REGULAR_ITEMS: list[tuple[str, int, str, str]] = [
    # 核心 (10)
    ("tprt:anchor_sword", 1, "tool", "anchor_sword"),
    ("tprt:lance", 1, "tool", "lance"),
    ("tprt:forged_steel", 64, "item", "forged_steel"),
    ("tprt:blazeforged_steel", 64, "item", "blazeforged_steel"),
    ("tprt:advanced_manyullyn", 64, "item", "advanced_manyullyn"),
    ("tprt:radiant_knightmetal_ingot", 64, "item", "radiant_knightmetal_ingot"),
    ("tprt:forged_steel_fluid_bucket", 1, "bucket", "forged_steel_fluid"),
    ("tprt:blazeforged_steel_fluid_bucket", 1, "bucket", "blazeforged_steel_fluid"),
    ("tprt:molten_advanced_manyullyn_bucket", 1, "bucket", "molten_advanced_manyullyn"),
    ("tprt:molten_radiant_knightmetal_bucket", 1, "bucket", "molten_radiant_knightmetal"),
    # 灾变 (7)
    ("tprt:tears_of_the_storm", 64, "item", "tears_of_the_storm"),
    ("tprt:abyss_fragment", 64, "item", "abyss_fragment"),
    ("tprt:void_power_alloy", 64, "item", "void_power_alloy"),
    ("tprt:sandstorm_skeleton", 64, "item", "sandstorm_skeleton"),
    ("tprt:evil_beast_alloy_ingot", 64, "item", "evil_beast_alloy_ingot"),
    ("tprt:molten_black_steel_bucket", 1, "bucket", "molten_black_steel"),
    ("tprt:molten_ancient_metal_bucket", 1, "bucket", "molten_ancient_metal"),
    # Iron的法术与魔法书 (5)
    ("tprt:magic_blade", 1, "tool", "magic_blade"),
    ("tprt:source_alloy", 64, "item", "source_alloy"),
    ("tprt:molten_pyrium_bucket", 1, "bucket", "molten_pyrium"),
    ("tprt:molten_arcane_metal_bucket", 1, "bucket", "molten_arcane_metal"),
    ("tprt:source_alloy_fluid_bucket", 1, "bucket", "source_alloy_fluid"),
    # 冰火传说 (3)
    ("tprt:composite_dragon_scales", 64, "item", "composite_dragon_scales"),
    ("tprt:mixeddragon", 64, "item", "mixeddragon"),
    ("tprt:mixeddragon_fluid_bucket", 1, "bucket", "mixeddragon_fluid"),
    # 千古乐事 (2)
    ("tprt:kwat_wheat_grain_ingot", 64, "item", "kwat_wheat_grain_ingot"),
    ("tprt:leisamboo_board", 64, "item", "leisamboo_board"),
]

# 9 项含独立贴图的常规状态效果（attack_shield 为隐身标记无贴图，予以略过并在 PS 说明）
EFFECT_SPECS: list[tuple[str, str]] = [
    ("tprt:moredamage", "moredamage"),
    ("tprt:myl_girig_pro", "myl_girig_pro"),
    ("tprt:ranged_greed", "ranged_greed"),
    ("tprt:spell_greed", "spell_greed"),
    ("tprt:overlimit_progress", "overlimit_progress"),
    ("tprt:overlimit_empowered", "overlimit_empowered"),
    ("tprt:soul_casting_blade", "soul_casting_blade"),
    ("tprt:source_charge", "source_charge"),
    ("tprt:source_echo", "source_echo"),
]

# 匠魂3 UI 展示配色（摘自 tconstruct 1.20.1 官方材质调色板 JSON）
TC_PALETTES: dict[str, list[tuple[int, tuple[int, int, int, int]]]] = {
    "iron": [
        (0, (0x00, 0x00, 0x00, 0xFF)),
        (63, (0x35, 0x35, 0x35, 0xFF)),
        (102, (0x5E, 0x5E, 0x5E, 0xFF)),
        (140, (0x82, 0x82, 0x82, 0xFF)),
        (178, (0xA8, 0xA8, 0xA8, 0xFF)),
        (216, (0xD8, 0xD8, 0xD8, 0xFF)),
        (255, (0xFF, 0xFF, 0xFF, 0xFF)),
    ],
    "wood": [
        (0, (0x00, 0x00, 0x00, 0xFF)),
        (63, (0x28, 0x1E, 0x0B, 0xFF)),
        (102, (0x49, 0x36, 0x15, 0xFF)),
        (140, (0x58, 0x40, 0x14, 0xFF)),
        (178, (0x68, 0x4E, 0x1E, 0xFF)),
        (216, (0x78, 0x5A, 0x22, 0xFF)),
        (255, (0x89, 0x67, 0x27, 0xFF)),
    ],
    "cobalt": [
        (0, (0x00, 0x00, 0x00, 0xFF)),
        (63, (0x00, 0x19, 0x44, 0xFF)),
        (102, (0x00, 0x29, 0x6D, 0xFF)),
        (140, (0x00, 0x43, 0xA5, 0xFF)),
        (178, (0x18, 0x6A, 0xCE, 0xFF)),
        (216, (0x33, 0x8F, 0xEA, 0xFF)),
        (255, (0x59, 0xA6, 0xEF, 0xFF)),
    ],
    "manyullyn": [
        (0, (0x00, 0x00, 0x00, 0xFF)),
        (63, (0x35, 0x0C, 0x57, 0xFF)),
        (102, (0x48, 0x1D, 0x6D, 0xFF)),
        (140, (0x5C, 0x26, 0x8A, 0xFF)),
        (178, (0x71, 0x41, 0xAC, 0xFF)),
        (216, (0x92, 0x61, 0xCC, 0xFF)),
        (255, (0xC2, 0x99, 0xF3, 0xFF)),
    ],
}

# 自底向上叠放的工匠部件贴图及默认 UI 展示色
TOOL_LAYERS: dict[str, list[tuple[Path, str]]] = {
    "anchor_sword": [
        (ASSETS / "textures/item/tool/anchor_sword/small/handle/handle.png", "wood"),
        (ASSETS / "textures/item/tool/anchor_sword/small/grip/grip.png", "cobalt"),
        (ASSETS / "textures/item/tool/anchor_sword/small/head_2/head_2.png", "manyullyn"),
        (ASSETS / "textures/item/tool/anchor_sword/small/head_1/head_1.png", "iron"),
    ],
    "lance": [
        (ASSETS / "textures/item/tool/lance/small/handle/handle.png", "wood"),
        (ASSETS / "textures/item/tool/lance/small/guard/guard.png", "cobalt"),
        (ASSETS / "textures/item/tool/lance/small/head_2/head_2.png", "manyullyn"),
        (ASSETS / "textures/item/tool/lance/small/head_1/head_1.png", "iron"),
    ],
    "magic_blade": [
        (ASSETS / "textures/item/tool/magic_blade/handle/handle.png", "wood"),
        (ASSETS / "textures/item/tool/magic_blade/handguard/handguard.png", "cobalt"),
        (ASSETS / "textures/item/tool/magic_blade/head/head.png", "iron"),
    ],
}


def strip_fmt(text: str) -> str:
    return FORMAT_CODE_RE.sub("", text)


def load_lang(lang_code: str) -> dict[str, str]:
    path = ASSETS / "lang" / f"{lang_code}.json"
    return json.loads(path.read_text(encoding="utf-8"))


def collect_item_tags() -> dict[str, list[str]]:
    """Collect Forge/Minecraft/Tinkers item tags for every tprt item from data/**/tags/items."""
    tags_by_item: dict[str, set[str]] = defaultdict(set)
    for tag_file in sorted(DATA.glob("*/tags/items/**/*.json")):
        rel_ns = tag_file.relative_to(DATA).parts[0]
        rel_sub = tag_file.relative_to(DATA / rel_ns / "tags" / "items").with_suffix("")
        tag_id = f"{rel_ns}:{'/'.join(rel_sub.parts)}"
        payload = json.loads(tag_file.read_text(encoding="utf-8"))
        for entry in payload.get("values", []):
            item_id = entry.get("id", "") if isinstance(entry, dict) else entry
            if isinstance(item_id, str) and item_id.startswith("tprt:"):
                tags_by_item[item_id].add(tag_id)
    return {k: sorted(v) for k, v in tags_by_item.items()}


def find_resource_in_gradle(preferred_paths: list[Path], glob_pattern: str, entry_name: str) -> bytes:
    """Read an asset bytes entry from local ForgeGradle / Minecraft JAR caches."""
    for p in preferred_paths:
        if p.exists():
            with zipfile.ZipFile(p) as z:
                if entry_name in z.namelist():
                    return z.read(entry_name)

    caches = Path.home() / ".gradle" / "caches"
    if caches.exists():
        for jar in sorted(caches.glob(glob_pattern)):
            if jar.name.endswith("-sources.jar") or jar.name.endswith("-javadoc.jar"):
                continue
            try:
                with zipfile.ZipFile(jar) as z:
                    if entry_name in z.namelist():
                        return z.read(entry_name)
            except zipfile.BadZipFile:
                continue
    raise FileNotFoundError(f"无法在本地 Gradle 缓存中找到 {entry_name}")


def load_bucket_assets() -> tuple[Image.Image, Image.Image]:
    """Load vanilla 1.20.1 bucket.png and Forge bucket_fluid_drip.png mask."""
    vanilla_bytes = find_resource_in_gradle(
        [
            Path.home()
            / ".gradle/caches/forge_gradle/minecraft_repo/versions/1.20.1/client-extra.jar",
        ],
        "forge_gradle/**/1.20.1/*.jar",
        "assets/minecraft/textures/item/bucket.png",
    )
    mask_bytes = find_resource_in_gradle(
        [
            Path.home()
            / ".gradle/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.3.38_mapped_parchment_2023.09.03-1.20.1/forge-1.20.1-47.3.38_mapped_parchment_2023.09.03-1.20.1.jar",
        ],
        "forge_gradle/**/forge-1.20.1-*.jar",
        "assets/forge/textures/item/mask/bucket_fluid_drip.png",
    )
    bucket_im = Image.open(io.BytesIO(vanilla_bytes)).convert("RGBA")
    mask_im = Image.open(io.BytesIO(mask_bytes)).convert("RGBA")
    return bucket_im, mask_im


def crop_frame_zero(im: Image.Image) -> Image.Image:
    """Crop the first square frame from an animated vertical strip if height > width."""
    w, h = im.size
    if h > w:
        return im.crop((0, 0, w, w))
    return im


def parse_argb_hex(hex_str: str) -> tuple[int, int, int, int]:
    s = hex_str.strip().lstrip("#")
    if len(s) == 6:
        s = "FF" + s
    a = int(s[0:2], 16)
    r = int(s[2:4], 16)
    g = int(s[4:6], 16)
    b = int(s[6:8], 16)
    return (a, r, g, b)


def apply_tint(im: Image.Image, argb: tuple[int, int, int, int]) -> Image.Image:
    """Multiply RGBA image by an AARRGGBB tint if not white opaque."""
    ta, tr, tg, tb = argb
    if (ta, tr, tg, tb) == (255, 255, 255, 255):
        return im
    out = im.copy()
    px = out.load()
    assert px is not None
    w, h = out.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            px[x, y] = (
                r * tr // 255,
                g * tg // 255,
                b * tb // 255,
                a * ta // 255,
            )
    return out


def interpolate_palette(grey: int, stops: list[tuple[int, tuple[int, int, int, int]]]) -> tuple[int, int, int, int]:
    """Match TConstruct grey_to_color piecewise linear interpolation."""
    if grey <= stops[0][0]:
        return stops[0][1]
    if grey >= stops[-1][0]:
        return stops[-1][1]
    for i in range(len(stops) - 1):
        g0, c0 = stops[i]
        g1, c1 = stops[i + 1]
        if g0 <= grey <= g1:
            if g1 == g0:
                return c1
            t = (grey - g0) / (g1 - g0)
            return (
                round(c0[0] + (c1[0] - c0[0]) * t),
                round(c0[1] + (c1[1] - c0[1]) * t),
                round(c0[2] + (c1[2] - c0[2]) * t),
                round(c0[3] + (c1[3] - c0[3]) * t),
            )
    return stops[-1][1]


def recolor_tool_part(part_path: Path, palette_name: str) -> Image.Image:
    """Apply TConstruct's grey_to_color material palette to a grayscale part texture."""
    stops = TC_PALETTES[palette_name]
    im = Image.open(part_path).convert("RGBA")
    px = im.load()
    assert px is not None
    w, h = im.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            grey = max(r, g, b)
            cr, cg, cb, ca = interpolate_palette(grey, stops)
            px[x, y] = (cr, cg, cb, a * ca // 255)
    return im


def render_item_icon(
    kind: str,
    spec: str,
    bucket_base: Image.Image,
    bucket_mask: Image.Image,
) -> Image.Image:
    """Render a crisp 16x16 or 32x32 base RGBA sprite for an item, bucket, or tool."""
    if kind == "item":
        with Image.open(ASSETS / "textures" / "item" / f"{spec}.png") as raw:
            im = crop_frame_zero(raw.convert("RGBA"))
        return im

    if kind == "bucket":
        still_path = ASSETS / "textures" / "fluid" / spec / "still.png"
        with Image.open(still_path) as raw:
            still = crop_frame_zero(raw.convert("RGBA"))
        tex_cfg_path = ASSETS / "mantle" / "fluid_texture" / f"{spec}.json"
        if tex_cfg_path.exists():
            cfg = json.loads(tex_cfg_path.read_text(encoding="utf-8"))
            tint = parse_argb_hex(cfg.get("color", "FFFFFFFF"))
            still = apply_tint(still, tint)
        if still.size != bucket_base.size:
            still = still.resize(bucket_base.size, Image.Resampling.NEAREST)
        canvas = bucket_base.copy()
        c_px = canvas.load()
        m_px = bucket_mask.load()
        s_px = still.load()
        assert c_px is not None and m_px is not None and s_px is not None
        w, h = canvas.size
        for y in range(h):
            for x in range(w):
                _, _, _, ma = m_px[x, y]
                if ma == 0:
                    continue
                sr, sg, sb, sa = s_px[x, y]
                eff_a = sa * ma // 255
                if eff_a == 0:
                    continue
                br, bg, bb, ba = c_px[x, y]
                out_a = eff_a + ba * (255 - eff_a) // 255
                if out_a == 0:
                    c_px[x, y] = (0, 0, 0, 0)
                else:
                    c_px[x, y] = (
                        (sr * eff_a + br * ba * (255 - eff_a) // 255) // out_a,
                        (sg * eff_a + bg * ba * (255 - eff_a) // 255) // out_a,
                        (sb * eff_a + bb * ba * (255 - eff_a) // 255) // out_a,
                        out_a,
                    )
        return canvas

    if kind == "tool":
        canvas: Image.Image | None = None
        for part_path, pal_name in TOOL_LAYERS[spec]:
            layer = recolor_tool_part(part_path, pal_name)
            canvas = layer if canvas is None else Image.alpha_composite(canvas, layer)
        assert canvas is not None
        return canvas

    raise ValueError(f"未知渲染类型：{kind}")


def render_effect_icon(src_path: Path, size: int) -> Image.Image:
    """Resize a mob_effect PNG cleanly preserving pixel art for small sprites."""
    with Image.open(src_path) as raw:
        im = raw.convert("RGBA")
    w, h = im.size
    if size % w == 0 and size % h == 0:
        method = Image.Resampling.NEAREST
    elif max(w, h) <= 24 and size >= 64:
        method = Image.Resampling.NEAREST
    elif max(w, h) <= 32 and size == 32 and w != h:
        method = Image.Resampling.LANCZOS
    elif max(w, h) <= 32:
        method = Image.Resampling.NEAREST
    else:
        method = Image.Resampling.LANCZOS
    return im if im.size == (size, size) else im.resize((size, size), method)


def encode_png_b64(im: Image.Image, target_size: int | None = None) -> str:
    if target_size is not None and im.size != (target_size, target_size):
        method = (
            Image.Resampling.NEAREST
            if max(im.size) <= 64 and target_size >= max(im.size)
            else Image.Resampling.LANCZOS
        )
        out = im.resize((target_size, target_size), method)
    else:
        out = im
    buf = io.BytesIO()
    out.save(buf, format="PNG", optimize=True)
    return base64.b64encode(buf.getvalue()).decode("ascii")


def build_contact_sheet(
    entries: list[tuple[str, str, Image.Image]], out_path: Path
) -> None:
    """Render a labeled 128x128 icon preview sheet on a checkerboard background."""
    cols = 6
    cell_w, cell_h = 180, 176
    rows = (len(entries) + cols - 1) // cols
    sheet = Image.new("RGBA", (cols * cell_w + 16, rows * cell_h + 16), (32, 34, 40, 255))
    draw = ImageDraw.Draw(sheet)

    for idx, (category, label, icon_128) in enumerate(entries):
        col = idx % cols
        row = idx // cols
        x0 = 8 + col * cell_w
        y0 = 8 + row * cell_h
        ix = x0 + (cell_w - 128) // 2
        iy = y0 + 8
        # Subtle 16px checkerboard behind each 128x128 icon
        for cy in range(8):
            for cx in range(8):
                tone = (58, 62, 72, 255) if (cx + cy) % 2 == 0 else (46, 50, 58, 255)
                draw.rectangle(
                    [ix + cx * 16, iy + cy * 16, ix + (cx + 1) * 16 - 1, iy + (cy + 1) * 16 - 1],
                    fill=tone,
                )
        sheet.alpha_composite(icon_128, (ix, iy))
        border_col = (95, 175, 255, 255) if category == "Item" else (240, 140, 95, 255)
        draw.rectangle([ix - 1, iy - 1, ix + 128, iy + 128], outline=border_col, width=1)
        short = label if len(label) <= 22 else label[:19] + "..."
        draw.text((x0 + 8, iy + 134), short, fill=(235, 240, 248, 255))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path, format="PNG")


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="离线生成符合 MC百科 1.20.1 Forge 格式的批量导入 JSON 提交包。"
    )
    parser.add_argument(
        "--out",
        default=str(SCRIPT_DIR / "mcmod_json_package"),
        help="输出目录（默认：docs/mcmod/mcmod_json_package）",
    )
    parser.add_argument("--mod-version", default="1.0.4.6", help="模组版本号")
    parser.add_argument("--mc-version", default="1.20.1 Forge", help="游戏与加载器版本")
    parser.add_argument(
        "--preview",
        default="",
        help="可选：将全量图标拼合预览图保存到指定路径（建议放在仓库外部临时目录）",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    out_dir = Path(args.out).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    zh = load_lang("zh_cn")
    en = load_lang("en_us")
    tags_by_item = collect_item_tags()
    bucket_base, bucket_mask = load_bucket_assets()

    preview_entries: list[tuple[str, str, Image.Image]] = []
    item_records: list[dict[str, Any]] = []

    for reg_id, stack_size, kind, spec in REGULAR_ITEMS:
        short_id = reg_id.split(":", 1)[1]
        lang_key = f"item.tprt.{short_id}"
        zh_name = strip_fmt(zh[lang_key]).strip()
        en_name = strip_fmt(en[lang_key]).strip()
        tab_name = "挚爱|工具" if kind == "tool" else "挚爱|常规"
        oredict = "[" + ", ".join(tags_by_item.get(reg_id, [])) + "]"

        base_im = render_item_icon(kind, spec, bucket_base, bucket_mask)
        small_im = base_im.resize((32, 32), Image.Resampling.NEAREST)
        large_im = base_im.resize((128, 128), Image.Resampling.NEAREST)
        preview_entries.append(("Item", short_id, large_im))

        item_records.append(
            {
                "name": zh_name,
                "englishName": en_name,
                "registerName": reg_id,
                "CreativeTabName": tab_name,
                "type": "Item",
                "OredictList": oredict,
                "maxStacksSize": stack_size,
                "maxDurability": 0,
                "smallIcon": encode_png_b64(small_im),
                "largeIcon": encode_png_b64(large_im),
            }
        )

    effect_records: list[dict[str, Any]] = []
    for reg_id, tex_stem in EFFECT_SPECS:
        short_id = reg_id.split(":", 1)[1]
        lang_key = f"effect.tprt.{short_id}"
        zh_name = strip_fmt(zh[lang_key]).strip()
        en_name = strip_fmt(en[lang_key]).strip()
        tex_path = ASSETS / "textures" / "mob_effect" / f"{tex_stem}.png"

        small_im = render_effect_icon(tex_path, 32)
        large_im = render_effect_icon(tex_path, 128)
        preview_entries.append(("Effect", short_id, large_im))

        effect_records.append(
            {
                "registerName": reg_id,
                "name": zh_name,
                "englishname": en_name,
                "smallIcon": encode_png_b64(small_im),
                "largeIcon": encode_png_b64(large_im),
            }
        )

    items_path = out_dir / "tprt.json"
    effects_path = out_dir / "tprt_effect.json"
    zip_path = out_dir / f"tprt-{args.mod_version}-mcmod-json.zip"
    post_path = out_dir / "投稿模板-批量添加资料JSON收纳帖.txt"

    items_path.write_text(
        "\n".join(json.dumps(r, ensure_ascii=False) for r in item_records) + "\n",
        encoding="utf-8",
    )
    effects_path.write_text(
        json.dumps(effect_records, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )

    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(items_path, arcname="tprt.json")
        zf.write(effects_path, arcname="tprt_effect.json")

    post_text = "\n".join(
        [
            "模组名称：[tprt]挚爱 — 魂樱工匠补充",
            "站内链接：https://www.mcmod.cn/class/21729.html",
            f"模组版本：{args.mod_version}",
            f"游戏版本：{args.mc_version}",
            "导出工具：IconRenderer / Effect Export 兼容格式（由模组源码资源与贴图按官方 1.20.1 格式打包生成）",
            "",
            "附件清单：tprt.json、tprt_effect.json（打包版：tprt-" + args.mod_version + "-mcmod-json.zip）",
            "",
            "PS：",
            f"1. 物品文件 tprt.json 共 {len(item_records)} 项，包含全部常规工具/材料/熔融桶，已过滤隐藏彩蛋与未启用物品方块，并清除了龙神钢锭显示名中的 §6 格式化色码。",
            f"2. 状态效果文件 tprt_effect.json 共 {len(effect_records)} 项（对应模组内 9 个带贴图效果；另 1 个 tprt:attack_shield 次数盾为隐身标记效果，无独立贴图未放入）。",
            "3. 本模组无生物实体，仅含 2 个非活体弹射物实体（幽灵之箭 tprt:phantom_arrow、诅咒沙尘暴 tprt:cursed_sandstorm），本次未附带实体文件。",
            "",
        ]
    )
    post_path.write_text(post_text, encoding="utf-8")

    if args.preview:
        build_contact_sheet(preview_entries, Path(args.preview).resolve())

    print("=== 离线 MC百科 JSON 提交包生成完成 ===")
    print(f"输出目录：{out_dir}")
    print(f" - {items_path.name}: {len(item_records)} 项物品/工具/熔融桶 ({items_path.stat().st_size} bytes)")
    print(f" - {effects_path.name}: {len(effect_records)} 项状态效果 ({effects_path.stat().st_size} bytes)")
    print(f" - {zip_path.name}: {zip_path.stat().st_size} bytes")
    print(f" - {post_path.name}: 已生成")
    if args.preview:
        print(f" - 图标预览：{Path(args.preview).resolve()}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
