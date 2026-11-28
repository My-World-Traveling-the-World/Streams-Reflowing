# 河流开发指南与交接

## 2026-11-28 · 2.12.8-fix19 群系、维度与河道早筛

1. **改动**：按实际水平群系格分类陆地、海洋和原版河流；结构与洞穴按生成状态找本世界河网，非主世界 API 不创建河网。区块河道早筛处理所有可能覆盖的河段，保留既有半径和边距。
2. **采样与缓存**：混合采样保留精确锚点、按网格校正奇偶，批量采样海洋哨兵统一；缺配置时不开 GPU。水文缓存指纹加入生成规则版号和干旱下限，长城粗采身份也纳入版号；河网临时文件独立写入后替换，文件布局不变。
3. **验证**：JDK 21 / 外置 Gradle 9.4.1，112 项 JUnit 零跳过、失败、错误；`remapJar`、`planContractJar` 成功，日志 `build/river-audit-final.log`。
4. **变异**：固定群系坐标 → 实际群系格断言红；未知生成状态回落任意引擎 → 同种子维度隔离断言红；只取最近河段 → 宽河覆盖断言红；估值覆盖精确锚点 → 高度对拍红；省略干旱下限 → 缓存失效断言红；复用固定临时路径 → 其他写者占位文件丢失，测试红。各组精确恢复。
5. **我没能验证什么**：未启动完整整合包，未用同种子复核实际河口、跨板块连通和下界/末地 Mixin。非阻塞跨模组水文查询、实际高度门统一、河岸生成顺序与帧耗时仍需独立夹具或实机数据。
6. **交付**：行为变更；本机包与契约已构建，未替换整合包文件或修改存档。源码分发按下文授权说明处理。

**2026-11-28 统一交付 · 2.12.8-fix18**：完整回归 107 项，失败和跳过均为 0。正式 JAR 已安装到 WAYFARING，部署后 SHA-256 与构建件一致：216661ade11590629184e6cb095a554f134abaf50925e0a9655d1cb84bdf5be7。旧包备份：wayfaring-20261128-worldgen-012333668072。尚未启动客户端或复测原失败种子；以下各节保留当时的验证状态。

## 2026-11-28 · 向长城选线提供当前存档的河湖查询范围

1. **改动**：可选河流契约公开本存档预热完成的半径和影响河道的规则标识。长城在半长圆域中只在双方范围交集查询正式河槽和湖泊，不把岸带、预览未命中或其他存档的结果当河道。
2. **顺序**：长城和道路在对应世界的启动状态已明确后再继续。世界卸载时原有的河流会话不能再拿到有效范围；未安装或禁用不要求加载河流引擎。
3. **我没能验证什么**：未跑完整整合包、未测密集河网查询耗时、缓存淘汰后的耗时和使用该种子的实物分布。
4. **验证与负控**：RiverPlanApiTest、WorldBoundRiverSessionTest、RiverStartupReadinessTest 的 17 项隔离 JUnit 全过；移除世界卸载检查后对应测试失败。消费端另有岸带误判、湖泊缺失、错会话放行负控，均已触发失败。
5. **下一步**：统一构建时先运行河流测试、planContractJar 和正式打包，再由长城、道路使用新契约编译；新档验证范围内外和禁用场景。
6. **交付**：仅本地源码，未提交、打包或部署；不需要改玩家存档。

## 2026-11-27 · 远景河槽专用查询

1. 改动为河流远景增加河槽专用查询。沿用原候选和距离优先级，干列无需生成河岸或最近河段的样本对象。
2. 验证涵盖 2880 次与冻结实现对拍的湿列和干列查询。107 项 JUnit 全过，零失败和跳过，正式包和契约包构建通过。日志 build/channel-preview-final.log。
3. 尚无整包帧率、分配率和密集河网尾延迟测量。本轮仅完成构建。
4. 负控将所有河槽查询置空。湿列对拍期望 RiverSample 却收到 null，守卫实测失败。恢复源码后全量通过，见 build/channel-preview-mutation.log。
5. 跟进同种子新档真实密集河网的查询耗时和游戏尾延迟。
6. 开工基线 23fbf71，行为等价，可单独回退。

