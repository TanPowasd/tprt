# [tprt]挚爱 — 魂樱工匠补充：MC百科 JSON 批量导出与提交流程指南

> **适用版本**：`v1.0.4.6`（Minecraft `1.20.1` Forge）  
> **配套脚本**：  
> - 离线一键生成器（推荐）：[generate_mcmod_json.py](file:///f:/Code/GitHub/tprt/docs/mcmod/generate_mcmod_json.py)（已生成现成文件于 `docs/mcmod/mcmod_json_package/`，可直接上传）  
> - 游戏内实机导出清洗脚本：[clean_mcmod_json.py](file:///f:/Code/GitHub/tprt/docs/mcmod/clean_mcmod_json.py)  
> - 手工「游戏设定」草稿：[07-MC百科游戏设定词条草稿.md](file:///f:/Code/GitHub/tprt/docs/mcmod/07-MC百科游戏设定词条草稿.md)  
> **目标**：提供**免启动游戏一键离线直出**与**游戏内实机导出+清洗**两条路线，生成符合 MC百科 1.20.1 Forge 官方格式的 `tprt.json`、`tprt_effect.json`、`.zip` 压缩包与发帖模板，并配合手工创建 `游戏设定` 构建完整「Mod资料」索引目录。

---

## 零、最省事方案：直接使用已离线生成的 JSON 提交包（推荐）

如不方便在游戏内配齐所有联动模组与导出 Mod，可直接采用已离线生成并校验通过的 [mcmod_json_package](file:///f:/Code/GitHub/tprt/docs/mcmod/mcmod_json_package) 目录（严格对齐 `IconRenderer` 与 `Effect Export` 的 1.20.1 Forge 真实导出字段及 `32×32` / `128×128` Base64 PNG 图标，不含任何彩蛋/未启用条目与 `§` 色码）：

* [tprt.json](file:///f:/Code/GitHub/tprt/docs/mcmod/mcmod_json_package/tprt.json)（27 项常规物品/工具/熔融桶，NDJSON）
* [tprt_effect.json](file:///f:/Code/GitHub/tprt/docs/mcmod/mcmod_json_package/tprt_effect.json)（9 项带贴图 BUFF/DEBUFF，JSON 数组）
* [tprt-1.0.4.6-mcmod-json.zip](file:///f:/Code/GitHub/tprt/docs/mcmod/mcmod_json_package/tprt-1.0.4.6-mcmod-json.zip)（含以上 2 份 JSON 的直接上传打包版）
* [投稿模板-批量添加资料JSON收纳帖.txt](file:///f:/Code/GitHub/tprt/docs/mcmod/mcmod_json_package/投稿模板-批量添加资料JSON收纳帖.txt)（直接复制回复 [批量添加资料JSON收纳帖](https://bbs.mcmod.cn/thread-1281-1-1.html)）

后续若版本更新物品/贴图，只需重新运行一行命令即可重新打包：
```powershell
python .\docs\mcmod\generate_mcmod_json.py
```

---

## 一、MC百科「Mod资料」分类的录入方式分工

在 MC百科主页的 `Mod资料` 栏下，常见四大分类分别采用**两种不同入口**：

| 百科资料分类 | 录入方式 | 官方入口 / 说明 |
| --- | --- | --- |
| **物品/方块** | **批量 JSON 提交** | 由游戏内导出工具生成 `.json`（含 Base64 图标），经清洗后提交至 [批量添加资料JSON收纳帖](https://bbs.mcmod.cn/thread-1281-1-1.html)（或 MC百科编辑讨论 QQ 群 `1137659736` 由管理员/编辑员后台导入） |
| **生物/实体** | **批量 JSON 提交** | 同上（注意非活体弹射物实体无法渲染活体图标，需配合附注说明或后续人工补图） |
| **BUFF/DEBUFF** | **批量 JSON 提交** | 使用 `Effect Export` 导出状态效果 JSON 后随帖一并提交（无独立图标的隐身标记效果可按需保留并附注说明，或剔除） |
| **游戏设定** | **网页手动新建** | 需登录账号后前往模组 [新建资料](https://www.mcmod.cn/item/add/21729/) 页面手工录入，可直接复制 [07-MC百科游戏设定词条草稿.md](file:///f:/Code/GitHub/tprt/docs/mcmod/07-MC百科游戏设定词条草稿.md) 中整理好的 4 篇成品正文 |

---

## 二、导出前环境与工具准备（1.20.1 Forge）

### 1. 必须装载的模组清单（缺一则会漏项）
`[tprt]` 对其他模组采用**条件注册**：未装载对应联动模组时，相关物品、熔融流体桶、实体与状态效果**不会注册进游戏**。因此导出用客户端务必装齐以下模组：

* **强制前置**：`[TiC3] 匠魂3`、`魂樱工匠`、`Curios API`、`Tinker Curio Lib`、`乙硫醇的匠魂词条库`
* **四项条件注册联动**：**`灾变`**（7 物品/桶 + 2 实体 + 1 BUFF）、**`Iron的法术与魔法书`**（5 物品/桶 + 2 BUFF）、**`冰火传说`**（3 物品/桶）、**`千古乐事`**（2 物品）
* **可选推荐**：**`GeckoLib`**（`4.8.4+`，保证 `骑枪` 3D 模型渲染表现正常）

### 2. 下载对应 1.20.1 Forge 导出工具
| 导出用途 | 工具名称 | MC百科词条与下载页 | 1.20.1 Forge 对应文件 |
| --- | --- | --- | --- |
| **物品/方块 + 实体 + 图标** | **`[IconR] 图标渲染 (IconRenderer)`** | [词条页](https://www.mcmod.cn/class/6074.html) / [下载页](https://www.mcmod.cn/download/6074.html) | `IconRenderer-Forge-1.20.1-1.2.0.jar` |
| **状态效果 (BUFF/DEBUFF)** | **`[EE] 药水状态效果导出 (Effect Export)`** | [词条页](https://www.mcmod.cn/class/10000.html) / [下载页](https://www.mcmod.cn/download/10000.html) | `EffectExport-Forge-1.20.jar` |
| **工作台合成表（可选）** | **`合成表导出 (RecipeDumper)`** | [词条页](https://www.mcmod.cn/class/4341.html) | 对应 `1.20.x Forge` 版本 |

> 注意：`IconRenderer` 2.0 系列的 `/iconr` 命令在词条页标注目前仅支持 Fabric；**1.20.1 Forge 应使用 `/exporticons`**。另外请在游戏选项中将界面语言切为 **简体中文（`zh_cn`）**，否则导出中文名称会缺失或回退英文。

---

## 三、游戏内导出命令与原始文件位置

启动上述整合环境并进入单人存档（创造模式平地即可，建议关闭光影、采用标准 GUI 缩放以免图标模糊），在聊天栏依次执行：

1. **导出物品、方块与实体**：
   ```text
   /exporticons tprt
   ```
   * 执行期间客户端会自动重载语言资源 1～2 次并短暂逐个渲染图标，请耐心等待完成。
   * 导出目录通常位于：`<游戏目录>/IconRendererOutput/`（生成物包含物品与实体 `.json`）。
2. **导出状态效果（BUFF/DEBUFF）**：
   ```text
   /effectexport tprt
   ```
   * **注意**：该命令**没有 Tab 自动补全**，请手动完整输入；导出成功时聊天栏会提示 `Successful!`，若失败可查看 `logs/debug.log`。
   * 导出目录通常位于：`<游戏目录>/export/tprt_effect`。
3. **（可选）导出工作台合成表**：
   * 若装载了 `RecipeDumper`，按其指引导出后会在导出目录生成 `dump_recipes_tprt.json`。

---

## 四、使用本地清洗脚本自动过滤、去重与校验

由于源码中同时注册了 **16 项彩蛋/贡献者/未启用物品与方块**、**1 项纯粒子实体与 2 项未命名技术实体**，且 `龙神钢锭` 语言文本带有 `§6...§r` 颜色码、匠魂工具还会在创造栏/导出中产生大量材质变体重复项，**切勿直接把原始导出 JSON 原封不动投稿**。

请直接在仓库根目录使用随附脚本 [clean_mcmod_json.py](file:///f:/Code/GitHub/tprt/docs/mcmod/clean_mcmod_json.py)（纯 Python 3 标准库，无需安装第三方包）：

### 1. 基础运行（同时传入物品/实体目录与 BUFF 目录）
```powershell
python .\docs\mcmod\clean_mcmod_json.py "<游戏目录>\IconRendererOutput" "<游戏目录>\export\tprt_effect"
```

### 2. 推荐提交前完整校验并打包 `.zip`
```powershell
python .\docs\mcmod\clean_mcmod_json.py "<游戏目录>\IconRendererOutput" "<游戏目录>\export\tprt_effect" --strict --zip
```

### 3. 若希望过滤无图标的隐身状态效果（`tprt:attack_shield / 次数盾`）
```powershell
python .\docs\mcmod\clean_mcmod_json.py "<游戏目录>\IconRendererOutput" "<游戏目录>\export\tprt_effect" --drop-iconless-effects --strict --zip
```

### 脚本会自动完成的处理
* **过滤非收录内容**：精准剔除 16 项彩蛋/贡献者/未启用物品与方块（及流体别名，详见 `00` 文件与 `clean_mcmod_json.py`）、粒子实体 `particle_provider_cinder_slash`，以及默认过滤未命名技术实体（`tprt_death_laser`、`echo_caster`，需要保留可加 `--include-unnamed-entities`）。
* **清理色码**：自动剥离显示文本中的 `§6` / `§r`（如将 `§6龙神钢锭§r` 清洗为 `龙神钢锭`），同时**严格保持 `registerName` 与 Base64 图标数据完全不变**。
* **多材质工具去重**：按 `(registerName, metadata)` 合并匠魂定制工具的重复变体，优先保留带有效图标的条目（可用 `--no-dedup` 关闭）。
* **联动齐备性核对**：若缺少 `灾变`、`Iron的法术与魔法书`、`冰火传说` 或 `千古乐事` 的任意一项常规物品/BUFF，脚本会按所属联动模组分组给出清晰提示（加 `--strict` 时直接阻止打包）。
* **标准输出目录**：默认生成至 `docs/mcmod/mcmod_json_package/`，包含规范命名的 `tprt.json`、`tprt_entity.json`、`tprt_effect.json`（可选 `dump_recipes_tprt.json`）、可直接发帖的 `投稿模板-批量添加资料JSON收纳帖.txt` 以及可选 `.zip` 压缩包。

---

## 五、常规可入库条目核对基准表

导出并清洗完成后，可对照下表核对清洗结果与管理员后台回执数量：

### 1. 物品 / 方块（合计 27 项常规条目）
| 所属前置模块 | 数量 | 收录条目清单（中文名 / 注册名） |
| --- | --- | --- |
| **核心（始终加载）** | 10 项 | `锚剑`（`tprt:anchor_sword`）、`骑枪`（`tprt:lance`）、`锻造钢锭`（`tprt:forged_steel`）、`烈焰锻钢锭`（`tprt:blazeforged_steel`）、`超限玛玉灵锭`（`tprt:advanced_manyullyn`）、`耀光骑士金属锭`（`tprt:radiant_knightmetal_ingot`）、`熔融锻造钢桶`（`tprt:forged_steel_fluid_bucket`）、`熔融烈焰锻钢桶`（`tprt:blazeforged_steel_fluid_bucket`）、`熔融超限玛玉灵桶`（`tprt:molten_advanced_manyullyn_bucket`）、`熔融耀光骑士金属桶`（`tprt:molten_radiant_knightmetal_bucket`） |
| **灾变** | 7 项 | `风暴之泪`（`tprt:tears_of_the_storm`）、`深渊残片`（`tprt:abyss_fragment`）、`虚空动力合金`（`tprt:void_power_alloy`）、`沙暴骨骸`（`tprt:sandstorm_skeleton`）、`恶兽合金锭`（`tprt:evil_beast_alloy_ingot`）、`熔融黑钢桶`（`tprt:molten_black_steel_bucket`）、`熔融远古金属桶`（`tprt:molten_ancient_metal_bucket`） |
| **Iron的法术与魔法书** | 5 项 | `注法者`（`tprt:magic_blade`）、`源质合金锭`（`tprt:source_alloy`）、`熔融炽金桶`（`tprt:molten_pyrium_bucket`）、`熔融奥术金属桶`（`tprt:molten_arcane_metal_bucket`）、`熔融源质合金桶`（`tprt:source_alloy_fluid_bucket`） |
| **冰火传说** | 3 项 | `复合龙鳞`（`tprt:composite_dragon_scales`）、`龙神钢锭`（`tprt:mixeddragon`，清洗后无色码）、`熔融龙神钢桶`（`tprt:mixeddragon_fluid_bucket`） |
| **千古乐事** | 2 项 | `瓦斯麦谷锭`（`tprt:kwat_wheat_grain_ingot`）、`溪竹模板`（`tprt:leisamboo_board`） |

### 2. 生物 / 实体（2 项已命名弹射物实体）
* `幽灵之箭`（`tprt:phantom_arrow`，需《灾变》）
* `诅咒沙尘暴`（`tprt:cursed_sandstorm`，需《灾变》）

### 3. BUFF / DEBUFF（10 项，核心 7 + 灾变 1 + 铁魔法 2）
* **核心（7 项）**：`易伤`（`tprt:moredamage`）、`贪欲（近战）`（`tprt:myl_girig_pro`）、`贪欲（远程）`（`tprt:ranged_greed`）、`贪欲（法术）`（`tprt:spell_greed`）、`超限蓄势`（`tprt:overlimit_progress`）、`超限`（`tprt:overlimit_empowered`）、`次数盾`（`tprt:attack_shield`，无独立图标）
* **灾变（1 项）**：`魂铸锋刃`（`tprt:soul_casting_blade`）
* **Iron的法术与魔法书（2 项）**：`源质蓄能`（`tprt:source_charge`）、`源质回响`（`tprt:source_echo`）

---

## 六、提交至 MC百科「批量添加资料JSON收纳帖」格式模板

将清洗后的 `.json`（或打包 `.zip`）作为附件回复至 [批量添加资料JSON收纳帖](https://bbs.mcmod.cn/thread-1281-1-1.html)（`clean_mcmod_json.py` 运行后也会自动生成一份可直接复制的文本文件 `投稿模板-批量添加资料JSON收纳帖.txt`）：

```text
模组名称：[tprt]挚爱 — 魂樱工匠补充
站内链接：https://www.mcmod.cn/class/21729.html
模组版本：1.0.4.6
游戏版本：1.20.1 Forge
导出工具：IconRenderer、Effect Export

PS：
1. 物品文件 tprt.json 共 27 项，已过滤隐藏/彩蛋/未启用测试物品与方块并移除 §6 等格式化色码。
2. 实体文件 tprt_entity.json 共 2 项（tprt:phantom_arrow 幽灵之箭、tprt:cursed_sandstorm 诅咒沙尘暴）；二者均为非活体弹射物实体，已移除粒子与未命名技术实体。
3. 状态效果文件 tprt_effect.json 共 10 项，其中 tprt:attack_shield（次数盾）在模组内为隐身标记效果，原本无独立图标。
```
