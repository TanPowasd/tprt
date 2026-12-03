(function (root) {
  "use strict";

  const STRIP_MC_RE = /§[0-9a-fk-or]/gi;
  const textDecoder = new TextDecoder("utf-8");

  function stripMc(s) {
    return s ? String(s).replace(STRIP_MC_RE, "") : "";
  }

  function safeJsonParse(text) {
    if (!text) return null;
    try {
      return JSON.parse(text.replace(/^\uFEFF/, ""));
    } catch (_) {
      return null;
    }
  }

  async function inflateRawBytes(u8) {
    if (typeof DecompressionStream !== "undefined") {
      const ds = new DecompressionStream("deflate-raw");
      const stream = new Blob([u8]).stream().pipeThrough(ds);
      const ab = await new Response(stream).arrayBuffer();
      return new Uint8Array(ab);
    }
    if (typeof require === "function") {
      const zlib = require("zlib");
      return new Uint8Array(zlib.inflateRawSync(Buffer.from(u8.buffer, u8.byteOffset, u8.byteLength)));
    }
    throw new Error("当前浏览器不支持 DecompressionStream('deflate-raw')，请改用本地服务启动器。");
  }

  function isWantedJarEntry(name) {
    if (!name || name.endsWith("/")) return false;
    if (name === "META-INF/mods.toml") return true;
    if (name.endsWith("mixins.json") || name.endsWith(".mixins.json") || name.endsWith("refmap.json")) return true;
    if (name.startsWith("assets/")) {
      return (
        name.endsWith("/lang/zh_cn.json") ||
        name.endsWith("/lang/en_us.json") ||
        name.endsWith("/mantle/colors.json")
      );
    }
    if (name.startsWith("data/") && name.endsWith(".json")) {
      return (
        name.includes("/tinkering/materials/") ||
        name.includes("/tinkering/modifiers/") ||
        name.includes("/tinkering/tool_definitions/") ||
        name.includes("/recipes/materials/") ||
        name.includes("/recipes/tools/modifiers/")
      );
    }
    return false;
  }

  async function parseZipEntries(arrayBuffer, filterFn) {
    const bytes = new Uint8Array(arrayBuffer);
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    const minSearch = Math.max(0, bytes.length - 65557);
    let eocdOffset = -1;
    for (let i = bytes.length - 22; i >= minSearch; i--) {
      if (
        bytes[i] === 0x50 &&
        bytes[i + 1] === 0x4b &&
        bytes[i + 2] === 0x05 &&
        bytes[i + 3] === 0x06
      ) {
        eocdOffset = i;
        break;
      }
    }
    if (eocdOffset < 0) return [];

    const totalEntries = dv.getUint16(eocdOffset + 10, true);
    const cdOffset = dv.getUint32(eocdOffset + 16, true);
    if (cdOffset >= bytes.length) return [];

    const entries = [];
    let ptr = cdOffset;
    for (let idx = 0; idx < totalEntries && ptr + 46 <= bytes.length; idx++) {
      if (dv.getUint32(ptr, true) !== 0x02014b50) break;
      const method = dv.getUint16(ptr + 10, true);
      const compSize = dv.getUint32(ptr + 20, true);
      const nameLen = dv.getUint16(ptr + 28, true);
      const extraLen = dv.getUint16(ptr + 30, true);
      const commentLen = dv.getUint16(ptr + 32, true);
      const localHeaderOffset = dv.getUint32(ptr + 42, true);

      const nameBytes = bytes.subarray(ptr + 46, ptr + 46 + nameLen);
      const name = textDecoder.decode(nameBytes);
      ptr += 46 + nameLen + extraLen + commentLen;

      if (filterFn && !filterFn(name)) continue;
      if (localHeaderOffset + 30 > bytes.length) continue;
      if (dv.getUint32(localHeaderOffset, true) !== 0x04034b50) continue;

      const lfNameLen = dv.getUint16(localHeaderOffset + 26, true);
      const lfExtraLen = dv.getUint16(localHeaderOffset + 28, true);
      const dataStart = localHeaderOffset + 30 + lfNameLen + lfExtraLen;
      const dataEnd = dataStart + compSize;
      if (dataEnd > bytes.length) continue;

      const slice = bytes.subarray(dataStart, dataEnd);
      try {
        let rawBytes = null;
        if (method === 0) {
          rawBytes = slice;
        } else if (method === 8) {
          rawBytes = await inflateRawBytes(slice);
        }
        if (rawBytes) {
          entries.push({ name, bytes: rawBytes });
        }
      } catch (_) {
        // Ignore single malformed entry
      }
    }
    return entries;
  }

  function parseModsToml(text) {
    const mods = [];
    const deps = [];
    let section = "";
    let currentObj = null;
    let currentDepOwner = "";

    const flush = () => {
      if (!currentObj) return;
      if (section === "mods" && currentObj.modId) {
        mods.push({
          modId: currentObj.modId,
          displayName: currentObj.displayName || currentObj.modId,
          version: currentObj.version || "?",
        });
      } else if (section === "dep" && currentObj.modId) {
        deps.push({
          owner: currentDepOwner,
          target: currentObj.modId,
          mandatory: currentObj.mandatory === "true",
          versionRange: currentObj.versionRange || "",
        });
      }
      currentObj = null;
    };

    for (const rawLine of String(text || "").split(/\r?\n/)) {
      const line = rawLine.replace(/#.*$/, "").trim();
      if (!line) continue;
      if (line.startsWith("[[") && line.endsWith("]]")) {
        flush();
        const hdr = line.slice(2, -2).trim();
        if (hdr === "mods") {
          section = "mods";
          currentObj = {};
        } else if (hdr.startsWith("dependencies.")) {
          section = "dep";
          currentDepOwner = hdr.slice("dependencies.".length).trim();
          currentObj = {};
        } else {
          section = "";
        }
        continue;
      }
      if (line.startsWith("[") && line.endsWith("]")) {
        flush();
        section = "";
        continue;
      }
      const eq = line.indexOf("=");
      if (eq > 0 && currentObj) {
        const k = line.slice(0, eq).trim();
        let v = line.slice(eq + 1).trim();
        if ((v.startsWith('"') && v.endsWith('"')) || (v.startsWith("'") && v.endsWith("'"))) {
          v = v.slice(1, -1);
        }
        currentObj[k] = v;
      }
    }
    flush();
    return { mods, deps };
  }

  function extractConditions(obj, outSet = new Set()) {
    if (!obj || typeof obj !== "object") return outSet;
    if (Array.isArray(obj)) {
      obj.forEach((x) => extractConditions(x, outSet));
      return outSet;
    }
    if (obj.type === "forge:mod_loaded" && obj.modid) {
      outSet.add(String(obj.modid));
    }
    Object.values(obj).forEach((v) => extractConditions(v, outSet));
    return outSet;
  }

  function extractRecipeInputs(inputs) {
    if (!Array.isArray(inputs)) return [];
    return inputs
      .filter((e) => e && typeof e === "object")
      .map((entry) => {
        const amt = entry.amount_needed || 1;
        let label = entry.item || entry.tag || entry.type || JSON.stringify(entry);
        if (entry.ingredient && typeof entry.ingredient === "object") {
          label = entry.ingredient.item || entry.ingredient.tag || JSON.stringify(entry.ingredient);
        }
        return amt > 1 ? `${label} x${amt}` : String(label);
      });
  }

  function createAggregator() {
    return {
      zhCn: {},
      enUs: {},
      matColors: {},
      modColors: {},
      matDefs: new Map(),
      matStats: new Map(),
      matTraits: new Map(),
      materialRecipes: new Map(),
      jsonModifiers: new Map(),
      modifierRecipes: new Map(),
      traitToTools: new Map(),
      namespaces: new Set(),

      ingestLang(obj, isZh) {
        if (!obj || typeof obj !== "object") return;
        const target = isZh ? this.zhCn : this.enUs;
        for (const [k, v] of Object.entries(obj)) {
          if (typeof v === "string" && !(k in target)) target[k] = v;
        }
      },

      ingestColors(obj) {
        if (!obj || typeof obj !== "object") return;
        for (const [sectionKey, section] of Object.entries(obj)) {
          if (!section || typeof section !== "object") continue;
          if (sectionKey.startsWith("material.")) {
            const ns = sectionKey.slice("material.".length);
            for (const [mid, col] of Object.entries(section)) {
              if (typeof col === "string" && !(`${ns}:${mid}` in this.matColors)) {
                this.matColors[`${ns}:${mid}`] = col;
              }
            }
          } else if (sectionKey.startsWith("modifier.")) {
            const ns = sectionKey.slice("modifier.".length);
            for (const [mid, col] of Object.entries(section)) {
              if (typeof col === "string" && !(`${ns}:${mid}` in this.modColors)) {
                this.modColors[`${ns}:${mid}`] = col;
              }
            }
          }
        }
      },

      ingestEntry(relPath, rawBytes, origin, preferOverride) {
        const parts = relPath.split("/");
        if (parts.length < 3) return;
        const rootKind = parts[0];
        const ns = parts[1];
        const sub = parts.slice(2).join("/");
        const text = textDecoder.decode(rawBytes);

        if (rootKind === "assets") {
          if (sub === "lang/zh_cn.json") this.ingestLang(safeJsonParse(text), true);
          else if (sub === "lang/en_us.json") this.ingestLang(safeJsonParse(text), false);
          else if (sub === "mantle/colors.json") this.ingestColors(safeJsonParse(text));
          return;
        }
        if (rootKind !== "data" || !relPath.endsWith(".json")) return;
        const data = safeJsonParse(text);
        if (!data || typeof data !== "object") return;

        const stem = sub.split("/").pop().replace(/\.json$/i, "");
        if (sub.startsWith("tinkering/materials/definition/")) {
          const mid = `${ns}:${stem}`;
          this.namespaces.add(ns);
          if (preferOverride || !this.matDefs.has(mid)) this.matDefs.set(mid, [data, relPath, origin]);
        } else if (sub.startsWith("tinkering/materials/stats/")) {
          const mid = `${ns}:${stem}`;
          this.namespaces.add(ns);
          if (preferOverride || !this.matStats.has(mid)) this.matStats.set(mid, [data, relPath, origin]);
        } else if (sub.startsWith("tinkering/materials/traits/")) {
          const mid = `${ns}:${stem}`;
          this.namespaces.add(ns);
          if (preferOverride || !this.matTraits.has(mid)) this.matTraits.set(mid, [data, relPath, origin]);
        } else if (sub.startsWith("recipes/materials/")) {
          let matId = data.material || data.result;
          if (matId && typeof matId === "object") matId = matId.material || matId.item;
          if (typeof matId !== "string" && parts.length >= 5) matId = `${ns}:${parts[parts.length - 2]}`;
          if (typeof matId === "string" && matId.includes(":")) {
            if (!this.materialRecipes.has(matId)) this.materialRecipes.set(matId, []);
            this.materialRecipes.get(matId).push({
              file: relPath,
              origin,
              type: data.type || "",
              conditions: Array.from(extractConditions(data)).sort(),
            });
          }
        } else if (sub.startsWith("tinkering/modifiers/") && sub.split("/").length === 3) {
          const fullId = `${ns}:${stem}`;
          this.namespaces.add(ns);
          const modules = (data.modules || []).filter((m) => m && m.type).map((m) => m.type);
          if (preferOverride || !this.jsonModifiers.has(fullId)) {
            this.jsonModifiers.set(fullId, {
              jsonFile: relPath,
              origin,
              modules,
              levelDisplay: data.level_display || "",
              conditions: Array.from(extractConditions(data)).sort(),
            });
          }
        } else if (sub.startsWith("recipes/tools/modifiers/")) {
          const isSalvage = relPath.includes("/salvage/") || data.type === "tconstruct:modifier_salvage";
          let targetId = isSalvage ? data.modifier : data.result;
          if (targetId && typeof targetId === "object") targetId = targetId.name || targetId.id;
          if (typeof targetId === "string" && targetId.includes(":")) {
            const slots = data.slots && typeof data.slots === "object" && !Array.isArray(data.slots) ? data.slots : {};
            const toolTags = [];
            if (Array.isArray(data.tools)) {
              data.tools.forEach((t) => t && toolTags.push(String(t.tag || t.item || t)));
            } else if (data.tools && typeof data.tools === "object" && (data.tools.tag || data.tools.item)) {
              toolTags.push(String(data.tools.tag || data.tools.item));
            }
            const catSegs = sub.split("/");
            const category = catSegs.length >= 2 ? catSegs[catSegs.length - 2] : "modifiers";
            if (!this.modifierRecipes.has(targetId)) this.modifierRecipes.set(targetId, []);
            this.modifierRecipes.get(targetId).push({
              file: relPath,
              origin,
              category,
              isSalvage,
              slots,
              inputs: extractRecipeInputs(data.inputs),
              tools: toolTags,
              conditions: Array.from(extractConditions(data)).sort(),
            });
          }
        } else if (sub.startsWith("tinkering/tool_definitions/")) {
          const toolName = `${ns}:${stem}`;
          for (const mod of data.modules || []) {
            if (mod && mod.type === "tconstruct:traits" && Array.isArray(mod.traits)) {
              for (const tr of mod.traits) {
                if (tr && tr.name) {
                  if (!this.traitToTools.has(tr.name)) this.traitToTools.set(tr.name, []);
                  this.traitToTools.get(tr.name).push({
                    tool: toolName,
                    level: tr.level || 1,
                    file: relPath,
                    origin,
                  });
                }
              }
            }
          }
        }
      },
    };
  }

  async function collectFromDirHandle(dirHandle, onProgress) {
    const jars = [];
    const looseResources = [];
    const kubejsScripts = [];

    async function walkSub(handle, prefix, bucket) {
      for await (const [name, child] of handle.entries()) {
        const rel = prefix ? `${prefix}/${name}` : name;
        if (child.kind === "directory") {
          await walkSub(child, rel, bucket);
        } else if (child.kind === "file") {
          bucket.push({ rel, filePromise: () => child.getFile() });
        }
      }
    }

    for await (const [name, entry] of dirHandle.entries()) {
      if (entry.kind !== "directory") continue;
      if (name === "mods") {
        for await (const [mName, child] of entry.entries()) {
          if (
            child.kind === "file" &&
            mName.toLowerCase().endsWith(".jar") &&
            !mName.toLowerCase().endsWith("-sources.jar") &&
            !mName.toLowerCase().endsWith("-javadoc.jar")
          ) {
            jars.push({ name: mName, filePromise: () => child.getFile() });
          }
        }
      } else if (name === "kubejs") {
        await walkSub(entry, "kubejs", looseResources);
      } else if (name === "datapacks") {
        for await (const [dpName, dpChild] of entry.entries()) {
          if (dpChild.kind === "directory") {
            await walkSub(dpChild, `datapacks/${dpName}`, looseResources);
          }
        }
      }
    }

    for (const item of looseResources) {
      if (item.rel.endsWith(".js")) kubejsScripts.push(item);
    }
    if (onProgress) onProgress(`已发现 ${jars.length} 个 JAR、${looseResources.length} 个 KubeJS/数据包文件`);
    return { modpackName: dirHandle.name, jars, looseResources, kubejsScripts };
  }

  function collectFromFileList(fileList) {
    const jars = [];
    const looseResources = [];
    const kubejsScripts = [];
    let modpackName = "Selected Modpack";

    for (const f of fileList) {
      const rp = (f.webkitRelativePath || f.name).replace(/\\/g, "/");
      const segs = rp.split("/");
      if (segs.length > 1) modpackName = segs[0];
      const rel = segs.length > 1 ? segs.slice(1).join("/") : rp;

      if (rel.startsWith("mods/") && rel.split("/").length === 2) {
        const fname = rel.slice("mods/".length);
        const low = fname.toLowerCase();
        if (low.endsWith(".jar") && !low.endsWith("-sources.jar") && !low.endsWith("-javadoc.jar")) {
          jars.push({ name: fname, filePromise: async () => f });
        }
      } else if (rel.startsWith("kubejs/") || rel.startsWith("datapacks/")) {
        const item = { rel, filePromise: async () => f };
        looseResources.push(item);
        if (rel.endsWith(".js")) kubejsScripts.push(item);
      }
    }
    return { modpackName, jars, looseResources, kubejsScripts };
  }

  async function scanCollectedFiles(collected, baseData, onProgress) {
    const agg = createAggregator();
    const modpackMods = [];
    const mixinTargetMap = new Map();
    const kubejsScripts = [];

    function addMixinTarget(target, owner) {
      if (!mixinTargetMap.has(target)) mixinTargetMap.set(target, []);
      mixinTargetMap.get(target).push(owner);
    }

    if (baseData && Array.isArray(baseData.materials)) {
      for (const m of baseData.materials) {
        if (m.origin && m.origin.startsWith("workspace:")) {
          agg.namespaces.add(m.namespace);
          agg.matDefs.set(m.fullId, [{ tier: m.tier, sortOrder: m.sortOrder, craftable: m.craftable, hidden: m.hidden }, (m.files && m.files.definition) || "", m.origin]);
          agg.matStats.set(m.fullId, [{ stats: m.stats || {} }, (m.files && m.files.stats) || "", m.origin]);
          const defaultTraits = [];
          const perStat = {};
          for (const t of m.traits || []) {
            if (t.slot === "default") defaultTraits.push({ name: t.name, level: t.level });
            else {
              if (!perStat[t.slot]) perStat[t.slot] = [];
              perStat[t.slot].push({ name: t.name, level: t.level });
            }
          }
          agg.matTraits.set(m.fullId, [{ default: defaultTraits, perStat }, (m.files && m.files.traits) || "", m.origin]);
          if (m.nameZh) agg.zhCn[`material.${m.namespace}.${m.id}`] = m.nameZh;
          if (m.nameEn) agg.enUs[`material.${m.namespace}.${m.id}`] = m.nameEn;
          if (m.flavorZh) agg.zhCn[`material.${m.namespace}.${m.id}.flavor`] = m.flavorZh;
          if (m.encyclopediaZh) agg.zhCn[`material.${m.namespace}.${m.id}.encyclopedia`] = m.encyclopediaZh;
          if (m.color) agg.matColors[m.fullId] = m.color;
          if (Array.isArray(m.recipes) && m.recipes.length) agg.materialRecipes.set(m.fullId, m.recipes.slice());
        }
      }
    }

    if (baseData && baseData.architecture && Array.isArray(baseData.architecture.mixins)) {
      for (const mx of baseData.architecture.mixins) {
        for (const t of mx.targets || []) {
          addMixinTarget(String(t).replace(/\.class$/i, "").trim(), `tprt:${mx.name}`);
        }
      }
    }

    // 1. Loose resources: kubejs & datapacks (override priority)
    for (const item of collected.looseResources) {
      if (item.rel.startsWith("kubejs/assets/") || item.rel.startsWith("kubejs/data/")) {
        const subRel = item.rel.slice("kubejs/".length);
        if (
          subRel.startsWith("assets/") ||
          subRel.includes("/tinkering/") ||
          subRel.includes("/recipes/materials/") ||
          subRel.includes("/recipes/tools/modifiers/")
        ) {
          const f = await item.filePromise();
          const u8 = new Uint8Array(await f.arrayBuffer());
          agg.ingestEntry(subRel, u8, "kubejs", true);
        }
      } else if (item.rel.startsWith("datapacks/")) {
        const segs = item.rel.split("/");
        if (segs.length >= 4 && (segs[2] === "data" || segs[2] === "assets")) {
          const subRel = segs.slice(2).join("/");
          const f = await item.filePromise();
          const u8 = new Uint8Array(await f.arrayBuffer());
          agg.ingestEntry(subRel, u8, `datapack:${segs[1]}`, true);
        }
      }
    }

    for (const jsItem of collected.kubejsScripts) {
      const f = await jsItem.filePromise();
      const txt = await f.text();
      const refs = Array.from(new Set(txt.match(/([a-z0-9_]+:[a-z0-9_]+)/g) || []))
        .filter((r) => r.startsWith("tconstruct:") || r.startsWith("tprt:") || r.startsWith("sakuratinker:"))
        .slice(0, 30);
      kubejsScripts.push({
        file: jsItem.rel,
        lines: txt.split("\n").length,
        tinkerRefs: refs,
      });
    }

    // 2. JAR files
    const totalJars = collected.jars.length;
    for (let i = 0; i < totalJars; i++) {
      const jar = collected.jars[i];
      if (onProgress && (i % 15 === 0 || i === totalJars - 1)) {
        onProgress(`解析 JAR (${i + 1}/${totalJars}): ${jar.name}`);
      }
      const f = await jar.filePromise();
      const ab = await f.arrayBuffer();
      const entries = await parseZipEntries(ab, isWantedJarEntry);

      const entryMap = new Map(entries.map((e) => [e.name, e.bytes]));
      const jarInfo = { jarName: jar.name, jarPath: `mods/${jar.name}`, mods: [], mixins: [], dependencies: [] };

      if (entryMap.has("META-INF/mods.toml")) {
        const parsed = parseModsToml(textDecoder.decode(entryMap.get("META-INF/mods.toml")));
        jarInfo.mods = parsed.mods;
        jarInfo.dependencies = parsed.deps;
      }

      for (const e of entries) {
        if (e.name.endsWith("mixins.json") || e.name.endsWith(".mixins.json")) {
          const cfg = safeJsonParse(textDecoder.decode(e.bytes));
          if (!cfg) continue;
          const pkg = cfg.package || "";
          const refmapTargets = new Map();
          if (cfg.refmap && entryMap.has(cfg.refmap)) {
            const rm = safeJsonParse(textDecoder.decode(entryMap.get(cfg.refmap)));
            if (rm && rm.mappings) {
              for (const [clsKey, methods] of Object.entries(rm.mappings)) {
                const s = new Set();
                if (methods && typeof methods === "object") {
                  for (const val of Object.values(methods)) {
                    if (typeof val === "string" && val.startsWith("L") && val.includes(";")) {
                      s.add(val.slice(1, val.indexOf(";")).replace(/\//g, "."));
                    }
                  }
                }
                refmapTargets.set(clsKey.replace(/\//g, "."), s);
              }
            }
          }
          for (const [side, key] of [["common", "mixins"], ["client", "client"], ["server", "server"]]) {
            for (const cls of cfg[key] || []) {
              const fqcn = pkg ? `${pkg}.${cls}` : cls;
              const targets = Array.from(refmapTargets.get(fqcn) || []).sort();
              for (const t of targets) addMixinTarget(t, `${jar.name}:${cls}`);
              jarInfo.mixins.push({ config: e.name, name: cls, side, targets });
            }
          }
        } else if (e.name.startsWith("assets/") || e.name.startsWith("data/")) {
          agg.ingestEntry(e.name, e.bytes, jar.name, false);
        }
      }

      if (jarInfo.mods.length || jarInfo.mixins.length) modpackMods.push(jarInfo);
    }

    // Build Materials
    const allMatIds = Array.from(
      new Set([...agg.matDefs.keys(), ...agg.matStats.keys(), ...agg.matTraits.keys()])
    ).sort();
    const traitToMaterials = new Map();
    const materials = [];

    for (const fullId of allMatIds) {
      const [ns, short] = fullId.split(":", 2);
      const [defData = {}, defFile = "", defOrig = ""] = agg.matDefs.get(fullId) || [];
      const [statsData = {}, statsFile = "", statsOrig = ""] = agg.matStats.get(fullId) || [];
      const [traitsData = {}, traitsFile = "", traitsOrig = ""] = agg.matTraits.get(fullId) || [];
      const origin = defOrig || statsOrig || traitsOrig || "unknown";

      const condSet = new Set();
      extractConditions(defData, condSet);
      extractConditions(statsData, condSet);
      extractConditions(traitsData, condSet);

      const rawStats = (statsData && statsData.stats) || {};
      const compactStats = {};
      for (const [k, v] of Object.entries(rawStats)) {
        if (v && typeof v === "object" && Object.keys(v).length > 0) compactStats[k] = v;
      }

      const linkedTraits = [];
      for (const t of (traitsData && traitsData.default) || []) {
        if (t && t.name) {
          linkedTraits.push({ slot: "default", name: t.name, level: t.level || 1 });
          if (!traitToMaterials.has(t.name)) traitToMaterials.set(t.name, []);
          traitToMaterials.get(t.name).push({ material: fullId, slot: "default", level: t.level || 1 });
        }
      }
      for (const [slotKey, list] of Object.entries((traitsData && traitsData.perStat) || {})) {
        if (Array.isArray(list)) {
          for (const t of list) {
            if (t && t.name) {
              linkedTraits.push({ slot: slotKey, name: t.name, level: t.level || 1 });
              if (!traitToMaterials.has(t.name)) traitToMaterials.set(t.name, []);
              traitToMaterials.get(t.name).push({ material: fullId, slot: slotKey, level: t.level || 1 });
            }
          }
        }
      }

      const langKey = `material.${ns}.${short}`;
      materials.push({
        id: short,
        namespace: ns,
        fullId,
        origin,
        nameZh: stripMc(agg.zhCn[langKey] || ""),
        nameEn: stripMc(agg.enUs[langKey] || ""),
        flavorZh: stripMc(agg.zhCn[`${langKey}.flavor`] || ""),
        encyclopediaZh: stripMc(agg.zhCn[`${langKey}.encyclopedia`] || ""),
        color: agg.matColors[fullId] || "",
        tier: defData.tier ?? null,
        sortOrder: defData.sortOrder ?? null,
        craftable: defData.craftable ?? null,
        hidden: Boolean(defData.hidden),
        conditions: Array.from(condSet).sort(),
        stats: compactStats,
        statTypes: Object.keys(compactStats),
        traits: linkedTraits,
        recipes: agg.materialRecipes.get(fullId) || [],
        files: { definition: defFile, stats: statsFile, traits: traitsFile },
      });
    }

    // Build Modifiers
    const baseJavaMods = new Map();
    if (baseData && Array.isArray(baseData.modifiers)) {
      for (const m of baseData.modifiers) {
        if (m.java) baseJavaMods.set(m.fullId, m.java);
      }
    }

    const langModIds = new Set();
    for (const ld of [agg.zhCn, agg.enUs]) {
      for (const k of Object.keys(ld)) {
        if (k.startsWith("modifier.")) {
          const segs = k.split(".");
          if (segs.length === 3 && segs[2] !== "flavor" && segs[2] !== "description") {
            langModIds.add(`${segs[1]}:${segs[2]}`);
          }
        }
      }
    }

    const allModIds = Array.from(
      new Set([
        ...baseJavaMods.keys(),
        ...agg.jsonModifiers.keys(),
        ...agg.modifierRecipes.keys(),
        ...traitToMaterials.keys(),
        ...agg.traitToTools.keys(),
        ...langModIds,
      ])
    ).sort();

    const modifiers = [];
    for (const fullId of allModIds) {
      if (!fullId.includes(":")) continue;
      const [ns, short] = fullId.split(":", 2);
      const jinfo = baseJavaMods.get(fullId) || null;
      const jsonInfo = agg.jsonModifiers.get(fullId) || null;
      const recipes = agg.modifierRecipes.get(fullId) || [];
      const usedMats = traitToMaterials.get(fullId) || [];
      const usedTools = agg.traitToTools.get(fullId) || [];

      let origin = "unknown";
      if (jinfo) origin = "workspace:tprt";
      else if (jsonInfo && jsonInfo.origin) origin = jsonInfo.origin;
      else if (recipes.length) origin = recipes[0].origin || "unknown";
      else if (usedMats.length) origin = `trait:${ns}`;

      const tagSet = new Set();
      if (jinfo) tagSet.add("Java");
      if (jsonInfo) tagSet.add("JSON");
      if (!jinfo && !jsonInfo) tagSet.add(ns !== "tprt" ? "外部/JAR词条" : "仅引用");
      if (usedMats.length) tagSet.add("材料特性");
      if (usedTools.length) tagSet.add("工具固有");
      for (const r of recipes) {
        if (!r.isSalvage) {
          const sKeys = Object.keys(r.slots || {});
          if (sKeys.length) sKeys.forEach((k) => tagSet.add(k));
          else tagSet.add("slotless");
        }
      }

      const langKey = `modifier.${ns}.${short}`;
      modifiers.push({
        id: short,
        namespace: ns,
        fullId,
        origin,
        nameZh: stripMc(agg.zhCn[langKey] || ""),
        nameEn: stripMc(agg.enUs[langKey] || ""),
        flavorZh: stripMc(agg.zhCn[`${langKey}.flavor`] || ""),
        descriptionZh: stripMc(agg.zhCn[`${langKey}.description`] || agg.enUs[`${langKey}.description`] || ""),
        color: agg.modColors[fullId] || "",
        kindTags: Array.from(tagSet).sort(),
        java: jinfo,
        json: jsonInfo,
        recipes,
        materials: usedMats,
        tools: usedTools,
      });
    }

    const mixinOverlaps = Array.from(mixinTargetMap.entries())
      .filter(([, owners]) => owners.length > 1)
      .sort((a, b) => a[0].localeCompare(b[0]))
      .map(([target, mixins]) => ({ target, mixins }));

    const namespaces = Array.from(
      new Set([...materials.map((m) => m.namespace), ...modifiers.map((m) => m.namespace)])
    ).sort();

    const baseArch = (baseData && baseData.architecture) || {};
    const baseStruct = (baseData && baseData.structure) || {
      totals: { files: 0, lines: 0, bytes: 0 },
      languages: [],
      languageColors: {},
      modules: [],
      topDirectories: [],
    };

    const diagnostics = [];
    for (const ov of mixinOverlaps) {
      diagnostics.push({
        severity: "info",
        category: "Mixin Overlap",
        target: ov.target,
        message: `目标类被 ${ov.mixins.length} 个 Mixin 共同注入: ${ov.mixins.slice(0, 5).join(", ")}`,
        file: "",
      });
    }
    if (baseData && Array.isArray(baseData.diagnostics)) {
      for (const d of baseData.diagnostics) {
        if (d.category !== "Mixin Overlap") diagnostics.push(d);
      }
    }

    return {
      generatedAt: new Date().toISOString(),
      repoRoot: (baseData && baseData.repoRoot) || "",
      projectName: `TPRT Atlas · ${collected.modpackName} (浏览器直读)`,
      scanScope: {
        modpackPath: `[浏览器目录] ${collected.modpackName}`,
        extraRepos: [],
        jarCount: collected.jars.length,
        jarNames: collected.jars.map((j) => j.name),
        namespaces,
      },
      structure: baseStruct,
      architecture: {
        jniBoundary: baseArch.jniBoundary || { symbols: [], matchedCount: 0, totalCount: 0 },
        mixins: baseArch.mixins || [],
        modpackMods: modpackMods.sort((a, b) => a.jarName.localeCompare(b.jarName)),
        mixinOverlaps,
        compatModules: baseArch.compatModules || [],
        tprtHooks: baseArch.tprtHooks || [],
        networkPackets: baseArch.networkPackets || [],
        damageTypes: baseArch.damageTypes || [],
        kubejsScripts,
      },
      materials,
      modifiers,
      diagnostics,
    };
  }

  const api = {
    parseZipEntries,
    parseModsToml,
    isWantedJarEntry,
    collectFromDirHandle,
    collectFromFileList,
    scanCollectedFiles,
  };

  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
  root.__TPRT_BROWSER_SCANNER__ = api;
})(typeof window !== "undefined" ? window : globalThis);
