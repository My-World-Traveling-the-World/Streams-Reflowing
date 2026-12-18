# 构建与测试指南

[返回文档中心](../README.md) · [已知问题](../maintenance/known-issues.md) · [贡献指南](../../CONTRIBUTING.md)

---

## 一、环境与工具链要求

| 组件 | 要求 / 版本 | 备注 |
| --- | --- | --- |
| **JDK** | Java `21` | `JavaCompile` 与 `source/targetCompatibility` 均固定为 21 |
| **Gradle** | `9.4.1` | 见 `gradle/wrapper/gradle-wrapper.properties` |
| **Fabric Loom** | `1.16.3` | 在 `build.gradle` 中声明 |
| **Minecraft / Yarn / Fabric API** | `1.21.1` / `1.21.1+build.3` / `0.116.17+1.21.1` | 使用 `loom.officialMojangMappings()`，见 `gradle.properties` |

> [!WARNING]
> **Windows 非 ASCII 路径与代理提示**：
> 1. 当项目路径包含中文等非 ASCII 字符时，`gradle/windows-test-classpath.gradle` 会自动生成带 `Class-Path` 清单的临时 `classpath.jar` 桥接器以规避 Java 21 argfile 代码页截断问题。
> 2. 当前仓库 `gradle.properties` 包含本地代理设置（`127.0.0.1:7897`），若你的开发机未使用该端口代理，构建联网阶段可能超时，请在本地按需通过命令行参数或环境变量覆盖（详见[已知问题](../maintenance/known-issues.md#2-gradleproperties-硬编码本地代理)）。

---

## 二、前置与兼容依赖准备

### 1. 构建同级前置 `plaincraft-worldgen-api`
`build.gradle` 默认查找 `../plaincraft-worldgen-api`（可通过 `-PworldgenApiProjectDir=<路径>` 覆盖）下的两份编译件：
- `api/build/contract/roadweaver-api-contract-named.jar`
- `api-fabric/build/contract/roadweaver-api-fabric-devmod.jar`

如果缺失，构建会立即抛出 `GradleException`。请先在 `plaincraft-worldgen-api` 仓库运行：

```powershell
./gradlew :api:contractJar :api-fabric:devModJar --console=plain
```

### 2. 兼容输入重映射（`prepareCompatInputs`）
`gradle/compat-inputs.gradle` 需要以下 3 个原始发行 JAR 所在的目录（未指定 `-PcompatInputDir` 时默认回退至仓库内的 `_recover/libs`）：
- `DistantHorizonsApi-7.2.0.jar`
- `sable-fabric-1.21.1-2.0.6.jar`（Gradle 会自动从中提取 `META-INF/jars/sable-companion-fabric-1.21.1-1.6.0.jar`）
- `sablebeyond-fabric-1.21.1-v0.5.0.jar`

Gradle 会使用 `tiny-remapper` 自动将其从 `intermediary` 重映射为 `named` 并输出到 `build/compat-inputs/`（仅作 `compileOnly` 编译输入）。

```powershell
# 示例：显式指定外部兼容依赖目录
./gradlew remapJar -PcompatInputDir=path/to/compat-jars --console=plain
```

---

## 三、常用构建与测试命令

### 全量单测 + 正式打包 + API 契约打包
```powershell
./gradlew test remapJar planContractJar --console=plain
```

- **产物位置**：
  - 正式 Fabric 模组包：`build/libs/streamsreflowing-2.12.8-fix19.jar`
  - 纯契约 API 包：`build/contract/streams-plan-api.jar`（仅打包 `dev/streamsreflowing/api/**`）

### 运行特定测试或查询基准对照
```powershell
# 运行单个测试类
./gradlew test --tests "dev.streamsreflowing.api.RiverPlanApiTest" --console=plain

# 启用密集河网查询基准输出（默认回归跳过计时）
./gradlew test --tests "*NearestRiverIndexEquivalenceTest" -PriverQueryBenchmark --console=plain
```

### 测试基线说明
- `build.gradle` 设置了 `failOnNoDiscoveredTests = true`，确保测试入口不会因零发现而静默假绿。
- 当前代码基线（`2.12.8-fix19`）在本地记录的 JUnit 回归数为 **112 项全部通过（0 失败、0 跳过、0 错误）**，覆盖以下核心领域：
  - API 契约与世界生命周期隔离：`RiverPlanApiTest`、`WorldBoundRiverSessionTest`、`RiverStartupReadinessTest`、`RiverStartupSessionTest`、`RiverStartupWiringTest`、`RuntimePrewarmQueueTest`、`StartupProgressUiTest`
  - 河网核心与缓存：`PlateRiverCacheTest`、`RiverEnginePlateRequestTest`、`RiverCorridorCoverageTest`、`RiverPreviewTest`、`LowResHybridGridTest`、`WholePlateFixtureTest`
  - 查询与对拍：`FineLakeRefinerTest`、`NearestRiverIndexEquivalenceTest`、`RiverCandidateCollectorTest`、`RiverPrimitivesTest`、`RiverStreamingQueryTest`、`TouchedCellMaskTest`
  - 世界生成与染色：`ChunkPlanCacheTest`、`ChunkStepDeferTest`、`FileNetworkStoreTest`、`GenerationRiverRoutingTest`、`ModSetFingerprintTest`、`RiverBiomeClassifierTest`、`WaterTintBindingTest`、`TerrainCallBenchmarkWiringTest`
