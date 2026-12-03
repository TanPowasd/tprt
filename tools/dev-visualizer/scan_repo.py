#!/usr/bin/env python3
"""Multi-source repository & modpack scanner for TPRT Developer Atlas.

Supports:
1) Local multi-language workspace scanning (Java, Rust, C/C++, Zig, Go, Python, Kotlin, etc.)
2) Additional sibling/addon source repositories (`--extra-repo` or `modules.meta.json`)
3) Full modpack scanning (`--modpack <dir>`): `mods/*.jar`, `kubejs/`, `config/`, `datapacks/`
4) Automatic inclusion of workspace `libs/*.jar` and Gradle-cached Tinkers/Addon JARs
5) Unified cross-mod Materials & Modifiers index, bidirectional lookup, Mixin overlap detection,
   Java<->Rust JNI parity check, and developer diagnostics.
"""

from __future__ import annotations

import argparse
import datetime as dt
import glob
import json
import os
import re
import tomllib
import zipfile
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any

TOOL_DIR = Path(__file__).resolve().parent
REPO_ROOT = TOOL_DIR.parent.parent
META_PATH = TOOL_DIR / "modules.meta.json"
OUT_JS_PATH = TOOL_DIR / "data.js"

RESOURCES = REPO_ROOT / "src" / "main" / "resources"
JAVA_ROOT = REPO_ROOT / "src" / "main" / "java"
NATIVE_ROOT = REPO_ROOT / "native"

EXT_TO_LANG: dict[str, str] = {
    ".java": "Java",
    ".rs": "Rust",
    ".toml": "TOML",
    ".py": "Python",
    ".json": "JSON",
    ".mcmeta": "JSON",
    ".gradle": "Groovy/Gradle",
    ".groovy": "Groovy/Gradle",
    ".js": "JavaScript",
    ".mjs": "JavaScript",
    ".ts": "TypeScript",
    ".tsx": "TypeScript",
    ".html": "HTML",
    ".css": "CSS",
    ".md": "Markdown",
    ".c": "C/C++",
    ".h": "C/C++",
    ".cpp": "C/C++",
    ".hpp": "C/C++",
    ".zig": "Zig",
    ".go": "Go",
    ".kt": "Kotlin",
    ".kts": "Kotlin",
    ".lua": "Lua",
    ".glsl": "GLSL",
    ".vsh": "GLSL",
    ".fsh": "GLSL",
}

TEXT_EXTENSIONS = set(EXT_TO_LANG.keys()) | {".properties", ".cfg", ".txt", ".yml", ".yaml", ".xml", ".zs"}
STRIP_MC_COLOR_RE = re.compile(r"§[0-9a-fk-orA-FK-OR]")


def rel_posix(path: Path, root: Path = REPO_ROOT) -> str:
    try:
        return path.relative_to(root).as_posix()
    except ValueError:
        return path.as_posix()


def load_json_bytes(raw: bytes) -> Any:
    try:
        text = raw.decode("utf-8-sig", errors="replace")
        return json.loads(text)
    except Exception:
        return None


def load_json_safe(path: Path) -> Any:
    try:
        return load_json_bytes(path.read_bytes())
    except Exception:
        return None


def read_text_safe(path: Path) -> str:
    try:
        return path.read_text(encoding="utf-8", errors="replace")
    except Exception:
        return ""


def strip_mc_codes(text: str) -> str:
    return STRIP_MC_COLOR_RE.sub("", text) if text else ""


def load_meta() -> dict[str, Any]:
    meta = load_json_safe(META_PATH)
    if not isinstance(meta, dict):
        return {"ignoredDirs": [".git", "build", "target"], "modules": [], "languageColors": {}}
    return meta


def discover_jar_sources(meta: dict[str, Any], modpack_dir: Path | None) -> list[Path]:
    cfg = meta.get("modpackSources", {}) or {}
    jars: list[Path] = []
    seen_real: set[str] = set()

    def add_jar(p: Path) -> None:
        if not p.exists() or not p.is_file() or p.suffix.lower() != ".jar":
            return
        name_low = p.name.lower()
        if name_low.endswith("-sources.jar") or name_low.endswith("-javadoc.jar"):
            return
        rp = str(p.resolve()).lower()
        if rp not in seen_real:
            seen_real.add(rp)
            jars.append(p)

    if modpack_dir and modpack_dir.exists():
        mods_dir = modpack_dir / "mods"
        if mods_dir.exists():
            for p in sorted(mods_dir.glob("*.jar")):
                add_jar(p)

    if cfg.get("scanWorkspaceLibs", True):
        for folder in (REPO_ROOT / "libs", REPO_ROOT / "run" / "mods"):
            if folder.exists():
                for p in sorted(folder.glob("*.jar")):
                    add_jar(p)

    if cfg.get("scanGradleTinkersCache", True):
        gradle_home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
        cache_dir = gradle_home / "caches" / "modules-2" / "files-2.1"
        if cache_dir.exists():
            # Pick core Tinkers & addon dependencies referenced by TPRT
            for group_pat in (
                "curse.maven/tinkers-construct-*",
                "curse.maven/mantle-*",
                "curse.maven/tinkercuriolib-*",
                "curse.maven/lendercataclysm-*",
                "com.ssakura49.*",
            ):
                for gdir in sorted(cache_dir.glob(group_pat)):
                    for jar in sorted(gdir.rglob("*.jar")):
                        add_jar(jar)

    return jars


def build_java_class_index(extra_repos: list[Path]) -> dict[str, tuple[Path, Path]]:
    """Maps FQCN and simple class name -> `(file_path, repo_root)`."""
    index: dict[str, tuple[Path, Path]] = {}
    roots = [REPO_ROOT] + extra_repos
    for root in roots:
        jroot = root / "src" / "main" / "java"
        if not jroot.exists():
            continue
        for p in jroot.rglob("*.java"):
            rel = p.relative_to(jroot).as_posix()
            fqcn = rel[:-5].replace("/", ".")
            index[fqcn] = (p, root)
            index.setdefault(p.stem, (p, root))
    return index


