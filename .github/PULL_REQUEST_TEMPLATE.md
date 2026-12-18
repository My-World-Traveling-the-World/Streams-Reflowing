## 变更说明
请简要描述本次 PR 的修改内容与动机。

## 关联 Issue / 任务
- 关联 Issue：`#`
- 关联 `TASKS.md` 条目：

## 变更类型
- [ ] Bug 修复
- [ ] 性能优化
- [ ] 跨模组 API / 联动调整
- [ ] 文档更新（`docs/` / `README.md` / `CHANGELOG.md`）
- [ ] 测试补充

## 验证与测试清单
- [ ] 已使用 JDK 21 + Gradle 9.4.1 执行 `./gradlew test remapJar planContractJar --console=plain` 并全部通过
- [ ] 未新增任何个人本机路径、私人代理配置或未经脱敏的日志
- [ ] 若涉及水文行为或跨模组契约变更，已补充对应的 JUnit 回归测试与负控验证说明
- [ ] 若涉及 `RiverPlanApi` 或配置/指令变更，已同步更新 `docs/` 文档
- [ ] 确认遵守上游 `All Rights Reserved` 与 OpenCL 层 `MIT` 版权边界（未附带公开二进制分发包）

## 测试输出摘要
```text
（粘贴 JUnit 数量、构建结果或负控校验记录）
```
