---
name: 缺陷报告（Bug Report）
about: 报告河流生成异常、卡顿、崩溃或模组联动冲突
title: "[Bug] "
labels: bug
assignees: ""
---

## 问题描述
请简要描述你遇到的问题（例如：河流断流、区块卡死、崩溃、与长城/道路选线冲突等）。

## 复现步骤
1. 使用的模组组合与世界生成模组（例如 Tectonic / Terralith / ReTerraForged / C2ME / Distant Horizons）
2. 世界种子（Seed）与触发坐标（`X, Y, Z`）
3. 复现操作步骤

## 预期行为
你期望正常情况下应该发生什么？

## 实际行为 / 报错日志
请粘贴相关错误堆栈或 `/streams trace`、`/streams map`、`-Dstreamsreflowing.laneDiag=true` 日志片段。
**注意：粘贴日志前请先检查并移除个人电脑路径或敏感信息。**

```text
在此粘贴日志
```

## 运行环境
- **Streams Reflowing 版本**：`2.12.8-fix19`（或实际版本）
- **Minecraft / Fabric Loader / Fabric API 版本**：
- **PlainCraft Worldgen API 版本**：
- **相关模组**（长城 / RoadWeaver / C2ME / Distant Horizons / Sable）：
- **Java 版本与 JVM 参数**：

## 相关配置状态
- `generateStreams` / `generateLakes`：
- `terrainAccuracyLevel`（质量档位）：
- `gpuTerrainSampling`（是否开启 OpenCL）：
- `maxRiverPlanY`（默认 `140`）：
- 是否在已有存档中修改过配置？