def scan_languages_and_modules(
    meta: dict[str, Any],
    extra_repos: list[Path],
    modpack_dir: Path | None,
) -> dict[str, Any]:
    ignored = set(meta.get("ignoredDirs", []))
    module_defs: list[dict[str, Any]] = meta.get("modules", [])

    prefix_rules: list[tuple[str, str]] = []
    for mod in module_defs:
        for pref in mod.get("pathPrefixes", []):
            prefix_rules.append((pref.rstrip("/"), mod["id"]))
    prefix_rules.sort(key=lambda x: len(x[0]), reverse=True)

    lang_stats: dict[str, dict[str, int]] = defaultdict(lambda: {"files": 0, "lines": 0, "bytes": 0})
    mod_stats: dict[str, dict[str, Any]] = {}
    for mod in module_defs:
        mod_stats[mod["id"]] = {
            **mod,
            "files": 0,
            "lines": 0,
            "bytes": 0,
            "languages": defaultdict(lambda: {"files": 0, "lines": 0, "bytes": 0}),
            "sampleFiles": [],
        }
    mod_stats["other"] = {
        "id": "other",
        "name": "其他未归类或扩展仓库文件",
        "pathPrefixes": [],
        "primaryLanguage": "Mixed",
        "layer": "misc",
        "role": "未被 modules.meta.json 显式归类的根目录、扩展仓库或 KubeJS 文件",
        "interfaces": [],
        "files": 0,
        "lines": 0,
        "bytes": 0,
        "languages": defaultdict(lambda: {"files": 0, "lines": 0, "bytes": 0}),
        "sampleFiles": [],
    }

    dir_tree: dict[str, dict[str, Any]] = defaultdict(lambda: {"files": 0, "lines": 0, "languages": Counter()})
    total_files = 0
    total_lines = 0
    total_bytes = 0

    def scan_dir(scan_root: Path, label_prefix: str, use_module_rules: bool) -> None:
        nonlocal total_files, total_lines, total_bytes

        def walk(current: Path) -> None:
            nonlocal total_files, total_lines, total_bytes
            for entry in sorted(current.iterdir(), key=lambda e: e.name):
                if entry.is_dir():
                    if entry.name in ignored:
                        continue
                    walk(entry)
                    continue

                rel = rel_posix(entry, scan_root)
                display_rel = f"{label_prefix}{rel}" if label_prefix else rel
                if display_rel == "tools/dev-visualizer/data.js":
                    continue
                ext = entry.suffix.lower()
                lang = EXT_TO_LANG.get(ext)
                if lang is None:
                    if entry.name in ("gradlew", "gradlew.bat"):
                        lang = "Groovy/Gradle"
                    elif ext in (".png", ".ogg", ".bin", ".bbmodel", ".geo.json", ".obj", ".mtl"):
                        lang = "Assets/Binary"
                    else:
                        continue

                size = entry.stat().st_size
                lines = 0
                if ext in TEXT_EXTENSIONS or lang in EXT_TO_LANG.values():
                    try:
                        with entry.open("rb") as f:
                            lines = sum(1 for _ in f)
                    except Exception:
                        lines = 0

                total_files += 1
                total_lines += lines
                total_bytes += size

                lang_stats[lang]["files"] += 1
                lang_stats[lang]["lines"] += lines
                lang_stats[lang]["bytes"] += size

                matched_mod = "other"
                if use_module_rules:
                    for pref, mod_id in prefix_rules:
                        if rel == pref or rel.startswith(pref + "/"):
                            matched_mod = mod_id
                            break

                ms = mod_stats[matched_mod]
                ms["files"] += 1
                ms["lines"] += lines
                ms["bytes"] += size
                ms["languages"][lang]["files"] += 1
                ms["languages"][lang]["lines"] += lines
                ms["languages"][lang]["bytes"] += size
                if len(ms["sampleFiles"]) < 40 and lang != "Assets/Binary":
                    ms["sampleFiles"].append({"path": display_rel, "lang": lang, "lines": lines})

                top_dir = "/".join(display_rel.split("/")[:3]) if "/" in display_rel else display_rel
                dir_tree[top_dir]["files"] += 1
                dir_tree[top_dir]["lines"] += lines
                dir_tree[top_dir]["languages"][lang] += lines or 1

        if scan_root.exists():
            walk(scan_root)

    scan_dir(REPO_ROOT, "", True)
    for extra in extra_repos:
        scan_dir(extra, f"[{extra.name}] ", False)
    if modpack_dir and (modpack_dir / "kubejs").exists():
        scan_dir(modpack_dir / "kubejs", "[kubejs] ", False)

    formatted_langs = sorted(
        [{"name": k, **v} for k, v in lang_stats.items()],
        key=lambda item: (item["lines"], item["files"]),
        reverse=True,
    )
    formatted_mods = []
    for mod in mod_stats.values():
        if mod["id"] == "other" and mod["files"] == 0:
            continue
        langs_list = sorted(
            [{"name": k, **v} for k, v in mod["languages"].items()],
            key=lambda item: (item["lines"], item["files"]),
            reverse=True,
        )
        mod["languages"] = langs_list
        formatted_mods.append(mod)

    formatted_dirs = sorted(
        [
            {"path": k, "files": v["files"], "lines": v["lines"], "topLang": v["languages"].most_common(1)[0][0]}
            for k, v in dir_tree.items()
        ],
        key=lambda item: (item["lines"], item["files"]),
        reverse=True,
    )[:40]

    return {
        "totals": {"files": total_files, "lines": total_lines, "bytes": total_bytes},
        "languages": formatted_langs,
        "languageColors": meta.get("languageColors", {}),
        "modules": formatted_mods,
        "topDirectories": formatted_dirs,
    }


