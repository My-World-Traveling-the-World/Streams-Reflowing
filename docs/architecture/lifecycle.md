# 生命周期管理

[返回架构概览](overview.md) · [性能与缓存机制](performance.md) · [世界生成与串行流程](../integration/world-generation.md)

Streams Reflowing 严格区分**开局预热期**、**运行期后台规划**、**服务端保存退让**与**世界卸载清理**四个阶段，确保高并发下不出现「未就绪伪造成功」「写盘雪崩」或「跨存档数据残留」。

---

## 一、开局预热状态机（`RiverStartupReadiness`）

```mermaid
stateDiagram-v2
    [*] --> NOT_STARTED: 世界状态初始化
    NOT_STARTED --> DISABLED: enabled=false 或 startupRadiusChunks<=0
    NOT_STARTED --> BUILDING: begin() 成功抢占开局会话
    BUILDING --> COMPLETE: 所有板块缓存命中或构建成功
    BUILDING --> FAILED: 引擎不可用或任意异步建板异常
    BUILDING --> STOPPED: stopServer() 终止等待
    DISABLED --> [*]: publishReady("streams")
    COMPLETE --> [*]: publishReady("streams")
    FAILED --> [*]: 拒绝发布 ready 并暴露 reason
    STOPPED --> [*]: 重置 RiverReadinessBroadcast
```

### 两阶段开局预热流程（`StreamsPrewarmService.beginStartup`）
1. **入场校验与资源租约**：
   - 仅作用于主世界（`Level.OVERWORLD`）。
   - `RiverStartupReadiness.begin()` 保证 `createLevels` 与 `prepareLevels` 两个生命周期入口共用同一轮会话，失败结果不会被第二个入口悄悄覆盖。
   - 调用 `RiverStartupSession.enter()` 向 `StreamsSamplerModeController` 申请开局采样加强档并记录 `macroRadiusBlocks = startupRadiusChunks * 16`。
2. **第一阶段：并行探测磁盘缓存（`primePlateStates`）**：
   - 枚举出生点周围 `startupRadiusChunks` 内的全部 `PlateKey`（受 `MAX_PREWARM_PLATES = 300_000` 安全边界约束），按到中心切比雪夫距离排序。
   - 并行调用 `RiverEngine.plateCacheState(plate)`：命中磁盘 `.srn` 缓存时直接读回内存（状态 `2`），计入 `alreadyReady` 与 `restoredFromDisk`；二次进入同一存档可实现 0 次重算。
3. **第二阶段：并发构建缺失板块**：
   - 仅将未命中的板块提交至 `startupExecutor`（并发度由 `StreamsStartupHardwareProfile` 根据 CPU 核心与堆内存自适应决定，也可通过 `startupPlateWorkers` 覆写）。
   - 若所有任务完成，标记 `COMPLETE` 并经 `publishStartupReadiness` 广播 `RiverReadinessBroadcast.publishReady("streams")`；若任意板块失败，保留失败计数与异常信息（`FAILED`），并弹出加载界面失败提示卡片。

---

## 二、运行期预热与错峰调度（`StreamsPrewarmService.tick`）

进入世界后，后台运行期预热通过 `StreamsServerLifecycleMixin.tickServer` 驱动，遵循以下节流与避让策略：

1. **高优先级立即让路**：
   - 每 Tick 检查 `StreamsSamplerModeController.isChunkyExclusive()`，Chunky 独占时立即退出；
   - 每 `20` Tick（约 1 秒）刷新一次 `StreamsRuntimeLoadPolicy.recommendedThreads()` 与 `isTravelPaused()`（响应 HyperSpeed 超速飞行巡航 CPU 保护或 Chunky 预生成）。
2. **与 RoadWeaver 错峰扫描（`SCAN_PHASE_OFFSET = 600`）**：
   - 默认扫描周期 `runtimeScanIntervalTicks = 1200`（60 秒），增加 `+600` Tick 相位偏移（即在 `600 / 1800 / 3000...` Tick 触发），与 RoadWeaver 的 `0 / 1200 / 2400...` 周期完全错开半周期，消除同帧双重扫描卡顿。
3. **限流与防积压**：
   - 多玩家场景按所在区块中心去重，避免重复枚举板块。
   - 玩家移动距离小于 `runtimeStrideChunks`（默认 `128` 区块）且无退避重试时跳过扫描。
   - 单次扫描最多入队 `MAX_RUNTIME_PLATES_PER_SCAN = 8` 个板块，总队列+在途上限 `MAX_RUNTIME_QUEUE_DEPTH = 16`。
4. **Autosave 写盘窗口退让**：
   - `StreamsServerLifecycleMixin` 注入 `MinecraftServer.saveAllChunks` 的 `HEAD` 与 `TAIL`，分别调用 `StreamsPrewarmService.enterSaving()` / `exitSaving()` 维护 `SAVING_DEPTH`。
   - 写盘期间，运行期板块构建在 `permit()` 阶段通过 `LockSupport.parkNanos` 退让，防止边写盘边产生大量脏区块拖慢自动保存。

---

## 三、世界卸载与停服清理

- **维度卸载（`ServerWorldEvents.UNLOAD`）**：调用 `StreamsWorldgen.unloadLevel(world)`，从 `GenerationRiverRouting` 按 `(randomState, riverEngine)` 精确解绑并关闭该世界引擎及流场缓存。
- **服务端停机（`stopServer HEAD` & `SERVER_STOPPING`）**：
  1. `StreamsPrewarmService.stop(server)` 将 `WorldState.closed = true`，停止启动与运行期任务队列并关闭 OpenCL 持有人 `StreamsGpuTerrainSampler.close(level)`；
  2. `RiverReadinessBroadcast.reset()` 清除就绪标志（保留跨周目订阅者列表）；
  3. `StreamPrefetcher.onServerStopping()` 停止接收新急件，随后 `StreamsWorldgen.clearActive()` 关闭全部活跃引擎与 `RawFlowTileStore`，清空待处理队列。
