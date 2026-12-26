# TPRT P3 入口、联动与词条结构整理

**本批保留 P2 的玩法，拆分注册职责和七个复杂词条的内部逻辑。** 2026-12-27 在 Windows x86-64、JDK 17 上验证。P0 原始提交仍为 `236946ffc4daf53efbd027d62dd80304469366e3`。P1 记录的主线差异仍未移植，P2 的索敌选择器没有变化。

[四套环境的 214 项覆盖表](tprt-p0-coverage.md) · [P0 完整说明](tprt-p0.md) · [P1 分支取舍](tprt-p1.md) · [P2 索敌对照](tprt-p2.md)

## 注册边界

[模组入口](../src/main/java/org/mylove/tprt/Tprt.java)保留模组 ID、公开入口、网络初始化、配置和启动顺序。网络仍先于配置和注册表初始化。双池后端选定后进入[核心注册](../src/main/java/org/mylove/tprt/registries/CoreRegistries.java)，依次处理流体、创造栏、物品、方块、效果、通用初始化监听、词条、实体和声音。`multi_curio_attribute` 沿用通用初始化事件的延迟注册时机。

核心注册后，仍先注册模组自己的 Forge 监听和创造栏监听，再进入[联动入口](../src/main/java/org/mylove/tprt/compat/OptionalIntegrations.java)。每组只在加载条件成立时调用原联动类的 `register` 方法。没有新增提前实例化的联动列表。

| 顺序 | 联动 | 组内次序 |
| ---: | --- | --- |
| 1 | 铁魔法 | 词条、效果、实体、实体属性监听、流体、物品、Forge 法术事件 |
| 2 | 不朽乐事 | 词条、物品 |
| 3 | Goety | 词条 |
| 4 | 灾变 | 词条、配方序列化器、实体、诅咒箭事件、效果、物品、流体 |
| 5 | 冰与火 | 词条、物品、流体 |
| 6 | ClouderTinker | 词条 |
| 7 | 机械动力 | 词条、物品、流体。锻造钢继续由核心注册 |

[编译产物顺序测试](../src/test/java/org/mylove/tprt/p0/BootstrapOrderTest.java)检查每组开关、条件跳转、调用顺序与监听目标。铁魔法的 `TprtIssEvents` 注册从主入口迁到 `IssCompat.register`，仍只注册一次。原有注册字段、各个事件优先级和网络消息顺序保留。

## 词条边界

七个原类继续接收 Hook，保留公开方法、字段、属性 UUID、NBT 键、联动检查和世界副作用。新类按计算职责分开。

| 原词条 | 拆出的逻辑 | 回归重点 |
| --- | --- | --- |
| 末日护甲 | [WorldEndRules](../src/main/java/org/mylove/tprt/Modifiers/re/WorldEndRules.java) | 15 条等级曲线，普通伤害和直接掉血使用同样的减伤与单击封顶顺序。生命锚点、狂暴和回溯时机仍由原类控制 |
| 幸福护盾 | [ShieldRules](../src/main/java/org/mylove/tprt/Modifiers/re/ShieldRules.java) | 进食与饥饿值增加各用原有下限，半血判定、抗性上限、外来吸收优先扣除和终幕触发条件不变 |
| 瑟尼欧里斯、万般皆允 | [StolenPowerRules](../src/main/java/org/mylove/tprt/common/modifier/StolenPowerRules.java) | 两个独立不可变参数组。只共享计算步骤，分开维护心火与禁忌、属性修正、连击、目标、冷却和计时 |
| 在消失之前 | [VanishTimers](../src/main/java/org/mylove/tprt/Modifiers/re/VanishTimers.java) | 旧档计时只迁移一次。保护期内冷却仍生效但隐藏倒计时。真剑重铸后清理弹射物副本，不二次启动冷却 |
| 纵使日薄西山 | [SunsetArrowRules](../src/main/java/org/mylove/tprt/Modifiers/re/SunsetArrowRules.java) | 箭矢穿透、离手连斩、折返伤害、路标回填向上取整、轨道和线段距离。箭矢消费、目标筛选和装备修复留在原类 |
| 终末挽歌 | [ElegyMark](../src/main/java/org/mylove/tprt/Modifiers/re/ElegyMark.java) | 每个目标独立计时和存伤。先检查斩杀与到期，之后才脉冲。原事件处理器负责移除印记、伤害、播放特效和发放奖励 |

