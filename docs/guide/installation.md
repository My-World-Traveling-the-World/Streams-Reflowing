# 安装指南

[返回文档中心](../README.md) · [配置说明](configuration.md) · [模组联动概览](../integration/overview.md)

---

## 运行环境要求

以下声明来自模组元数据（`fabric.mod.json`）与本机构建验证基线：

| 项目 | 最低 / 目标要求 | 验证记录 |
| --- | --- | --- |
| **Minecraft** | `1.21.1` | `1.21.1` |
| **模组加载器** | Fabric Loader `>= 0.16.10` | `0.19.3` |
| **Java 运行时** | Java `21+` | JDK 21 |
| **必需前置** | Fabric API、`roadweaver_api >= 1.2.0`（PlainCraft Worldgen API） | `0.116.17+1.21.1` |
| **可选模组** | Mod Menu | `11.0.4` |

> [!IMPORTANT]
> 本模组声明 `environment: "*"`，可同时运行于客户端与独立服务端（Dedicated Server）。若服务端仅使用原版水方块模式（`forceBakedFluid=false` 且 `legacyStreamFluid=false`），未安装本模组的原版客户端也可以加入服务端；一旦启用专用流态水方块（`forceBakedFluid=true` 或配合 Flowing Fluids 自动启用 `bakedStreamFluid`），客户端则必须同步安装本模组。

---

## 安装步骤

1. 安装适用于 Minecraft `1.21.1` 的 **Fabric Loader**（建议 `>= 0.19.3`，最低 `>= 0.16.10`）。
2. 将对应版本的 **Fabric API** 放入 `mods/` 目录。
3. 下载并安装 **云游四海世界生成 API（PlainCraft Worldgen API）**（模组 ID 为 `roadweaver_api`，版本 `>= 1.2.0`）。
4. 放入 **Streams Reflowing** 的 Fabric 构建 JAR。
5. （可选）安装 **Mod Menu**，以便在游戏内模组列表直接打开设置界面；未安装时也可通过「创建新世界 → 游戏」页签的 **河流重流设置** 按钮进入配置界面。

---

## 多模组共装与顺序约定

河流可以完全独立安装运行，但当与 **PlainCraft 长城（`plaincraft-great-wall`）** 及 **RoadWeaver 道路** 共装时，请严格遵守以下规则：

1. **串行依赖链**：三者合装时的世界生成准备顺序为 **`河流 → 长城 → 道路`**。
   - `StreamsServerLifecycleMixin`（`priority = 900`）在服务端 `createLevels`（初始出生点区块生成前）与 `prepareLevels` 阶段率先完成出生点水系预热，并通过 `RiverReadinessBroadcast` 广播就绪信号。
   - 长城订阅 `RiverReadinessApi` 事件并用 `RiverPlanApi` 核对终态，道路通过 `RoadStartupGate` 轮询 `RiverPlanApi.startup()` 并在开局门控后查询水文，确保不会在河网未完成前进行宏观选线或跨水规划。
2. **前置只装一份**：`PlainCraft-Worldgen-API`（河流自身要求 `roadweaver_api >= 1.2.0`；若与新版道路 `RoadWeaver Remastered` 共装，需满足道路侧要求的 `>= 1.3.0`）是三者的共同前置，在 `mods/` 中**只能保留一份**，切勿重复放入多个版本。
3. **预览能力**：若整合包中同时使用支持 `WorldgenPreviewApi` 的远景工具，配合世界生成 API `>= 1.2.0` 可只读展示已就绪河网的几何预览（`"rivers"`）。

---

## 版权提醒

上游模组 **StreamsReflowing** 版权归原作者 **nicejohn** 所有（All Rights Reserved）。请勿将本地编译或修改的 JAR 包私自上传至公共模组站点或作为公开整合包附件再分发；若需打包分发，请先联系原作者获得授权。
