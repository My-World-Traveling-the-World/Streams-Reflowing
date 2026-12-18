# 系统架构概览

[返回文档中心](../README.md) · [生命周期管理](lifecycle.md) · [性能与缓存机制](performance.md)

Streams Reflowing 采用**纯水文核心与 Fabric 平台层解耦**的分层设计：水文计算、板块索引与文件存储不直接耦合 Minecraft 加载器事件，由 `StreamsWorldgen` 与 `compat` 层完成世界挂载、线程调度与跨模组契约发布。

---

## 一、模块分层拓扑

```mermaid
flowchart TB
    subgraph API["对外契约层 (dev.streamsreflowing.api)"]
        RPA["RiverPlanApi (VERSION=1)"]
    end

    subgraph Fabric["Fabric 接入与 Mixin 层"]
        Entry["StreamsReflowingFabric / Client"]
        Cfg["StreamsConfigFabric"]
        Mixins["Lifecycle / HeightGate / Fluid / Flow / UI Mixins"]
    end

    subgraph Worldgen["世界生成与路由层 (worldgen.*)"]
        SW["StreamsWorldgen & GenerationRiverRouting"]
        Features["RiverCarver / WaterSkin / Vegetation / SnowCleanup / Flow"]
        Defer["ChunkStepDefer & StreamPrefetcher"]
        Store["FileNetworkStore (.srn v29) & ChunkPlanCache"]
        Bank["BankStyle / BankFeature (45 套预设)"]
    end

    subgraph Core["纯水文核心引擎 (core.*)"]
        Engine["RiverEngine & RiverPlateNetworks"]
        Plate["PlateLattice / PlatePriorityFlood / NetworkTracer"]
        Query["NearestRiverIndex / FineLakeRefiner / RiverWaterGeometry"]
        Preview["RiverPreview (只读冻结快照)"]
        Grid["LowResGrid & CachingTerrainSampler"]
    end

    subgraph Control["调度与兼容控制层 (compat.*)"]
        Prewarm["StreamsPrewarmService & RuntimePrewarmQueue"]
        Policy["StreamsRuntimeLoadPolicy & SamplerModeController"]
        Bridge["PlainCraftRoadWeaverBridge / RiverPreviewProvider"]
        GPU["gpu.* (OpenCL 精确采样 · MIT)"]
    end

    Entry --> RPA
    Entry --> Cfg
    Entry --> Bridge
    Mixins --> SW
    Mixins --> Prewarm
    Mixins --> Engine
    SW --> Engine
    SW --> Store
    Defer --> Engine
    Prewarm --> Policy
    Prewarm --> SW
    Engine --> Plate
    Engine --> Query
    Engine --> Preview
    Grid --> GPU
```

---

## 二、核心包职责说明

| 包路径 | 核心类示例 | 主要职责 |
| --- | --- | --- |
| `dev.streamsreflowing.api` | `RiverPlanApi` | 零游戏依赖的只读水文契约包（通过 `planContractJar` 导出） |
| `dev.streamsreflowing.core` | `RiverEngine`、`RiverPlateNetworks`、`RiverPreview`、`RiverWaterGeometry` | 水文发动机、单列规划（`plan`/`planLean`/`altPlan`）、只读远景几何快照 |
| `dev.streamsreflowing.core.plate` | `PlateLattice`、`PlateDomain`、`PlateKey` | 基于随机种子的抖动流域板块网格映射 |
| `dev.streamsreflowing.core.river` | `PlatePriorityFlood`、`NetworkTracer`、`NearestRiverIndex`、`FineLakeRefiner` | 优先队列填洼（`DoubleMinHeap`）、河网追踪、空间桶流式去重索引与湖泊精细化 |
| `dev.streamsreflowing.core.cache` | `PlateRiverCache`、`NetworkStore` | 世界内板块构建去重、超时保底、异步认领与内存淘汰缓存 |
| `dev.streamsreflowing.core.grid` | `LowResGrid` | 粗/精混合地形采样网格，支持后台限流与（可选）OpenCL 批采样 |
| `dev.streamsreflowing.worldgen` | `StreamsWorldgen`、`GenerationRiverRouting`、`ChunkStepDefer`、`StreamPrefetcher`、`FileNetworkStore` | 主世界绑定、随机态路由、区块让路、预取车道与 `.srn` 磁盘持久化 |
| `dev.streamsreflowing.worldgen.bank` | `BankStyle`、`BankFeature`、`BankStyleLoader`、`BankFeatureLoader` | 45 套内置河岸样式与用户/数据包自定义换皮及地物规则 |
| `dev.streamsreflowing.flow` | `StreamFlowGrid`、`ClientFlowGrids`、`RawFlowTileStore`、`MobFlowOverrides` | 区块级下游流向网格、服务端到客户端网络同步与实体豁免列表 |
| `dev.streamsreflowing.compat` | `StreamsPlanProvider`、`WorldBoundRiverSession`、`RiverPreviewProvider`、`SableFlowCore` | `RiverPlanApi` 提供方、世界卸载守卫、远景注册及 Sable/FlowingFluids/PhysicsMod 兼容 |
| `dev.streamsreflowing.compat.streamscontrol` | `StreamsPrewarmService`、`RiverStartupReadiness`、`RiverStartupSession`、`StreamsRuntimeLoadPolicy` | 开局/运行期预热、就绪广播门、自适应线程限流、统一设置界面与 OpenCL 层 |
| `dev.streamsreflowing.command` | `StreamsCommands`、`RegenPending`、`WelcomedPlayers` | 5 个 `/streams` 诊断与重生成指令、欢迎信息持久化 |
| `dev.streamsreflowing.fabric` | `StreamsReflowingFabric`、`StreamsConfigFabric`、`fabric.mixin.*` | Fabric 入口、配置管理与热监听、生物群系/流体/高度门控/加载界面 Mixin |

> [!NOTE]
> `src/main/java/dev/streamsreflowing/forge/` 与 `neoforge/` 目录下各保留 2 个原多加载器工程遗留 Mixin，已由 `build.gradle` 的 `sourceSets.main.java.exclude` 明确排除出 Fabric 编译。
