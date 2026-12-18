# RiverPlanApi 开发者概览

[返回文档中心](../README.md) · [完整 API 参考](reference.md) · [调用示例与集成](examples.md)

`dev.streamsreflowing.api.RiverPlanApi`（当前契约版本 `VERSION = 1`）是 Streams Reflowing 对外提供的**只读水文计划契约**。它以纯 Java 编译为独立契约 JAR（`streams-plan-api.jar`），**不引用任何 Minecraft 或内部引擎类型**，`named` 与 `intermediary` 映射环境共享完全一致的类签名。

---

## 核心设计特性

1. **零游戏类型耦合**
   - 契约包内仅包含 `dev.streamsreflowing.api.RiverPlanApi` 一个文件，不依赖 `ServerLevel`、`WorldGenLevel`、`ColumnPlan`、`Lake` 或 `PlateKey`。
   - 调用方直接传入持有的世界句柄（`Object world`，在服务端需为 `WorldGenLevel` / `ServerLevel`），由提供方 `StreamsPlanProvider` 在内部完成类型校验。
2. **消费方 `compileOnly` 友好**
   - 下游模组（如长城与道路）在编译期仅需引入 `build/contract/streams-plan-api.jar`；运行时若用户未安装河流模组，可通过 `RiverPlanApi.isInstalled()`、异常捕获或类存在性检测优雅降级；若已安装河流模组，则由河流本体自动注册 `StreamsPlanProvider` 并提供同一个 `RiverPlanApi` 类。
3. **显式可用性与失败语义**
   - `open(world)` 返回 `Open(Availability, Session, reason)`，明确区分 `AVAILABLE`（可用）、`ABSENT`（未安装提供方）与 `FAILED`（世界句柄无效、非主世界或引擎故障）。
   - `startup(world)` 非阻塞返回 `Startup(session, Phase, reason)`，绝不把「未启动」或「失败」伪造为就绪。
4. **世界生命周期安全（`WorldBoundRiverSession`）**
   - `StreamsPlanProvider.open(world)` 返回的会话由 `WorldBoundRiverSession` 包装。
   - 一旦所属世界被卸载或 `RiverEngine` 被替换，旧会话上的 `column`、`lake`、`platesNear`、`prewarm`、`macroWaterScope` 立即抛出 `IllegalStateException`，`startup()` 则返回 `Phase.STOPPED`，彻底杜绝跨存档串用或迟到数据泄露。

---

## 下一步阅读

- [完整 API 参考](reference.md)：查看全部枚举、记录、接口签名及返回值边界
- [集成示例与下游实践](examples.md)：查看 Gradle 接入方式及长城、道路的实际调用模式