## 2026-11-26 · 2.12.8-fix17 · 外河查询流式去重

**部署完成**：2.12.8-fix17已安装WAYFARING，SHA256=`55d74cdec8a32ee6849c11176ef2cfb460bb0ba80b645abb5609fbfbf382409a`，与构建件逐字一致。部署前未检出运行的Minecraft客户端；目录内此ID仅一个启用JAR，旧件改.disabled并完整备份至`D:\minecraft\Plain Craft Launcher 2\.minecraft\backups\wayfaring-seedgen-surface-20261126-093841`。四包清单见相邻SeedGen补丁build/decorator-deployment.json。未修改玩家存档或SeedGen/VSS配置，完整整合包画面与帧率待重启验收。


1. **改动**：nearestCoveringForeign 跨桶同一河段只投影一次；先排除原河链，单桶不启用代次位集，查询范围只扫描有效桶。保持完整RiverSample、原桶序及等距最小编号。inAnyChannel两种优化原型经基准否决，生产方法原样保留，不为密集收益牺牲早停路径。
2. **验证**：完整107项JUnit，skipped/failures/errors均0；test/remapJar/planContractJar成功。新测试覆盖跨索引连续调用、代次回卷、编号4095、等距与整链排除及原布尔首命中；冻结实现2880混合查询逐字段对拍。build/streaming-final.log。
3. **未验证**：整合包新档实际查询分布、帧率及生成尾延迟未测。交替21批×4096查询的合成外河P50：长段miss2004→623ns、密集15225→4441ns、整链排除199→151ns、界外26→10ns；单桶43→52ns，本轮多次微基准方向不稳定，不能宣称所有输入更快。布尔原型单桶76→511ns已撤回。完整结果build/streaming-query-benchmark-4.log，禁止套成游戏加速倍率。
4. **负控**：丢弃所有跨桶外河候选、代次不推进、等距错误取大编号，三组分别触发RiverStreamingQueryTest断言失败（非编译失败）。逐个git checkout恢复；build/streaming-mutations.json及对应日志。
5. **下一步**：用整合包真实密集河网采样判定查询占比；没有收益证据不继续改布尔早停。部署结果见本节补记，不改玩家存档或河网格式。
6. **历史与回退**：开工基线810d15f，pull已是最新；行为等价优化，确切文件暂存与小步提交，恢复全部变异后再构建。


## 2026-11-25 · 后续查询优化只读复核

1. **改动**：本轮未改河流生产代码，仍为fix16。核对NearestRiverIndex的nearestCoveringForeign/inAnyChannel：同一局部河段编号确实写入多个空间桶，存在重复投影；inAnyChannel已有首命中立即返回，不能为去重先收集全量候选。
2. **验证**：只读打开索引桶构造、两个查询、RiverCandidateCollector及RiverQueryBenchmark。现有基准仅测lowerNeighborGrade，不能证明这两个方法收益；上一版103项回归与部署结果保持原记录，本轮未冒称重跑。
3. **未验证**：实际密集河网查询分布、这两个方法的P50/P90及首命中场景回退幅度均未测。整合包画面和尾延迟仍未验收，不给性能倍率。
4. **负控**：本轮只读，无新生产变异；后续应以真实get计数证明inAnyChannel长段跨桶miss只投影唯一项、首项hit只做一次。该get计数不适用于nearestCoveringForeign的数组投影，不能混用。
5. **下一步**：在原桶循环边扫边用现有epoch位集判首次访问，不存候选数组、不排序，保留桶序、等距取小id和首命中。每个索引查询必须begin，补连续调用/跨索引/epoch回卷。先用冻结实现对拍完整RiverSample/boolean，再分别基准长段miss、密集hit、首项hit、单桶、foreign整链排除和索引外空查询；有明显回退就不提交。
6. **历史与回退**：基线ad943ca；仅交接文档，行为等价，不升级版本、不重新部署相同JAR。长城本轮先验证新预检实际耗时，避免并行基准争用CPU后得出错误性能结论。

