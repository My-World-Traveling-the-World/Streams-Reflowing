# 依赖关系

[返回联动概览](overview.md) · [构建与测试](../development/building.md)

---

## 一、运行期模组依赖（`fabric.mod.json`）

### 必需依赖（`depends`）

| 模组 ID | 版本要求 | 说明 |
| --- | --- | --- |
| `minecraft` | `1.21.1` | 唯一支持的游戏版本 |
| `fabricloader` | `>=0.16.10` | 本机验证基线为 `0.19.3` |
| `fabric-api` | `*` | 提供生命周期事件、网络、注册表、动态群系修改与指令注册 |
| `roadweaver_api` | `>=1.2.0` | **PlainCraft Worldgen API**，提供 `RiverReadinessBroadcast`、`WorldgenPreviewApi`、`RoadLoadSignalsRegistry`、`PlanningLifecycleApi` 与 `StreamsThreadControl` |
| `java` | `>=21` | 运行时最低要求 Java 21 |

> [!IMPORTANT]
> `roadweaver_api`（`PlainCraft-Worldgen-API`）在整套整合包中为**河流、长城、道路三方共享的独立前置模组**，在 `mods/` 中只需安装**一份**（单独运行河流或河流+长城时需 `>= 1.2.0`；若同时安装新版道路 `RoadWeaver Remastered`，需安装 `>= 1.3.0`）。

### 可选推荐（`suggests`）

| 模组 ID | 说明 |
| --- | --- |
| `modmenu` | 在模组列表页提供 `StreamsUnifiedConfigScreen` 入口（不安装仍可通过创建世界界面打开） |

---

## 二、内嵌运行期库（Jar-in-Jar）

`build.gradle` 通过 Fabric Loom 的 `include(...)` 将以下库打包进成品 JAR 的 `META-INF/jars`：

- `org.lwjgl:lwjgl-opencl:3.3.3`（`transitive = false`）：供可选的 OpenCL GPU 地形采样层（`StreamsExactOpenCLBackend` / `OpenCLBridge`）使用。

---

## 三、编译期兼容输入（`compileOnly`）

以下第三方 API / 模组在运行时为**软兼容**（存在则触发，不存在则跳过），仅在编译期作为 `compileOnly` 依赖：

| 依赖包 | 版本 | 用途 |
| --- | --- | --- |
| `roadweaver-api-contract-named.jar` | 来自同级 `plaincraft-worldgen-api` | 编译期引用 `net.shiroha233.roadweaver.api.*`（开发运行使用 `roadweaver-api-fabric-devmod.jar`） |
| `DistantHorizonsApi-7.2.0.jar` | `7.2.0` | 编译 `DistantHorizonsCompat` LOD 方块覆盖事件 |
| `sable-fabric-1.21.1-2.0.6.jar` | `2.0.6` | 编译 `SableFlowCompat` 与 `SableFlowCore`（含内置提取的 `sable-companion-fabric-1.21.1-1.6.0.jar`） |
| `sablebeyond-fabric-1.21.1-v0.5.0.jar` | `v0.5.0` | 编译期/Mixin 验证（运行时由 `StreamsMixinPlugin` 按 `sable_beyond >= 0.5` 条件加载） |
| `com.terraformersmc:modmenu` | `11.0.4` | 编译 `StreamsModMenu` 与 `StreamsModMenuMixin` |

---

## 四、向下游导出的独立契约（`streams-plan-api.jar`）

Streams Reflowing 自身通过 Gradle 任务 `planContractJar` 导出零 Minecraft 依赖的纯 Java 契约包：
- 产物路径：`build/contract/streams-plan-api.jar`
- 包含包：`dev/streamsreflowing/api/**`（即 `RiverPlanApi`）
- 消费方（如 `plaincraft-great-wall` 与 `roadweaver`）只需将其声明为 `compileOnly`；运行时由河流本体的模组包直接提供同一份类定义。
