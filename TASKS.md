# 待办任务（TASKS）

本文档记录当前已知的工程待办、待验证项与缺陷修复计划。

## 🔴 高优先级（实机验证与已确认缺陷）

- [ ] **完整整合包实机验收 `2.12.8-fix19`**
  - 启动完整整合包（串联 `河流 → 长城 → 道路`），用同一种子核对真实河口连通、跨板块边界连续性、下界/末地 Mixin 隔离情况。
  - 采集高密度河网区域下的实际区块生成耗时、尾延迟与客户端帧率数据（此前基准仅覆盖合成单测）。
- [ ] **修复配置界面 1 字符输入截断缺陷（`StreamsUnifiedConfigScreen`）**
  - 位置：`src/main/java/dev/streamsreflowing/compat/streamscontrol/client/StreamsUnifiedConfigScreen.java`（第 248–250 行与第 264–266 行）。
  - 问题：`scanIntervalField` 传入 `4`、`maxRiverPlanYField` 传入 `Integer.toString(MAX_RIVER_PLAN_Y).length()`（即 `4`）作为 `numberField(..., maxValue)` 参数，导致 `setMaxLength(Integer.toString(Math.max(1, maxValue)).length())` 被设为 `1`，玩家无法在 UI 输入多位数。
  - 修复方向：将 `maxValue` 分别改为 `1200` 与 `MAX_RIVER_PLAN_Y`（`3200`）。

## 🟡 中优先级（语义对齐与构建卫生）

- [ ] **对齐远景预览与高度门控（`RiverPreview` vs `maxRiverPlanY`）**
  - 位置：`src/main/java/dev/streamsreflowing/core/RiverPreview.java` 与 `src/main/java/dev/streamsreflowing/fabric/mixin/StreamsRiverHeightGateMixin.java`。
  - 问题：`StreamsRiverHeightGateMixin` 仅拦截 `RiverEngine.plan` / `planLean` / `altPlan` / `a(...)`，而 `RiverPreviewProvider` 通过 `RiverEngine.peekPreview` 直接调用 `RiverPreview.column`，不经过高度门控。
  - 影响：高海拔（`waterSurfaceY > maxRiverPlanY`）区域在远景几何预览中仍可见河床与水面，但真实区块生成与长城/道路查询将其视作无河道。
- [ ] **移除 `gradle.properties` 中硬编码的本地代理**
  - 位置：`gradle.properties` 第 10–13 行（`127.0.0.1:7897`）。
  - 建议：从仓库级 `gradle.properties` 移除，改由开发者用户级 `~/.gradle/gradle.properties` 配置，避免非同端口环境构建阻塞。
- [ ] **统一 `maxRiverPlanY` 下界校验**
  - `StreamsPrewarmConfig` 允许 `-64..3200`，而 `StreamsUnifiedConfigScreen.saveAndClose()` 将其钳位至 `0..3200`，且文本框过滤器为无符号整数。需明确负高度是否受 UI 支持或统一边界说明。

## 🟢 低优先级（代码清洁与合规）

- [ ] **修复 `OpenCLDevicePreference.java` 乱码 Javadoc**
  - 位置：`src/main/java/dev/streamsreflowing/compat/streamscontrol/gpu/OpenCLDevicePreference.java`（第 3–4 行 UTF-8/GBK 混码注释）。
- [ ] **评估历史恢复辅助文件清理**
  - 检查仓库内已跟踪的 `src/main/java/summary.txt` 以及未清理构建目录（`_recover/`、`logs/`）的保留策略。
- [ ] **上游授权确认（分发前前置条件）**
  - 若未来需向公共渠道发布构建成品，须先联系原作者 **nicejohn** 获取明确再分发许可。