## 2026-11-25 · 2.12.8-fix16 · 冻结远景匹配真实河道

**本批最终交付**：`2.12.8-fix16` 已部署WAYFARING，代码提交 `d4c51503`；恢复所有负控后的最终回归103项、零跳过/失败/错误，正式构建成功。部署件与构建件SHA256一致：`60483e6d58b13bd5a736da1a98e7fbf502c475f98dc76c7e3e4eea25eb098032`。旧包备份 `D:\minecraft\Plain Craft Launcher 2\.minecraft\backups\wayfaring-optimization-20261125-204514`，四包完整清单在SeedGen补丁的build/optimization-deployment-manifest.json。未启动完整整合包验收画面或帧率，未改玩家存档。

1. **改动**：远景按sampleTiered选择实际覆盖列的河道，避免近窄河挡住远宽河。抽RiverWaterGeometry复用原施工湖出口上游6格水位过渡，冻结湖邻板范围补6格，仅只读peek、不建板。未改真实河网算法与缓存格式。
2. **验证**：恢复变异后全量103项JUnit，跳过/失败/错误均0，remapJar与planContractJar通过。新增同板宽窄河反例和真实RiverEngine.plan对拍；地形sampler、写存储端口均禁止调用。
3. **未验证**：完整整合包河床与流体画面、实际密集河区尾延迟和帧率未验收。湖床仍为声明GEOMETRY的近似，不承诺最终河岸方块。
4. **负控**：sampleTiered退回sample→覆盖宽河测试红；去掉湖出口过渡→真实engine水79而预览77，对拍红。每组git checkout恢复，表在相邻SeedGen补丁build/next-mutations.json。
5. **下一步**：先固定种子测真实查询分布；nearestCoveringForeign/inAnyChannel还有跨桶重复，但其早停特征可能让全量候选收集负优化，未基准前不盲改。
6. **历史与回退**：基线a4489c1，预览行为修复+施工规则等价抽取。fix16正式包已构建，未改玩家存档；未在本轮声称新增全长生成能力。

## 2026-11-25 · 河网几何远景（2.12.8-fix15）

1. **改动**：注册rivers，从当前世界已就绪的邻板河网冻结引用读取河床、水面及清空区间。peek不认领任务、不等待future、不读盘；任一所需邻板未知则返回UNAVAILABLE。输出GEOMETRY，真实岸材、流体与装饰由实际区块覆盖。
2. **验证**：XML汇总101项JUnit，skipped/failures/errors均0；remapJar、planContractJar通过，新增河床/水面几何和未命中不建板两项。日志build/preview-final.log。
3. **未验证**：未测完整整合包的密集河网尾延迟、帧率及远景画面；几何不等于原河岸真实方块。未扩大全局预热范围，也不为远景启动额外建板。
4. **负控**：河床从水面减深度改为加深度，RiverPreviewTest红；git checkout精确恢复后全量与构建通过。日志build/preview-mutation-inverted-bed.log。
5. **下一步**：固定种子核对河床/水面预览和真实替换，再记录实际密集河区查询耗时；不以合成基准代替游戏实测。
6. **历史与回退**：基线a30bc1d，行为新增，API最低1.2.0，不改缓存格式。906cd5d已推送GitHub main；fix15已部署WAYFARING，SHA256为604b29905898ddfeaaed81d1a036ee0152a92d3d6f884ef6ffe4546872f445de。旧包及配置备份在相邻plaincraft-voxyseedgen-l10n/build/deployment-backups/preview-1.2.0-20261125-162224，未改玩家存档。