def parse_jar_mod_metadata(jar_path: Path, mixin_target_map: dict[str, list[str]]) -> dict[str, Any]:
    info: dict[str, Any] = {
        "jarName": jar_path.name,
        "jarPath": jar_path.as_posix(),
        "mods": [],
        "mixins": [],
        "dependencies": [],
    }
    try:
        with zipfile.ZipFile(jar_path) as z:
            names = set(z.namelist())
            if "META-INF/mods.toml" in names:
                try:
                    toml_data = tomllib.loads(z.read("META-INF/mods.toml").decode("utf-8", errors="replace"))
                    for m in toml_data.get("mods", []) or []:
                        mod_id = str(m.get("modId", "")).strip()
                        if mod_id:
                            info["mods"].append({
                                "modId": mod_id,
                                "displayName": str(m.get("displayName", mod_id)),
                                "version": str(m.get("version", "?")),
                            })
                    deps = toml_data.get("dependencies", {}) or {}
                    for owner_id, dep_list in deps.items():
                        if isinstance(dep_list, list):
                            for d in dep_list:
                                if isinstance(d, dict) and d.get("modId"):
                                    info["dependencies"].append({
                                        "owner": owner_id,
                                        "target": str(d["modId"]),
                                        "mandatory": bool(d.get("mandatory", False)),
                                        "versionRange": str(d.get("versionRange", "")),
                                    })
                except Exception:
                    pass

            for name in sorted(names):
                if name.endswith("mixins.json") or name.endswith(".mixins.json"):
                    mcfg = load_json_bytes(z.read(name))
                    if not isinstance(mcfg, dict):
                        continue
                    pkg = mcfg.get("package", "")
                    refmap_targets: dict[str, set[str]] = defaultdict(set)
                    refmap_name = mcfg.get("refmap")
                    if isinstance(refmap_name, str) and refmap_name in names:
                        rm = load_json_bytes(z.read(refmap_name))
                        if isinstance(rm, dict):
                            mappings = rm.get("mappings", {}) or {}
                            for cls_key, methods in mappings.items():
                                if isinstance(methods, dict):
                                    for val in methods.values():
                                        if isinstance(val, str) and val.startswith("L") and ";" in val:
                                            tcls = val[1 : val.index(";")].replace("/", ".")
                                            refmap_targets[cls_key.replace("/", ".")].add(tcls)

                    for side, key in (("common", "mixins"), ("client", "client"), ("server", "server")):
                        for cls in mcfg.get(key, []) or []:
                            fqcn = f"{pkg}.{cls}" if pkg else cls
                            targets = sorted(refmap_targets.get(fqcn, set()))
                            for t in targets:
                                mixin_target_map[t].append(f"{jar_path.name}:{cls}")
                            info["mixins"].append({
                                "config": name,
                                "name": cls,
                                "side": side,
                                "targets": targets,
                            })
    except Exception:
        pass
    return info


def scan_architecture_boundaries(
    java_index: dict[str, tuple[Path, Path]],
    jar_paths: list[Path],
    modpack_dir: Path | None,
) -> dict[str, Any]:
    # 1. Java <-> Rust JNI Parity
    bridge_path = JAVA_ROOT / "org" / "mylove" / "tprt" / "pool" / "NativePoolBridge.java"
    rust_lib_path = NATIVE_ROOT / "tprt_pool" / "src" / "lib.rs"

    java_natives: list[str] = []
    if bridge_path.exists():
        java_natives = re.findall(r"static\s+native\s+[\w\[\]<>]+\s+(\w+)\s*\(", read_text_safe(bridge_path))

    rust_exports: list[str] = []
    if rust_lib_path.exists():
        rust_exports = re.findall(r"Java_org_mylove_tprt_pool_NativePoolBridge_(\w+)\s*\(", read_text_safe(rust_lib_path))

    rust_set, java_set = set(rust_exports), set(java_natives)
    jni_symbols = [
        {"symbol": name, "inJava": name in java_set, "inRust": name in rust_set, "matched": name in java_set and name in rust_set}
        for name in sorted(java_set | rust_set)
    ]

    # 2. Workspace Mixins + External Mod Mixin Overlap Detection
    mixin_target_map: dict[str, list[str]] = defaultdict(list)
    mixins_cfg_path = RESOURCES / "tprt.mixins.json"
    mixins_cfg = load_json_safe(mixins_cfg_path) or {}
    mixin_entries = []
    mixin_pkg = mixins_cfg.get("package", "org.mylove.tprt.mixin")
    for side, key in (("common", "mixins"), ("client", "client"), ("server", "server")):
        for cls in mixins_cfg.get(key, []) or []:
            fqcn = f"{mixin_pkg}.{cls}"
            src_tuple = java_index.get(fqcn)
            src_path = src_tuple[0] if src_tuple else None
            targets: list[str] = []
            injects: list[str] = []
            if src_path and src_path.exists():
                src = read_text_safe(src_path)
                targets = re.findall(r"@Mixin\s*\(\s*([^)]+?)\s*\)", src)
                injects = re.findall(r'@Inject\s*\(\s*method\s*=\s*"([^"]+)"', src)
                for t in targets:
                    clean_t = t.replace(".class", "").strip()
                    mixin_target_map[clean_t].append(f"tprt:{cls}")
            mixin_entries.append({
                "name": cls,
                "side": side,
                "file": rel_posix(src_path) if src_path else "",
                "targets": targets,
                "injectMethods": injects,
            })

    discovered_mods: list[dict[str, Any]] = []
    for jp in jar_paths:
        meta = parse_jar_mod_metadata(jp, mixin_target_map)
        if meta["mods"] or meta["mixins"]:
            discovered_mods.append(meta)

    mixin_overlaps = [
        {"target": target, "mixins": owners}
        for target, owners in sorted(mixin_target_map.items())
        if len(owners) > 1
    ]

    # 3. Compat Modules & Internal Buses
    compat_dir = JAVA_ROOT / "org" / "mylove" / "tprt" / "compat"
    compat_modules = []
    if compat_dir.exists():
        for sub in sorted(compat_dir.iterdir()):
            if sub.is_dir():
                compat_modules.append({
                    "name": sub.name,
                    "path": rel_posix(sub),
                    "fileCount": len(list(sub.rglob("*.java"))),
                    "hasModifiers": (sub / "Modifiers").exists(),
                })

    hooks_list: list[str] = []
    hooks_path = JAVA_ROOT / "org" / "mylove" / "tprt" / "hooks" / "TprtHooks.java"
    if hooks_path.exists():
        hooks_list = re.findall(r"ModuleHook<(\w+)>", read_text_safe(hooks_path))

    packets_list: list[str] = []
    pkt_path = JAVA_ROOT / "org" / "mylove" / "tprt" / "network" / "PacketHandler.java"
    if pkt_path.exists():
        packets_list = re.findall(r"messageBuilder\(\s*(\w+)\.class", read_text_safe(pkt_path))

    dmg_types: list[str] = []
    dmg_dir = RESOURCES / "data" / "tprt" / "damage_type"
    if dmg_dir.exists():
        dmg_types = sorted(p.stem for p in dmg_dir.glob("*.json"))

    kubejs_scripts: list[dict[str, Any]] = []
    if modpack_dir and (modpack_dir / "kubejs").exists():
        for js in sorted((modpack_dir / "kubejs").rglob("*.js")):
            txt = read_text_safe(js)
            refs = sorted(set(re.findall(r"([a-z0-9_]+:[a-z0-9_]+)", txt)))
            kubejs_scripts.append({
                "file": rel_posix(js, modpack_dir),
                "lines": txt.count("\n") + 1,
                "tinkerRefs": [r for r in refs if any(ns in r for ns in ("tconstruct:", "tprt:", "sakuratinker:"))][:30],
            })

    return {
        "jniBoundary": {
            "javaFile": rel_posix(bridge_path) if bridge_path.exists() else "",
            "rustFile": rel_posix(rust_lib_path) if rust_lib_path.exists() else "",
            "symbols": jni_symbols,
            "matchedCount": sum(1 for s in jni_symbols if s["matched"]),
            "totalCount": len(jni_symbols),
        },
        "mixins": mixin_entries,
        "modpackMods": discovered_mods,
        "mixinOverlaps": mixin_overlaps,
        "compatModules": compat_modules,
        "tprtHooks": hooks_list,
        "networkPackets": packets_list,
        "damageTypes": dmg_types,
        "kubejsScripts": kubejs_scripts,
    }


