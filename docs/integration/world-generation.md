# 世界生成与串行流程

[返回联动概览](overview.md) · [生命周期架构](../architecture/lifecycle.md) · [API 参考](../api/README.md)

当 Streams Reflowing、PlainCraft Great Wall（长城）与 RoadWeaver（道路）同时存在于整合包时，三者采用 **严格的串行初始化顺序：`河流 → 长城 → 道路`**，保证地形水系率先冻结，后续结构选线与道路规划均读取同一份权威水文结果。

---

## 一、串行启动时序图

```mermaid
sequenceDiagram
    autonumber
    participant MC as MinecraftServer
    participant SR as StreamsReflowing (priority 900)
    participant API as plaincraft-worldgen-api (RiverReadinessBroadcast)
    participant GW as PlainCraft Great Wall
    participant RW as RoadWeaver

    MC->>SR: createLevels (setInitialSpawn 之前)
    SR->>SR: beginStartup 检查磁盘缓存并建板
    SR->>API: publishStartupReadiness (COMPLETE/DISABLED 时 publishReady)
    API-->>GW: RiverReadinessListener 回调
    RW->>SR: RoadStartupGate 轮询 RiverPlanApi.startup()

    MC->>SR: prepareLevels (HEAD)
    SR->>SR: beginStartup 幂等兜底
    SR->>API: publishStartupReadiness

    RW->>SR: PlanningLifecycleApi.onInitialGenerationStart()
    SR->>SR: enterInitialGeneration() 提升采样线程档位
    GW->>SR: RiverPlanApi.startup() -> COMPLETE & open() -> macroWaterScope()
    RW->>SR: RiverPlanApi.open() -> column() / lake() / platesNear()
    RW->>SR: PlanningLifecycleApi.onInitialGenerationEnd()
    SR->>SR: exitInitialGeneration() 恢复运行期线程上限

    MC->>SR: stopServer (HEAD)
    SR->>SR: StreamsPrewarmService.stop()
    SR->>API: RiverReadinessBroadcast.reset()
```

---

## 二、关键联动契约与桥接

### 1. 就绪门控与 `StreamsServerLifecycleMixin`
- `StreamsServerLifecycleMixin` 以 `@Mixin(value = MinecraftServer.class, priority = 900)` 注入 `createLevels`（`setInitialSpawn` 之前）与 `prepareLevels`（`HEAD`）。
- 仅靠 Mixin 优先级无法在所有情况下唯一约束下游顺序，因此由河流自身持有 `RiverStartupReadiness` 结果门：
  - 只有当结果门处于 `COMPLETE`（预热成功）或 `DISABLED`（用户显式关闭开局预热）时，才会调用 `RiverReadinessBroadcast.publishReady("streams")`；
  - 若预热异常失败（`FAILED`）或服务器停止（`STOPPED`），结果门**绝不伪造就绪信号**，下游可通过 `RiverPlanApi.startup(world)` 读取确切的失败原因（`reason`）。

### 2. 双向道路桥接（`PlainCraftRoadWeaverBridge`）
在 `StreamsReflowingFabric.onInitialize()` 阶段注册：
- **提供 `StreamsThreadControl`**：向 `RoadLoadSignalsRegistry.registerStreamsThreadControl(...)` 注册控制通道，供道路的预生成协调器按契约调整 `setChunkySupplyThreads(threads)` 与 `setChunkyExclusive(exclusive)`。
- **监听 `PlanningLifecycleApi`**：响应道路的 `onInitialGenerationStart()` / `onInitialGenerationEnd(...)`，在道路初始规划期间动态调用 `StreamsSamplerModeController.enterInitialGeneration()` / `exitInitialGeneration()` 协调采样线程与板块缓存容量。

### 3. 远景几何预览（`RiverPreviewProvider`）
在 `StreamsReflowingFabric.onInitialize()` 注册 `WorldgenPreviewApi.register("rivers", RiverPreviewProvider::peek)`：
- **严格只读，零建板**：`engineIfPresent(level)` 与 `engine.peekPreview(cx, cz)` 仅读取当前世界内存中已就绪邻板的冻结引用（`RiverPreview`）；任一所需邻板未就绪即返回 `WorldgenPreviewApi.Chunk.unavailable()`，绝不认领建板任务、不等待 `Future`、也不触发磁盘读取。
- **输出语义**：返回 `Fidelity.GEOMETRY`，河床写入 `minecraft:gravel`、水面写入 `minecraft:water`、水面以上至 `getMaxBuildHeight()` 写入 `minecraft:air`；真实河岸材质、植被与结构防护仍由实际区块生成权威覆盖。
- **会话与修订号**：使用 `"river-session-" + System.identityHashCode(engine)` 标识快照所属引擎实例，并在返回前再次校验 `engineIfPresent(level) == engine` 防止并发卸载串档。

---

## 三、主世界隔离与 `maxRiverPlanY` 高度门控

### 1. 主世界唯一性与 `GenerationRiverRouting`
- `StreamsWorldgen.supports(level)` 与 `GenerationRiverRouting.supports(dimension)` 仅允许 `Level.OVERWORLD`。
- 对于结构避让（`StructureMixin`）与洞穴回调（`WorldCarverMixin`）这类无法直接拿到 `ServerLevel` 的生成期钩子，模组通过 `GenerationRiverRouting` 维护 `ConcurrentHashMap<RandomState, RiverEngine>`：
  - 同一颗种子创建两次世界或不同维度，因 `RandomState` 实例不同而严格隔离，绝不串用河网；
  - `StreamsWorldgen.unloadLevel(level)` 时按 `(randomState, engine)` 精确解绑并关闭引擎。

### 2. 高度上限门控（`StreamsRiverHeightGateMixin`）
- `StreamsRiverHeightGateMixin` 注入 `RiverEngine` 的 `plan`、`planLean`、`altPlan` 及内部工作方法 `a(double, double, RiverSample, boolean)`：
  - 在昂贵的断面下切与流向计算之前，即先检查 `(int) Math.floor(sample.gradeY()) - insetFor(sample.width(), f) > maxRiverPlanY()`；
  - 若水面高度 `waterSurfaceY` 或河床高度 `bedY` 超过配置的 `maxRiverPlanY`（默认 `140`），统一返回 `ColumnPlan.NONE`。
- 由此保证世界生成雕琢、长城选线以及 RoadWeaver 桥梁规划在高海拔处看到完全一致的「无河道」结果（远景 `RiverPreview` 的已知差异见[已知问题](../maintenance/known-issues.md#3-远景预览未应用-maxriverplany-高度门控)）。
