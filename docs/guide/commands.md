# 指令与诊断手册

[返回文档中心](../README.md) · [配置说明](configuration.md) · [常见问题](faq.md)

模组提供 `/streams` 根指令用于水文追踪、区域映射、客户端音频/染色排查以及区块重生成测试。所有子指令均要求 **OP 权限等级 2**（`src.hasPermission(2)`）。

---

## 指令总览

| 指令 | 参数 | 权限 | 维度限制 | 主要用途 |
| --- | --- | --- | --- | --- |
| `/streams trace` | 无 | OP 2 | 仅主世界 | 输出当前列完整水文、河道、湖泊与水下植被判定至服务端日志 |
| `/streams map [radius]` | `radius`: `8..160`（默认 `48`） | OP 2 | 仅主世界 | 输出指定半径的河段分布、水体归属、染色及流场图至服务端日志 |
| `/streams regen [radius]` | `radius`: `1..6`（默认 `1`） | OP 2 | 仅主世界 | 标记当前位置周围 `(2r+1)×(2r+1)` 区块并在下次打开世界时彻底清除重建（需二次确认） |
| `/streams client` | 无 | OP 2 | 客户端集成端 | 输出客户端音频系统摘要并写入水体染色调试图至日志 |
| `/streams census <radius>` | `radius`: `1..8192` | OP 2 | 仅主世界 | 在以当前位置为中心的 `2r×2r` 范围内异步统计河流栖息高差数据至日志 |

> [!NOTE]
> 在下界、末地或其他非主世界维度执行 `trace`、`map`、`regen`、`census` 时，指令会直接返回失败提示 `"Streams only generate in the overworld."`。

---

## 子指令详解

### 1. `/streams trace`
对执行者所在坐标 `(floor(x), floor(z))` 运行全套单列诊断（输出写入 `logs/latest.log`）：
- `StreamColumnDiagnostics.diagnoseColumn` 与 `traceColumn`
- `StreamChannelDiagnostics.superTrace`
- 水下植被门控检查（`[SR-FLORA]`）：逐项打印 `underwaterFlora` 等级、是否在河道内、是否浸没（`floorY < waterSurfaceY`）、河床方块是否属于 `#streamsreflowing:underwater_vegetation_floor`、群系温湿度有效概率及黑名单状态。

### 2. `/streams map [radius]`
以当前坐标为中心打印半径 `radius`（`8..160`，默认 `48` 格）内的多维 ASCII 诊断图到服务端日志：
- 河段空间分布图（`segmentMap`）
- 河床与水体归属图（`waterMap`）
- 水体染色调试图（`tintMap`）
- 河流流速与流向场（`flowMap`）

### 3. `/streams regen [radius]`
> [!CAUTION]
> **破坏性操作**：该指令会在**下次打开世界时永久删除**以当前区块为中心的 `(2 × radius + 1) × (2 × radius + 1)` 个区块（含所有玩家建筑），并从空白种子重新生成！

操作流程：
1. 首次执行 `/streams regen`（默认半径 `1`，即 `3×3` 区块）或 `/streams regen <1..6>`，系统会发出红色警告并开启 **30 秒** 确认窗口。
2. 在 30 秒内再次执行**完全相同的指令与半径**，系统将写入 `RegenPending` 标记。
3. 退出世界（或重启服务端）并重新进入，待重建的区块会在世界加载时被清除并在重新生成期间把详细开挖轨迹写入日志。

### 4. `/streams client`
反射调用客户端工具输出诊断（仅单人集成服务端或本地调试客户端有效；独立服务端会提示需要集成客户端）：
- 打印 `StreamAudio.debugSummary()`（附近水声源数量、音量等）
- 执行 `ClientTintDebug.run()` 将客户端水体染色图输出到日志。

### 5. `/streams census <radius>`
在以当前坐标为中心的 `(2 × radius) × (2 × radius)` 方块范围内启动异步高差/栖息普查（`radius` 取值 `1..8192`）。同一时刻只允许运行一个普查任务，结果写入服务端日志。

---

## 高级 JVM 调试参数

除游戏内指令外，开发或整合包排障时可通过 JVM `-D` 系统属性开启额外遥测：

| JVM 参数 | 说明 |
| --- | --- |
| `-Dstreamsreflowing.autotrace=<x>,<z>` | 服务端启动完成后自动对指定坐标运行一次 `StreamChannelDiagnostics.autoTrace` |
| `-Dstreamsreflowing.laneDiag=true` | 每 20 秒在日志打印一行 `[SR-LANE]` 预取队列、活跃建板数与紧急等待数 |
| `-Dplaincraft.streams.heightGateDiag=true` | 累计每 4096 次高空拦截打印一次 `[SR-HEIGHTGATE]` 早退计数 |
| `-Dstreamsreflowing.noprefetch=true` | 完全关闭运行期 `StreamPrefetcher` 后台预取 |
| `-Dstreamsreflowing.nochunkdefer=true` | 关闭 C2ME 环境下的 `ChunkStepDefer` 非阻塞让路 |
| `-Dstreamsreflowing.prewarmPrefetch=false` | 允许低优先级预取在开局预热期竞争建板（默认 `true` 为让路） |
| `-Dstreamsreflowing.sablediag=true` | 打印 Sable 物理船只推进调试日志 `[SR-SABLE]` |
| `-Dstreamsreflowing.dhprobe=true` | 打印 Distant Horizons LOD 水体方块替换探针日志 `[dhprobe]` |