def extract_conditions(obj: Any) -> list[str]:
    mods: list[str] = []
    if isinstance(obj, dict):
        if obj.get("type") == "forge:mod_loaded" and "modid" in obj:
            mods.append(str(obj["modid"]))
        for val in obj.values():
            mods.extend(extract_conditions(val))
    elif isinstance(obj, list):
        for item in obj:
            mods.extend(extract_conditions(item))
    return sorted(set(mods))


def extract_recipe_inputs(inputs: Any) -> list[str]:
    out: list[str] = []
    if not isinstance(inputs, list):
        return out
    for entry in inputs:
        if not isinstance(entry, dict):
            continue
        amt = entry.get("amount_needed", 1)
        label = entry.get("item") or entry.get("tag") or entry.get("type") or str(entry)
        if isinstance(entry.get("ingredient"), dict):
            ing = entry["ingredient"]
            label = ing.get("item") or ing.get("tag") or str(ing)
        if amt and amt > 1:
            label = f"{label} x{amt}"
        out.append(str(label))
    return out


class ResourceAggregator:
    """Collects Tinkers materials, modifiers, recipes, lang, and colors from folders and JARs."""

    def __init__(self) -> None:
        self.zh_cn: dict[str, str] = {}
        self.en_us: dict[str, str] = {}
        self.mat_colors: dict[str, str] = {}
        self.mod_colors: dict[str, str] = {}

        self.mat_defs: dict[str, tuple[dict[str, Any], str, str]] = {}
        self.mat_stats: dict[str, tuple[dict[str, Any], str, str]] = {}
        self.mat_traits: dict[str, tuple[dict[str, Any], str, str]] = {}
        self.material_recipes: dict[str, list[dict[str, Any]]] = defaultdict(list)

        self.json_modifiers: dict[str, dict[str, Any]] = {}
        self.modifier_recipes: dict[str, list[dict[str, Any]]] = defaultdict(list)
        self.trait_to_tools: dict[str, list[dict[str, Any]]] = defaultdict(list)
        self.namespaces: set[str] = set()

    def ingest_lang(self, data: Any, is_zh: bool) -> None:
        if not isinstance(data, dict):
            return
        target = self.zh_cn if is_zh else self.en_us
        for k, v in data.items():
            if isinstance(v, str) and k not in target:
                target[k] = v

    def ingest_colors(self, data: Any) -> None:
        if not isinstance(data, dict):
            return
        for section_key, section in data.items():
            if not isinstance(section, dict):
                continue
            if section_key.startswith("material."):
                ns = section_key.split(".", 1)[1]
                for mid, col in section.items():
                    if isinstance(col, str):
                        self.mat_colors.setdefault(f"{ns}:{mid}", col)
            elif section_key.startswith("modifier."):
                ns = section_key.split(".", 1)[1]
                for mid, col in section.items():
                    if isinstance(col, str):
                        self.mod_colors.setdefault(f"{ns}:{mid}", col)

    def ingest_data_entry(self, rel_path: str, raw_bytes: bytes, origin: str, prefer_override: bool = False) -> None:
        parts = rel_path.split("/")
        if len(parts) < 3:
            return
        root_kind = parts[0]
        ns = parts[1]
        sub = "/".join(parts[2:])

        if root_kind == "assets":
            if sub == "lang/zh_cn.json":
                self.ingest_lang(load_json_bytes(raw_bytes), True)
            elif sub == "lang/en_us.json":
                self.ingest_lang(load_json_bytes(raw_bytes), False)
            elif sub == "mantle/colors.json":
                self.ingest_colors(load_json_bytes(raw_bytes))
            return

        if root_kind != "data" or not rel_path.endswith(".json"):
            return

        data = load_json_bytes(raw_bytes)
        if not isinstance(data, dict):
            return

        # Materials
        if sub.startswith("tinkering/materials/definition/"):
            mid = f"{ns}:{Path(sub).stem}"
            self.namespaces.add(ns)
            if prefer_override or mid not in self.mat_defs:
                self.mat_defs[mid] = (data, rel_path, origin)
        elif sub.startswith("tinkering/materials/stats/"):
            mid = f"{ns}:{Path(sub).stem}"
            self.namespaces.add(ns)
            if prefer_override or mid not in self.mat_stats:
                self.mat_stats[mid] = (data, rel_path, origin)
        elif sub.startswith("tinkering/materials/traits/"):
            mid = f"{ns}:{Path(sub).stem}"
            self.namespaces.add(ns)
            if prefer_override or mid not in self.mat_traits:
                self.mat_traits[mid] = (data, rel_path, origin)

        # Material recipes
        elif sub.startswith("recipes/materials/"):
            mat_id = data.get("material") or data.get("result")
            if isinstance(mat_id, dict):
                mat_id = mat_id.get("material") or mat_id.get("item")
            if not isinstance(mat_id, str) and len(parts) >= 5:
                mat_id = f"{ns}:{parts[-2]}"
            if isinstance(mat_id, str) and ":" in mat_id:
                self.material_recipes[mat_id].append({
                    "file": rel_path,
                    "origin": origin,
                    "type": data.get("type", ""),
                    "conditions": extract_conditions(data),
                })

        # JSON Modifiers
        elif sub.startswith("tinkering/modifiers/") and sub.count("/") == 2:
            full_id = f"{ns}:{Path(sub).stem}"
            self.namespaces.add(ns)
            modules = [
                m.get("type", "")
                for m in (data.get("modules") or [])
                if isinstance(m, dict) and m.get("type")
            ]
            if prefer_override or full_id not in self.json_modifiers:
                self.json_modifiers[full_id] = {
                    "jsonFile": rel_path,
                    "origin": origin,
                    "modules": modules,
                    "levelDisplay": data.get("level_display", ""),
                    "conditions": extract_conditions(data),
                }

        # Modifier Recipes
        elif sub.startswith("recipes/tools/modifiers/"):
            is_salvage = "/salvage/" in rel_path or data.get("type") == "tconstruct:modifier_salvage"
            target_id = data.get("modifier") if is_salvage else data.get("result")
            if isinstance(target_id, dict):
                target_id = target_id.get("name") or target_id.get("id")
            if isinstance(target_id, str) and ":" in target_id:
                slots = data.get("slots") if isinstance(data.get("slots"), dict) else {}
                tools = data.get("tools")
                tool_tags: list[str] = []
                if isinstance(tools, dict) and ("tag" in tools or "item" in tools):
                    tool_tags.append(str(tools.get("tag") or tools.get("item")))
                elif isinstance(tools, list):
                    for t in tools:
                        if isinstance(t, dict):
                            tool_tags.append(str(t.get("tag") or t.get("item") or t))
                self.modifier_recipes[target_id].append({
                    "file": rel_path,
                    "origin": origin,
                    "category": Path(sub).parent.name,
                    "isSalvage": is_salvage,
                    "slots": slots,
                    "inputs": extract_recipe_inputs(data.get("inputs")),
                    "tools": tool_tags,
                    "conditions": extract_conditions(data),
                })

        # Tool Definitions
        elif sub.startswith("tinkering/tool_definitions/"):
            tool_name = f"{ns}:{Path(sub).stem}"
            for mod in data.get("modules") or []:
                if isinstance(mod, dict) and mod.get("type") == "tconstruct:traits":
                    for tr in mod.get("traits") or []:
                        if isinstance(tr, dict) and "name" in tr:
                            self.trait_to_tools[tr["name"]].append({
                                "tool": tool_name,
                                "level": tr.get("level", 1),
                                "file": rel_path,
                                "origin": origin,
                            })

    def ingest_resource_dir(self, res_dir: Path, origin: str, prefer_override: bool = False) -> None:
        if not res_dir.exists():
            return
        for folder in ("assets", "data"):
            root = res_dir / folder
            if not root.exists():
                continue
            for p in sorted(root.rglob("*.json")):
                rel = p.relative_to(res_dir).as_posix()
                try:
                    self.ingest_data_entry(rel, p.read_bytes(), origin, prefer_override=prefer_override)
                except Exception:
                    pass

    def ingest_jar(self, jar_path: Path) -> None:
        origin = jar_path.name
        try:
            with zipfile.ZipFile(jar_path) as z:
                for name in z.namelist():
                    if not name.endswith(".json"):
                        continue
                    if name.startswith("assets/") or name.startswith("data/"):
                        if (
                            "/lang/" in name
                            or name.endswith("mantle/colors.json")
                            or "/tinkering/materials/" in name
                            or "/tinkering/modifiers/" in name
                            or "/tinkering/tool_definitions/" in name
                            or "/recipes/materials/" in name
                            or "/recipes/tools/modifiers/" in name
                        ):
                            try:
                                self.ingest_data_entry(name, z.read(name), origin, prefer_override=False)
                            except Exception:
                                pass
        except Exception:
            pass


