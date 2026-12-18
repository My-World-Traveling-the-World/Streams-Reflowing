# 已知问题与技术债

[返回文档中心](../README.md) · [待办任务](../../TASKS.md) · [配置说明](../guide/configuration.md)

本文档客观记录当前代码基线（`2.12.8-fix19`）中已确认存在、但尚未修改的问题与限制，供整合包作者、开发者与后续维护参考。

---

## 1. 配置界面多位数输入框被截断为 1 字符

- **严重程度**：中（影响游戏内 UI 体验，可通过手动改配置文件绕过）
- **位置**：`src/main/java/dev/streamsreflowing/compat/streamscontrol/client/StreamsUnifiedConfigScreen.java`（第 248–250 行与第 264–266 行）
- **原因**：
  `numberField(...)` 最后一个参数为 `maxValue`（允许的最大数值），内部会按 `Integer.toString(Math.max(1, maxValue)).length()` 计算 `EditBox.setMaxLength(...)`。但在 `buildPerformancePage()` 中：
  - `scanIntervalField` 错误传入了 `4`（原本意图可能是最大位数 `4`），导致 `Integer.toString(4).length() == 1`；
  - `maxRiverPlanYField` 错误传入了 `Integer.toString(MAX_RIVER_PLAN_Y).length()`（计算结果为 `4`），同样导致 `setMaxLength(1)`。
- **表现**：在「第 2 页 · 性能与调度」中，**重扫间隔（tick）** 与 **河流高度上限（Y）** 两个输入框仅允许输入 1 个数字，无法在 UI 内输入 `1200` 或 `140` 等正常多位数；且另需注意 `StreamsPrewarmConfig` 支持 `maxRiverPlanY` 下限为 `-64`，而 UI 保存路径限制为无符号整数并钳位到 `0..3200`。
- **临时规避**：直接编辑 `config/plaincraft-streams-prewarm.properties` 中的 `runtimeScanIntervalTicks` 与 `maxRiverPlanY`，修改后重启游戏或服务端。

---

## 2. `gradle.properties` 硬编码本地代理

- **严重程度**：中（影响外部环境离线或无同端口代理的构建）
- **位置**：`gradle.properties` 第 10–13 行
- **表现**：仓库级配置写死了 `systemProp.http.proxyHost=127.0.0.1`、`7897` 与 `https` 同端口代理。若构建机未在 `127.0.0.1:7897` 运行代理，Gradle 访问远程仓库时可能连接失败。
- **临时规避**：在构建命令中通过 `-Dhttp.proxyHost=` 等参数覆盖，或在本地工作副本调整（勿破坏构建规范）。

---

## 3. 远景预览未应用 `maxRiverPlanY` 高度门控

- **严重程度**：低–中（仅高海拔山区远景一致性受影响）
- **位置**：`src/main/java/dev/streamsreflowing/core/RiverPreview.java` 与 `src/main/java/dev/streamsreflowing/fabric/mixin/StreamsRiverHeightGateMixin.java`
- **表现**：`StreamsRiverHeightGateMixin` 只拦截了 `RiverEngine.plan`、`planLean`、`altPlan` 与私有方法 `a(double, double, RiverSample, boolean)`。而 `RiverPreviewProvider` 调用的 `RiverEngine.peekPreview` -> `RiverPreview.column` 直接从 `RiverNetwork.sampleChannel` 和 `lakeAt` 计算几何，未检查 `maxRiverPlanY`（默认 `140`）。
- **影响**：高于 `maxRiverPlanY` 的高海拔河段在远景几何预览（`"rivers"`）中仍会显示砂砾河床与水体，但真实区块雕琢与 `RiverPlanApi` 查询会将其视作无河道。

---

## 4. `2.12.8-fix19` 尚未在完整整合包实机启动验收

- **严重程度**：高（交付状态限制）
- **说明**：`2.12.8-fix19` 已在本地通过 JDK 21 / Gradle 9.4.1 的 112 项 JUnit 回归、`remapJar` 与 `planContractJar` 构建，并完成多组关键变异测试。但截至交接记录，`fix19` **尚未安装到完整客户端整合包进行实机跑图验证**。
- **待核对项**：同一种子下真实河口连通、跨板块连续性、下界/末地 Mixin 隔离实测、以及高密度河网区域的实际帧耗时与尾延迟。

---

## 5. 代码卫生与历史残留项

- **`OpenCLDevicePreference.java` 乱码 Javadoc**：`src/main/java/dev/streamsreflowing/compat/streamscontrol/gpu/OpenCLDevicePreference.java` 第 3–4 行存在编码损坏的中文注释，不影响编译运行。
- **已跟踪的 `src/main/java/summary.txt`**：该文件系早期源码恢复过程中的索引残留物，目前仍处于源码目录跟踪状态；文档维护期间禁止删改，待后续代码清洁阶段统一评估处理。
- **上游版权限制**：因上游 `StreamsReflowing` 声明 `All Rights Reserved`，本仓库暂不提供公开预编译发行版下载。
