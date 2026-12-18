# 贡献指南

感谢关注 **云游四海 · 河流重流（Streams Reflowing）** 的本地适配仓库。在提交 Issue 或 Pull Request 前，请务必阅读以下规范与版权边界。

---

## ⚠️ 版权与合规前提

1. **尊重上游版权**：本模组上游为 **nicejohn** 的 `StreamsReflowing`（`2.12.8`，协议为 **All Rights Reserved**）。
   - 请勿将本仓库的派生编译产物（JAR）上传至公开模组分发平台（如 Modrinth、CurseForge）或附加于公开整合包中，除非已获得原作者明确授权。
   - 仓库内 OpenCL 地形采样层（`compat/streamscontrol/gpu/` 与 `resources/streamsreflowing/opencl/`）源自 `shiroha-233` 的 MIT 授权代码，修改该部分时请保留原有许可头与 `META-INF/LICENSE-roadweaver-opencl.txt`。
2. **禁止提交本机敏感或环境配置**：
   - 请勿在源码、文档或配置中提交个人本地磁盘路径（如 `C:\Users\...`、`D:\...`）、私人启动器备份路径或个人代理配置。

---

## 🛠️ 开发环境与构建要求

提交代码改动前，请确保在本地完成完整构建与单测验证（详见 [构建与测试文档](docs/development/building.md)）：

- **JDK**：Java 21
- **Gradle**：9.4.1（或使用 Wrapper）
- **前置依赖**：需先构建同级 `plaincraft-worldgen-api` 仓库（`:api:contractJar :api-fabric:devModJar`）
- **兼容依赖**：需通过 `-PcompatInputDir=<目录>` 提供 `DistantHorizonsApi-7.2.0.jar`、`sable-fabric-1.21.1-2.0.6.jar` 与 `sablebeyond-fabric-1.21.1-v0.5.0.jar`

```powershell
# 运行全部 JUnit 回归（当前基线为 112 项）、正式打包与 API 契约打包
./gradlew test remapJar planContractJar --console=plain
```

> 请勿提交未通过全量 JUnit 回归或绕过 `failOnNoDiscoveredTests = true` 门禁的改动。

---

## 📝 提交与 PR 规范

1. **最小化改动范围**：保持与当前任务无关的代码、注释和反编译基线稳定，避免大范围无意义格式化。
2. **跨模组契约先于实现**：涉及与 `plaincraft-great-wall`、`roadweaver` 或 `plaincraft-worldgen-api` 的协作时，优先通过 `RiverPlanApi` 或 `plaincraft-worldgen-api` 稳定接口交互，禁止新增硬编码反射或跨 mod `@Pseudo` 侵入式 Mixin。
3. **补充测试与负控说明**：核心水文算法、缓存格式、线程调度或 API 行为变更，须在 `src/test/java/` 补充对应的 JUnit 回归测试；如有可能，说明破坏核心断言时的负控测试表现。
4. **文档同步**：新增配置键、指令、系统属性或修复已知问题时，同步更新 `docs/` 下对应文档及 `CHANGELOG.md` / `TASKS.md`。