def scan_java_modifiers(
    roots: list[Path],
    java_index: dict[str, tuple[Path, Path]],
) -> dict[str, dict[str, Any]]:
    java_modifiers: dict[str, dict[str, Any]] = {}
    for root in roots:
        jroot = root / "src" / "main" / "java"
        if not jroot.exists():
            continue
        for jfile in sorted(jroot.rglob("*.java")):
            jtext = read_text_safe(jfile)
            if "MODIFIERS.register(" not in jtext and "_MODIFIERS.register(" not in jtext:
                continue
            # Detect modid constant or default to tprt for main workspace
            modid = "tprt"
            modid_match = re.search(r'ModifierDeferredRegister\.create\(\s*"([^"]+)"\s*\)', jtext)
            if modid_match:
                modid = modid_match.group(1)

            for match in re.finditer(
                r'[A-Za-z0-9_]*MODIFIERS\.register\(\s*"([^"]+)"\s*,\s*([A-Za-z0-9_.$]+)::new\s*\)',
                jtext,
            ):
                mod_name, cls_ref = match.group(1), match.group(2)
                src_tuple = java_index.get(cls_ref)
                if src_tuple is None:
                    imp_match = re.search(rf"import\s+([\w.]+\.{re.escape(cls_ref)})\s*;", jtext)
                    if imp_match:
                        src_tuple = java_index.get(imp_match.group(1))
                    elif "." not in cls_ref:
                        pkg_match = re.search(r"package\s+([\w.]+)\s*;", jtext)
                        if pkg_match:
                            src_tuple = java_index.get(f"{pkg_match.group(1)}.{cls_ref}")
                hooks: list[str] = []
                no_levels = False
                class_source_rel = ""
                if src_tuple and src_tuple[0].exists():
                    src_path, src_root = src_tuple
                    class_source_rel = rel_posix(src_path, src_root)
                    ctext = read_text_safe(src_path)
                    no_levels = "NoLevelsModifier" in ctext
                    hooks = sorted(set(
                        re.findall(r"(?:ModifierHooks|TprtHooks|TCLibHooks|STHooks)\.([A-Z0-9_]+)", ctext)
                    ))
                java_modifiers[f"{modid}:{mod_name}"] = {
                    "registryFile": rel_posix(jfile, root),
                    "className": cls_ref,
                    "sourceFile": class_source_rel,
                    "hooks": hooks,
                    "noLevels": no_levels,
                }
    return java_modifiers


