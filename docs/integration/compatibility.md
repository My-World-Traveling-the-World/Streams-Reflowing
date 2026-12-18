# 第三方模组兼容机制

[返回联动概览](overview.md) · [世界生成与串行流程](world-generation.md)

Streams Reflowing 针对常见世界生成、LOD 渲染、水体物理与多线程调度模组内置了专门的兼容桥接，所有桥接均为软依赖，未安装对应模组时零副作用。

---

## 兼容矩阵

| 模组 / 生态 | 集成方式 | 核心实现类 | 默认状态与控制键 |
| --- | --- | --- | --- |
| **PlainCraft Great Wall** | `RiverPlanApi` + `RiverReadinessBroadcast` | `StreamsPlanProvider`、`WorldBoundRiverSession` | 默认启用；受 `enabled` / `startupRadiusChunks` 控制 |
| **RoadWeaver** | `PlainCraftRoadWeaverBridge` + `RiverPlanApi` + `RiverReadinessBroadcast` | `PlainCraftRoadWeaverBridge`、`StreamsSamplerModeController` | 默认启用 |
| **C2ME** | 非阻塞区块步骤让路 + 线程协调 | `ChunkStepDefer`、`ChunkStepMixin` | `fastChunkLoading=true`（仅检测到 `c2me` 时启用） |
| **HyperSpeed / Chunky** | 负载信号契约让路（`RoadLoadSignalsRegistry`） | `StreamsRuntimeLoadPolicy`、`StreamsSamplerModeController` | 自动响应 `cpuProtection` / `PREGENERATION` / `ChunkyExclusive` |
| **Distant Horizons** | DH API `DhApiChunkProcessingEvent` | `DistantHorizonsCompat` | 检测到 `distanthorizons` 时自动注册 |
| **Sable & Sable Beyond** | 物理前 Tick 推进 + Mixin 水流屏蔽 | `SableFlowCompat`、`SableFlowCore`、`SableBeyondWaterMixin` | `vesselDriftSpeed=30.0`；`sable_beyond >= 0.5` 时注入 Mixin |
| **Flowing Fluids** | API 流体豁免 + 专用流态水方块 | `FlowingFluidsCompat`、`StreamFluids` | `bakedFluidWhenFlowingFluids=true` |
| **Physics Mod** | 关闭冲突的水体流动动画字段 | `PhysicsModCompat` | `physicsModWater=1` |
| **ReTerraForged** | 地形/河面高度与流场底层桥接 | `RTFBridge`、`RTFFlowUnderlay`、`RTFFlowClientSweep` | `reterraforgedCompat=true` |
| **Mod Menu** | 配置界面工厂覆盖 | `StreamsModMenu`、`StreamsModMenuMixin` | 始终指向 `StreamsUnifiedConfigScreen` |

---

## 重点兼容机制解析

### 1. Distant Horizons（LOD 渲染）
- 在客户端初始化阶段，若检测到 `distanthorizons` 已加载，`StreamsReflowingFabricClient` 注册 `DistantHorizonsCompat.init()`。
- 通过 `DhApiChunkProcessingEvent` 拦截属于 `streamsreflowing:` 命名空间的方块（例如专用流态水方块 `streamsreflowing:stream`），向 DH 覆盖报告为 `minecraft:water`，避免远景 LOD 将自定义水流块渲染为空白或未知方块。

### 2. Sable 与 Sable Beyond（物理船只与子世界）
- 检测到 `sable` 时，`StreamsReflowingFabric` 注册 `FabricSablePrePhysicsTickEvent` 回调至 `SableFlowCore.onPrePhysics(...)`。
- 本模组按 `vesselDriftSpeed / 20.0` 计算目标流速，对与流动水体接触的物理船只施加平滑下游加速度，同时在 `SableBeyondWaterMixin`（由 `StreamsMixinPlugin` 在检测到 `sable_beyond >= 0.5` 时条件激活）中抑制 `FlowingFluidSubLevelForceHandler.sampleFluidBlock` 的原生水力，防止两套推力叠加失控。

### 3. Flowing Fluids（有限水体模组）
- 当安装 `flowing_fluids` 且 `bakedFluidWhenFlowingFluids=true` 时，河流通道改用模组专用流体 `streamsreflowing:stream`（`StreamFluids.SOURCE` / `FLOWING`）而非原版 `minecraft:water`，防止有限水体物理把溪流抽干。
- 在 `SERVER_STARTED` 阶段，调用 `FlowingFluidsCompat.exemptFluids(server, StreamFluids.SOURCE, StreamFluids.FLOWING)` 反射通知 `traben.flowing_fluids.api.FlowingFluidsAPI.disableThisFluid` 对溪流流体豁免。

### 4. Physics Mod（水面动画冲突规避）
- 当 `physicsModWater=1`（默认）时，`PhysicsModCompat.silenceWaterEffect()` 会在读取配置时反射将 `net.diebuddies.config.ConfigClient.liquidPhysics` 设为 `false`，保留海洋波浪的同时防止其与本模组的溪流流向动画重叠闪烁。

### 5. ReTerraForged（地形与底层流场）
- 当 `reterraforgedCompat=true`（默认）时，`StreamsWorldgen` 通过 `RTFBridge.handleFor(randomState)` 直接读取 RTF 高度与河道标记，并在区块加载/卸载时同步维护 `RTFFlowUnderlay` 与客户端 `RTFFlowClientSweep`，使 RTF 河流获得连贯的下游水流与漫水表现。

### 6. C2ME、HyperSpeed 与 Chunky（并发让路与负载礼让）
- **C2ME 非阻塞让路**：`ChunkStepDefer` 在检测到 `c2me` 加载且 `fastChunkLoading=true` 时，于 `ChunkStep.apply`（`CARVERS` 与 `FEATURES` 阶段）检查所需河流板块是否就绪；未就绪则返回延迟 `CompletableFuture`，不阻塞 C2ME 工作线程等待。
- **动态线程礼让**：`StreamsRuntimeLoadPolicy` 持续查询 `RoadLoadSignalsRegistry`：
  - 若 `cpuProtection()`（如 HyperSpeed 超速飞行巡航）或 `LoadKind.PREGENERATION`（Chunky 预生成）活跃，或处于 `ChunkyExclusive` 模式，则将运行期预热推荐线程压至 `0` 并暂停许可；
  - 玩家前台交互（`foregroundInteraction()`）压至 `1` 线程；前台移动（`foregroundActivity()`）减半；
  - 采纳上游 `recommendedThreadsFor("streams", current)` 的最小值，并通过 2 秒上升 / 1 秒下降的迟滞窗口防抖（消除 5⇄3 线程震荡）。
