# TPRT P0 行为基线与回归测试

**基准为实验分支 `236946ffc4daf53efbd027d62dd80304469366e3`。** 保留现有玩法、数值、触发次序、隐藏内容与空文本。主线 `0c99155` 未合入。对照同一依赖组合下的同一份基准，跨环境的差异不能直接当成回归。

[逐项覆盖表](tprt-p0-coverage.md)列出每个 ID 在四套参考环境下的实际 Hook 数及未载入原因。[词条与材料核对表](tprt-inventory-2026-12-26.md)可以继续追到源文件、配方、回收和书页。[P1 分支核对](tprt-p1.md)单独记录主线与当前版本的差异，未改动 P0 预期。[P2 索敌优化](tprt-p2.md)在保留原始清单的基础上，单列了[三个文件的实施前后指纹](../contracts/reviews/p2-targeting.json)。

**初版 P0 实测结果**　Windows x86-64、JDK 17.0.12、Gradle 8.8 下，30 个 JUnit 测试全部通过，跳过 0 项。10 个 Python 检查通过。三套环境各通过 16 个 GameTest，重载前后快照逐项相同，已知加载诊断与参考记录相符。正式 JAR 内容核对无差异。从原始 Git 提交重新生成的静态清单与保存的版本一致。

**接入跨语言契约后**　默认环境的 `p0Check` 增至 49 个常规 JUnit 测试、18 个 Python 检查，另有纯 Java 和纯 Rust 的独立测试进程、C 内核对照及 Rust 单元测试。默认服复跑 16 个 GameTest。详见[接口契约、已知差异与实测记录](tprt-native-contracts.md)。强制材料和扩展服的数字仍来自初版 P0。

[P3 的结构整理与验证](tprt-p3.md)新增最小依赖服、注册顺序、词条数值和状态边界检查。[P4 的装备与 HUD 验证](tprt-p4.md)增加逐件查询、饰品失效、网络收发和客户端状态清理检查。[P5 的 Hook、双池和原生验证](tprt-p5.md)增加发布包逐项比对、旧玩家记录回放与多人结算检查。[214 项对照表](tprt-p5-coverage.md)记录各组实测范围。下文保留早期测试计数。

[P8、P9、P6 本轮记录](tprt-p6-p8-p9.md)补充了[逐 ID 场景索引](tprt-p6-coverage.md)、客户端绘制与消息顺序检查。执行 `p0Check` 会一起运行，单独执行 `p9ClientCheck` 可只核对固定客户端轨迹，执行 `p9DrawingTest` 可检查实际编译的状态栏绘制类。使用两份 JAR 对照时按实施记录运行 [发布包验证](../tools/p6/verify.py)。

## 记录了哪些行为

