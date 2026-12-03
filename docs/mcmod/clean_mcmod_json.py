#!/usr/bin/env python3
"""MC百科（mcmod.cn）批量导入 JSON 清洗、去重、校验与打包脚本。

适用于《[tprt]挚爱 — 魂樱工匠补充》（v1.0.4.6 / Minecraft 1.20.1 Forge），
处理来自游戏内 IconRenderer（物品/实体）、EffectExport（状态效果）及可选 RecipeDumper 的导出结果：
1. 自动过滤隐藏/彩蛋、贡献者特供、未启用测试物品/方块与纯技术粒子/未命名实体。
2. 清理龙神钢锭等条目中残留的 Minecraft 格式化色码（如 §6、§r），不改动注册名与 Base64 图标。
3. 合并/去重匠魂可定制工具（锚剑、骑枪、注法者）因多材质组合产生的一堆重复变体行。
4. 按前置联动模组核对常规 27 项物品、2 项已命名实体与 10 项 BUFF/DEBUFF 是否齐备。
5. 输出标准命名 JSON 与《批量添加资料JSON收纳帖》发帖模板，可选直接打包 .zip。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import zipfile
from collections import OrderedDict
from pathlib import Path
from typing import Any

# 按所属前置模块分组的常规可游玩注册表基准（核对自 Java 注册类与 zh_cn.json）
EXPECTED_ITEMS: OrderedDict[str, list[str]] = OrderedDict(
    [
        (
            "核心 (始终加载)",
            [
                "tprt:anchor_sword",
                "tprt:lance",
                "tprt:forged_steel",
                "tprt:blazeforged_steel",
                "tprt:advanced_manyullyn",
                "tprt:radiant_knightmetal_ingot",
                "tprt:forged_steel_fluid_bucket",
                "tprt:blazeforged_steel_fluid_bucket",
                "tprt:molten_advanced_manyullyn_bucket",
                "tprt:molten_radiant_knightmetal_bucket",
            ],
        ),
        (
            "灾变 (cataclysm)",
            [
                "tprt:tears_of_the_storm",
                "tprt:abyss_fragment",
                "tprt:void_power_alloy",
                "tprt:sandstorm_skeleton",
                "tprt:evil_beast_alloy_ingot",
                "tprt:molten_black_steel_bucket",
                "tprt:molten_ancient_metal_bucket",
            ],
        ),
        (
            "Iron的法术与魔法书 (irons_spellbooks)",
            [
                "tprt:magic_blade",
                "tprt:source_alloy",
                "tprt:molten_pyrium_bucket",
                "tprt:molten_arcane_metal_bucket",
                "tprt:source_alloy_fluid_bucket",
            ],
        ),
        (
            "冰火传说 (iceandfire)",
            [
                "tprt:composite_dragon_scales",
                "tprt:mixeddragon",
                "tprt:mixeddragon_fluid_bucket",
            ],
        ),
        (
            "千古乐事 (immortalers_delight)",
            [
                "tprt:kwat_wheat_grain_ingot",
                "tprt:leisamboo_board",
            ],
        ),
    ]
)

# 已排除的隐藏 / 彩蛋 / 贡献者 / 未启用物品、方块与流体方块别名
EXCLUDED_ITEM_IDS: set[str] = {
    "tprt:chtholly",
    "tprt:molten_chtholly_bucket",
    "tprt:molten_chtholly",
    "tprt:molten_chtholly_fluid",
    "tprt:dark_knight_ingot",
    "tprt:molten_dark_knight_bucket",
    "tprt:molten_dark_knight",
    "tprt:lriron",
    "tprt:raw_lriron",
    "tprt:awairon",
    "tprt:raw_awairon",
    "tprt:lr_apple",
    "tprt:lr_block",
    "tprt:raw_lr_block",
    "tprt:precision_alloy",
    "tprt:stainless_steel",
    "tprt:golden_fox_mask",
    "tprt:pig_bun",
    "tprt:red_turtle",
}

EXPECTED_EFFECTS: OrderedDict[str, list[str]] = OrderedDict(
    [
        (
            "核心 (始终加载)",
            [
                "tprt:moredamage",
                "tprt:myl_girig_pro",
                "tprt:ranged_greed",
                "tprt:spell_greed",
                "tprt:overlimit_progress",
                "tprt:overlimit_empowered",
                "tprt:attack_shield",
            ],
        ),
        (
            "灾变 (cataclysm)",
            [
                "tprt:soul_casting_blade",
            ],
        ),
        (
            "Iron的法术与魔法书 (irons_spellbooks)",
            [
                "tprt:source_charge",
                "tprt:source_echo",
            ],
        ),
    ]
)

EXPECTED_NAMED_ENTITIES: set[str] = {
    "tprt:phantom_arrow",
    "tprt:cursed_sandstorm",
}

ALWAYS_EXCLUDED_ENTITIES: set[str] = {
    "tprt:particle_provider_cinder_slash",
}

UNNAMED_TECHNICAL_ENTITIES: set[str] = {
    "tprt:tprt_death_laser",
    "tprt:echo_caster",
}

ALL_EXPECTED_ITEMS: set[str] = {
    item_id for group in EXPECTED_ITEMS.values() for item_id in group
}
ALL_EXPECTED_EFFECTS: set[str] = {
    effect_id for group in EXPECTED_EFFECTS.values() for effect_id in group
}
ALL_KNOWN_ENTITIES: set[str] = (
    EXPECTED_NAMED_ENTITIES | ALWAYS_EXCLUDED_ENTITIES | UNNAMED_TECHNICAL_ENTITIES
)

FORMAT_CODE_RE = re.compile(r"§[0-9a-fk-orA-FK-OR]")
TEXT_FIELDS: tuple[str, ...] = (
    "name",
    "englishName",
    "englishname",
    "displayName",
    "localizedName",
    "CreativeTabName",
    "cnName",
    "enName",
)
RAW_KEY_PREFIXES: tuple[str, ...] = (
    "item.tprt.",
    "block.tprt.",
    "entity.tprt.",
    "effect.tprt.",
)


def strip_formatting_codes(text: str) -> tuple[str, int]:
    """Strip Minecraft section formatting codes (§x) from text."""
    cleaned, count = FORMAT_CODE_RE.subn("", text)
    return cleaned, count


def clean_record_text_fields(rec: dict[str, Any]) -> tuple[dict[str, Any], int]:
    """Return a shallow-copied record with formatting codes stripped from text fields."""
    copied = dict(rec)
    stripped_count = 0
    for field in TEXT_FIELDS:
        val = copied.get(field)
        if isinstance(val, str):
            cleaned, count = strip_formatting_codes(val)
            if count > 0:
                copied[field] = cleaned
                stripped_count += count
    return copied, stripped_count


def normalize_entity_id(reg_id: str) -> str:
    """Normalize IconRenderer entity IDs ('ns:entities/foo' -> 'ns:foo') for matching."""
    if ":" in reg_id:
        ns, path = reg_id.split(":", 1)
        if path.startswith("entities/"):
            return f"{ns}:{path[len('entities/'):]}"
    return reg_id


def get_register_name(rec: dict[str, Any]) -> str:
    """Extract registry ID from common MC百科 exporter schemas."""
    for key in ("registerName", "registryName", "id"):
        val = rec.get(key)
        if isinstance(val, str) and val.strip():
            return val.strip()
    return ""


def get_display_name(rec: dict[str, Any]) -> str:
    """Extract display name from common exporter fields."""
    for key in ("name", "displayName", "localizedName", "cnName"):
        val = rec.get(key)
        if isinstance(val, str):
            return val.strip()
    return ""


def is_empty_or_raw_name(rec: dict[str, Any]) -> bool:
    """Check whether display name is blank or an untranslated lang key."""
    name = get_display_name(rec)
    if not name:
        return True
    return name.startswith(RAW_KEY_PREFIXES)


def has_valid_icon(rec: dict[str, Any]) -> bool:
    """Check whether any icon field contains non-placeholder image data."""
    candidates: list[Any] = [
        rec.get("smallIcon"),
        rec.get("largeIcon"),
        rec.get("icon"),
        rec.get("Icon"),
    ]
    type_block = rec.get("type")
    if isinstance(type_block, dict):
        icon_block = type_block.get("icon")
        if isinstance(icon_block, dict):
            candidates.extend([icon_block.get("smallIcon"), icon_block.get("largeIcon")])
    for val in candidates:
        if isinstance(val, str):
            norm = val.strip().lower()
            if norm and norm not in {"missing base64", "null", "none"}:
                return True
    return False


def is_within_dir(path: Path, parent: Path) -> bool:
    """Return True if path resolves inside parent (inclusive)."""
    try:
        path.resolve().relative_to(parent.resolve())
        return True
    except ValueError:
        return False


def discover_input_files(raw_inputs: list[str], out_dir: Path) -> list[Path]:
    """Collect input .json files recursively while skipping the output directory."""
    files: list[Path] = []
    seen: set[Path] = set()
    for raw in raw_inputs:
        p = Path(raw)
        if not p.exists():
            raise FileNotFoundError(f"输入路径不存在：{p}")
        if p.is_file():
            resolved = p.resolve()
            if resolved not in seen and not is_within_dir(resolved, out_dir):
                seen.add(resolved)
                files.append(resolved)
        elif p.is_dir():
            for child in sorted(p.rglob("*.json")):
                resolved = child.resolve()
                if is_within_dir(resolved, out_dir):
                    continue
                if resolved not in seen:
                    seen.add(resolved)
                    files.append(resolved)
        else:
            raise ValueError(f"不支持的输入路径类型：{p}")
    return files


def load_records(path: Path) -> tuple[list[dict[str, Any]], str, dict[str, Any] | None]:
    """Load JSON records and detect wire format (ndjson / array / wrapper:* / single_object)."""
    raw_text = path.read_text(encoding="utf-8-sig").strip()
    if not raw_text:
        return [], "ndjson", None

    try:
        parsed = json.loads(raw_text)
    except json.JSONDecodeError:
        records: list[dict[str, Any]] = []
        for idx, line in enumerate(raw_text.splitlines(), start=1):
            stripped = line.strip()
            if not stripped:
                continue
            try:
                obj = json.loads(stripped)
            except json.JSONDecodeError as exc:
                raise ValueError(f"{path}:{idx}: JSON 行解析失败：{exc}") from exc
            if not isinstance(obj, dict):
                raise ValueError(f"{path}:{idx}: NDJSON 行必须是 JSON 对象")
            records.append(obj)
        return records, "ndjson", None

    if isinstance(parsed, list):
        for idx, item in enumerate(parsed):
            if not isinstance(item, dict):
                raise ValueError(f"{path}[{idx}]: 数组元素必须是 JSON 对象")
        return parsed, "array", None

    if isinstance(parsed, dict):
        for wrapper_key in ("items", "effects", "entities", "recipes"):
            inner = parsed.get(wrapper_key)
            if isinstance(inner, list):
                for idx, item in enumerate(inner):
                    if not isinstance(item, dict):
                        raise ValueError(f"{path}.{wrapper_key}[{idx}]: 元素必须是 JSON 对象")
                return inner, f"wrapper:{wrapper_key}", parsed
        return [parsed], "single_object", None

    raise ValueError(f"{path}: 不支持的 JSON 顶层类型 {type(parsed).__name__}")


def classify_file(
    path: Path, records: list[dict[str, Any]], wire_fmt: str
) -> str:
    """Classify an input JSON file into items / entities / effects / recipes."""
    if wire_fmt.startswith("wrapper:"):
        key = wire_fmt.split(":", 1)[1]
        if key in {"items", "entities", "effects", "recipes"}:
            return key

    path_hint = f"{path.parent.name}/{path.name}".lower()
    if "recipe" in path_hint:
        return "recipes"

    if records:
        reg_ids = {get_register_name(r) for r in records}
        reg_ids.discard("")
        if reg_ids & ALL_EXPECTED_EFFECTS:
            return "effects"
        if {normalize_entity_id(r) for r in reg_ids} & ALL_KNOWN_ENTITIES:
            return "entities"
        if reg_ids & (ALL_EXPECTED_ITEMS | EXCLUDED_ITEM_IDS):
            return "items"

        # Heuristic fallback when custom IDs are passed
        sample = records[0]
        if any(
            k in sample for k in ("type", "result", "ingredients", "pattern", "output")
        ) and not get_register_name(sample):
            return "recipes"

    if "effect" in path_hint:
        return "effects"
    if "entity" in path_hint or "entities" in path_hint:
        return "entities"
    return "items"


def merge_wire_format(formats: list[str]) -> tuple[str, dict[str, Any] | None]:
    """Choose the clean output wire format preserving NDJSON/array/wrapper semantics."""
    if not formats:
        return "ndjson", None
    if len(formats) == 1 and formats[0] == "array":
        return "array", None
    if all(fmt == "array" for fmt in formats):
        return "array", None
    if len(formats) == 1 and formats[0].startswith("wrapper:"):
        return formats[0], None
    return "ndjson", None


def write_records(
    out_path: Path,
    records: list[dict[str, Any]],
    wire_fmt: str,
    wrapper_template: dict[str, Any] | None = None,
) -> None:
    """Write cleaned records back in UTF-8 without escaping Chinese characters."""
    if wire_fmt == "array":
        text = json.dumps(records, ensure_ascii=False, indent=2) + "\n"
    elif wire_fmt.startswith("wrapper:") and wrapper_template is not None:
        wrapper_key = wire_fmt.split(":", 1)[1]
        payload = dict(wrapper_template)
        payload[wrapper_key] = records
        text = json.dumps(payload, ensure_ascii=False, indent=2) + "\n"
    else:
        lines = [json.dumps(r, ensure_ascii=False) for r in records]
        text = ("\n".join(lines) + "\n") if lines else ""
    out_path.write_text(text, encoding="utf-8")


def deduplicate_items(
    records: list[dict[str, Any]],
) -> tuple[list[dict[str, Any]], int]:
    """Deduplicate repeated Tinkers tool material variants by (registerName, metadata)."""
    chosen_index_by_key: dict[tuple[str, Any], int] = {}
    chosen_score_by_key: dict[tuple[str, Any], tuple[bool, bool]] = {}
    ordered_keys: list[tuple[str, Any]] = []
    records_by_key: dict[tuple[str, Any], list[dict[str, Any]]] = {}

    for rec in records:
        reg_id = get_register_name(rec)
        if not reg_id:
            key: tuple[str, Any] = ("__anon__", id(rec))
        else:
            key = (reg_id, rec.get("metadata"))
        if key not in records_by_key:
            ordered_keys.append(key)
            records_by_key[key] = []
        records_by_key[key].append(rec)

    deduped: list[dict[str, Any]] = []
    removed = 0
    for key in ordered_keys:
        group = records_by_key[key]
        best = group[0]
        best_score = (has_valid_icon(best), not is_empty_or_raw_name(best))
        for candidate in group[1:]:
            score = (has_valid_icon(candidate), not is_empty_or_raw_name(candidate))
            if score > best_score:
                best = candidate
                best_score = score
        deduped.append(best)
        removed += len(group) - 1
    return deduped, removed


def check_expected_groups(
    present_ids: set[str], expected_groups: OrderedDict[str, list[str]]
) -> list[tuple[str, list[str]]]:
    """Return missing expected IDs grouped by their required mod."""
    missing: list[tuple[str, list[str]]] = []
    for mod_label, ids in expected_groups.items():
        absent = [x for x in ids if x not in present_ids]
        if absent:
            missing.append((mod_label, absent))
    return missing


def build_submission_template(
    mod_version: str,
    mc_version: str,
    written_files: list[str],
    stats: dict[str, dict[str, Any]],
) -> str:
    """Generate a ready-to-copy reply for mcmod.cn thread-1281-1-1.html."""
    tools: list[str] = []
    if "tprt.json" in written_files or "tprt_entity.json" in written_files:
        tools.append("IconRenderer")
    if "tprt_effect.json" in written_files:
        tools.append("Effect Export")
    if "dump_recipes_tprt.json" in written_files:
        tools.append("RecipeDumper")
    tool_str = "、".join(tools) if tools else "IconRenderer"

    ps_notes: list[str] = []
    if "items" in stats:
        st = stats["items"]
        ps_notes.append(
            f"1. 物品文件 `{st['out_name']}` 共 {st['kept']} 项，已过滤隐藏/彩蛋/未启用测试物品与方块并移除 `§6` 等格式化色码。"
        )
    if "entities" in stats:
        st = stats["entities"]
        ps_notes.append(
            f"2. 实体文件 `{st['out_name']}` 共 {st['kept']} 项（`tprt:phantom_arrow` 幽灵之箭、`tprt:cursed_sandstorm` 诅咒沙尘暴）；二者均为非活体弹射物实体，已移除粒子与未命名技术实体。"
        )
    if "effects" in stats:
        st = stats["effects"]
        if "tprt:attack_shield" in st.get("iconless_ids", []):
            ps_notes.append(
                f"3. 状态效果文件 `{st['out_name']}` 共 {st['kept']} 项，其中 `tprt:attack_shield`（次数盾）在模组内为隐身标记效果，原本无独立图标。"
            )
        else:
            ps_notes.append(
                f"3. 状态效果文件 `{st['out_name']}` 共 {st['kept']} 项。"
            )
    if "recipes" in stats:
        st = stats["recipes"]
        ps_notes.append(
            f"4. 合成表文件 `{st['out_name']}` 共 {st['kept']} 项，已剔除涉及隐藏/未启用物品的配方。"
        )

    lines = [
        "模组名称：[tprt]挚爱 — 魂樱工匠补充",
        "站内链接：https://www.mcmod.cn/class/21729.html",
        f"模组版本：{mod_version}",
        f"游戏版本：{mc_version}",
        f"导出工具：{tool_str}",
        "",
        "附件清单：" + ("、".join(written_files) if written_files else "（无）"),
        "",
        "PS：",
        *ps_notes,
        "",
    ]
    return "\n".join(lines)


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="清洗、去重、校验并打包 MC百科（mcmod.cn）批量导入 JSON。"
    )
    parser.add_argument(
        "inputs",
        nargs="+",
        help="导出的 .json 文件或目录（如 <gameDir>/IconRendererOutput、<gameDir>/export）",
    )
    parser.add_argument(
        "--out",
        default=str(Path(__file__).resolve().parent / "mcmod_json_package"),
        help="清洗后 JSON 与发帖模板输出目录（默认：docs/mcmod/mcmod_json_package）",
    )
    parser.add_argument("--mod-version", default="1.0.4.6", help="模组版本号")
    parser.add_argument("--mc-version", default="1.20.1 Forge", help="MC 与加载器版本")
    parser.add_argument(
        "--keep-id",
        action="append",
        default=[],
        help="额外保留本该排除的注册名（可重复传入）",
    )
    parser.add_argument(
        "--exclude-id",
        action="append",
        default=[],
        help="额外排除指定注册名（可重复传入）",
    )
    parser.add_argument(
        "--no-dedup",
        action="store_true",
        help="关闭物品按 registerName + metadata 去重",
    )
    parser.add_argument(
        "--include-unnamed-entities",
        action="store_true",
        help="保留未命名或仅含翻译键的技术实体（tprt_death_laser / echo_caster）",
    )
    parser.add_argument(
        "--drop-iconless-effects",
        action="store_true",
        help="过滤缺少图标的状态效果（如隐身标记效果 attack_shield）",
    )
    parser.add_argument(
        "--zip",
        action="store_true",
        help="将清洗后的 .json 文件一并打包为 .zip 压缩包",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="严格校验：若常规预期条目缺失或存在空名/未翻译键则返回非零退出码",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    out_dir = Path(args.out).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    keep_ids = {x.strip() for x in args.keep_id if x.strip()}
    extra_excludes = {x.strip() for x in args.exclude_id if x.strip()}
    effective_excluded_items = (EXCLUDED_ITEM_IDS | extra_excludes) - keep_ids
    effective_excluded_entities = (ALWAYS_EXCLUDED_ENTITIES | extra_excludes) - keep_ids
    effective_excluded_effects = extra_excludes - keep_ids

    files = discover_input_files(args.inputs, out_dir)
    if not files:
        print("错误：未在输入路径中找到任何 .json 文件。", file=sys.stderr)
        return 1

    grouped_records: dict[str, list[dict[str, Any]]] = {
        "items": [],
        "entities": [],
        "effects": [],
        "recipes": [],
    }
    grouped_formats: dict[str, list[str]] = {k: [] for k in grouped_records}
    grouped_wrappers: dict[str, dict[str, Any] | None] = {
        k: None for k in grouped_records
    }

    for fpath in files:
        records, wire_fmt, wrapper = load_records(fpath)
        cat = classify_file(fpath, records, wire_fmt)
        grouped_records[cat].extend(records)
        grouped_formats[cat].append(wire_fmt)
        if wrapper is not None and grouped_wrappers[cat] is None:
            grouped_wrappers[cat] = wrapper

    stats: dict[str, dict[str, Any]] = {}
    written_files: list[str] = []
    strict_failures: list[str] = []
    warnings: list[str] = []

    # 1. Items
    if grouped_records["items"] or grouped_formats["items"]:
        raw_items = grouped_records["items"]
        kept_items: list[dict[str, Any]] = []
        excluded_count = 0
        color_stripped = 0
        for rec in raw_items:
            reg_id = get_register_name(rec)
            if reg_id in effective_excluded_items:
                excluded_count += 1
                continue
            cleaned, stripped = clean_record_text_fields(rec)
            color_stripped += stripped
            kept_items.append(cleaned)

        dedup_removed = 0
        if not args.no_dedup:
            kept_items, dedup_removed = deduplicate_items(kept_items)

        out_fmt, _ = merge_wire_format(grouped_formats["items"])
        write_records(
            out_dir / "tprt.json",
            kept_items,
            out_fmt,
            grouped_wrappers["items"],
        )
        written_files.append("tprt.json")

        present_item_ids = {get_register_name(r) for r in kept_items}
        missing_groups = check_expected_groups(present_item_ids, EXPECTED_ITEMS)
        bad_names = [
            get_register_name(r) or "<unnamed>"
            for r in kept_items
            if is_empty_or_raw_name(r)
        ]
        no_icon = [
            get_register_name(r) for r in kept_items if not has_valid_icon(r)
        ]

        if missing_groups:
            detail = "；".join(
                f"{grp}: {', '.join(ids)}" for grp, ids in missing_groups
            )
            msg = f"物品缺失预期常规条目（请确认对应联动模组已全部装载）：{detail}"
            warnings.append(msg)
            if args.strict:
                strict_failures.append(msg)
        if bad_names:
            msg = f"物品存在空名或未本地化翻译键：{', '.join(bad_names)}"
            warnings.append(msg)
            if args.strict:
                strict_failures.append(msg)
        if no_icon:
            warnings.append(f"以下物品缺少有效图标字段：{', '.join(no_icon)}")

        stats["items"] = {
            "out_name": "tprt.json",
            "input": len(raw_items),
            "kept": len(kept_items),
            "excluded": excluded_count,
            "deduped": dedup_removed,
            "color_stripped": color_stripped,
        }

    # 2. Entities
    if grouped_records["entities"] or grouped_formats["entities"]:
        raw_entities = grouped_records["entities"]
        kept_entities: list[dict[str, Any]] = []
        excluded_count = 0
        color_stripped = 0
        seen_entity_ids: set[str] = set()
        dedup_removed = 0

        for rec in raw_entities:
            reg_id = get_register_name(rec)
            norm_id = normalize_entity_id(reg_id)
            if reg_id in effective_excluded_entities or norm_id in effective_excluded_entities:
                excluded_count += 1
                continue
            cleaned, stripped = clean_record_text_fields(rec)
            color_stripped += stripped
            is_unnamed = (
                norm_id in UNNAMED_TECHNICAL_ENTITIES or is_empty_or_raw_name(cleaned)
            )
            keep_match = reg_id in keep_ids or norm_id in keep_ids
            if (
                not args.include_unnamed_entities
                and is_unnamed
                and not keep_match
            ):
                excluded_count += 1
                continue
            dedup_key = norm_id or reg_id
            if dedup_key and dedup_key in seen_entity_ids:
                dedup_removed += 1
                continue
            if dedup_key:
                seen_entity_ids.add(dedup_key)
            kept_entities.append(cleaned)

        out_fmt, _ = merge_wire_format(grouped_formats["entities"])
        write_records(
            out_dir / "tprt_entity.json",
            kept_entities,
            out_fmt,
            grouped_wrappers["entities"],
        )
        written_files.append("tprt_entity.json")

        present_entities = {normalize_entity_id(get_register_name(r)) for r in kept_entities}
        missing_entities = sorted(EXPECTED_NAMED_ENTITIES - present_entities)
        if missing_entities:
            warnings.append(
                f"实体缺失已命名常规条目：{', '.join(missing_entities)}"
            )
        bad_names = [
            get_register_name(r) or "<unnamed>"
            for r in kept_entities
            if is_empty_or_raw_name(r)
        ]
        if bad_names:
            msg = f"实体存在空名或未本地化翻译键：{', '.join(bad_names)}"
            warnings.append(msg)
            if args.strict:
                strict_failures.append(msg)

        stats["entities"] = {
            "out_name": "tprt_entity.json",
            "input": len(raw_entities),
            "kept": len(kept_entities),
            "excluded": excluded_count,
            "deduped": dedup_removed,
            "color_stripped": color_stripped,
        }

    # 3. Effects
    if grouped_records["effects"] or grouped_formats["effects"]:
        raw_effects = grouped_records["effects"]
        kept_effects: list[dict[str, Any]] = []
        excluded_count = 0
        color_stripped = 0
        seen_effect_ids: set[str] = set()
        dedup_removed = 0
        iconless_ids: list[str] = []

        for rec in raw_effects:
            reg_id = get_register_name(rec)
            if reg_id in effective_excluded_effects:
                excluded_count += 1
                continue
            cleaned, stripped = clean_record_text_fields(rec)
            color_stripped += stripped
            if not has_valid_icon(cleaned):
                if args.drop_iconless_effects:
                    excluded_count += 1
                    continue
                if reg_id:
                    iconless_ids.append(reg_id)
            if reg_id and reg_id in seen_effect_ids:
                dedup_removed += 1
                continue
            if reg_id:
                seen_effect_ids.add(reg_id)
            kept_effects.append(cleaned)

        out_fmt, _ = merge_wire_format(grouped_formats["effects"])
        write_records(
            out_dir / "tprt_effect.json",
            kept_effects,
            out_fmt,
            grouped_wrappers["effects"],
        )
        written_files.append("tprt_effect.json")

        present_effect_ids = {get_register_name(r) for r in kept_effects}
        missing_groups = check_expected_groups(present_effect_ids, EXPECTED_EFFECTS)
        # Allow attack_shield to be absent when --drop-iconless-effects was requested
        if args.drop_iconless_effects:
            missing_groups = [
                (grp, [x for x in ids if x != "tprt:attack_shield"])
                for grp, ids in missing_groups
            ]
            missing_groups = [(grp, ids) for grp, ids in missing_groups if ids]
        if missing_groups:
            detail = "；".join(
                f"{grp}: {', '.join(ids)}" for grp, ids in missing_groups
            )
            msg = f"状态效果缺失预期条目：{detail}"
            warnings.append(msg)
            if args.strict:
                strict_failures.append(msg)
        if iconless_ids:
            warnings.append(
                f"以下状态效果无独立图标（隐身标记可配合 PS 说明或加 --drop-iconless-effects 剔除）：{', '.join(iconless_ids)}"
            )
        bad_names = [
            get_register_name(r) or "<unnamed>"
            for r in kept_effects
            if is_empty_or_raw_name(r)
        ]
        if bad_names:
            msg = f"状态效果存在空名或未本地化翻译键：{', '.join(bad_names)}"
            warnings.append(msg)
            if args.strict:
                strict_failures.append(msg)

        stats["effects"] = {
            "out_name": "tprt_effect.json",
            "input": len(raw_effects),
            "kept": len(kept_effects),
            "excluded": excluded_count,
            "deduped": dedup_removed,
            "color_stripped": color_stripped,
            "iconless_ids": iconless_ids,
        }

    # 4. Recipes (optional RecipeDumper cleanup)
    if grouped_records["recipes"] or grouped_formats["recipes"]:
        raw_recipes = grouped_records["recipes"]
        all_excluded_for_recipes = (
            effective_excluded_items
            | effective_excluded_entities
            | effective_excluded_effects
        )
        if all_excluded_for_recipes:
            id_alt = "|".join(re.escape(x) for x in sorted(all_excluded_for_recipes))
            recipe_excl_re = re.compile(rf"(?<![a-z0-9_:])(?:{id_alt})(?![a-z0-9_])")
        else:
            recipe_excl_re = None

        kept_recipes: list[dict[str, Any]] = []
        excluded_count = 0
        for rec in raw_recipes:
            serialized = json.dumps(rec, ensure_ascii=False)
            if recipe_excl_re and recipe_excl_re.search(serialized):
                excluded_count += 1
                continue
            cleaned, _ = clean_record_text_fields(rec)
            kept_recipes.append(cleaned)

        out_fmt, _ = merge_wire_format(grouped_formats["recipes"])
        write_records(
            out_dir / "dump_recipes_tprt.json",
            kept_recipes,
            out_fmt,
            grouped_wrappers["recipes"],
        )
        written_files.append("dump_recipes_tprt.json")
        stats["recipes"] = {
            "out_name": "dump_recipes_tprt.json",
            "input": len(raw_recipes),
            "kept": len(kept_recipes),
            "excluded": excluded_count,
            "deduped": 0,
            "color_stripped": 0,
        }

    # Submission post template
    template_path = out_dir / "投稿模板-批量添加资料JSON收纳帖.txt"
    template_path.write_text(
        build_submission_template(
            args.mod_version, args.mc_version, written_files, stats
        ),
        encoding="utf-8",
    )

    zip_path: Path | None = None
    if args.zip and written_files:
        zip_path = out_dir / f"tprt-{args.mod_version}-mcmod-json.zip"
        with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            for fname in written_files:
                zf.write(out_dir / fname, arcname=fname)

    # Console summary
    print("=== MC百科 JSON 清洗完成 ===")
    print(f"扫描输入文件：{len(files)} 个")
    print(f"输出目录：{out_dir}")
    for cat in ("items", "entities", "effects", "recipes"):
        if cat not in stats:
            continue
        st = stats[cat]
        print(
            f" - {st['out_name']}: 输入 {st['input']} | 保留 {st['kept']} | "
            f"过滤 {st['excluded']} | 去重 {st['deduped']} | 去色码 {st['color_stripped']}"
        )
    print(f" - 投稿模板：{template_path.name}")
    if zip_path is not None:
        print(f" - 压缩包：{zip_path.name}")

    if args.strict and "items" not in stats and "effects" not in stats:
        strict_failures.append("未检测到物品或状态效果 JSON，无法完成严格完备性校验。")

    if warnings:
        print("\n提示与注意事项：")
        for w in warnings:
            print(f" ! {w}")

    if strict_failures:
        print("\n[STRICT 校验失败]：", file=sys.stderr)
        for err in strict_failures:
            print(f" x {err}", file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    sys.exit(main())
