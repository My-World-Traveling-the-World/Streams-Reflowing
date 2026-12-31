# 性能与缓存机制

[返回架构概览](overview.md) · [生命周期管理](lifecycle.md) · [配置说明](../guide/configuration.md)

水文计算需要在数千格范围内求解盆地填洼、汇水流量与河道拓扑，无法在单区块生成的同步瞬间从零计算。Streams Reflowing 通过多层缓存、索引去重与自适应限流将开销平摊并隔离在主线程之外。

---

## 一、多级缓存体系

### 1. 磁盘水文缓存：`FileNetworkStore`（`r.<cx>.<cz>.srn`）
- **存储位置**：`<存档目录>/streamsreflowing/<维度名>/r.<cx>.<cz>.srn`（主世界同时附带 `RiverFlowFields` 与 `RawFlowTileStore` 存储）。
- **文件格式与校验**：
  - 魔数 `1397902897`，当前文件格式版本号 `29`。
  - 8 字节环境指纹覆盖世界种子、`StreamsConfig` 核心拓扑参数（含 `wetnessDryFloor`）、`HYDROLOGY_REVISION`（`0x43414C4942525631L`）和地形相关模组。`fix21` 排除纯客户端模组与已核实的非地形组件。河流算法改变时须更新水文规则版号。
  - 对 `fix20` 的兼容校验仍使用完整的旧模组集指纹。文件头和正文都验证成功才按新指纹迁移。并发写入时，迁移会在最终替换前复查该板块的发布标记，优先保留新建板。
- **并发写盘安全（`fix19`）**：写入同一板块时各自使用独立临时文件后再原子替换，避免超时保底重算与原建板任务并发写同一路径发生文件覆盖损坏。
- **内存命中索引**：`storedKeys` 记忆已确认落盘的板块，`isStored` 避免每次预热扫描重复对未修改板块执行文件头 `stat`。

### 2. 内存并发协调缓存：`PlateRiverCache`
- **单建单算，结果共享**：同一世界内，开局预热、后台预取与区块生成请求对同一 `PlateKey` 通过 `PlateRiverCache.get` / `request` 共享同一个 `CompletableFuture<RiverNetwork>`。
- **安全重试**：当由需求触发（`demanded == true`）的建板任务首次遇到非取消 `RuntimeException` 时，在保留认领锁的前提下自动重试一次；区块自身取消等待不会取消其他区块正在共享的建板。
- **容量动态调节**：`StreamsSamplerModeController` 按阶段调整板块缓存容量（游玩默认 `128`、Chunky 供应 `256`、上限 `1024`；开局期按 `max(512, requiredPlates + 32)` 上限 `1024` 调整）。

### 3. 地形采样与区块计划缓存
- `CachingTerrainSampler`：为单个 `RiverEngine` 缓存 `262,144` 个高度采样点，大幅减少重复噪声求值。
- `ChunkPlanCache`：缓存区块内各列规划结果。

---

## 二、热路径查询优化（`fix16`–`fix19`）

1. **流式跨桶去重（`NearestRiverIndex`）**
   - 空间桶索引中，跨越多个桶的长河段会在每个桶都登记局部 ID。
   - `nearestCoveringForeign` 使用基于代次（epoch）的位集就地判重，同一河段仅做一次几何投影，不分配临时候选数组；`inAnyChannel` 保留首命中立即返回的早停路径。
2. **高度门控提前剪枝（`StreamsRiverHeightGateMixin`）**
   - 在 `RiverEngine.a(double, double, RiverSample, boolean)` 入口先用 `floor(gradeY) - inset > maxRiverPlanY` 判定，直接早退返回 `ColumnPlan.NONE`，跳过后续耗时的 `lakeAt` 与流向求解。
3. **非阻塞区块步让路（`ChunkStepDefer`）**
   - 在 C2ME 并行环境下，仅针对主世界 `ChunkStatus.CARVERS` 与 `FEATURES` 阶段检查周围 `48.0` 格半径内的板块就绪态；未就绪时通过 `StreamPrefetcher.requestPlates` 投递高优先级（`-1`）紧急任务并返回延迟 `CompletableFuture`，不阻塞当前世界生成工作线程。
   - 内置 `streamsreflowing-defer-watchdog` 守护线程，当同一区块等待超过 `15,000 ms` 时输出 `[SR-WEDGE]` 诊断详情。

---

## 三、自适应线程池与滞回防抖

### 1. 开局硬件画像（`StreamsStartupHardwareProfile`）
当 `startupSamplerThreads=0` / `startupPlateWorkers=0` 时，自动依据 `availableProcessors` 与 `maxMemory` 计算并发预算：
- 保留系统余量（`>=12` 核留 `2` 核，`>=6` 核留 `1` 核）；
- 结合堆内存约束（`<=4 GiB` 最多 `max(2, cores/3)`；大内存按 `(heapGiB - 2) * 3` 上限 `64`）确定 `samplerThreads`；
- 自动设定 `plateWorkers = clamp((samplerThreads + 1) / 2, 2, 12)`，让多块板并行向 CPU 采样池提交任务。

### 2. 运行期线程池与迟滞窗口
- `RUNTIME_EXECUTOR` 最大线程数上限 `hardMaximumThreads() = clamp(processors / 3, 1, 8)`。
- **滞回防抖**：采纳 `StreamsRuntimeLoadPolicy.recommendedThreads()` 变更时，**上升需持续保持 2 秒**（`2_000_000_000 ns`）、**下降需持续保持 1 秒**（`1_000_000_000 ns`），彻底消除轻度负载抖动导致的线程池频繁扩缩容振荡（`5 ⇄ 3`）；而遇到 Chunky 独占或巡航 `cpuProtection` 时 `recommendedThreads() == 0`，**立即让路**不受迟滞延迟影响。

---

## 四、开局湖泊精采

`SingleLevelSamples` 逐圈等待本圈所有高度返回，才能识别下一圈。开局与其他板的粗网格共用采样池。`LowResGrid` 先比较任务优先级和玩家距离，再按入队顺序安排同级任务。湖泊精采从第一圈开始最多提前 `16 × 采样池宽度` 个位置，排序值相同由先入队的任务先执行。采样池内的嵌套请求由当前线程完成，避免等待自己。

`SR-LAKE-REUSE` 中的 `waveQueueMs` 和 `waveRunMs` 分别记录排队和执行。比较整轮耗时请用 `Streams startup prewarm complete` 的 `elapsedMs`，并核对板数及缓存命中。
