# 已知问题与技术债

[返回文档中心](../README.md) · [待办任务](../../TASKS.md) · [配置说明](../guide/configuration.md)

本文档客观记录当前代码基线（`2.12.8-fix19`）中已确认存在、但尚未修改的问题与限制，供整合包作者、开发者与后续维护参考。

---

## 1. `2.12.8-fix19` 尚未在完整整合包实机启动验收

- **严重程度**：高（交付状态限制）
- **说明**：`2.12.8-fix19` 已在本地通过 JDK 21 / Gradle 9.4.1 的 115 项 JUnit 回归、`remapJar` 与 `planContractJar` 构建。但截至交接记录，`fix19` **尚未安装到完整客户端整合包进行实机跑图验证**。
- **待核对项**：同一种子下真实河口连通、跨板块连续性、下界/末地 Mixin 隔离实测、以及高密度河网区域的实际帧耗时与尾延迟。

---

## 2. 代码卫生与历史残留项

- **`OpenCLDevicePreference.java` 乱码 Javadoc**：`src/main/java/dev/streamsreflowing/compat/streamscontrol/gpu/OpenCLDevicePreference.java` 第 3–4 行存在编码损坏的中文注释，不影响编译运行。
- **已跟踪的 `src/main/java/summary.txt`**：该文件系早期源码恢复过程中的索引残留物，目前仍处于源码目录跟踪状态；文档维护期间禁止删改，待后续代码清洁阶段统一评估处理。
- **上游版权限制**：因上游 `StreamsReflowing` 声明 `All Rights Reserved`，本仓库暂不提供公开预编译发行版下载。