两把武器的不同数值专门做了对照。下表按上面两个词条的原始定义保留。

| 项目 | 瑟尼欧里斯 | 万般皆允 |
| --- | ---: | ---: |
| 每层偷甲 | 4% | 2% |
| 维持时间 | 120 tick | 100 tick |
| 最低质量 | 8 | 5 |
| 转化基数 | 0.0030 | 0.0025 |
| 每层连击加成 | 18% | 15% |
| 每次普通积累 | 心火 10 | 禁忌 4 |

同样保留 `1 / 2 / 4 / 8 / 16` 的消耗档位与原浮点求值顺序。质量为正但低于最低质量时，读取已有值的路径仍使用该正值。没有为了统一公式而重新限制历史数值。

## 验收记录

- 逐项核对 214 个 ID、1,256 份资源、注册表、网络与 Mixin。原始实现清单未被候选版覆盖。[注册审查记录](../contracts/reviews/p3-registration.json)和[词条审查记录](../contracts/reviews/p3-traits.json)分别列出变更前后的指纹。P3 合计 15 个既有 Java 文件和 8 个新类，正式 JAR 包含这些类，未包含测试夹具。
- 七个词条在拆分前后的 `javap -public -constants -s` 输出相同。另用固定版本检查了 181 项常量及资源标识符声明和 87 项公开声明。全部事件声明和注册语句按迁移位置校正后逐项匹配。
- [拆分前采集的曲线](../src/p0GameTest/resources/p0/world-end-curves.json)覆盖 15 个公开等级函数、21 种等级输入。整数直接比较，浮点数按原始位比较，315 个结果全部一致。
- [独立规则测试](../src/test/java/org/mylove/tprt/Modifiers/re/ModifierRulesTest.java)与[游戏内边界场景](../src/p0GameTest/java/org/mylove/tprt/p0/TraitBoundaryTests.java)共同验证。挽歌存入 4 点余音后，前 99 tick 共脉冲四次，第 100 tick 直接引爆。P2 的固定样本仍为普通与消逝飞斩各 9.84 点、守望箭 4 点和 1 个路标。
- 默认 `p0Check` 通过。常规 JUnit 62 项，Python 21 项，无 C 的 Rust 后端 JVM 26 项，纯 Java 后端 JVM 19 项，Rust 单元测试 8 项，C 固定向量 12 组。30 个 JNI 导出和 5 个 C 入口无差异。各组复用测试，计数不能相加作为独立功能数量。

| 环境 | 加载词条 | 本模组材料 | 配方 | GameTest |
| --- | ---: | ---: | ---: | ---: |
| 最小依赖 | 81 | 5 | 119 | 25/25 |
| 默认开发环境 | 130 | 19 | 238 | 25/25 |
| 强制材料、纯 Java 后端 | 139 | 19 | 239 | 25/25 |
| 扩展联动、含 P1 方法对照 | 209 | 37 | 352 | 29/29 |

四套环境的启动与重载快照均相同，已知加载诊断与参考记录相符。最小环境在拆分入口前记录，关闭全部七组可选集成。该环境下 `tears_of_the_pearl_of_the_sea` 仍有 JSON 定义，不触发灾变的格挡监听。原本就缺少注册输入的三份灾变配方单独记录，未改其加载条件。

## 复跑和范围

沿用 [P0 工具链与扩展依赖准备](tprt-p0.md)，在项目根目录执行。已有依赖缓存时可以附加 `--offline`。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
.\gradlew.bat p0Check
.\gradlew.bat p0Diagnostics -Pp0Minimal=true
.\gradlew.bat p0Diagnostics -Pp0ForceMaterials=true -Pp0Java=true
.\gradlew.bat -I tools/p1/review.gradle p1Check -Pp0Extended=true '-Pforge_version=47.4.0'
```

本机 `build/p3/patches/` 下保留七组正式代码补丁，基于 P2 工作区生成。逐组在临时副本应用并核对结果，再检查反向应用。测试、文档和审查记录另留在工作区，未提交 Git。清理构建目录会移除补丁副本。

本次没有优化事件缓存、HUD 同步、Hook 基类或原生双池。仍有两个外部属性只能通过独立模块验证，三个仅匹配到名称的条目原样保留。真实旧存档、完整客户端画面与音效、多人长时游玩仍需要对应环境验收。