| 测试层 | 覆盖范围 | 断言 |
| --- | --- | --- |
| [静态清单](../tools/p0/contracts.json) | 116 个 Java 注册、97 份 JSON 定义、213 个基础名称，合并为 214 个 ID | 逐 ID 比较注册来源、条件归属、双语键、其他注册表、事件、网络、Mixin 与依赖声明。Java 和 JSON 重名的两个 ID 两侧都保留 |
| [内容与打包](../tools/p0/contracts.py) | 1,256 个资源，含 1,121 个 JSON、420 个配方、两套语言、材质、模型、百科和跨模组材料覆盖 | 所有 JSON 拒绝重复键，忽略对象键顺序，保留数组顺序、条件与空字符串。其他资源比较内容。另核对正式 JAR 的资源、实现类、映射、原生库以及测试文件隔离 |
| [离线 Hook 检查](../src/test/java/org/mylove/tprt/ModifierContractTest.java) | 115 个项目实现及 1 个通用标记 | 读取真实编译类，用匠魂、TPRT、饰品和铁魔法接口求绑定计划。对照 [hooks.json](../tools/p0/hooks.json)，不能因联动依赖缺失静默跳过。最终绑定另在服务端比较 |
| [条件与反例](../tools/p0/test_contracts.py) | 11 个模组开关、强制材料开关和骑士金属块标签，共 8,192 种布尔组合 | 对所有词条、材料定义和配方的条件结果按 ID 生成位图，比较固定摘要。另用内存副本模拟同数换 ID、调事件优先级、改概率比较符、改特性等级、删语言键、改条件和改 Mixin |
| [游戏内快照](../src/p0GameTest/java/org/mylove/tprt/p0/LiveContracts.java) | 四套独立 Forge GameTest 世界，覆盖 209 个有实现的 ID | 启动后和真正的数据包重载后分别核对物品、流体、方块、效果、实体、声音、伤害类型、配方、材料、特性、工具、标签、优先级与绑定 Hook。每个已加载词条都在固定材料的锚剑上单独注入一级和二级，比较属性、倍率、临时数据、词条顺序、存读和移除后的还原结果 |
| [机制场景](../src/p0GameTest/java/org/mylove/tprt/p0/MechanicsTests.java) | 有状态、有边界或通过事件结算的高风险机制 | 直接调用绑定的 Hook、派发 Forge 事件，或让测试实体实际命中。各场景见下表 |
| [数据模块](../src/p0GameTest/java/org/mylove/tprt/p0/DataEffectTests.java) | 34 个实际加载的多属性饰品词条，以及两项缺少外部注册的独立测试 | 核对属性标识、运算、等级倍率、不同槽位的 UUID 和纯外观槽不生效。独立案例只在内存副本中替换缺少的属性或工具统计量 |
| [存档和网络](../src/test/java/org/mylove/tprt/p0/PersistenceAndProtocolTest.java) | 4 种消息、字符串时间戳、旧键、容错和到期边界 | 比较固定字节序列、读完包体与再编码，检查中文、变长整数、64 字符截断和剩余秒数取整。游戏内另测玩家池数据写入、清理和恢复 |
| [P4 装备查询](../src/p0GameTest/java/org/mylove/tprt/p0/HudEquipmentTests.java) | 三个挚爱词条，实际加载词条的装卸样本和 768 组额外输入 | 用原版完整解析对照查询结果与 NBT。检查换装、破损与修复、原地修改、20 tick 刷新、同 UUID 的不同实体与数据包重载 |
| [P4 服务端发包](../src/p0GameTest/java/org/mylove/tprt/p0/HudSyncTests.java)与[客户端处理](../src/test/java/net/minecraftforge/network/HudPacketDeliveryTest.java) | 挚爱和双池两条下行消息 | 记录首包、节流、去重、清空、重连与复活等事件。单独调用两个实际处理器，检查工作排队、更新与清空时机 |
| [P5 双池](../src/p0GameTest/java/org/mylove/tprt/p0/PoolLifecycleTests.java)和[索敌](../src/p0GameTest/java/org/mylove/tprt/p0/PriorityWorldTests.java) | 玩家、饰品、批量实体、实际世界目标与原生算子 | 检查重复结算、事件重入、克隆、重连、玩家间发包隔离、批次扩缩与同分优先级 |

游戏内装卸通过匠魂 API 直接注入，方便覆盖隐藏项和没有常规获取途径的词条。它只证明该环境下能装卸、重建属性和存读。专属装备、特殊触发、获取流程和画面仍需相应场景的证据。实际测试用例数与词条数不可相加。

## 四套运行环境

| 环境 | Forge | 池后端 | 词条 ID | 材料定义 | 生效的配方 ID |
| --- | --- | --- | ---: | ---: | ---: |
| P3 最小依赖，不加载七组可选集成 | 47.3.38 | Rust JNI | 81 | 5 | 119 |
| 项目默认开发依赖，含灾变 | 47.3.38 | Rust JNI | 130 | 19 | 238 |
| 默认依赖，打开强制联动材料 | 47.3.38 | Java 回退 | 139 | 19 | 239 |
| 扩展联动 | 47.4.0 | Rust JNI | 209 | 37 | 352 |

扩展测试单次指定 Forge 47.4.0 和 Curios 5.14.1，以符合铁魔法依赖要求。另含灾变、铁魔法、冰与火、机械动力、Goety、ClouderTinker、不朽乐事、农夫乐事和 AE2 等。详细版本与文件摘要见 [extended.json](../tools/p0/extended.json)。项目常规编译和发布仍使用原有依赖。测试 JAR 放在 `build/p0/vendor/`，不提交第三方二进制文件。

### 必须保留的差异