def scan_materials_and_modifiers(
    java_index: dict[str, tuple[Path, Path]],
    extra_repos: list[Path],
    jar_paths: list[Path],
    modpack_dir: Path | None,
) -> dict[str, Any]:
    agg = ResourceAggregator()
    # 1. Workspace first (highest priority overrides)
    agg.ingest_resource_dir(RESOURCES, "workspace:tprt", prefer_override=True)
    for extra in extra_repos:
        agg.ingest_resource_dir(extra / "src" / "main" / "resources", f"workspace:{extra.name}", prefer_override=True)

    # 2. Modpack datapacks / kubejs assets if present
    if modpack_dir:
        for dp in sorted((modpack_dir / "datapacks").glob("*")) if (modpack_dir / "datapacks").exists() else []:
            if dp.is_dir():
                agg.ingest_resource_dir(dp, f"datapack:{dp.name}", prefer_override=True)
        if (modpack_dir / "kubejs" / "assets").exists():
            agg.ingest_resource_dir(modpack_dir / "kubejs", "kubejs", prefer_override=True)
        if (modpack_dir / "kubejs" / "data").exists():
            agg.ingest_resource_dir(modpack_dir / "kubejs", "kubejs", prefer_override=True)

    # 3. Dependency / Modpack JARs
    for jp in jar_paths:
        agg.ingest_jar(jp)

    # ----- Build Materials -----
    all_mat_ids = sorted(
        set(agg.mat_defs.keys()) | set(agg.mat_stats.keys()) | set(agg.mat_traits.keys())
    )
    trait_to_materials: dict[str, list[dict[str, Any]]] = defaultdict(list)
    materials: list[dict[str, Any]] = []

    for full_id in all_mat_ids:
        ns, short = full_id.split(":", 1)
        def_data, def_file, def_orig = agg.mat_defs.get(full_id, ({}, "", ""))
        stats_data, stats_file, stats_orig = agg.mat_stats.get(full_id, ({}, "", ""))
        traits_data, traits_file, traits_orig = agg.mat_traits.get(full_id, ({}, "", ""))

        origin = def_orig or stats_orig or traits_orig or "unknown"
        conditions = sorted(set(
            extract_conditions(def_data)
            + extract_conditions(stats_data)
            + extract_conditions(traits_data)
        ))

        raw_stats = stats_data.get("stats", {}) if isinstance(stats_data, dict) else {}
        compact_stats = {k: v for k, v in raw_stats.items() if isinstance(v, dict) and len(v) > 0}

        default_traits = traits_data.get("default", []) if isinstance(traits_data, dict) else []
        per_stat_traits = traits_data.get("perStat", {}) if isinstance(traits_data, dict) else {}

        linked_traits: list[dict[str, Any]] = []
        for t in default_traits:
            if isinstance(t, dict) and "name" in t:
                linked_traits.append({"slot": "default", "name": t["name"], "level": t.get("level", 1)})
                trait_to_materials[t["name"]].append({"material": full_id, "slot": "default", "level": t.get("level", 1)})
        for stat_key, t_list in per_stat_traits.items():
            if isinstance(t_list, list):
                for t in t_list:
                    if isinstance(t, dict) and "name" in t:
                        linked_traits.append({"slot": stat_key, "name": t["name"], "level": t.get("level", 1)})
                        trait_to_materials[t["name"]].append({"material": full_id, "slot": stat_key, "level": t.get("level", 1)})

        lang_key = f"material.{ns}.{short}"
        materials.append({
            "id": short,
            "namespace": ns,
            "fullId": full_id,
            "origin": origin,
            "nameZh": strip_mc_codes(agg.zh_cn.get(lang_key, "")),
            "nameEn": strip_mc_codes(agg.en_us.get(lang_key, "")),
            "flavorZh": strip_mc_codes(agg.zh_cn.get(f"{lang_key}.flavor", "")),
            "encyclopediaZh": strip_mc_codes(agg.zh_cn.get(f"{lang_key}.encyclopedia", "")),
            "color": agg.mat_colors.get(full_id, ""),
            "tier": def_data.get("tier") if isinstance(def_data, dict) else None,
            "sortOrder": def_data.get("sortOrder") if isinstance(def_data, dict) else None,
            "craftable": def_data.get("craftable") if isinstance(def_data, dict) else None,
            "hidden": bool(def_data.get("hidden", False)) if isinstance(def_data, dict) else False,
            "conditions": conditions,
            "stats": compact_stats,
            "statTypes": list(compact_stats.keys()),
            "traits": linked_traits,
            "recipes": agg.material_recipes.get(full_id, []),
            "files": {
                "definition": def_file,
                "stats": stats_file,
                "traits": traits_file,
            },
        })

    # ----- Build Modifiers across ALL namespaces (Java + JSON + Recipes + Traits + Lang) -----
    java_modifiers = scan_java_modifiers([REPO_ROOT] + extra_repos, java_index)

    # Also infer external mod modifiers from lang keys (`modifier.<ns>.<id>`) so closed-JAR Java modifiers appear!
    lang_modifier_ids: set[str] = set()
    for lang_dict in (agg.zh_cn, agg.en_us):
        for k in lang_dict.keys():
            if k.startswith("modifier."):
                segs = k.split(".")
                if len(segs) == 3 and segs[2] not in ("flavor", "description"):
                    lang_modifier_ids.add(f"{segs[1]}:{segs[2]}")

    all_mod_ids = sorted(
        set(java_modifiers.keys())
        | set(agg.json_modifiers.keys())
        | set(agg.modifier_recipes.keys())
        | set(trait_to_materials.keys())
        | set(agg.trait_to_tools.keys())
        | lang_modifier_ids
    )

    modifiers: list[dict[str, Any]] = []
    for full_id in all_mod_ids:
        if ":" not in full_id:
            continue
        ns, short = full_id.split(":", 1)
        jinfo = java_modifiers.get(full_id)
        json_info = agg.json_modifiers.get(full_id)
        recipes = agg.modifier_recipes.get(full_id, [])
        used_by_materials = trait_to_materials.get(full_id, [])
        used_by_tools = agg.trait_to_tools.get(full_id, [])

        origin = "unknown"
        if jinfo:
            origin = "workspace:tprt"
        elif json_info and json_info.get("origin"):
            origin = json_info["origin"]
        elif recipes:
            origin = recipes[0].get("origin", "unknown")
        elif used_by_materials:
            origin = f"trait:{ns}"

        kind_tags: list[str] = []
        if jinfo:
            kind_tags.append("Java")
        if json_info:
            kind_tags.append("JSON")
        if not jinfo and not json_info:
            kind_tags.append("外部/JAR词条" if ns != "tprt" else "仅引用")
        if used_by_materials:
            kind_tags.append("材料特性")
        if used_by_tools:
            kind_tags.append("工具固有")
        for r in recipes:
            if not r["isSalvage"]:
                for sname in r["slots"].keys():
                    kind_tags.append(sname)
                if not r["slots"]:
                    kind_tags.append("slotless")

        lang_key = f"modifier.{ns}.{short}"
        name_zh = strip_mc_codes(agg.zh_cn.get(lang_key, ""))
        name_en = strip_mc_codes(agg.en_us.get(lang_key, ""))
        desc_zh = strip_mc_codes(agg.zh_cn.get(f"{lang_key}.description", ""))
        if not desc_zh:
            desc_zh = strip_mc_codes(agg.en_us.get(f"{lang_key}.description", ""))

        modifiers.append({
            "id": short,
            "namespace": ns,
            "fullId": full_id,
            "origin": origin,
            "nameZh": name_zh,
            "nameEn": name_en,
            "flavorZh": strip_mc_codes(agg.zh_cn.get(f"{lang_key}.flavor", "")),
            "descriptionZh": desc_zh,
            "color": agg.mod_colors.get(full_id, ""),
            "kindTags": sorted(set(kind_tags)),
            "java": jinfo,
            "json": json_info,
            "recipes": recipes,
            "materials": used_by_materials,
            "tools": used_by_tools,
        })

    namespaces = sorted({m["namespace"] for m in materials} | {m["namespace"] for m in modifiers})

    return {
        "namespaces": namespaces,
        "materials": materials,
        "modifiers": modifiers,
    }


