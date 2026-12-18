# 联动生态概览

[返回文档中心](../README.md) · [依赖关系](dependencies.md) · [第三方模组兼容](compatibility.md) · [世界生成与串行流程](world-generation.md)

在 **PlainCraft（云游四海）** 世界生成整合生态中，Streams Reflowing 承担**水系基础设施提供方**的角色。它不仅在主世界地形中生成溪流、干流与湖泊，还通过强类型契约向协同模组暴露只读水文查询、启动就绪广播与远景几何快照。

---

## 生态角色与协作关系

```mermaid
flowchart LR
    API["plaincraft-worldgen-api\n(roadweaver_api)"]
    SR["Streams Reflowing\n(河流 · 首发预热)"]
    GW["PlainCraft Great Wall\n(长城 · 宏观选线)"]
    RW["RoadWeaver\n(道路 · 路网与桥梁)"]
    PV["远景预览消费方\n(WorldgenPreviewApi)"]
    QS["C2ME / HyperSpeed / Chunky\n(负载信号提供方)"]

    API --> SR
    API --> GW
    API --> RW
    SR -- "RiverReadinessBroadcast\n+ RiverPlanApi" --> GW
    SR -- "RiverPlanApi + StreamsThreadControl" --> RW
    SR -- "WorldgenPreviewApi ('rivers')" --> PV
    QS -- "RoadLoadSignalsRegistry" --> SR
```

---

## 核心设计原则

1. **严格串行启动顺序：`河流 → 长城 → 道路`**
   - 河流在出生点区块生成之前先行完成水文板块预热，并在验证结果门后广播就绪。
   - 长城订阅 `RiverReadinessApi` 并通过 `RiverPlanApi` 核对河网终态；道路则通过 `RoadStartupGate` / `RoadRiverStartupProbe` 轮询 `RiverPlanApi.startup(world)` 与 `RiverPlanApi.open()` 查询水文，避免在河网尚未计算完毕时进行跨水选线、桥墩规划或遗漏河湖障碍。
2. **零硬编码反射契约**
   - 对外水文能力通过零游戏依赖的 `dev.streamsreflowing.api.RiverPlanApi`（`streams-plan-api.jar`）提供；
   - 就绪事件、远景快照与负载让路统一走 `plaincraft-worldgen-api`（`net.shiroha233.roadweaver.api.*`），取代旧时代易静默失效的跨模组反射与 `@Pseudo` Mixin。
3. **世界隔离与显式状态**
   - 每个 `ServerLevel` 独立持有会话与就绪态；世界卸载后旧会话立即失效（`WorldBoundRiverSession`），禁止跨存档或跨维度借用河网。
   - 未安装河流或关闭开局预热时，消费方收到明确的 `ABSENT` 或 `Phase.DISABLED`，不伪造成功状态。

---

## 分主题文档

| 文档 | 说明 |
| --- | --- |
| [依赖关系](dependencies.md) | 运行期与编译期依赖、可选兼容包及单份前置原则 |
| [第三方模组兼容](compatibility.md) | DH、Sable、Flowing Fluids、Physics Mod、ReTerraForged、C2ME 等具体兼容机制 |
| [世界生成与串行流程](world-generation.md) | 生命周期 Hook、`RiverReadinessBroadcast`、`PlainCraftRoadWeaverBridge` 与高度门控 |
