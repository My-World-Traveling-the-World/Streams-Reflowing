<div align="center">

# 🌊 云游四海 · 河流重流
### Streams Reflowing

**顺着溪流走过山谷，在任意地形中生成连续的流域水系、落差瀑布与高山湖泊。**

![Version](https://img.shields.io/badge/Version-2.12.8--fix19-2ea44f?style=flat-square)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-blue?style=flat-square)
![Fabric](https://img.shields.io/badge/Fabric-%3E%3D0.16.10-dbb98f?style=flat-square)
![Java](https://img.shields.io/badge/Java-21-orange?style=flat-square)
![License](https://img.shields.io/badge/License-ARR%20(OpenCL%3A%20MIT)-lightgrey?style=flat-square)
![GitHub Stars](https://img.shields.io/github/stars/My-World-Traveling-the-World/Streams-Reflowing?style=flat-square)
![GitHub Issues](https://img.shields.io/github/issues/My-World-Traveling-the-World/Streams-Reflowing?style=flat-square)

[文档中心](docs/README.md) · [安装指南](docs/guide/installation.md) · [配置说明](docs/guide/configuration.md) · [模组联动](docs/integration/overview.md) · [API 参考](docs/api/README.md) · [更新日志](CHANGELOG.md) · [待办任务](TASKS.md)

</div>

---

## ✨ 特性与能力边界

### ✅ 已实现

- **流域板块与水系网络**：按 `PlateLattice` 将主世界划分为连续流域板块，通过 `PlatePriorityFlood` 与 `NetworkTracer` 计算真实汇水路径，形成溪流、干流、跌水落差与蓄水湖泊（`FineLakeRefiner`）。
- **自定义河岸与数据驱动**：内置 **45 套** `bank_style` 群系河岸样式 JSON，区分河床（`bed`）、水位线（`waterline`）与坡岸（`bank`），并支持通过 `config/streamsreflowing/bank_styles/`、`bank_features/` 与数据包覆盖扩展。
- **动态河道群系与变色水体**：提供 `streamsreflowing:stream` 群系，支持 `rebiomeStreams` / `rebiomeLakes`（`0` 关闭 / `1` 原版与地形模组匹配河岸群系 / `2` 自适应周边水色的变色龙河流）。
- **完整流体与实体物理**：在保持 `minecraft:water` 原版方块的默认模式下（支持按需切换专用 `streamsreflowing:stream` 流体），提供下游水流推力、船只浮行不沉（`BoatMixin`）、掉落物限速漂流（`ItemEntityMixin`）、水生生物抗流豁免（`EntityFlowMixin` + `ignores_current` 标签）以及音频/气泡/瀑布白浪与漂浮杂物粒子。
- **开局预热与运行期缓存**：支持进世界前出生点预热、游玩中低优先级后台预热（`StreamsPrewarmService`）、区块生成非阻塞让路（`ChunkStepDefer`），并将水文结果持久化至存档 `streamsreflowing/<dimension>/r.<cx>.<cz>.srn`（`FileNetworkStore` v29）。
- **主世界严格隔离**：通过 `GenerationRiverRouting` 将河网引擎绑定至主世界 `RandomState`，结构/洞穴回调按世界生成上下文精确匹配，下界与末地绝不创建或混用河网。
- **河流高度上限门控**：`StreamsRiverHeightGateMixin` 拦截高于 `maxRiverPlanY`（默认 `140`）的水面与河床查询，向地形生成与下游模组统一返回无河道，避免高山悬河与异常跨水。
- **远景几何与联动生态**：通过 `WorldgenPreviewApi` 注册 `"rivers"` 远景几何预览（`Fidelity.GEOMETRY`，只读已就绪邻板、不建板），兼容 Distant Horizons、Sable / SableBeyond、Flowing Fluids、Physics Mod、ReTerraForged 与 C2ME，并在 `河流 → 长城 → 道路` 严格串行链路中首发就绪广播（`RiverReadinessBroadcast`）。

### 🧪 实验性

- **邻近水流桥接（`connectNearbyWater`）**：默认关闭。开启后尝试将断头溪流桥接至 `connectRadius`（默认自动 `24` 格）内的邻近水系，需额外构建邻板。
- **OpenCL GPU 精确地形采样（`gpuTerrainSampling`）**：内嵌源自 RoadWeaver 的 OpenCL 采样内核（MIT）。基于 PlainCraft 整合包策略默认关闭（`false`），将 OpenCL 算力保留给 C2ME 与 RoadWeaver。

### ⚠️ 已知限制

- **仅支持主世界**：设计上只在 `minecraft:overworld` 生成河流与湖泊；`/streams` 世界诊断指令在非主世界会直接拒绝。
- **配置界面双字段输入截断**：`StreamsUnifiedConfigScreen` 第 2 页的 `runtimeScanIntervalTicks` 与 `maxRiverPlanY` 文本框存在 `setMaxLength(1)` 截断缺陷，当前需直接编辑 `config/plaincraft-streams-prewarm.properties` 修改多位数值（详见[已知问题](docs/maintenance/known-issues.md)）。
- **远景预览未应用高度上限**：`RiverPreview` 当前直接读取 `RiverNetwork`，尚未执行 `maxRiverPlanY` 高度门控，高海拔区域可能出现预览与实际区块不一致。
- **`2.12.8-fix19` 实机整包待验**：`fix19` 已通过 112 项 JUnit 回归与 `remapJar` / `planContractJar` 构建，尚未在完整客户端整合包中启动验收（详见[开发交接](HANDOFF.md)与[待办任务](TASKS.md)）。

---

## 📦 环境与前置依赖

| 组件 | 要求 | 说明 |
| --- | --- | --- |
| **Minecraft** | `1.21.1` | 唯一目标游戏版本 |
| **Fabric Loader** | `>= 0.16.10` | 本机已使用 `0.19.3` 验证 |
| **Fabric API** | `*` | 必需（本机编译使用 `0.116.17+1.21.1`） |
| **PlainCraft Worldgen API** | `roadweaver_api >= 1.2.0` | 必需，提供就绪广播、负载信号与远景预览契约；`河流 → 长城 → 道路` 共装时**只装一份**（含新版道路时需 `>= 1.3.0`） |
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
| [构建与测试](docs/development/building.md) | JDK 21 + Gradle 9.4.1 构建、`compat-inputs` 与 112 项 JUnit |
| [已知问题](docs/maintenance/known-issues.md) | 已确认的代码缺陷、策略限制与技术债记录 |
| [开发交接](HANDOFF.md) / [待办任务](TASKS.md) | 版本演进记录、核验边界与待推进事项 |

---

## 📜 版权与分发边界

> [!CAUTION]
> **请严格遵守上游版权与二次分发边界：**
> - 本模组上游为 **nicejohn** 的 **StreamsReflowing**（`2.12.8` / Minecraft `1.21.1` Fabric），`fabric.mod.json` 明确声明 **`All Rights Reserved`**。
> - 本仓库仅用于适配开发与源码存档，**未经原作者明确授权，不得公开发布或再分发派生构建产物（JAR）**。
> - 仓库内嵌的 OpenCL 地形采样适配层（`src/main/java/dev/streamsreflowing/compat/streamscontrol/gpu/` 与 `src/main/resources/streamsreflowing/opencl/`）源自 **shiroha-233** 的 RoadWeaver OpenCL 层，遵循 **MIT License**（见 [LICENSE-roadweaver-opencl.txt](src/main/resources/META-INF/LICENSE-roadweaver-opencl.txt)）。

---

## 🤝 参与贡献与安全反馈

- 开发规范、构建要求与贡献边界请阅读 [贡献指南](CONTRIBUTING.md)。
- 发现安全漏洞或严重崩溃问题请阅读 [安全政策](SECURITY.md)，或通过仓库 Issues 提交诊断信息。
---

## 🧩 云游四海生态

本项目属于 **[云游四海（PlainCraft）](https://github.com/My-World-Traveling-the-World)** Minecraft 1.21.1 Fabric 开源模组生态：

- 🌏 **[云游四海组织主页](https://github.com/My-World-Traveling-the-World)** — 全生态 44 个公开模组/组件索引与世界生成架构总览
- 🔌 **[PlainCraft-Worldgen-API](https://github.com/My-World-Traveling-the-World/PlainCraft-Worldgen-API)** — 公共世界生成与负载协同前置契约（`roadweaver_api`）
- 🌊 **[Streams-Reflowing](https://github.com/My-World-Traveling-the-World/Streams-Reflowing)** → 🏯 **[PlainCraft-Great-Wall](https://github.com/My-World-Traveling-the-World/PlainCraft-Great-Wall)** → 🛤️ **[Roadweaver-Remastered](https://github.com/My-World-Traveling-the-World/Roadweaver-Remastered)** — 主世界严格串行生成核心三部曲