[项目介绍](README.md) · [版本更新](CHANGELOG.md)

## 来源与分发

上游是 **nicejohn** 的 StreamsReflowing 2.12.8（Minecraft 1.21.1 Fabric），元数据声明 **All Rights Reserved**。本仓库用于本机开发，派生源码和成品的分发须获原作者授权。原始输入 `StreamsReflowing-1.21.1-fabric-2.12.8.jar` 的 SHA-256 为 `55916c7e334fe9776fa262bc7ca167b9f9417e5982f0cb61d5fa55955bdbc1cb`，恢复记录见 `git show 1e2df19`。

## 构建和验证

先在同级 `plaincraft-worldgen-api` 运行 `:api:contractJar :api-fabric:devModJar`。用 `-PcompatInputDir=<目录>` 指定原始 DH API 7.2.0、Sable 2.0.6 和 SableBeyond 0.5.0 的发行包目录。Gradle 自动提取 Sable 的 companion 并生成编译件到 `build/compat-inputs/`。使用 JDK 21 与外置 Gradle 9.4.1。

```powershell
& $gradle test remapJar planContractJar --daemon --console=plain
```

正式包在 `build/libs/`。`build/contract/streams-plan-api.jar` 是道路和长城的编译输入。生产源码在 `src/main`，回归在 `src/test`。合法空水系、终态失败与旧会话回调分别处理，继续拆分施工前用固定样本记录区块方块、含水和流体调度结果。

## 当前交接 · 2026-11-23

1. **改动**：合并来源、构建与交接，单独整理版本历史。
2. **验证**：重跑 99 项单测，零跳过和失败。`remapJar` 与 `planContractJar` 验证成功。
3. **未验证**：整合包实机水流、开局联动与施工尾延迟。
4. **负控**：本轮沿用现有单测，未新增生成守卫。
5. **下一步**：用新档核对预热就绪、合法重试与区块边界，再根据实测调整施工。
6. **历史与回退**：清理前文档见 `git show 9b1bdd7:HANDOFF.md` 和 `git show 9b1bdd7:RECOVERY.md`，本轮提交保留在本机。
## 2026-11-24 · 热路径优化

1. **改动**：低邻河查询复用河段编号工作区，跨桶重复段只投影一次，且不能刷新最低高程的候选不再开平方。桶扫描先裁到索引实际范围。
2. **验证**：99 项单测通过；冻结索引对照覆盖 2880 次查询，整板河段和湖掩码签名守卫通过。remapJar 和 planContractJar 成功。
3. **未验证**：未量整合包采样延迟与实际桶重复率。
4. **负控**：沿用独立冻结实现对照，本轮未新增守卫或负控。
5. **下一步**：现场重点测河道密集处的区块生成，以及道路和长城读取河网时的尾延迟。
6. **历史与回退**：基线 6fa0af1；无需迁移河网缓存或存档。

## 2026-11-24 · 密集河网查询对照

1. **改动**：为冻结索引对照增加可选耗时采样，`test --tests '*NearestRiverIndexEquivalenceTest' -PriverQueryBenchmark` 输出 `RIVER_QUERY_BENCH`；普通回归不跑计时。
2. **验证**：99 项单测零跳过、零失败，remapJar 成功。64 段、每批 4096 查询、15 批交替测试，校验值一致。重叠长段旧/新 P50 为 14.64/2.43 μs，短河段为 6.32/1.36 μs；这是按批平均每查询后的中位数。
3. **未验证**：整合包真实河网密度、缓存命中、区块耗时与帧率，未把合成基准数值套到游戏。
4. **负控**：未新增生产守卫；沿用逐查询的冻结实现对照，计时批次另校验输出一致。
5. **下一步**：用固定种子的密集河区统计生成线程和区块尾延迟。
6. **历史与回退**：基线 5d98b91；只改本机测试及构建入口，无存档迁移。