- **海之珠泪和附魔**分别在对应联动加载时出现同名定义覆盖。保留 Java 与 JSON。海之珠泪通过静态 Forge 监听器响应，即使最终 Hook 列表为空，也要单测实际格挡。
- **源质蓄能**按实验分支记录。五次叠层后第六击引爆并获得回响，测试检查低血量时既有吸收量未被这段逻辑增加。文案与主线差异不在本批修改。
- **源流法强强化和灵魂汇聚**依赖 `traveloptics:aqua_spell_power` 和 `sakuratinker:soul_power`。本地 Traveloptics 与项目灾变版本不匹配，现有 SakuraTinker 组合在开发专服遇到客户端类或配置初始化错误。保留两项原始 ID、条件和完整定义。独立模块测试用原加载器和原参数，在私有副本里以已注册的数值类型代入，核对 1、2、5 级的 10% 与 8% 曲线。尚未验证两个外部模组真实注册后的联动效果。
- **破晓、附魔升华、幻影投掷**只匹配到基础名称，未找到同 ID 的本地定义或注册。继续检查原有文本、颜色及配方引用，不造出新玩法。`source_alloy_spell_cloth` 有定义但无同名基础翻译，保持原状。
- **已有的加载错误**单独保存在 [diagnostics.json](../tools/p0/diagnostics.json)。强制材料环境有 46 份满足静态条件却未能解析的 TPRT 配方。扩展服中 `materials/immortalers_delight/sniffer_fur/material_block` 缺少 `immortalers_delight:sniffer_fur_block`，353 份条件命中，实际加载 352 份。另有第三方数据、标签与属性诊断。测试比较来源、标识和出现次数，任何变化都要复核。通过仅表示复现了基准，不能据此认定启动日志完全无错。

