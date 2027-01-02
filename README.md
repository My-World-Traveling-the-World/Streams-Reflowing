# ![云游四海 · 河流重流 · STREAMS REFLOWING](docs/plaincraft-cover.png)

**[云游四海](https://github.com/My-World-Traveling-the-World)**　·　Minecraft 1.21.1　·　Fabric　·　Java 21　·　`2.12.8-fix30`

沿溪上行能找到高山湖，顺流而下会经过支流汇口与落差瀑布。重进世界时先校验存档中的河网，沿用可用板块，按需补齐缺失部分。

[文档中心](docs/README.md)　·　[安装指南](docs/guide/installation.md)　·　[配置说明](docs/guide/configuration.md)　·　[模组联动](docs/integration/overview.md)　·　[API 参考](docs/api/README.md)　·　[更新日志](CHANGELOG.md)　·　[待办任务](TASKS.md)

**沿线预热**　`fix30` 在 Chunky AutoGen `0.7.60` 预检时使用开局采样预算，按堆压力收缩，并暂停追加普通周边预取。取消后恢复游玩预算。兼容道路 `.326` 与 AutoGen `.59` 组合写出的河流板块，继续校验水文参数。[更新记录](CHANGELOG.md)

## ✨ 特性与能力边界

### ✅ 已实现

- **流域板块与水系网络**：按 `PlateLattice` 将主世界划分为连续流域板块，通过 `PlatePriorityFlood` 与 `NetworkTracer` 计算真实汇水路径，形成溪流、干流、跌水落差与蓄水湖泊（`FineLakeRefiner`）。
- **自定义河岸与数据驱动**：内置 **45 套** `bank_style` 群系河岸样式 JSON，区分河床（`bed`）、水位线（`waterline`）与坡岸（`bank`），并支持通过 `config/streamsreflowing/bank_styles/`、`bank_features/` 与数据包覆盖扩展。
- **动态河道群系与变色水体**：提供 `streamsreflowing:stream` 群系，支持 `rebiomeStreams` / `rebiomeLakes`（`0` 关闭 / `1` 原版与地形模组匹配河岸群系 / `2` 自适应周边水色的变色龙河流）。
- **完整流体与实体物理**：在保持 `minecraft:water` 原版方块的默认模式下（支持按需切换专用 `streamsreflowing:stream` 流体），提供下游水流推力、船只浮行不沉（`BoatMixin`）、掉落物限速漂流（`ItemEntityMixin`）、水生生物抗流豁免（`EntityFlowMixin` + `ignores_current` 标签）以及音频/气泡/瀑布白浪与漂浮杂物粒子。
- **开局预热与运行期缓存**：支持进世界前出生点预热、游玩中低优先级后台预热（`StreamsPrewarmService`）、区块生成非阻塞让路（`ChunkStepDefer`），并将水文结果持久化至存档 `streamsreflowing/<dimension>/r.<cx>.<cz>.srn`（`FileNetworkStore` v29）。
- **重进存档复用河网**　更新 AutoTune、VSS、Voxy、Diorama 或移除 Living Wind 后，可复用已校验的河网。全命中时直接交给后续规划阶段，缺失或损坏的板块按需补建。[缓存规则](docs/guide/faq.md)
- **主世界严格隔离**：通过 `GenerationRiverRouting` 将河网引擎绑定至主世界 `RandomState`，结构/洞穴回调按世界生成上下文精确匹配，下界与末地绝不创建或混用河网。
- **河湖施工高度上限**由 `maxRiverPlanY`（默认 `140`）统一控制，实际生成、水文接口与远景预览使用相同上限，支持保留低于海平面的玩家设置。
- **远景几何与联动生态**：通过 `WorldgenPreviewApi` 注册 `"rivers"` 远景几何预览（`Fidelity.GEOMETRY`，只读已就绪邻板、不建板），兼容 Distant Horizons、Sable / SableBeyond、Flowing Fluids、Physics Mod、ReTerraForged 与 C2ME，并在 `河流 → 长城 → 道路` 严格串行链路中首发就绪广播（`RiverReadinessBroadcast`）。

### 🧪 实验性

- **邻近水流桥接（`connectNearbyWater`）**：默认关闭。开启后尝试将断头溪流桥接至 `connectRadius`（默认自动 `24` 格）内的邻近水系，需额外构建邻板。
- **河网采样**采用 CPU 线程池。开局同优先级、同距离下，湖泊精采从第一圈开始有限提前，减少等待其他板块整片粗采样的时间。

### ⚠️ 已知限制

- **仅支持主世界**：设计上只在 `minecraft:overworld` 生成河流与湖泊；`/streams` 世界诊断指令在非主世界会直接拒绝。
- **`2.12.8-fix19` 湖岸调度待复测**。长洪泛可从新的岸线再次查找出口，开局优先调度等待前一圈结果的采样组。253 项 JUnit 回归与正式包、契约包构建通过。整轮耗时和实际出口待同种子复测。见[开发交接](HANDOFF.md)和[待办任务](TASKS.md)。

---

## 📦 环境与前置依赖

| 组件 | 要求 | 说明 |
| --- | --- | --- |
| **Minecraft** | `1.21.1` | 唯一目标游戏版本 |
| **Fabric Loader** | `>= 0.16.10` | 本机已使用 `0.19.3` 验证 |
| **Fabric API** | `*` | 必需（本机编译使用 `0.116.17+1.21.1`） |
| **PlainCraft Worldgen API** | `roadweaver_api >= 1.2.0` | 必需，提供就绪广播、负载信号与远景预览契约；`河流 → 长城 → 道路` 共装时**只装一份**（与当前道路或 Chunky AutoGen 合装时需 `>= 1.4.0`） |
| **Java** | `21+` | 编译与运行最低版本 |
| **Mod Menu** | 可选 | 提供模组列表配置入口（也可在「创建新世界」界面进入） |

---

## 🧭 文档导航

| 文档 | 内容摘要 |
| --- | --- |
| [文档中心](docs/README.md) | 全站文档索引与阅读路径 |
| [安装指南](docs/guide/installation.md) | 运行环境、前置安装与联动启动顺序 |
| [配置说明](docs/guide/configuration.md) | 三套 `.properties` 配置、河岸 JSON 与配置界面说明 |
| [指令手册](docs/guide/commands.md) | 全部 5 个 `/streams` 诊断/重生成指令与 JVM 调试参数 |
| [常见问题](docs/guide/faq.md) | 缓存失效、性能调优与常见排障 |
| [模组联动概览](docs/integration/overview.md) | `河流 → 长城 → 道路` 串行生态、依赖与兼容清单 |
| [Worldgen 接入与序贯流程](docs/integration/world-generation.md) | 生命周期时序、`RiverReadinessBroadcast` 与 `WorldgenPreviewApi` |
| [RiverPlanApi 开发文档](docs/api/README.md) | 只读水文契约、`planContractJar` 引入方式与调用示例 |
| [系统架构与生命周期](docs/architecture/overview.md) | 核心模块划分、预热状态机、缓存与性能策略 |
| [构建与测试](docs/development/building.md) | JDK 21 + Gradle 9.4.1 构建、`compat-inputs` 与 115 项 JUnit |
| [已知问题](docs/maintenance/known-issues.md) | 已确认的代码缺陷、策略限制与技术债记录 |
| [开发交接](HANDOFF.md) / [待办任务](TASKS.md) | 版本演进记录、核验边界与待推进事项 |

---

## 📜 版权与分发边界

> [!CAUTION]
> **请严格遵守上游版权与二次分发边界：**
> - 本模组上游为 **nicejohn** 的 **StreamsReflowing**（`2.12.8` / Minecraft `1.21.1` Fabric），`fabric.mod.json` 明确声明 **`All Rights Reserved`**。
> - 本仓库仅用于适配开发与源码存档，**未经原作者明确授权，不得公开发布或再分发派生构建产物（JAR）**。
> - 旧版本中来自 **shiroha-233** 的 RoadWeaver 地形采样适配层使用 MIT 许可，原许可见 [LICENSE-roadweaver-opencl.txt](src/main/resources/META-INF/LICENSE-roadweaver-opencl.txt)。

---

## 🤝 参与贡献与安全反馈

- 开发规范、构建要求与贡献边界请阅读 [贡献指南](CONTRIBUTING.md)。
- 发现安全漏洞或严重崩溃问题请阅读 [安全政策](SECURITY.md)，或通过仓库 Issues 提交诊断信息。

---

[公开项目目录](https://github.com/My-World-Traveling-the-World/.github/blob/main/README.md)　·　[长城](https://github.com/My-World-Traveling-the-World/PlainCraft-Great-Wall)　·　[道路](https://github.com/My-World-Traveling-the-World/Roadweaver-Remastered)　·　[世界生成 API](https://github.com/My-World-Traveling-the-World/PlainCraft-Worldgen-API)
