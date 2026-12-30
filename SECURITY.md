# 安全政策（Security Policy）

## 支持的版本

本仓库仅维护针对 **Minecraft 1.21.1 (Fabric)** 的当前适配分支：

| 版本 | 维护状态 |
| --- | --- |
| `2.12.8-fix19` | ✅ 当前维护版本 |
| `< 2.12.8-fix19` | ❌ 不再维护 |

---

## 漏洞与严重缺陷报告

如果你发现以下类别的问题：

- **服务端崩溃或死锁**：例如区块生成无限等待（`ChunkStepDefer` / `PlateRiverCache` 卡死）、主线程阻塞或服务端停机时线程泄漏。
- **文件读写或存档损坏**：例如 `FileNetworkStore`（`r.<cx>.<cz>.srn`）写盘竞态、`/streams regen` 误删区块或配置解析异常。
- **本地驱动/JNI 安全问题**：例如在保留独立采样内核的旧版启用实验性 OpenCL（`gpuTerrainSampling=true`）时出现的驱动挂起、空指针解引用或内存访问冲突（如历史记录中的 `0xC0000005` 异常）。
- **权限绕过**：例如非 OP（权限低于等级 2）玩家可触发 `/streams` 管理或重生成指令。

请通过以下方式报告：

1. **优先方式**：在 GitHub 仓库通过私密渠道（Security Advisories，若已启用）或联系仓库维护者提交详细信息，避免在公开 Issue 中直接披露可被恶意利用的多人服崩溃复现手法。
2. **普通稳定性与兼容问题**：请使用 [Bug 报告模板](.github/ISSUE_TEMPLATE/bug_report.md) 提交 Issue。

---

## 报告建议包含的信息

- 模组版本号（如 `2.12.8-fix19`）及 `plaincraft-worldgen-api` 版本
- 相关配置文件：`config/streamsreflowing.properties` 与 `config/plaincraft-streams-prewarm.properties`
- 完整崩溃日志（`logs/latest.log` / `crash-reports/`），并注意**脱敏个人本地路径与服务器 IP**
- 世界种子（Seed）、触发坐标与复现步骤（如使用 `/streams trace` 或 `-Dstreamsreflowing.laneDiag=true` 的输出）

---

## 版权声明

上游 `StreamsReflowing` 为 **nicejohn** 保留所有权利（All Rights Reserved），旧版内嵌 OpenCL 适配层遵循 MIT 协议。安全修复补丁仅在本适配仓库内维护，公开分发需遵守上游授权边界。