联动排查中，本地 Traveloptics 5.4.4 启动时找不到灾变的 `DungeonEyeItem`。[6.0.0](https://www.curseforge.com/minecraft/mc-mods/to-tweaks-irons-spells/files/7358354) 的 JAR 也引用这一路径，[7.2.0](https://www.curseforge.com/minecraft/mc-mods/to-tweaks-irons-spells/files/9588270) 的依赖声明要求灾变至少 3.31，而项目固定在 3.26。SakuraTinker 1.4.1 在专服读取客户端配置时抛出异常。未为让测试通过而改动正式模组、词条条件或第三方代码。

## 关键场景与作者设计

| 场景 | 固定输入与预期 |
| --- | --- |
| 幸运一击 | 词条二级、输入伤害 10、幸运值 −1、0、1。逐击检查两档合法输出。实际随机调用不强求某轮两档都出现。另用源码反例保护严格比较符。触发频率和音效仍需统计与客户端复核 |
| 千年、逐夜烁光 | 千年按当前代码在 63、630、6307 及其前一个浮点值检查等级，保留多个等级共享阈值时的匹配顺序。逐夜烁光验证上限 100 与超过 100 的分支 |
| 瑟尼欧里斯 | 固定第十击和同一目标，以 15、16、17 点心火核对消耗、调息和叠层，重点保留刚好够付费的结果 |
| 在消失之前 | 还剩一点耐久、刚好损坏、保护期免损、六次命中重铸及冷却。验证离手优先攻击正在追击玩家的目标，握到主手后退出护主 |
| 纵使日薄西山 | 中立动物、等距敌人及更远的追击者同时存在时，验证距离和原始候选顺序。与离手护主的优先级分别验收 |
| 幸福护盾、万古长青、护符增强——生命延续 | 满血时 4 点治疗先按幸福护盾的加成产生 5.2 点护盾，再由万古长青将治疗事件改为约 7.8 点。另用 0.625 点治疗区分两件饰品交换处理顺序造成的一位浮点差别 |
| 贪欲、烈焰锻钢 | 命中前后血量变化、零实扣命中、层数上限与持续时间。火焰点数检查 20 层、199 与 200 tick 边界、只读展示与过期后重新积累 |
| 锻造钢、骑枪 | 第 1 至 7 步进度，第 8 步完成，保留名称和自定义数据。骑枪验证静止、侧方目标、两次穿刺顺序、后续 20% 增伤、耐久与同次冲锋去重 |
| 海之珠泪 | 使用真实匠魂盾，派发正面格挡事件。测试有无词条、举盾第 0、4、5 tick 的击退、缓慢、力量和吸收。事件被前置处理取消时不能当作有效格挡 |
| 伤害池与恢复池 | 两种词条叠加上限、12.5 伤害与 3.25 治疗先抵消得到 9.25 伤害，清空后读档，再加入 10 治疗留下 0.75 治疗，验证存档键和数据类型 |
| 龙神之力、身似琉璃、源质蓄能 | 扩展服另测。龙神之力以 200、201、209、210 等最大生命值检查非连续倍率和上限。身似琉璃同时保留对外增伤与承伤代价。源质蓄能观察六击序列 |

## 如何复跑

在项目根目录使用 JDK 17、Gradle Wrapper、Python 3.10 及以上。原生后端一致性测试仍要求可用的本地库及相应工具链。仓库已有的铁魔法和 GeckoLib 编译依赖也要在 `libs/` 中。Windows 示例使用 PowerShell。依赖已缓存时可附加 `--offline`。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
.\gradlew.bat p0Check
.\gradlew.bat p0Diagnostics -Pp0Minimal=true
.\gradlew.bat p0Diagnostics -Pp0ForceMaterials=true -Pp0Java=true
```

- `p0Check` 运行静态检查、反例、正式包核对、`p0Interop` 跨语言验证、JUnit、默认 GameTest 和日志比较。完整跨语言测试还需本机 Rust 和 C 编译器。`p0Diagnostics` 依赖真实测试服运行。各组世界分别位于 `build/p0/` 下的独立目录。测试不使用 `run/saves`。
- 快速检查可执行 `py -3 tools/p0/contracts.py` 和 `py -3 -m unittest discover -s tools/p0 -v`。在非 Windows 环境使用 `python3`。Gradle 也支持通过 `-Pp0Python=路径` 指定解释器。
- 扩展依赖仅用于测试。用 [stage.py](../tools/p0/stage.py) 从本地模组目录按文件摘要核对并复制所需 JAR 到测试目录。当前机器已准备好依赖，直接运行下面两行即可。清除 `build/` 后，可在第一行末尾追加一个或多个本地模组目录。缺少的文件会逐项报告，脚本不会下载、修改或扫描存档。

```powershell
py -3 tools/p0/stage.py
.\gradlew.bat p0Diagnostics -Pp0Extended=true '-Pforge_version=47.4.0'
```

扩展环境固定使用 [Iron’s Lib 2.5.0](https://modrinth.com/mod/irons-lib/version/uj5RMnom)。它只供扩展测试使用。两种配置开关分开执行。测试启动前清除本次报告的旧副本，进程退出后要求前后两份快照和测试服的通过记录同时存在，以捕获 Forge 启动失败但进程退出码为零的情况。

### 看哪里，如何判断

1. `build/p0/changes.txt` 给出未登记的变化。`build/p0/implementation-delta.txt` 给出相对 P0 的全部实现变化，包括已登记的 P2 指纹。`tools/p0/contracts.json` 来自固定提交。`--export-reference` 只从该 Git 对象重建到 `build/p0/contracts.from-git.json`，不会读取候选版生成期望。接口计划见 `tools/p0/hooks.json`，本次实测在 `build/p0/hooks.json`。
2. 测试服的实测值在 `build/p0/default.json`、`forced.json`、`extended.json` 及各自的 `-reloaded.json`。对照文件在 [GameTest 资源目录](../src/p0GameTest/resources/p0)。`*-diagnostics.json` 为本次日志摘要。完整日志在相应测试世界的 `logs/latest.log`，JUnit HTML 位于 `build/reports/tests/test/index.html`。
3. P0 默认严格报告实现变化，还原了 Java 去注释分词摘要和 Rust、C 源文件摘要。它们用来提醒复核未被场景覆盖的变更。结构重构可能改变摘要，即使玩法相同。后续每次先检查对应 ID、源码差异和旧版对照案例，再单独评审摘要变化。保留原始基准，禁止用新结果批量替换旧预期来消除失败。
4. 同一套环境下比较。事件绑定、资源、存档、触发时序或效果发生差异时先定位，确认属于授权变更再更新对应样本。常规回归不要混入版本升级或平衡改动。

## 尚需人工或真实整合包验收的部分

以下项目保留为待验收。通过上述测试不等于完整游玩验证。

| 项目 | 样本与复核步骤 | 留存证据 |
| --- | --- | --- |
| 客户端与语言 | 相同窗口、语言、资源包、GUI 缩放，分别检查骑枪第一和第三人称、弹射物、粒子、声音、HUD、书页、提示及首次引导 | 各语言截图、短录屏、引导开关及缺失模块组合 |
| 真实旧档和多人 | 复制带原装备和计时数据的旧存档。两名玩家切装、换维度、死亡、重登、再次保存后复读，检查效果归属、冷却和状态清理 | 记录模组清单、存档副本和前后 NBT。保留原件 |
| 词条特殊玩法 | 按逐项表验证对应部件、正确与错误装备槽、触发和不触发条件、叠加/清理、获取与回收。特别留意彩蛋、分支阈值、随机分布和跨模组组合 | 每个未覆盖触发保留输入、观察值、版本和复现步骤。不得用语言描述替代行为证据 |
| 外部联动 | 获得可共同启动的 Traveloptics 与 SakuraTinker 环境后，用真实源流法强、灵魂属性重测绑定、获取、显示和结算 | 独立配置的启动、重载和结算记录，不覆盖已有四套快照 |
| 性能 | 本次记录功能行为，未测量多人负载下的帧耗时与分配量。性能优化前固定场景交替采样 | 保存 JFR、缓存统计、网络包量和多轮分位数 |