def build_diagnostics(arch: dict[str, Any], catalog: dict[str, Any]) -> list[dict[str, str]]:
    issues: list[dict[str, str]] = []

    for sym in arch["jniBoundary"]["symbols"]:
        if not sym["matched"]:
            issues.append({
                "severity": "error",
                "category": "JNI Boundary",
                "target": sym["symbol"],
                "message": f"JNI 符号未对齐 (inJava={sym['inJava']}, inRust={sym['inRust']})",
                "file": arch["jniBoundary"]["javaFile"] or arch["jniBoundary"]["rustFile"],
            })

    # Mixin multi-mod overlap warnings
    for ov in arch.get("mixinOverlaps", []):
        issues.append({
            "severity": "info",
            "category": "Mixin Overlap",
            "target": ov["target"],
            "message": f"目标类被 {len(ov['mixins'])} 个 Mixin 共同注入: {', '.join(ov['mixins'][:5])}",
            "file": "",
        })

    # Focus workspace (tprt) quality checks without spamming external closed JARs
    for mat in catalog["materials"]:
        if mat["namespace"] != "tprt":
            continue
        mid = mat["id"]
        if not mat["nameZh"]:
            issues.append({
                "severity": "warn",
                "category": "Missing i18n (zh_cn)",
                "target": mat["fullId"],
                "message": f"材料缺失中文名称 material.tprt.{mid}",
                "file": mat["files"]["definition"] or mat["files"]["stats"],
            })
        if not mat["nameEn"]:
            issues.append({
                "severity": "info",
                "category": "Missing i18n (en_us)",
                "target": mat["fullId"],
                "message": f"材料缺失英文名称 material.tprt.{mid}",
                "file": mat["files"]["definition"] or mat["files"]["stats"],
            })
        if not mat["color"]:
            issues.append({
                "severity": "info",
                "category": "Missing Color",
                "target": mat["fullId"],
                "message": f"colors.json 中未配置 material.tprt.{mid} 颜色",
                "file": "src/main/resources/assets/tprt/mantle/colors.json",
            })

    for mod in catalog["modifiers"]:
        if mod["namespace"] != "tprt":
            continue
        mid = mod["id"]
        if not mod["nameZh"]:
            issues.append({
                "severity": "warn",
                "category": "Missing i18n (zh_cn)",
                "target": mod["fullId"],
                "message": f"词条缺失中文名称 modifier.tprt.{mid}",
                "file": (mod["java"] or {}).get("sourceFile") or (mod["json"] or {}).get("jsonFile") or "",
            })
        if not mod["nameEn"]:
            issues.append({
                "severity": "info",
                "category": "Missing i18n (en_us)",
                "target": mod["fullId"],
                "message": f"词条缺失英文名称 modifier.tprt.{mid}",
                "file": (mod["java"] or {}).get("sourceFile") or (mod["json"] or {}).get("jsonFile") or "",
            })
        if not mod["java"] and not mod["json"]:
            issues.append({
                "severity": "error",
                "category": "Unimplemented Modifier",
                "target": mod["fullId"],
                "message": "配方或材料特性引用了该 tprt 词条，但未找到 Java 注册或 JSON 定义",
                "file": (mod["recipes"][0]["file"] if mod["recipes"] else ""),
            })
        if not mod["recipes"] and not mod["materials"] and not mod.get("tools"):
            issues.append({
                "severity": "info",
                "category": "Unused/Internal Modifier",
                "target": mod["fullId"],
                "message": "已注册的 tprt 词条尚未被任何材料特性、工具或合成配方引用",
                "file": (mod["java"] or {}).get("sourceFile") or (mod["json"] or {}).get("jsonFile") or "",
            })

    return issues


