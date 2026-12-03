(function () {
  "use strict";

  function createEmptyFallbackData() {
    return {
      generatedAt: "-",
      repoRoot: "",
      projectName: "TPRT & Modpack Developer Atlas",
      scanScope: { modpackPath: "", extraRepos: [], jarCount: 0, jarNames: [], namespaces: [] },
      structure: {
        totals: { files: 0, lines: 0, bytes: 0 },
        languages: [],
        languageColors: {},
        modules: [],
        topDirectories: [],
      },
      architecture: {
        jniBoundary: { javaFile: "", rustFile: "", symbols: [], matchedCount: 0, totalCount: 0 },
        mixins: [],
        modpackMods: [],
        mixinOverlaps: [],
        compatModules: [],
        tprtHooks: [],
        networkPackets: [],
        damageTypes: [],
        kubejsScripts: [],
      },
      materials: [],
      modifiers: [],
      diagnostics: [],
    };
  }

  let DATA = window.__TPRT_DATA__ || createEmptyFallbackData();

  const state = {
    activeTab: "arch",
    selectedModuleId: (DATA.structure.modules[0] && DATA.structure.modules[0].id) || null,
    selectedMaterialId: (DATA.materials[0] && DATA.materials[0].fullId) || null,
    selectedModifierId: (DATA.modifiers[0] && DATA.modifiers[0].fullId) || null,
    compareMaterialIds: [],
    serverAvailable: false,
  };

  const PART_LABELS = {
    "tconstruct:head": "头部 / 刀刃",
    "tconstruct:handle": "手柄",
    "tconstruct:binding": "绑定结",
    "tconstruct:limb": "弓臂",
    "tconstruct:grip": "握把",
    "tconstruct:bowstring": "弓弦",
    "tconstruct:repair_kit": "修补套件",
    "tconstruct:plating_helmet": "头盔护板",
    "tconstruct:plating_chestplate": "胸甲护板",
    "tconstruct:plating_leggings": "护腿护板",
    "tconstruct:plating_boots": "靴子护板",
    "tconstruct:plating_shield": "盾牌护板",
    "tconstruct:maille": "锁甲",
    "tconstruct:shield_core": "盾芯",
    "tconstruct:armor": "护甲（通用）",
    "tconstruct:melee_harvest": "近战 / 采掘（通用）",
    "tconstruct:ranged": "远程（通用）",
    "tconstruct:ammo": "弹药",
    "sakuratinker:charm_chain": "护符链",
    "sakuratinker:charm_core": "护符核心",
    "sakuratinker:charm_setting": "护符镶座",
    "sakuratinker:charm": "工匠护符",
    "sakuratinker:battle_flag": "战旗",
    "sakuratinker:book_mark": "魔导书签",
    "sakuratinker:manu_script": "魔导手稿",
    "sakuratinker:envelope": "魔导封皮",
    "sakuratinker:gutter": "书脊",
    "sakuratinker:tinker_spell_book": "工匠魔导书",
    "sakuratinker:tinker_dark_wand": "暗黑魔杖",
    "sakuratinker:alchemical_gloves": "炼金手套",
    "sakuratinker:laser_gun": "激光枪",
    "sakuratinker:range_core": "激光射程核心",
    "sakuratinker:first_fractal": "初分形",
    "sakuratinker:yo_yo": "溜溜球",
    "sakuratinker:range": "远程武器",
    "sakuratinker:revolver": "左轮手枪",
    "sakuratinker:tinker_arrow": "工匠箭矢",
  };

  const STAT_LABELS = {
    durability: "耐久",
    melee_attack: "攻击伤害",
    melee_damage: "近战伤害",
    melee_speed: "攻击速度",
    mining_speed: "挖掘速度",
    mining_tier: "挖掘等级",
    draw_speed: "拉弓速度",
    velocity: "箭矢初速",
    accuracy: "精准度",
    armor: "护甲值",
    toughness: "盔甲韧性",
    knockback_resistance: "击退抗性",
    health: "最大生命",
    damage: "伤害加成",
    arrow_damage: "箭矢伤害",
    movement_speed: "移动速度",
    percent_bonus: "法术百分比加成",
    spell_slot: "法术槽位",
    cast_time_reduce: "咏唱缩减",
    mana_reduce: "法力消耗缩减",
    mana_regen: "法力回复",
    mana_value: "最大法力",
    spell_damage: "法术伤害",
    school_bonus: "学派加成",
    range: "射程",
  };

  let MODIFIER_BY_ID = {};
  function rebuildLookupMaps() {
    MODIFIER_BY_ID = Object.fromEntries((DATA.modifiers || []).map((m) => [m.fullId, m]));
  }
  rebuildLookupMaps();

  function formatStatValue(val) {
    if (val === null || val === undefined) return '<span class="muted">-</span>';
    if (Array.isArray(val)) {
      return `<div class="sub-kv-list">${val.map((x) => `<span class="sub-kv-pill">${esc(typeof x === "object" ? JSON.stringify(x) : x)}</span>`).join("")}</div>`;
    }
    if (typeof val === "object") {
      const entries = Object.entries(val);
      if (!entries.length) return '<span class="muted">{}</span>';
      return `<div class="sub-kv-list">${entries
        .map(([k, v]) => {
          const shortKey = k.includes(":") ? k.split(":", 2)[1] : k;
          const formattedV = typeof v === "number" && Math.abs(v) <= 2 ? `${(v * 100).toFixed(0)}%` : v;
          return `<span class="sub-kv-pill" title="${esc(k)}">${esc(shortKey)}: ${esc(formattedV)}</span>`;
        })
        .join("")}</div>`;
    }
    if (typeof val === "string" && val.includes(":")) {
      return `<span title="${esc(val)}">${esc(val.split(":", 2)[1])}</span>`;
    }
    return esc(val);
  }

  function formatSlots(slots) {
    if (!slots || typeof slots !== "object") return '<span class="muted">无槽位消耗</span>';
    const entries = Object.entries(slots);
    if (!entries.length) return '<span class="badge">slotless</span>';
    return entries.map(([k, v]) => `<span class="badge info">${esc(k)} ×${esc(v)}</span>`).join(" ");
  }

  // ===== Utilities =====
  function esc(str) {
    return String(str ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function showToast(msg) {
    const el = document.getElementById("toast");
    el.textContent = msg;
    el.classList.add("show");
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(() => el.classList.remove("show"), 1600);
  }

  window.__copyPath = function (relPath) {
    const text = relPath;
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(() => showToast("已复制: " + text));
    } else {
      showToast(text);
    }
  };

  function fileRefHtml(relPath) {
    if (!relPath) return '<span class="muted">-</span>';
    const isJarEntry = relPath.includes("!/");
    const copyBtn = `<button class="btn" style="padding:1px 5px;font-size:10px" onclick="window.__copyPath('${esc(relPath).replace(/'/g, "\\'")}')">复制</button>`;
    if (isJarEntry) {
      return `<span class="file-actions"><code class="file-link">${esc(relPath)}</code>${copyBtn}</span>`;
    }
    const full = DATA.repoRoot.replace(/\/+$/, "") + "/" + relPath.replace(/^\/+/, "");
    const vscodeUri = "vscode://file/" + encodeURI(full);
    return `<span class="file-actions">
      <a class="file-link" href="${esc(vscodeUri)}" title="在 VS Code 中打开">${esc(relPath)}</a>
      ${copyBtn}
    </span>`;
  }

  function switchTab(tabId) {
    state.activeTab = tabId;
    document.querySelectorAll(".tab").forEach((b) => {
      b.classList.toggle("active", b.dataset.tab === tabId);
    });
    document.querySelectorAll(".panel").forEach((p) => {
      p.classList.toggle("active", p.id === "tab-" + tabId);
    });
  }

  window.__jumpToMaterial = function (matId) {
    switchTab("materials");
    const hit = DATA.materials.find((m) => m.fullId === matId || m.id === matId);
    state.selectedMaterialId = hit ? hit.fullId : matId;
    renderMaterialsList();
    renderMaterialDetail();
  };

  window.__jumpToModifier = function (fullId) {
    switchTab("modifiers");
    state.selectedModifierId = fullId;
    renderModifiersList();
    renderModifierDetail();
  };

  // ===== Header & Tabs =====
  function renderHeaderMeta() {
    const scanScope = DATA.scanScope || { jarCount: 0, namespaces: [] };
    document.getElementById("project-title").textContent = DATA.projectName || "Developer Atlas";
    const mpLabel = scanScope.modpackPath ? ` · ${scanScope.modpackPath}` : "";
    document.getElementById("generated-meta").textContent =
      `${scanScope.jarCount || 0} JAR · ${(scanScope.namespaces || []).length} NS${mpLabel}`;
    document.getElementById("pill-mods").textContent = (DATA.architecture.modpackMods || []).length;
    document.getElementById("pill-materials").textContent = DATA.materials.length;
    document.getElementById("pill-modifiers").textContent = DATA.modifiers.length;
    document.getElementById("pill-diagnostics").textContent = DATA.diagnostics.length;
  }

  document.getElementById("nav-tabs").addEventListener("click", (e) => {
    const btn = e.target.closest(".tab");
    if (btn) switchTab(btn.dataset.tab);
  });

  // Global search shortcuts
  const globalSearch = document.getElementById("global-search");
  window.addEventListener("keydown", (e) => {
    if ((e.key === "/" || (e.ctrlKey && e.key.toLowerCase() === "k")) && document.activeElement !== globalSearch) {
      if (document.activeElement.tagName !== "INPUT") {
        e.preventDefault();
        globalSearch.focus();
      }
    }
  });
  globalSearch.addEventListener("input", () => {
    const q = globalSearch.value.trim();
    if (!q) return;
    const ql = q.toLowerCase();
    const matMatch = DATA.materials.find(
      (m) => m.fullId.toLowerCase().includes(ql) || m.id.toLowerCase().includes(ql) || (m.nameZh && m.nameZh.includes(q)) || (m.nameEn && m.nameEn.toLowerCase().includes(ql))
    );
    const modMatch = DATA.modifiers.find(
      (m) => m.fullId.toLowerCase().includes(ql) || (m.nameZh && m.nameZh.includes(q)) || (m.nameEn && m.nameEn.toLowerCase().includes(ql))
    );
    if (state.activeTab === "materials" || (matMatch && !modMatch)) {
      document.getElementById("mat-search").value = q;
      if (matMatch) state.selectedMaterialId = matMatch.fullId;
      renderMaterialsList();
      renderMaterialDetail();
    } else if (modMatch) {
      document.getElementById("mod-search").value = q;
      state.selectedModifierId = modMatch.fullId;
      renderModifiersList();
      renderModifierDetail();
    }
  });

  // ===== TAB 1: ARCHITECTURE & LANGUAGE =====
  function renderArchitectureTab() {
    const st = DATA.structure;
    const arch = DATA.architecture;
    const scope = DATA.scanScope || { jarCount: 0, namespaces: [] };
    const colors = st.languageColors || {};

    const kpis = [
      { label: "扫描文件总数", val: st.totals.files.toLocaleString() },
      { label: "文本代码总行", val: st.totals.lines.toLocaleString() },
      { label: "语言种类", val: st.languages.filter((l) => l.name !== "Assets/Binary").length },
      { label: "逻辑模块 / JAR", val: `${st.modules.length} / ${scope.jarCount || 0}` },
      { label: "JNI 边界对齐", val: `${arch.jniBoundary.matchedCount}/${arch.jniBoundary.totalCount}` },
      { label: `材料 / 词条 (${(scope.namespaces || []).length} NS)`, val: `${DATA.materials.length} / ${DATA.modifiers.length}` },
    ];
    document.getElementById("kpi-row").innerHTML = kpis
      .map((k) => `<div class="kpi"><div class="kpi-label">${esc(k.label)}</div><div class="kpi-val">${esc(k.val)}</div></div>`)
      .join("");

    const totalLines = Math.max(1, st.totals.lines);
    const codeLangs = st.languages.filter((l) => l.lines > 0);
    document.getElementById("lang-bar").innerHTML = codeLangs
      .map((l) => {
        const pct = Math.max(0.5, (l.lines / totalLines) * 100);
        const color = colors[l.name] || "#64748b";
        return `<div class="lang-seg" style="width:${pct.toFixed(2)}%;background:${color}" title="${esc(l.name)}: ${l.lines.toLocaleString()} 行 (${l.files} 文件)"></div>`;
      })
      .join("");

    document.getElementById("lang-legend").innerHTML = st.languages
      .map((l) => {
        const color = colors[l.name] || "#64748b";
        const pct = l.lines > 0 ? ((l.lines / totalLines) * 100).toFixed(1) + "%" : "二进制";
        return `<span class="lang-item"><span class="dot" style="background:${color}"></span><b>${esc(l.name)}</b> <span class="muted">${l.files} 文件 · ${l.lines.toLocaleString()} 行 (${pct})</span></span>`;
      })
      .join("");

    renderArchGraph();
    renderModuleInspector();
    renderDirectoryTreemap();
  }

  function renderArchGraph() {
    const svg = document.getElementById("arch-graph");
    const mods = DATA.structure.modules;
    const colors = DATA.structure.languageColors || {};

    const colGroups = [
      ["native", "bytecode", "tooling"],
      ["core", "compat", "misc"],
      ["gameplay", "client", "data"],
    ];
    const colTitles = ["NATIVE / BYTECODE", "CORE / COMPAT", "GAMEPLAY / CLIENT / DATA"];
    const colX = [28, 360, 692];
    const colY = [42, 42, 42];
    const nodes = {};

    colGroups.forEach((layers, cIdx) => {
      layers.forEach((layer) => {
        mods
          .filter((m) => (m.layer || "misc") === layer)
          .forEach((m) => {
            nodes[m.id] = {
              mod: m,
              col: cIdx,
              x: colX[cIdx],
              y: colY[cIdx],
              w: 240,
              h: 68,
            };
            colY[cIdx] += 90;
          });
      });
    });
    const maxSvgH = Math.max(420, ...colY) + 14;
    svg.setAttribute("viewBox", `0 0 960 ${maxSvgH}`);

    let defs = `<defs>
      <marker id="arrow-dim" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1.5 L 10 5 L 0 8.5 z" fill="#484f58"/></marker>
      <marker id="arrow-on" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1.5 L 10 5 L 0 8.5 z" fill="#58a6ff"/></marker>
    </defs>`;

    let colHeaderSvg = colTitles
      .map((t, i) => `<text x="${colX[i]}" y="24" fill="#6e7681" font-size="10" font-weight="600" font-family="monospace">${esc(t)}</text>`)
      .join("");

    let edgesSvg = "";
    mods.forEach((m) => {
      const from = nodes[m.id];
      if (!from || !m.interfaces) return;
      m.interfaces.forEach((iface) => {
        const to = nodes[iface.target];
        if (!to) return;
        let x1;
        let x2;
        let d;
        const y1 = from.y + from.h / 2;
        const y2 = to.y + to.h / 2;
        if (from.col < to.col) {
          x1 = from.x + from.w;
          x2 = to.x;
          const dx = Math.max(32, Math.abs(x2 - x1) * 0.45);
          d = `M ${x1} ${y1} C ${x1 + dx} ${y1}, ${x2 - dx} ${y2}, ${x2} ${y2}`;
        } else if (from.col > to.col) {
          x1 = from.x;
          x2 = to.x + to.w;
          const dx = Math.max(32, Math.abs(x2 - x1) * 0.45);
          d = `M ${x1} ${y1} C ${x1 - dx} ${y1}, ${x2 + dx} ${y2}, ${x2} ${y2}`;
        } else {
          x1 = from.x + from.w;
          x2 = to.x + to.w;
          d = `M ${x1} ${y1} C ${x1 + 38} ${y1}, ${x2 + 38} ${y2}, ${x2} ${y2}`;
        }
        const mx = (x1 + x2) / 2 + (from.col === to.col ? 28 : 0);
        const my = (y1 + y2) / 2;
        const active = state.selectedModuleId === m.id || state.selectedModuleId === iface.target;
        const stroke = active ? "#58a6ff" : "#30363d";
        edgesSvg += `<path d="${d}" fill="none" stroke="${stroke}" stroke-width="${active ? 1.8 : 1}" marker-end="url(#${active ? "arrow-on" : "arrow-dim"})"/>`;
        if (active) {
          const lbl = String(iface.kind || "").slice(0, 18);
          const pw = Math.max(44, lbl.length * 6.2 + 12);
          edgesSvg += `<rect x="${mx - pw / 2}" y="${my - 8}" width="${pw}" height="15" rx="3" fill="#0d1117" stroke="#30363d" stroke-width="1"/>`;
          edgesSvg += `<text x="${mx}" y="${my + 3}" fill="#79c0ff" font-size="9.5" font-family="monospace" text-anchor="middle">${esc(lbl)}</text>`;
        }
      });
    });

    let nodesSvg = "";
    Object.values(nodes).forEach((n) => {
      const m = n.mod;
      const isSel = state.selectedModuleId === m.id;
      const langColor = colors[m.primaryLanguage] || "#6e7681";
      const titleText = m.name.length > 18 ? m.name.slice(0, 17) + "…" : m.name;
      nodesSvg += `
        <g class="arch-node" data-mod-id="${esc(m.id)}" style="cursor:pointer">
          <title>${esc(m.name)} (${esc(m.primaryLanguage)})</title>
          <rect x="${n.x}" y="${n.y}" width="${n.w}" height="${n.h}" rx="4"
                fill="${isSel ? "#1c2128" : "#161b22"}"
                stroke="${isSel ? "#58a6ff" : "#30363d"}" stroke-width="${isSel ? 1.5 : 1}"/>
          <rect x="${n.x}" y="${n.y}" width="3" height="${n.h}" fill="${langColor}"/>
          <text x="${n.x + 12}" y="${n.y + 23}" fill="#e6edf3" font-size="12" font-weight="600">${esc(titleText)}</text>
          <text x="${n.x + 12}" y="${n.y + 42}" fill="${langColor}" font-size="10.5" font-family="monospace">${esc(m.primaryLanguage)} · ${m.files} files</text>
          <text x="${n.x + 12}" y="${n.y + 57}" fill="#8b949e" font-size="10" font-family="monospace">${m.lines.toLocaleString()} lines · ${esc(m.layer)}</text>
        </g>`;
    });

    svg.innerHTML = defs + colHeaderSvg + edgesSvg + nodesSvg;
    svg.querySelectorAll(".arch-node").forEach((g) => {
      g.addEventListener("click", () => {
        state.selectedModuleId = g.dataset.modId;
        renderArchGraph();
        renderModuleInspector();
      });
    });
  }

  function renderModuleInspector() {
    const body = document.getElementById("module-inspector-body");
    const mod = DATA.structure.modules.find((m) => m.id === state.selectedModuleId);
    if (!mod) {
      body.innerHTML = '<p class="muted">请选择模块。</p>';
      return;
    }
    const colors = DATA.structure.languageColors || {};
    const langBadges = (mod.languages || [])
      .map((l) => `<span class="chip"><span class="dot" style="background:${colors[l.name] || "#64748b"}"></span>${esc(l.name)}: ${l.files}f / ${l.lines}L</span>`)
      .join("");

    const ifaces = (mod.interfaces || [])
      .map((i) => `<div class="kv-box"><b>${esc(i.kind)}</b> → <code>${esc(i.target)}</code><div class="muted" style="margin-top:2px">${esc(i.detail)}</div></div>`)
      .join("");

    const samples = (mod.sampleFiles || [])
      .slice(0, 18)
      .map((f) => `<tr><td>${fileRefHtml(f.path)}</td><td>${esc(f.lang)}</td><td>${f.lines}</td></tr>`)
      .join("");

    body.innerHTML = `
      <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
        <h3 style="margin:0;font-size:15px">${esc(mod.name)}</h3>
        <span class="badge info">${esc(mod.primaryLanguage)}</span>
      </div>
      <p style="margin:6px 0 10px;color:var(--muted)">${esc(mod.role)}</p>
      <div class="section-title">语言构成</div>
      <div class="chip-grid">${langBadges || '<span class="muted">无文本文件</span>'}</div>
      ${ifaces ? `<div class="section-title">对外接口与边界</div><div class="kv-grid">${ifaces}</div>` : ""}
      <div class="section-title">核心文件抽样（共 ${mod.files} 个文件）</div>
      <div class="table-scroll" style="max-height:240px">
        <table class="data-table">
          <thead><tr><th>文件路径</th><th>语言</th><th>行数</th></tr></thead>
          <tbody>${samples}</tbody>
        </table>
      </div>
    `;
  }

  function renderDirectoryTreemap() {
    const svg = document.getElementById("dir-treemap");
    const dirs = DATA.structure.topDirectories.filter((d) => d.lines > 0).slice(0, 18);
    const colors = DATA.structure.languageColors || {};

    const W = 960;
    const rowH = 138;
    let defs = "<defs>";
    let tiles = "";
    const mid = Math.ceil(dirs.length / 2);
    const rows = [dirs.slice(0, mid), dirs.slice(mid)];
    let tileIdx = 0;
    rows.forEach((row, rIdx) => {
      const rowTotal = Math.max(1, row.reduce((a, b) => a + b.lines, 0));
      let curX = 0;
      const curY = rIdx * (rowH + 2);
      row.forEach((d) => {
        const rw = (d.lines / rowTotal) * W;
        const c = colors[d.topLang] || "#6e7681";
        const w = Math.max(2, rw - 2);
        const h = rowH - 2;
        const clipId = `tm-c-${tileIdx++}`;
        defs += `<clipPath id="${clipId}"><rect x="${curX + 1}" y="${curY + 1}" width="${w}" height="${h}"/></clipPath>`;
        tiles += `<g clip-path="url(#${clipId})">
          <rect x="${curX + 1}" y="${curY + 1}" width="${w}" height="${h}"
                fill="${c}" fill-opacity="0.22" stroke="#0d1117" stroke-width="1"/>
          ${rw > 56 ? `<text x="${curX + 8}" y="${curY + 20}" fill="#e6edf3" font-size="11" font-weight="600" font-family="monospace">${esc(d.path.split("/").slice(-1)[0])}</text>
          <text x="${curX + 8}" y="${curY + 36}" fill="#8b949e" font-size="10" font-family="monospace">${d.lines.toLocaleString()}L · ${esc(d.topLang)}</text>` : ""}
          <title>${esc(d.path)}: ${d.lines} 行, ${d.files} 文件 (${d.topLang})</title>
        </g>`;
        curX += rw;
      });
    });
    defs += "</defs>";
    svg.innerHTML = defs + tiles;
  }

  // ===== TAB 2: BOUNDARIES =====
  function renderBoundariesTab() {
    const arch = DATA.architecture;
    const jni = arch.jniBoundary;
    const badge = document.getElementById("jni-status-badge");
    const allMatched = jni.matchedCount === jni.totalCount;
    badge.textContent = `${jni.matchedCount}/${jni.totalCount} ${allMatched ? "MATCHED" : "MISMATCH"}`;
    badge.className = "badge " + (allMatched ? "ok" : "error");

    document.querySelector("#jni-table tbody").innerHTML = jni.symbols
      .map((s) => `<tr>
        <td><code>${esc(s.symbol)}</code></td>
        <td>${s.inJava ? '<span class="badge ok">YES</span>' : '<span class="badge error">NO</span>'}</td>
        <td>${s.inRust ? '<span class="badge ok">YES</span>' : '<span class="badge error">NO</span>'}</td>
        <td>${s.matched ? '<span class="badge ok">对齐</span>' : '<span class="badge error">缺失</span>'}</td>
      </tr>`)
      .join("");

    document.querySelector("#mixin-table tbody").innerHTML = arch.mixins
      .map((m) => `<tr>
        <td><code>${esc(m.name)}</code></td>
        <td><span class="badge info">${esc(m.side)}</span></td>
        <td><code>${esc(m.targets.join(", "))}</code></td>
        <td>${m.injectMethods.map((im) => `<code>${esc(im)}</code>`).join(" ") || '<span class="muted">-</span>'}</td>
        <td>${fileRefHtml(m.file)}</td>
      </tr>`)
      .join("");

    document.getElementById("compat-list").innerHTML = arch.compatModules
      .map((c) => `<div class="chip"><b>${esc(c.name)}</b> <span class="muted">${c.fileCount} Java files</span>${c.hasModifiers ? '<span class="badge ok">含词条</span>' : ""}</div>`)
      .join("");

    const kubejs = arch.kubejsScripts || [];
    document.getElementById("internal-buses").innerHTML = `
      <div class="section-title">TprtHooks (${arch.tprtHooks.length})</div>
      <div class="chip-grid">${arch.tprtHooks.map((h) => `<span class="chip"><code>${esc(h)}</code></span>`).join("")}</div>
      <div class="section-title">PacketHandler 网络包 (${arch.networkPackets.length})</div>
      <div class="chip-grid">${arch.networkPackets.map((p) => `<span class="chip"><code>${esc(p)}</code></span>`).join("")}</div>
      <div class="section-title">自定义伤害类型 (${arch.damageTypes.length})</div>
      <div class="chip-grid">${arch.damageTypes.map((d) => `<span class="chip"><code>tprt:${esc(d)}</code></span>`).join("")}</div>
      ${kubejs.length ? `<div class="section-title">KubeJS 脚本 (${kubejs.length})</div>
      <div class="chip-grid">${kubejs.map((k) => `<span class="chip">${fileRefHtml(k.file)} <span class="muted">${k.lines}L</span></span>`).join("")}</div>` : ""}
    `;

    const modpackMods = arch.modpackMods || [];
    const modRows = [];
    modpackMods.forEach((jar) => {
      const mods = jar.mods && jar.mods.length ? jar.mods : [{ modId: "-", displayName: jar.jarName, version: "-" }];
      const mixinCnt = (jar.mixins || []).length;
      mods.forEach((m) => {
        modRows.push(`<tr>
          <td><span class="badge info">${esc(m.modId)}</span></td>
          <td>${esc(m.displayName || "-")}</td>
          <td><code>${esc(m.version || "-")}</code></td>
          <td><span class="badge">${mixinCnt}</span></td>
          <td><code>${esc(jar.jarName)}</code></td>
        </tr>`);
      });
    });
    document.querySelector("#modpack-mods-table tbody").innerHTML = modRows.length
      ? modRows.join("")
      : '<tr><td colspan="5" class="muted">未扫描到外部 Mod JAR。</td></tr>';

    const overlaps = arch.mixinOverlaps || [];
    document.getElementById("mixin-overlaps-body").innerHTML = overlaps.length
      ? overlaps
          .map((o) => `<div class="kv-box" style="margin-bottom:8px">
            <div><b>Target:</b> <code>${esc(o.target)}</code> <span class="badge warn">${(o.mixins || []).length} 个 Mixin 注入</span></div>
            <div class="chip-grid" style="margin-top:6px">
              ${(o.mixins || [])
                .map((mx) => {
                  if (typeof mx === "string") {
                    const idx = mx.indexOf(":");
                    const owner = idx > 0 ? mx.slice(0, idx) : "";
                    const cls = idx > 0 ? mx.slice(idx + 1) : mx;
                    return `<span class="chip">${owner ? `<b>${esc(owner)}</b> · ` : ""}<code>${esc(cls)}</code></span>`;
                  }
                  return `<span class="chip"><b>${esc(mx.config || "")}</b> · <code>${esc(mx.name || "")}</code> <span class="badge info">${esc(mx.side || "")}</span></span>`;
                })
                .join("")}
            </div>
          </div>`)
          .join("")
      : '<p class="muted">未检测到跨 Mod 针对同一 Target 类的重叠 Mixin。</p>';
  }

  function populateSelectOptions(selId, values, formatter) {
    const sel = document.getElementById(selId);
    const prev = sel.value;
    sel.length = 1; // keep default "全部..." first option
    values.forEach((v) => {
      const opt = document.createElement("option");
      opt.value = String(v);
      opt.textContent = formatter ? formatter(v) : String(v);
      sel.appendChild(opt);
    });
    if (prev && values.map(String).includes(prev)) {
      sel.value = prev;
    } else {
      sel.value = "";
    }
  }

  // ===== TAB 3: MATERIALS =====
  function populateMaterialFilters() {
    const namespaces = Array.from(new Set(DATA.materials.map((m) => m.namespace).filter(Boolean))).sort();
    populateSelectOptions("mat-ns-filter", namespaces);

    const tiers = Array.from(new Set(DATA.materials.map((m) => m.tier).filter((t) => t !== null && t !== undefined))).sort((a, b) => a - b);
    populateSelectOptions("mat-tier-filter", tiers, (t) => "Tier " + t);

    const statTypes = Array.from(new Set(DATA.materials.flatMap((m) => m.statTypes || []))).sort();
    populateSelectOptions("mat-stat-filter", statTypes);
  }

  function initMaterialFilters() {
    populateMaterialFilters();

    ["mat-search", "mat-ns-filter", "mat-tier-filter", "mat-visibility-filter", "mat-stat-filter"].forEach((id) => {
      document.getElementById(id).addEventListener("input", renderMaterialsList);
      document.getElementById(id).addEventListener("change", renderMaterialsList);
    });

    document.getElementById("clear-compare-btn").addEventListener("click", () => {
      state.compareMaterialIds = [];
      renderMaterialsList();
      renderMaterialCompare();
    });
    document.getElementById("compare-part-select").addEventListener("change", renderMaterialCompare);
  }

  function getFilteredMaterials() {
    const q = document.getElementById("mat-search").value.trim().toLowerCase();
    const ns = document.getElementById("mat-ns-filter").value;
    const tier = document.getElementById("mat-tier-filter").value;
    const vis = document.getElementById("mat-visibility-filter").value;
    const stat = document.getElementById("mat-stat-filter").value;

    return DATA.materials.filter((m) => {
      if (ns && m.namespace !== ns) return false;
      if (tier && String(m.tier) !== tier) return false;
      if (vis === "visible" && m.hidden) return false;
      if (vis === "hidden" && !m.hidden) return false;
      if (vis === "craftable" && !m.craftable) return false;
      if (stat && !(m.statTypes || []).includes(stat)) return false;
      if (q) {
        const hay = `${m.fullId} ${m.id} ${m.origin || ""} ${m.nameZh} ${m.nameEn} ${(m.traits || []).map((t) => t.name).join(" ")}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }

  window.__toggleCompareMaterial = function (e, fullId) {
    e.stopPropagation();
    const idx = state.compareMaterialIds.indexOf(fullId);
    if (idx >= 0) {
      state.compareMaterialIds.splice(idx, 1);
    } else if (state.compareMaterialIds.length < 4) {
      state.compareMaterialIds.push(fullId);
    } else {
      showToast("最多同时对比 4 种材料");
      return;
    }
    renderMaterialsList();
    renderMaterialCompare();
  };

  function renderMaterialsList() {
    const items = getFilteredMaterials();
    const el = document.getElementById("material-list");
    document.getElementById("compare-count").textContent = state.compareMaterialIds.length;

    if (!items.length) {
      el.innerHTML = '<div style="padding:16px" class="muted">没有匹配的材料。</div>';
      return;
    }

    el.innerHTML = items
      .map((m) => {
        const sel = state.selectedMaterialId === m.fullId ? "selected" : "";
        const inCmp = state.compareMaterialIds.includes(m.fullId);
        const swatch = m.color ? `<span class="dot" style="background:${esc(m.color)}"></span>` : "";
        return `<div class="list-item ${sel}" data-mat-id="${esc(m.fullId)}">
          <div>
            <div class="item-title">${swatch}${esc(m.nameZh || m.id)} ${m.hidden ? '<span class="badge warn">隐藏</span>' : ""}</div>
            <div class="item-sub">${esc(m.fullId)} · T${m.tier ?? "?"} · ${(m.traits || []).length} 特性 · ${esc(m.origin || m.namespace)}</div>
          </div>
          <button class="btn" style="padding:2px 7px;font-size:11px;${inCmp ? "border-color:#34d399;color:#34d399" : ""}" onclick="window.__toggleCompareMaterial(event, '${esc(m.fullId)}')">${inCmp ? "已选" : "+对比"}</button>
        </div>`;
      })
      .join("");

    el.querySelectorAll(".list-item").forEach((row) => {
      row.addEventListener("click", () => {
        state.selectedMaterialId = row.dataset.matId;
        renderMaterialsList();
        renderMaterialDetail();
      });
    });
  }

  function renderMaterialCompare() {
    const card = document.getElementById("mat-compare-card");
    const cmpIds = state.compareMaterialIds;
    document.getElementById("compare-count").textContent = cmpIds.length;
    if (cmpIds.length < 2) {
      card.style.display = "none";
      return;
    }
    card.style.display = "block";

    const mats = cmpIds.map((id) => DATA.materials.find((m) => m.fullId === id || m.id === id)).filter(Boolean);
    const commonParts = Array.from(new Set(mats.flatMap((m) => m.statTypes || []))).sort();
    const partSel = document.getElementById("compare-part-select");
    const prevPart = partSel.value;
    partSel.innerHTML = commonParts.map((p) => `<option value="${esc(p)}">${esc(p)}</option>`).join("");
    const activePart = commonParts.includes(prevPart) ? prevPart : commonParts[0] || "";
    partSel.value = activePart;

    const metricKeys = Array.from(new Set(mats.flatMap((m) => Object.keys((m.stats && m.stats[activePart]) || {}))));
    const numericMetrics = metricKeys.filter((k) => mats.some((m) => typeof ((m.stats[activePart] || {})[k]) === "number"));

    let html = "";
    numericMetrics.forEach((metric) => {
      const maxVal = Math.max(0.0001, ...mats.map((m) => Number((m.stats[activePart] || {})[metric]) || 0));
      html += `<div class="section-title">${esc(STAT_LABELS[metric] ? `${STAT_LABELS[metric]} (${metric})` : metric)}</div>`;
      mats.forEach((m) => {
        const val = (m.stats[activePart] || {})[metric];
        const num = typeof val === "number" ? val : 0;
        const pct = Math.min(100, (num / maxVal) * 100);
        html += `<div class="stat-bar-row">
          <span>${esc(m.nameZh || m.id)} <span class="muted">(${esc(m.namespace)})</span></span>
          <div class="stat-bar-track"><div class="stat-bar-fill" style="width:${pct.toFixed(1)}%;background:${esc(m.color || "#6ec6ff")}"></div></div>
          <code>${val !== undefined ? esc(val) : "-"}</code>
        </div>`;
      });
    });

    document.getElementById("mat-compare-body").innerHTML = html || '<p class="muted">该部位无数值型对比字段。</p>';
  }

  function renderMaterialDetail() {
    const pane = document.getElementById("material-detail");
    const m = DATA.materials.find((item) => item.fullId === state.selectedMaterialId || item.id === state.selectedMaterialId);
    if (!m) {
      pane.innerHTML = '<p class="muted">请选择材料。</p>';
      return;
    }

    const traitChips = (m.traits || [])
      .map((t) => {
        const modMeta = MODIFIER_BY_ID[t.name];
        const modLabel = modMeta && modMeta.nameZh ? `${modMeta.nameZh} (${t.name})` : t.name;
        const slotLabel = PART_LABELS[t.slot] || t.slot;
        const clickable = modMeta ? `clickable" onclick="window.__jumpToModifier('${esc(t.name)}')` : '"';
        return `<span class="chip ${clickable}" title="${esc(t.slot)} -> ${esc(t.name)}"><code>${esc(slotLabel)}</code> → <b>${esc(modLabel)}</b> Lv.${t.level}</span>`;
      })
      .join("");

    const statsBlocks = Object.entries(m.stats || {})
      .map(([part, vals]) => {
        const partLabel = PART_LABELS[part] || part;
        const rows = Object.entries(vals)
          .map(([k, v]) => {
            const keyLabel = STAT_LABELS[k] || k;
            return `<div class="stat-row"><span class="stat-key" title="${esc(k)}">${esc(keyLabel)}</span><span class="stat-val">${formatStatValue(v)}</span></div>`;
          })
          .join("");
        return `<div class="kv-box">
          <div class="part-card-head">
            <span class="part-title">${esc(partLabel)}</span>
            <span class="part-id">${esc(part)}</span>
          </div>
          <div class="stat-rows">${rows}</div>
        </div>`;
      })
      .join("");

    const recipesHtml = (m.recipes || [])
      .map((r) => `<tr><td><code>${esc(r.type)}</code>${r.origin ? ` <span class="badge">${esc(r.origin)}</span>` : ""}</td><td>${(r.conditions || []).join(", ") || "-"}</td><td>${fileRefHtml(r.file)}</td></tr>`)
      .join("");

    pane.innerHTML = `
      <div class="detail-hero">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
          <div style="display:flex;align-items:center;gap:10px">
            ${m.color ? `<span class="dot" style="width:15px;height:15px;background:${esc(m.color)}"></span>` : ""}
            <h2 style="margin:0;font-size:18px">${esc(m.nameZh || m.id)} <span class="muted" style="font-weight:400;font-size:14px">(${esc(m.nameEn || "-")})</span></h2>
          </div>
          <div class="chip-grid">
            <span class="badge info">${esc(m.fullId)}</span>
            <span class="badge">${esc(m.origin || m.namespace)}</span>
            <span class="badge">Tier ${m.tier ?? "?"}</span>
            ${m.craftable ? '<span class="badge ok">Craftable</span>' : '<span class="badge">Non-craftable</span>'}
            ${m.hidden ? '<span class="badge warn">Hidden</span>' : ""}
          </div>
        </div>
        ${m.flavorZh ? `<div class="flavor-quote" ${m.color ? `style="border-left-color:${esc(m.color)}"` : ""}>“${esc(m.flavorZh)}”</div>` : ""}
        ${m.encyclopediaZh ? `<p class="muted" style="margin:6px 0 0">${esc(m.encyclopediaZh)}</p>` : ""}
      </div>
      ${m.conditions && m.conditions.length ? `<div class="section-title">前置联动模组</div><div class="chip-grid">${m.conditions.map((c) => `<span class="badge info">${esc(c)}</span>`).join("")}</div>` : ""}

      <div class="section-title">绑定特性 (${(m.traits || []).length}) —— 点击已收录词条可跨 Mod 跳转</div>
      <div class="chip-grid">${traitChips || '<span class="muted">无特性</span>'}</div>

      <div class="section-title">部位属性 (${Object.keys(m.stats || {}).length} 个部位)</div>
      <div class="kv-grid">${statsBlocks || '<span class="muted">无数值属性</span>'}</div>

      <div class="section-title">数据文件定位</div>
      <div class="chip-grid">
        ${m.files.definition ? `<span class="chip">Definition: ${fileRefHtml(m.files.definition)}</span>` : ""}
        ${m.files.stats ? `<span class="chip">Stats: ${fileRefHtml(m.files.stats)}</span>` : ""}
        ${m.files.traits ? `<span class="chip">Traits: ${fileRefHtml(m.files.traits)}</span>` : ""}
      </div>

      ${recipesHtml ? `<div class="section-title">材料配方 (${m.recipes.length})</div><table class="data-table"><thead><tr><th>类型</th><th>条件</th><th>文件</th></tr></thead><tbody>${recipesHtml}</tbody></table>` : ""}
    `;
  }

  // ===== TAB 4: MODIFIERS =====
  function populateModifierFilters() {
    const namespaces = Array.from(new Set(DATA.modifiers.map((m) => m.namespace).filter(Boolean))).sort();
    populateSelectOptions("mod-ns-filter", namespaces);

    const tags = Array.from(new Set(DATA.modifiers.flatMap((m) => m.kindTags || []))).sort();
    populateSelectOptions("mod-tag-filter", tags);

    const hooks = Array.from(new Set(DATA.modifiers.flatMap((m) => (m.java && m.java.hooks) || []))).sort();
    populateSelectOptions("mod-hook-filter", hooks);
  }

  function initModifierFilters() {
    populateModifierFilters();

    ["mod-search", "mod-ns-filter", "mod-tag-filter", "mod-hook-filter"].forEach((id) => {
      document.getElementById(id).addEventListener("input", renderModifiersList);
      document.getElementById(id).addEventListener("change", renderModifiersList);
    });
  }

  function getFilteredModifiers() {
    const q = document.getElementById("mod-search").value.trim().toLowerCase();
    const ns = document.getElementById("mod-ns-filter").value;
    const tag = document.getElementById("mod-tag-filter").value;
    const hook = document.getElementById("mod-hook-filter").value;

    return DATA.modifiers.filter((m) => {
      if (ns && m.namespace !== ns) return false;
      if (tag && !(m.kindTags || []).includes(tag)) return false;
      if (hook && !((m.java && m.java.hooks) || []).includes(hook)) return false;
      if (q) {
        const jCls = (m.java && m.java.className) || "";
        const hooks = ((m.java && m.java.hooks) || []).join(" ");
        const hay = `${m.fullId} ${m.origin || ""} ${m.nameZh} ${m.nameEn} ${m.descriptionZh} ${jCls} ${hooks}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }

  function renderModifiersList() {
    const items = getFilteredModifiers();
    const el = document.getElementById("modifier-list");
    if (!items.length) {
      el.innerHTML = '<div style="padding:16px" class="muted">没有匹配的词条。</div>';
      return;
    }

    el.innerHTML = items
      .map((m) => {
        const sel = state.selectedModifierId === m.fullId ? "selected" : "";
        const swatch = m.color ? `<span class="dot" style="background:${esc(m.color)}"></span>` : "";
        const tags = (m.kindTags || []).slice(0, 3).map((t) => `<span class="badge">${esc(t)}</span>`).join(" ");
        return `<div class="list-item ${sel}" data-mod-id="${esc(m.fullId)}">
          <div>
            <div class="item-title">${swatch}${esc(m.nameZh || m.id)}</div>
            <div class="item-sub">${esc(m.fullId)} · ${esc(m.origin || m.namespace)}</div>
          </div>
          <div style="text-align:right">${tags}</div>
        </div>`;
      })
      .join("");

    el.querySelectorAll(".list-item").forEach((row) => {
      row.addEventListener("click", () => {
        state.selectedModifierId = row.dataset.modId;
        renderModifiersList();
        renderModifierDetail();
      });
    });
  }

  function renderModifierDetail() {
    const pane = document.getElementById("modifier-detail");
    const m = DATA.modifiers.find((item) => item.fullId === state.selectedModifierId);
    if (!m) {
      pane.innerHTML = '<p class="muted">请选择词条。</p>';
      return;
    }

    const matChips = (m.materials || [])
      .map((ref) => {
        const slotLabel = PART_LABELS[ref.slot] || ref.slot;
        return `<span class="chip clickable" onclick="window.__jumpToMaterial('${esc(ref.material)}')"><b>${esc(ref.material)}</b> <code>${esc(slotLabel)}</code> Lv.${ref.level}</span>`;
      })
      .join("");

    const toolChips = (m.tools || [])
      .map((t) => `<span class="chip"><b>${esc(t.tool)}</b> Lv.${t.level}${t.origin ? ` <span class="badge">${esc(t.origin)}</span>` : ""} · ${fileRefHtml(t.file)}</span>`)
      .join("");

    const recipesRows = (m.recipes || [])
      .map((r) => `<tr>
        <td>${r.isSalvage ? '<span class="badge">拆解</span>' : `<span class="badge ok">${esc(r.category)}</span>`}${r.origin ? ` <span class="badge">${esc(r.origin)}</span>` : ""}</td>
        <td>${formatSlots(r.slots)}</td>
        <td>${(r.inputs || []).map((i) => `<code>${esc(i)}</code>`).join(" ") || "-"}</td>
        <td>${(r.tools || []).map((t) => `<code>${esc(t)}</code>`).join(" ") || "-"}</td>
        <td>${fileRefHtml(r.file)}</td>
      </tr>`)
      .join("");

    pane.innerHTML = `
      <div class="detail-hero">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
          <div style="display:flex;align-items:center;gap:10px">
            ${m.color ? `<span class="dot" style="width:15px;height:15px;background:${esc(m.color)}"></span>` : ""}
            <h2 style="margin:0;font-size:18px">${esc(m.nameZh || m.id)} <span class="muted" style="font-weight:400;font-size:14px">(${esc(m.nameEn || "-")})</span></h2>
          </div>
          <div class="chip-grid">
            <span class="badge info">${esc(m.fullId)}</span>
            <span class="badge">${esc(m.origin || m.namespace)}</span>
            ${(m.kindTags || []).map((t) => `<span class="badge">${esc(t)}</span>`).join("")}
          </div>
        </div>
        ${m.flavorZh ? `<div class="flavor-quote" ${m.color ? `style="border-left-color:${esc(m.color)}"` : ""}>“${esc(m.flavorZh)}”</div>` : ""}
        ${m.descriptionZh ? `<p style="margin:8px 0 0;color:var(--text-dim)">${esc(m.descriptionZh)}</p>` : ""}
      </div>

      ${m.java ? `
        <div class="section-title">Java 实现与挂载钩子</div>
        <div class="kv-grid">
          <div class="kv-box"><b>类名</b><div><code>${esc(m.java.className)}</code> ${m.java.noLevels ? '<span class="badge">NoLevels</span>' : '<span class="badge ok">Leveled</span>'}</div></div>
          <div class="kv-box"><b>实现源码</b><div>${fileRefHtml(m.java.sourceFile)}</div></div>
          <div class="kv-box"><b>注册表位置</b><div>${fileRefHtml(m.java.registryFile)}</div></div>
        </div>
        <div class="chip-grid" style="margin-top:8px">${(m.java.hooks || []).map((h) => `<span class="chip"><code>${esc(h)}</code></span>`).join("") || '<span class="muted">未扫描到显式 Hook 常量</span>'}</div>
      ` : ""}

      ${m.json ? `
        <div class="section-title">JSON 词条定义</div>
        <div class="kv-grid">
          <div class="kv-box"><b>定义文件</b><div>${fileRefHtml(m.json.jsonFile)}</div></div>
          <div class="kv-box"><b>模块</b><div>${(m.json.modules || []).map((x) => `<code>${esc(x)}</code>`).join(" ") || "-"}</div></div>
        </div>
      ` : ""}

      <div class="section-title">关联材料反查 (${(m.materials || []).length})</div>
      <div class="chip-grid">${matChips || '<span class="muted">未被材料特性引用</span>'}</div>

      ${toolChips ? `<div class="section-title">工具固有特性 (${m.tools.length})</div><div class="chip-grid">${toolChips}</div>` : ""}

      <div class="section-title">合成与拆解配方 (${(m.recipes || []).length})</div>
      ${recipesRows ? `<div class="table-scroll" style="max-height:260px"><table class="data-table"><thead><tr><th>类别</th><th>槽位</th><th>材料</th><th>适用工具</th><th>文件</th></tr></thead><tbody>${recipesRows}</tbody></table></div>` : '<p class="muted">无强化/拆解配方</p>'}
    `;
  }

  // ===== TAB 5: DIAGNOSTICS =====
  function populateDiagnosticsFilters() {
    const cats = Array.from(new Set(DATA.diagnostics.map((d) => d.category))).sort();
    populateSelectOptions("diag-cat-filter", cats);
  }

  function initDiagnosticsTab() {
    populateDiagnosticsFilters();
    document.getElementById("diag-severity-filter").addEventListener("change", renderDiagnosticsTable);
    document.getElementById("diag-cat-filter").addEventListener("change", renderDiagnosticsTable);
    renderDiagnosticsTable();
  }

  function renderDiagnosticsTable() {
    const sev = document.getElementById("diag-severity-filter").value;
    const cat = document.getElementById("diag-cat-filter").value;
    const items = DATA.diagnostics.filter((d) => (!sev || d.severity === sev) && (!cat || d.category === cat));

    document.querySelector("#diag-table tbody").innerHTML = items
      .map((d) => `<tr>
        <td><span class="badge ${esc(d.severity)}">${esc(d.severity.toUpperCase())}</span></td>
        <td>${esc(d.category)}</td>
        <td><code>${esc(d.target)}</code></td>
        <td>${esc(d.message)}</td>
        <td>${fileRefHtml(d.file)}</td>
      </tr>`)
      .join("");
  }

  // ===== Hybrid Modpack Loader (Mode A Server + Mode B In-Browser Directory) =====
  const LS_HISTORY_KEY = "tprt_visualizer_modpack_history";
  const LS_LAST_PATH_KEY = "tprt_visualizer_last_modpack";
  const LS_AUTOSCAN_KEY = "tprt_visualizer_autoscan";

  function lsGet(k, fallback) {
    try {
      const v = typeof localStorage !== "undefined" ? localStorage.getItem(k) : null;
      return v !== null ? v : fallback;
    } catch (_) {
      return fallback;
    }
  }
  function lsSet(k, v) {
    try {
      if (typeof localStorage !== "undefined") localStorage.setItem(k, v);
    } catch (_) {}
  }

  function savePathHistory(path) {
    if (!path) return;
    lsSet(LS_LAST_PATH_KEY, path);
    try {
      const list = JSON.parse(lsGet(LS_HISTORY_KEY, "[]"));
      const next = [path, ...list.filter((p) => String(p).toLowerCase() !== path.toLowerCase())].slice(0, 10);
      lsSet(LS_HISTORY_KEY, JSON.stringify(next));
    } catch (_) {}
  }

  function populateModpackPresets(discovered, recent) {
    const sel = document.getElementById("modpack-presets");
    if (!sel) return;
    const curVal = sel.value;
    sel.innerHTML = '<option value="">仅当前工作区（或从下面选择/输入整合包）</option>';
    const seen = new Set();

    (discovered || []).forEach((item) => {
      const p = item.path || "";
      if (!p || seen.has(p.toLowerCase())) return;
      seen.add(p.toLowerCase());
      const opt = document.createElement("option");
      opt.value = p;
      opt.textContent = `[自动发现] ${item.name} (${item.jarCount} JAR${item.hasKubejs ? " + KubeJS" : ""})`;
      sel.appendChild(opt);
    });

    (recent || []).forEach((p) => {
      if (!p || seen.has(String(p).toLowerCase())) return;
      seen.add(String(p).toLowerCase());
      const opt = document.createElement("option");
      opt.value = p;
      opt.textContent = `[历史] ${p}`;
      sel.appendChild(opt);
    });

    try {
      const localHist = JSON.parse(lsGet(LS_HISTORY_KEY, "[]"));
      localHist.forEach((p) => {
        if (!p || seen.has(String(p).toLowerCase())) return;
        seen.add(String(p).toLowerCase());
        const opt = document.createElement("option");
        opt.value = p;
        opt.textContent = `[本地记录] ${p}`;
        sel.appendChild(opt);
      });
    } catch (_) {}

    if (curVal && Array.from(sel.options).some((o) => o.value === curVal)) {
      sel.value = curVal;
    }
  }

  function reloadDashboardData(newData, statusText) {
    DATA = newData;
    window.__TPRT_DATA__ = newData;
    rebuildLookupMaps();

    if (!DATA.structure.modules.some((m) => m.id === state.selectedModuleId)) {
      state.selectedModuleId = (DATA.structure.modules[0] && DATA.structure.modules[0].id) || null;
    }
    if (!DATA.materials.some((m) => m.fullId === state.selectedMaterialId)) {
      state.selectedMaterialId = (DATA.materials[0] && DATA.materials[0].fullId) || null;
    }
    if (!DATA.modifiers.some((m) => m.fullId === state.selectedModifierId)) {
      state.selectedModifierId = (DATA.modifiers[0] && DATA.modifiers[0].fullId) || null;
    }
    state.compareMaterialIds = state.compareMaterialIds.filter((id) =>
      DATA.materials.some((m) => m.fullId === id)
    );

    renderHeaderMeta();
    renderArchitectureTab();
    renderBoundariesTab();
    populateMaterialFilters();
    renderMaterialsList();
    renderMaterialCompare();
    renderMaterialDetail();
    populateModifierFilters();
    renderModifiersList();
    renderModifierDetail();
    populateDiagnosticsFilters();
    renderDiagnosticsTable();
    updateModpackToggleButton();

    if (statusText) {
      document.getElementById("modpack-status").textContent = statusText;
    }
  }

  async function scanViaServer(modpackPath) {
    const btn = document.getElementById("modpack-scan-btn");
    const statusEl = document.getElementById("modpack-status");
    if (!state.serverAvailable) {
      statusEl.textContent = "离线 file:// 模式无法直接扫硬盘路径：请点击右侧「选择整合包文件夹」或双击 启动开发者看板.bat";
      showToast("当前为离线 file:// 模式，请点击「选择整合包文件夹」或运行 启动开发者看板.bat");
      return;
    }
    btn.disabled = true;
    statusEl.textContent = modpackPath ? `正在扫描整合包: ${modpackPath} ...` : "正在扫描当前工作区...";
    try {
      const resp = await fetch("/api/scan", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ modpackPath: modpackPath || "", writeCache: true }),
      });
      const json = await resp.json();
      if (!resp.ok) {
        statusEl.textContent = `扫描失败: ${json.error || resp.status}`;
        showToast(json.error || "扫描失败");
        return;
      }
      if (modpackPath) savePathHistory(modpackPath);
      const st = `已加载: ${json.scanScope.jarCount} JAR · ${json.materials.length} 材料 · ${json.modifiers.length} 词条`;
      reloadDashboardData(json, st);
      showToast(st);
      // Refresh presets list from server
      try {
        const sResp = await fetch("/api/status");
        if (sResp.ok) {
          const sJson = await sResp.json();
          populateModpackPresets(sJson.discoveredModpacks, sJson.recentModpacks);
        }
      } catch (_) {}
    } catch (err) {
      statusEl.textContent = `请求异常: ${err.message || err}`;
    } finally {
      btn.disabled = false;
    }
  }

  async function runBrowserFolderScan(collectorPromise) {
    const scanner = window.__TPRT_BROWSER_SCANNER__;
    const statusEl = document.getElementById("modpack-status");
    const pickBtn = document.getElementById("modpack-pick-dir-btn");
    if (!scanner) {
      statusEl.textContent = "未加载 browser_scanner.js";
      return;
    }
    pickBtn.disabled = true;
    try {
      statusEl.textContent = "正在读取整合包目录...";
      const collected = await collectorPromise;
      if (!collected || (!collected.jars.length && !collected.looseResources.length)) {
        statusEl.textContent = "该目录下未找到 mods/*.jar 或 kubejs/、datapacks/，请确认选择了整合包实例根目录。";
        showToast("未找到 mods/ 或 kubejs/ 目录");
        return;
      }
      const nextData = await scanner.scanCollectedFiles(collected, DATA, (msg) => {
        statusEl.textContent = msg;
      });
      const st = `[浏览器直读] ${collected.modpackName}: ${nextData.scanScope.jarCount} JAR · ${nextData.materials.length} 材料 · ${nextData.modifiers.length} 词条`;
      reloadDashboardData(nextData, st);
      showToast(st);
    } catch (err) {
      if (err && err.name === "AbortError") {
        statusEl.textContent = "已取消选择文件夹";
      } else {
        statusEl.textContent = `浏览器读取失败: ${err && err.message ? err.message : err}`;
      }
    } finally {
      pickBtn.disabled = false;
    }
  }

  function updateModpackToggleButton() {
    const btn = document.getElementById("toggle-modpack-btn");
    const bar = document.getElementById("modpack-bar");
    if (!btn || !bar) return;
    const mp = DATA.scanScope && DATA.scanScope.modpackPath;
    if (mp) {
      const name = mp.replace(/^\[浏览器目录\]\s*/, "").split(/[\\/]/).filter(Boolean).pop() || mp;
      btn.textContent = `整合包: ${name.length > 18 ? name.slice(0, 17) + "…" : name}`;
      btn.className = "btn active-toggle";
    } else {
      btn.textContent = "整合包 (可选)";
      btn.className = "btn" + (bar.hidden ? "" : " active-toggle");
    }
  }

  async function initModpackBar() {
    const modeBadge = document.getElementById("modpack-mode-badge");
    const bar = document.getElementById("modpack-bar");
    const toggleBtn = document.getElementById("toggle-modpack-btn");
    const pathInput = document.getElementById("modpack-path-input");
    const presetsSel = document.getElementById("modpack-presets");
    const scanBtn = document.getElementById("modpack-scan-btn");
    const pickBtn = document.getElementById("modpack-pick-dir-btn");
    const resetBtn = document.getElementById("modpack-reset-btn");
    const dirInput = document.getElementById("modpack-dir-input");
    const autoChk = document.getElementById("modpack-autoscan-chk");
    const statusEl = document.getElementById("modpack-status");

    autoChk.checked = lsGet(LS_AUTOSCAN_KEY, "false") === "true";
    autoChk.addEventListener("change", () => lsSet(LS_AUTOSCAN_KEY, autoChk.checked ? "true" : "false"));

    toggleBtn.addEventListener("click", () => {
      bar.hidden = !bar.hidden;
      updateModpackToggleButton();
    });

    const activeMp =
      DATA.scanScope && DATA.scanScope.modpackPath && !DATA.scanScope.modpackPath.startsWith("[浏览器目录]")
        ? DATA.scanScope.modpackPath
        : "";
    if (activeMp) {
      pathInput.value = activeMp;
      bar.hidden = false;
    }
    updateModpackToggleButton();
    populateModpackPresets([], []);

    presetsSel.addEventListener("change", () => {
      pathInput.value = presetsSel.value;
      if (state.serverAvailable && presetsSel.value) {
        scanViaServer(presetsSel.value);
      }
    });

    scanBtn.addEventListener("click", () => scanViaServer(pathInput.value.trim()));
    pathInput.addEventListener("keydown", (e) => {
      if (e.key === "Enter") scanViaServer(pathInput.value.trim());
    });

    resetBtn.addEventListener("click", async () => {
      pathInput.value = "";
      presetsSel.value = "";
      lsSet(LS_LAST_PATH_KEY, "");
      if (state.serverAvailable) {
        await scanViaServer("");
        updateModpackToggleButton();
      } else {
        showToast("离线模式下请运行 python tools/dev-visualizer/scan_repo.py 重置为单 Mod 快照");
        statusEl.textContent = "离线模式下需运行 scan_repo.py 恢复单 Mod 快照";
      }
    });

    pickBtn.addEventListener("click", () => {
      if (typeof window.showDirectoryPicker === "function") {
        const scanner = window.__TPRT_BROWSER_SCANNER__;
        runBrowserFolderScan(
          window.showDirectoryPicker({ mode: "read" }).then((dh) =>
            scanner.collectFromDirHandle(dh, (msg) => {
              statusEl.textContent = msg;
            })
          )
        );
      } else {
        dirInput.value = "";
        dirInput.click();
      }
    });

    dirInput.addEventListener("change", () => {
      if (!dirInput.files || !dirInput.files.length) return;
      const scanner = window.__TPRT_BROWSER_SCANNER__;
      runBrowserFolderScan(Promise.resolve(scanner.collectFromFileList(dirInput.files)));
    });

    const isHttp = typeof location !== "undefined" && (location.protocol === "http:" || location.protocol === "https:");
    if (isHttp && typeof fetch === "function") {
      try {
        const resp = await fetch("/api/status");
        if (resp.ok) {
          const st = await resp.json();
          if (st && st.mode === "server") {
            state.serverAvailable = true;
            modeBadge.textContent = "Server";
            modeBadge.className = "status-tag ok";
            populateModpackPresets(st.discoveredModpacks, st.recentModpacks);
            const rememberedMp = autoChk.checked ? (pathInput.value.trim() || st.defaultModpack || lsGet(LS_LAST_PATH_KEY, "")) : "";
            if (rememberedMp) {
              pathInput.value = rememberedMp;
              bar.hidden = false;
              await scanViaServer(rememberedMp);
            } else {
              // Refresh single-mod workspace cleanly without forcing a modpack scan
              await scanViaServer("");
            }
            updateModpackToggleButton();
            return;
          }
        }
      } catch (_) {}
    }

    modeBadge.textContent = "Offline";
    modeBadge.className = "status-tag info";
    scanBtn.title = "需要通过 启动开发者看板.bat 启动本地服务才能直接扫磁盘路径；当前可直接使用「选择本地目录」";
    if (!DATA.materials.length) {
      statusEl.textContent = "未载入数据：请运行 scan_repo.py 或展开上方整合包面板选择目录";
    } else {
      statusEl.textContent = activeMp ? `当前已附带整合包 (${activeMp})` : "单 Mod 模式 (TPRT 工作区)";
    }
  }

  // ===== Boot =====
  renderHeaderMeta();
  renderArchitectureTab();
  renderBoundariesTab();
  initMaterialFilters();
  renderMaterialsList();
  renderMaterialDetail();
  initModifierFilters();
  renderModifiersList();
  renderModifierDetail();
  initDiagnosticsTab();
  initModpackBar();
})();
