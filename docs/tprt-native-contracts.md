# TPRT 跨语言接口契约与 P0 一致性测试

**参考版本为 `236946ffc4daf53efbd027d62dd80304469366e3`，双池 ABI 和算子 ABI 均为 v1。** 首批只增加验证、测试夹具和构建任务。[P5](tprt-p5.md) 更新了内核和内部存储，保留两份 v1 契约、Java 调度阈值、词条数值、存档和随机规则。

[架构设计](tprt-language-design.md) · [P0 全套说明](tprt-p0.md) · [机器可读接口清单](../contracts/native/v1.json) · [算子样例](../contracts/cases/operators-v1.json) · [双池事件序列](../contracts/cases/pool-v1.json)

## 怎么跑

在项目根目录使用 JDK 17、Python 3.10 及以上、Rust 工具链和 C 编译器。Windows 默认使用 `py` 和 MinGW 的 `gcc`，其他平台使用 `python3` 和 `cc`。可通过 Gradle 的 `-Pp0Python` 和环境变量 `CC` 指定本机程序。已有依赖缓存时可以加 `--offline`。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
.\gradlew.bat p0Interop
.\gradlew.bat p0Check
```

通常只需运行一条。第一条适合检查语言边界，第二条包含第一条以及正式包、原有内容清单和 Forge 世界检查。只改契约时可先运行 `py -3 -m unittest discover -s tools/p0 -p test_interop.py`。不需要启动客户端或改动玩家存档。

| 任务 | 主要检查 |
| --- | --- |
| `p0Abi` | JDK 的 `javap -p -s` 读取实际字节码。比对 Java 参数名与描述符、Rust 导出名、静态接收者、返回值、数组类型与参数次序。核对两份主机动态库的 30 个 JNI 导出符号 |
| `p0Cases` | 原 P0 静态检查和反例。新增反例用内存副本交换同类型参数、改变位宽、移除导出标记、改可写指针、交换结果字段和改常量。不会加载故意损坏的动态库 |
| `p0CKernels` | 将 [C 内核](../native/tprt_pool/csrc/tprt_ops.c)与测试驱动编进独立程序，对同一输入分别运行内部标量函数和真实 CPU 分发入口。检查返回值、索引次序、输出前后的保护值 |
| `p0RustUnit` | 在独立目标目录执行 `cargo test --locked --offline --lib`，复跑原有 Rust 测试 |
| `p0JavaOnly` | 独立 JVM，强制禁用原生库。包括请求原生时的真实 Java 回退与调用计数 |
| `p0RustOnly` | 由 `rustc` 直接编译同一份无外部依赖的 crate，不启用 `tprt_c_ops`。单独的测试类路径优先加载这份库，要求能力位为 8，运行固定样例和已有随机对等测试 |
| `test` | 正常构建产物和现有 JUnit 测试。原生能力、路由计数和固定结果都记录在报告中。测试用 Rust 库和 C 驱动不会进入发布 JAR |

[检查器](../tools/p0/interop.py)还会对照 JDK 的 `include/jni.h` 检查 [Rust 手写 JNI 表](../native/tprt_pool/src/jni_sys.rs)的字段次序、14 个有类型的回调签名、指针方向与基本类型别名。Rust 与 C 的 5 个入口覆盖能力查询和四个计算函数。签名读取按当前 v1 声明形式编写，若改用宏生成、JNI 重载或动态注册，应先扩展检查器，再更新契约。

## 怎么读这些数据

- 接口清单使用 JVM 描述符保存类型，`params` 数组按 Java 的顺序保存参数名。Rust 默认按蛇形命名映射，`nativeTickBatch` 的两个 `out_dmg_*` 缩写在 `rustNames` 中显式列出。检查器同时验证数据池规则等级、类型、标志位、动作编号与结果字段。
- 原生能力位分别为 C 已链接 1、AVX2 2、FMA 4、直接缓冲区 8。能力存在只表示可用。P5 的视角评分在至少 16 项且具备 AVX2 时使用不含 FMA 的向量路径。双锥追踪的 AVX2/FMA 和纯 Rust 路径从 128 项起使用同一分数上界。自动模式的四个默认批量阈值保持在 16、16、12、32。
- 空间工作区是本机字节序。设跨度为 S，X、Y、Z、眼部 Y 四列起始字节为 0、8S、16S、24S，索引从 32S 起，占用总空间 36S。双锥索敌的 Y 列装入目标中点。测试覆盖扩容、尾部、对齐、容量不足、非直接缓冲区与空批次。v1 中部分无效输入和合法空结果共用 0 或 −1，不根据返回值擅自补算。

### 算子用例

[12 组固定向量](../contracts/cases/operators-v1.json)由 Java、Rust 和 C 共用。`args` 按 v1 参数顺序表示数组之后的标量。圆锥筛选按输入顺序返回所有索引，评分与双锥索敌只返回单个索引。并列最低分保持最先遇到者。手工边界算例使用距离范围 [1, 5] 与余弦阈值 0.8，点 (3, 0, 4) 正好落在两条边界上，应保留索引 1，结果为 [0, 1, 4]。

[算子测试](../src/test/java/org/mylove/tprt/perf/ops/NativeOperatorContractTest.java)还会在每个阈值的前一项、等于阈值和后一项，以及 1、3、4、7、8、64、65、512 项上比较结果和实际路由。空间算子分别使用数组和直接缓冲区，数值缩放使用现有数组入口。输入列和未使用的输出范围也有检查。

**已复现的 v1 差异**　当上限参数为 0、倍率为 1、下限为 0、输入为 `2e30f` 时，Java 保留 `2e30f`，Rust 与 C 得到 `1e30f`。Java 在这条分支使用 `Float.MAX_VALUE`，两个原生实现使用 `1e30f`。仅该样例允许独立的 `nativeExpected`，同时覆盖向量段与尾部。当前不改公式，也不将它推定为词条设计错误。测试通过表示原有差异被准确复现。

### 双池用例

[事件序列测试](../src/test/java/org/mylove/tprt/pool/NativePoolContractTest.java)按 [固定输入](../contracts/cases/pool-v1.json)依次提交，每次先校验完整的返回字段再继续。12.5 点伤害和 3.25 点恢复先抵消到 9.25 点伤害，后续再覆盖紧急治疗、伤害拆分、直接改血保护、单次上限和外部桥接池。另有三实体四个时刻的批量结算、嵌套令牌、规则重载，以及独立 Java 账本和当前后端之间的快照往返。

同一笔写入不会在游戏世界中发两次。测试在独立账本里从相同初态回放，不向正式存档写入，也不允许一次原生故障隐式变成第二次扣账。

## P5 增量验证

- [C 对照驱动](../tools/p0/priority_vectors.c) 在 12 组固定向量之外，分别验证 32,768 批优先评分和 32,768 批双锥追踪。优先评分覆盖向量尾部、相差一个浮点间隔的分数、极小眼部距离和非有限值。
- [双池批处理测试](../src/test/java/org/mylove/tprt/pool/NativePoolBatchContractTest.java)配合 [Rust 缓冲测试](../native/tprt_pool/src/tick_buffers.rs)检查输入与输出共用数组、短输出、批次收缩、多线程与重入。[发布包对照](../tools/p5/verify_binary.py)独立检查同一后端的新旧选择结果。
- 极端几何样本中，原版向量追踪与 Java 在点积、余弦边界及舍入次序上可能选出不同目标。P5 不改变自动阈值，也不把这类差异改写成共同的预期。按各自 P4 后端逐批复核，详见 [P5 实测记录](tprt-p5.md)。

## 复核结果与维护

2026-12-26 在 Windows x86-64、JDK 17 下执行默认 `p0Check`，随后用 `p0Interop --rerun-tasks` 强制重跑跨语言任务。两份动态库的 JNI 导出均通过检查。以下结果来自独立进程，各组复用同一批样例。

| 环境 | 本次实测 |
| --- | --- |
| 常规 JUnit | 49 项通过，能力位 15，Rust 链接 C，支持 AVX2、FMA 和直接缓冲区 |
| 仅 Rust 的原生库 | 26 项通过，能力位 8，包含原有随机对等测试 |
| 强制 Java | 19 项通过，能力位 0，原生调用计数为零 |
| C 独立程序 | 12 组固定输入，标量与 CPU 分发入口均通过，C 能力位 7 |
| Rust 与 Python | 8 个 Rust 单元测试、18 个 Python 检查通过 |
| 默认 Forge 测试服 | 16 个 GameTest 通过，重载前后和原始诊断基准一致 |

- `build/p0/interop/abi.json` 记录编译产物、导出符号检查和差异。C 驱动及独立 Rust 库位于同一测试目录下。
- 三组 JVM 报告位于 `build/reports/tests/{test,p0RustOnly,p0JavaOnly}/index.html`。查看 `NativeOperatorContractTest` 的标准输出可确认实际后端。跨组会重复跑相同样例，不能把计数当成互不重复的玩法数量。
- 新增算子时先写固定输入、参数含义、空结果、同分策略与手工可核验的期望，再实现 Java 参考路径和原生路径。普通重构不要重写 v1 样本。确需变更 ABI 时保留 v1，另建版本并显式协商能力。
- 全套检查仅针对执行机器能加载的目标。跨平台结果、不同 CPU 和完整客户端体验仍需相应环境实测。测试计时不能直接用于推断游戏性能。
