# 🌊 云游四海 · 河流重流 文档中心

欢迎查阅 **Streams Reflowing (`2.12.8-fix19`)** 的完整技术与使用文档。本模组面向 **Minecraft 1.21.1 (Fabric)**，在保留上游核心流域水系生成能力的同时，针对 **PlainCraft（云游四海）** 生态完成了启停生命周期、并发安全、跨模组水文契约与性能调度工程化改造。

---

## 🗺️ 快速导航

### 👤 玩家与整合包作者指南
- [安装指南](guide/installation.md) — 依赖要求、前置版本、`河流 → 长城 → 道路` 联动装配顺序
- [配置说明](guide/configuration.md) — 三份 `.properties` 配置详解、`QualityPreset`、自定义河岸 `bank_style` / `bank_feature` 与内置配置界面
- [指令手册](guide/commands.md) — 5 个 `/streams` 诊断与重生成指令（OP 2 级）及 JVM 调试参数
- [常见问题 (FAQ)](guide/faq.md) — 缓存失效、性能与延迟、水体与生物行为排障

### 🔗 生态联动与世界生成
- [联动生态概览](integration/overview.md) — 河流在 PlainCraft 世界生成生态中的定位与职责边界
- [依赖关系](integration/dependencies.md) — 上游必需前置、可选兼容模组与编译期/运行期依赖结构
- [第三方模组兼容](integration/compatibility.md) — Distant Horizons、Sable / SableBeyond、Flowing Fluids、Physics Mod、ReTerraForged、C2ME、HyperSpeed / Chunky
- [世界生成与串行流程](integration/world-generation.md) — `StreamsServerLifecycleMixin (priority=900)`、`RiverReadinessBroadcast`、`WorldgenPreviewApi`、主世界隔离与高度门控

### 🔌 开发者 API 参考
- [API 概览](api/README.md) — `dev.streamsreflowing.api.RiverPlanApi` 设计原则与零游戏依赖契约包
- [API 完整参考](api/reference.md) — `RiverPlanApi`（`VERSION = 1`）全部嵌套枚举、记录、接口与生命周期契约
- [集成示例](api/examples.md) — `planContractJar` 依赖配置与长城 / 道路真实调用模式

### 🏛️ 架构与原理
- [系统架构概览](architecture/overview.md) — 核心包结构、模块职责与数据流向
- [生命周期管理](architecture/lifecycle.md) — 开局两阶段预热、运行期扫描错峰、写盘退让与卸载隔离
- [性能与缓存机制](architecture/performance.md) — `PlateRiverCache`、`FileNetworkStore` v29、`StreamsRuntimeLoadPolicy` 滞回调度与 OpenCL 策略

### 🛠️ 构建与维护
- [构建与测试](development/building.md) — JDK 21、Gradle 9.4.1、`plaincraft-worldgen-api`、`compat-inputs` 与 112 项 JUnit 测试
- [已知问题与技术债](maintenance/known-issues.md) — 配置界面 1 字符截断缺陷、代理配置、预览高度门差异与待验收项