def discover_local_modpacks(seed_paths: list[str] | None = None) -> list[dict[str, Any]]:
    """Fast shallow discovery of Minecraft instance directories containing mods/."""
    candidates: list[Path] = []
    search_bases: list[Path] = []

    for sp in seed_paths or []:
        if not sp:
            continue
        p = Path(sp).resolve()
        if p.exists():
            candidates.append(p)
            if p.parent.exists():
                search_bases.append(p.parent)

    home = Path.home()
    appdata = Path(os.environ.get("APPDATA", home / "AppData" / "Roaming"))
    for std in (
        appdata / ".minecraft" / "versions",
        home / "AppData" / "Roaming" / "PrismLauncher" / "instances",
        home / "curseforge" / "minecraft" / "Instances",
        REPO_ROOT / "run",
    ):
        if std.exists():
            search_bases.append(std)

    for base in search_bases:
        try:
            for sub in sorted(base.iterdir()):
                if not sub.is_dir():
                    continue
                # CurseForge / Prism stores .minecraft inside instance dir or directly mods/
                for probe in (sub, sub / ".minecraft", sub / "minecraft"):
                    if (probe / "mods").is_dir():
                        candidates.append(probe)
        except Exception:
            pass

    results: list[dict[str, Any]] = []
    seen: set[str] = set()
    for c in candidates:
        try:
            rp = str(c.resolve()).lower()
            if rp in seen or not (c / "mods").is_dir():
                continue
            seen.add(rp)
            jar_cnt = len(list((c / "mods").glob("*.jar")))
            if jar_cnt == 0 and not (c / "kubejs").is_dir():
                continue
            results.append({
                "name": c.name,
                "path": c.resolve().as_posix(),
                "jarCount": jar_cnt,
                "hasKubejs": (c / "kubejs").is_dir(),
            })
        except Exception:
            pass
    return results


def build_payload(
    modpack_str: str | None = None,
    extra_repo_strs: list[str] | None = None,
    write_data_js: bool = False,
) -> dict[str, Any]:
    meta = load_meta()
    cfg_sources = meta.get("modpackSources", {}) or {}

    resolved_modpack_str = str(cfg_sources.get("modpackPath", "") or "") if modpack_str is None else modpack_str
    modpack_dir = Path(resolved_modpack_str).resolve() if resolved_modpack_str else None
    if modpack_dir and not modpack_dir.exists():
        print(f"[dev-visualizer] Warning: modpack directory not found: {modpack_dir}")
        modpack_dir = None

    raw_extras = list(cfg_sources.get("extraRepoPaths", [])) + list(extra_repo_strs or [])
    extra_repos = [
        Path(p).resolve()
        for p in raw_extras
        if p and Path(p).exists()
    ]

    jar_paths = discover_jar_sources(meta, modpack_dir)
    java_index = build_java_class_index(extra_repos)
    structure = scan_languages_and_modules(meta, extra_repos, modpack_dir)
    architecture = scan_architecture_boundaries(java_index, jar_paths, modpack_dir)
    catalog = scan_materials_and_modifiers(java_index, extra_repos, jar_paths, modpack_dir)
    diagnostics = build_diagnostics(architecture, catalog)

    payload: dict[str, Any] = {
        "generatedAt": dt.datetime.now(dt.timezone.utc).astimezone().isoformat(timespec="seconds"),
        "repoRoot": REPO_ROOT.as_posix(),
        "projectName": meta.get("projectName", "TPRT & Modpack Developer Atlas"),
        "scanScope": {
            "modpackPath": modpack_dir.as_posix() if modpack_dir else "",
            "extraRepos": [p.as_posix() for p in extra_repos],
            "jarCount": len(jar_paths),
            "jarNames": [p.name for p in jar_paths],
            "namespaces": catalog["namespaces"],
        },
        "structure": structure,
        "architecture": architecture,
        "executionFlows": meta.get("executionFlows", []),
        "materials": catalog["materials"],
        "modifiers": catalog["modifiers"],
        "diagnostics": diagnostics,
    }

    if write_data_js:
        OUT_JS_PATH.write_text(
            "// Auto-generated by tools/dev-visualizer/scan_repo.py. Do not edit by hand.\n"
            f"window.__TPRT_DATA__ = {json.dumps(payload, ensure_ascii=False, indent=2)};\n",
            encoding="utf-8",
        )
    return payload


def main() -> None:
    parser = argparse.ArgumentParser(description="Scan TPRT repository and modpack addons into data.js")
    parser.add_argument("--modpack", type=str, default="", help="Path to a Minecraft modpack instance folder (containing mods/, kubejs/, etc.)")
    parser.add_argument("--extra-repo", action="append", default=[], help="Additional addon/multi-language repo directory to scan")
    args = parser.parse_args()

    payload = build_payload(
        modpack_str=args.modpack or None,
        extra_repo_strs=args.extra_repo,
        write_data_js=True,
    )
    print(
        f"[dev-visualizer] Generated {rel_posix(OUT_JS_PATH)}: "
        f"{payload['structure']['totals']['files']} files, {payload['scanScope']['jarCount']} JARs, "
        f"{len(payload['materials'])} materials across {len(payload['scanScope']['namespaces'])} namespaces, "
        f"{len(payload['modifiers'])} modifiers, {len(payload['diagnostics'])} diagnostics."
    )


if __name__ == "__main__":
    main()
