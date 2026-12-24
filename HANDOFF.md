# 河流开发指南与交接

## 2026-12-24 第五批消费者边界交接

本批从 `8972d242` 继续，消费者、反例与最终验证见[第五批交付](../roadweaver-next/docs/maintenance/2026-12-24-independent-audits-fifth-fixes.md)。高度上限 1 会排除海平面 63 下的所有河道施工，但基础湖泊仅受实际湖面上限约束。正式引擎新增 Y0 湖泊、预览和调高到 100 后恢复河道的同输入用例，不能据此把水网固定为空。

长城正式读取 `session.column/lake`，道路还公开邻板预取，预览依赖已发布板块，热改继续复用原始河网。整轮短路仍需补湖泊生成规则及消费者等价证明，SR-AUD-06/08 其余范围继续保留。本批生产代码只更正容量淘汰注释，串行顺序和用户配置沿用现值，隔离服保持暂停。

## 2026-12-24 第四批联合复核

河流生产代码沿用 `c337fdca`，本批重新执行全量测试和正式打包，继续保留 SR-AUD-01 整轮提前短路证明、SR-AUD-06 稀疏查询和 SR-AUD-08 缓存及职责余项。道路 R32 与长城 W58/W60 的本批分项、最终回归和启用包核对见[第四批交付](../roadweaver-next/docs/maintenance/2026-12-24-independent-audits-fourth-fixes.md)。

完整重跑 `205/205`、51 份 XML，失败、错误和跳过为零。正式包为 `3397674` 字节，SHA-256 `DF6DEFC639EEAB7C7E24C8A81E889A59273EFF5001DD0B5402FA0CA1BB0D5D07`，与客户端既有包相同。本次只替换更新的道路、长城启用包。

玩家 `maxRiverPlanY=1` 和 GPU 配置继续使用现值，运行顺序为河流完成 → 长城全部计划落盘且完整保护发布 → 道路。隔离服保持暂停，完整冷暖预热和实际运行库仍列 R7。

## 2026-12-24 SR-AUD-05/07 与 C12 第三批交接

本批从 `b3dc11b1` 继续，最终全量 `205/205`、51 份 XML、失败/错误/跳过为零。源码、反例、正式构件及启用包部署统一见[第三批交付](../roadweaver-next/docs/maintenance/2026-12-24-independent-audits-third-fixes.md)。当前河流余项为 SR-AUD-01 整轮短路证明、SR-AUD-06 和 SR-AUD-08 的剩余范围，R7 另列。

SR-AUD-05 修正为 `/streamsreflowing/opencl/` 下的正式内核资源，生产匿名采样器显式提供 GPU 上下文和当前海洋分类。只有原生同源高度进入此路径，改高预设和 RTF 继续原有语义。上下文弱键与弱值避免静态反持世界，世界关闭移除对应缓存。

SR-AUD-07 捕获可选绑定的 `WrongMethodTypeException`，真正致命 Error 继续传播。RTF 完成列上限为 400,000，每次只逐出最旧一列，在途拥有者单独维护；失败、取消与中断后可重试。正式桥接隔离夹具覆盖缺 API、错签名、世界未就绪、并发、容量及流向，满容量后最近一千列重算为零。

C12 移除池调整时重复访问 JDK 私有 workers 的逻辑，实际 `LowResGrid` 线程工厂为新建线程统一设置最低优先级。新增两项测试核对真实线程和已编译 Mixin，保留线程数动态调整。

最终执行 `test remapJar planContractJar --offline --no-build-cache --max-workers=2 --rerun-tasks`。先前代理阶段的 203 项与旧包摘要属于中间产物，交付以根最终 205 项和第三批构件摘要为准。正式 JAR 的内核独立读取为 78,479 字符，实际 GPU 与 RTF 设备组合仍待 R7。

玩家高度上限和 GPU 配置沿用现值。河流完成 → 长城全部计划持久化及完整保护发布 → 道路严格串行，隔离服和客户端保持暂停，部署与 GitHub 同步见第三批交付。

## 2026-12-24 SR-AUD-03 网格请求与保存窗口交接

本批基于干净 `main` 的 `12ef8dc`，已完成 SR-AUD-03 源码、离线回归和打包。北京时间 `17:13:45` 已与道路、长城一起只替换客户端启用的三个对应包，其余 `521` 份文件逐项摘要一致，源码和文档同步原 GitHub `main`。当前任务以 `TASKS.md` 页首为准，部署、备份及远端核对统一见[第二批交付](../roadweaver-next/docs/maintenance/2026-12-24-independent-audits-second-fixes.md)。

`FlowGridTasks` 按河流引擎实例和区块合并一个在途拥有者及全部完成通知，普通预取可升级为玩家需求，等待依赖时保留请求者，拒绝提交和失败后允许下次扫描重试。关闭会话会释放未完成通知，旧任务迟到不能移除同坐标的新世界任务。`StreamPrefetcher` 保留临时网格供本地物理查询，向请求玩家的送达通知在最终缓存就绪后执行。

`FlowGridDelivery` 维护每位玩家的 pending 和 sent。反复扫描只登记一个等待回调，最终缓存命中后立即记 sent，最终空网格也结束重复扫描。失败释放 pending，同 UUID 的新连接使用新状态，旧世界或离开视距前的迟到通知不能消费新认领。旧实现缓存就绪后的下一次扫描本来就会记 sent，本批修复的是完成前重复任务与广播回调。

实际推测预取接入运行期负载建议，保存、巡航和 Chunky 独占期间暂停，线程建议 `0` 保持暂停语义。已被区块明确请求的需求建板仍走独立通道。保存入口由正式 `saveAllChunks` 的 `WrapMethod` 包装，以 `try/finally` 归还幂等令牌，覆盖原方法正常、异常和嵌套退出。令牌携带会话代际，旧世界迟到退出不能减少新世界保存深度。

`StreamFlowGrid` 的计算和原始瓦片发布核对缓存代际，清理同时移除 INCOMPLETE，旧世界清理前启动的构建不能重新发布结果。新职责类及修改入口已补中文说明。

正式 `submitGridBuild` 控制执行器红例先复现 1 项失败，同键 8 次急件会各自排队。修复后新增 22 项回归，JDK 21 执行 `test remapJar planContractJar --max-workers=2 --console=plain` 成功，`188/188`、47 份 XML，失败、错误和跳过均为 `0`。

| 证据或构件 | 本批结果 |
| --- | --- |
| 红例日志 | `build/verification-sr-aud03-red-20261224.log`，1 项失败 |
| 针对性绿例 | `build/verification-sr-aud03-targeted-20261224.log` |
| 全量日志与完整摘要 | `build/verification-sr-aud03-full-20261224.log`、`build/verification-sr-aud03-full-20261224.json` |
| 正式包 | `build/libs/streamsreflowing-2.12.8-fix19.jar`，3396102 字节 |
| 正式包 SHA-256 | `612a36582f8ac3753c2ac0f3d9016e08352f16ca96e6f555782e1bcc98733ef3` |
| 契约包 | `build/contract/streams-plan-api.jar`，11953 字节 |
| 契约包 SHA-256 | `6fc37f13c316ef105912bdd597445c99853b97daf659462ec5e18de7c1429fbd` |

本批覆盖生产任务入口、真实缓存计算、正式保存包装体和受控线程时序，未启动客户端、隔离服或服务端 GameTest。真实 Mixin 应用、网络传输、负载反馈下的整体表现与冷暖耗时继续留 R7。SR-AUD-01 整轮提前短路及 SR-AUD-05/06/07/08 继续按清单推进。玩家 `maxRiverPlanY=1`、GPU 配置和河流完成 → 长城完整落盘与保护发布 → 道路的严格串行保持原值。

## 2026-12-24 两份独立审查首批合并交接

本轮基于 `976a18e4` 完成交叉复核及 SR-AUD-01/02/04 首批修复，生产代码已提交 `e159d85` 并推送原 GitHub `main`。两份报告及独立探针的正式裁决见[三模组合并复核](../roadweaver-next/docs/maintenance/2026-12-24-independent-audits-merged-review.md)，后续任务见 `TASKS.md` 页首。

SR-AUD-01 的有效计划、缓存和消费者范围已完成。高度门移入正式引擎，原独立高度门 Mixin 移除。正式、轻量和备用计划以及区块计划缓存统一按当前上限处理，热改高度后同列缓存失效。结构保护、洞穴保护及地物探针使用实际有效河道，湖口按最终水面复核。整轮提前短路仍待流向、宏观水文、预览和热改的同输入证明，现有 `maxRiverPlanY=1` 继续保留。

交叉复核补出交汇二次反例。查询点附近一条高 `160`、宽 `1` 的近河岸与一条高 `80`、宽 `6` 的较远河槽重叠，上限 `100` 时正式施工水面为 `77`，原轻量查询却选高河后返回空值，洞穴与特征保护随之遗漏。正式引擎回归先复现两项失败，再让轻量查询和特征快筛共用正式施工的分层主槽选择，继续省去横向流向修正。真实 `StreamsWorldgen.structureFootprintOnStream` 入口同时覆盖同轴高窄河遮挡低宽河的输入。

SR-AUD-02 合并独立 C04 并已完成。首次校准的拥有者失败后释放认领并唤醒等待，等待者重新检查认领状态后可重试。关闭唤醒等待并阻止校准发布，中断继续取消并保留标记。正式校准生命周期回归覆盖异常、后继认领、关闭和中断。该缺陷在当前快采 OFF、无估算分支中可被绕过，其修复范围按真实调用链记录。

SR-AUD-04 已完成。正式负高度二分使用有符号中点，直接调用生产估算入口覆盖 `-63/-30/-1/0/1/15/64/318`，原 `-30/0/15 → -63` 反例已翻转。校准表更新为 `fastcal-v11.txt`，河网水文修订号同步更新，旧估算产物不会继续命中。

最新 JDK 21 执行 `gradlew.bat --daemon --console=plain --max-workers=2 test remapJar planContractJar` 成功，`166/166`、42 份 XML，失败、错误和跳过均为 `0`。首批修复曾通过 `164/164`，交汇补测后的完整结果以下列最新证据为准。

| 证据或构件 | 当前结果 |
| --- | --- |
| 交汇反例失败日志 | `build/verification-sr-tiered-plan-red-20261224.log`，6 项中 2 项失败 |
| 最新全量日志与摘要 | `build/verification-sr-tiered-plan-full-20261224.log`、`build/verification-sr-tiered-plan-full-20261224.json` |
| 正式包 | `build/libs/streamsreflowing-2.12.8-fix19.jar`，3384293 字节 |
| 正式包 SHA-256 | `3aa1a047b8d5380417da362c710d5271b3d170d0289b72940927a21a4b26b050` |
| 契约包 | `build/contract/streams-plan-api.jar`，11953 字节 |
| 契约包 SHA-256 | `6FC37F13C316EF105912BDD597445C99853B97DAF659462EC5E18DE7C1429FBD` |

SR-AUD-03 流向网格在途和保存、05 GPU 资源与字段布局、06 格点稀疏查询、07 可选 RTF 绑定及容量、08 生命周期和结构整理继续实施。角点密扫复用的既有对照继续保留，稀疏路径尚需完整宿主证据。客户端未安装 RTF，实际设备和整合包冷暖耗时仍待 R7。

本批已构建，北京时间 `16:05:45` 只替换当前启用的道路、长城和河流包，其余 `521` 份文件摘要一致。构建与部署摘要相同，旧包追加到既有单份归档，完整记录见[三模组首批交付](../roadweaver-next/docs/maintenance/2026-12-24-independent-audits-first-fixes.md)。玩家 `maxRiverPlanY=1` 与 GPU 配置保持原值，河流完成 → 长城完整落盘和保护发布 → 道路严格串行，隔离服保持暂停。

## 2026-12-24 完整插值单元与可选 RTF 交接

本批基于 `725d2642`，SR-PERF-03/04 的既定离线范围已完成，当前任务见 `TASKS.md` 页首，三仓证据和启用包部署见[六项交付](../roadweaver-next/docs/maintenance/2026-12-24-six-offline-prewarm-delivery.md)。

线程独占 FormEval 复用最近完整插值单元，完整输入变化或异常失效，含动态外部回调的树继续逐次求值。真实原版 finalDensity 两种子、负坐标与四种 pin/float 模式逐列一致，每种子 256 列有效查询的角点构建为原逐列 256 次、复用 64 次，256 次强制冷失效探针独立计数。

可选 RTF 逐列访问改为初始化绑定句柄，float 运算保持原语义，同列地形、水文与水面使用不可变结果原子发布。当前客户端未安装 RTF，离线测试验证绑定契约与并发单元隔离，实际包集成仍需对应环境。

最终 `154/154`、39 份 XML，失败/错误/跳过均为 `0`，`test remapJar planContractJar` 通过。R7 保留完整冷暖开局、实际采样耗时、水文和 GPU 回退及画面验证。玩家河流高度与 GPU 配置沿用现值，隔离服保持暂停，河流完成 → 长城完整落盘及保护发布 → 道路严格串行。

`11:22:54` 已只替换客户端启用的三个对应包，其余 521 份文件摘要一致。当前河流包 3385216 字节，完整 SHA-256、备份和部署核对见本批交付。

## 2026-12-24 校准、跨表与绘制交接

本批基于 `6de5e3fd`，实现、最终验证和启用包部署见[第三批交付](../roadweaver-next/docs/maintenance/2026-12-24-calibration-validation-prefetch-delivery.md)。SR-PERF-01/02 和 W49 河流静态绘制的离线实现已完成，SR-PERF-03/04 保留 CPU 批采与可选 RTF 原型。

校准通过 `GradeSamplerCalibration` 返回明确拒因，同轮重试只复用已经取得的参考证据，测速仍使用首次真实宿主成本。候选在 aquifer 开关后重新采样，保持原精度与速度条件。`TerrainSampler.HeightQuerySharing` 默认独立，由生产匿名采样器根据 gradePolicy、RTF 和真实对象同源关系显式选择共享，surfaceHeight 独立。

`SR-PLATE-PHASES` 每板输出一次互不重叠的阶段墙钟，原并行工作计数另行保留。`RiverLoadingBand` 缓存最终静态像素并合并同高水面；波纹、游鱼及其它时钟动画沿用原顺序。专项绘制次数下降只代表对应图层，整轮倍数需 R7 实测。

玩家配置不变，隔离服保持暂停，河流完成 → 长城完整落盘及保护发布 → 道路继续严格串行。

本批最终 `147/147`、36 份 XML，失败/错误/跳过均为 `0`，`test remapJar planContractJar` 通过。正式包 `3381163` 字节、SHA-256 `B91D10527D279C383CFFB4D960CABD7AFB6386BF0C0B688BCBB885F4B416DB75`，`10:18:55` 已部署启用位置，其他 521 份文件核对一致。


## 2026-12-24 预取许可与列缓存并发复用交接

本批基于 `539a13bf`，详见[三模组第二批交付](../roadweaver-next/docs/maintenance/2026-12-24-r26-r27-prewarm-performance-delivery.md)。08:51 已先部署上一批河流包。

`RiverStartupReadiness` 按世界给出推测预取许可，`RiverEngine` 将该许可交给原点、普通及紧急预取入口和排队执行回调。正式启动、真实区块和玩家已请求水流网格仍通过正式共享板块入口，测试覆盖预取让路时真实请求可用、重试不重复建板，以及两世界状态互不借用。

`CachingTerrainSampler` 保留四种高度语义及原海洋哨兵策略，各表的同键并发缺样共享一个在途结果。完成或失败后移除认领，异常原样传播并允许重试。新增计算与等待计数，8 路同列请求实测计算次数由 8 降为 1。缓存命中数只计已完成表值。`SR-SAMPLE-CACHE` 为引擎累计诊断，计算/等待纳秒可能重叠，实际整轮收益待 R7。

全量 `138/138` 项，34 份 XML，失败、错误和跳过为 `0`，正式包及契约包构建成功。日志为 `build/verification-20261224-prefetch-column-final.log`。剩余 SR-PERF-01、跨表等价证明、SR-PERF-03/04 和 W49 河流绘制按 `TASKS.md` 推进。河流高度和 GPU 使用现有配置，隔离服保持暂停，河流 → 长城完整保护发布 → 道路严格串行。

本批最终正式包已于北京时间 09:24 部署到客户端当前启用位置，与构件 SHA-256 一致，另外 523 份文件核对一致。三模组整批之外的 521 份文件一致。

## 2026-12-24 外审交叉核验

已完整阅读三模组外审，并核对缓存、FormSampler、启动会话、原点预取和线程池反射实现。重跑 Java 探针确认同列重复算、三表独立缓存、早期失败吞卡和终态计时问题。当前任务为 SR-PERF-01～04、SR-UI-01 和新增 SR-LIFE-02，SR-PERF-04 合并实施，详见[交叉复核与完整清单](../roadweaver-next/docs/maintenance/2026-12-24-three-mod-audit-crosscheck.md)。

aquifer 回退命中时会跳过完整候选扫描，因此本轮修正此前“仅准确性失败需要重判”的过强前提。先拆分类并量测各分支，再减少确无作用的比较。跨表共享需要实际采样器显式证明语义相同，稀疏点和密集点的噪声单元复用收益分别验证。

本轮只交付交叉复核和任务文档，生产仍为 `8c131e4c`，客户端包、GPU 和 `maxRiverPlanY=1` 均沿用此前状态，历史 126 项未重跑。证据在 `../_audit/三模组预热交叉复核-20261224/`。隔离服保持暂停，河流 → 长城完整保护发布 → 道路严格串行。

## 2026-12-23 新一轮预热性能审查

当前源码仍为 `8c131e4c`，正式构件及部署摘要沿用下方交付。本轮根据真实客户端启动补充了可离线任务，详见[三模组复核](../roadweaver-next/docs/maintenance/2026-12-23-three-mod-prewarm-review.md)和本仓 `TASKS.md`。下方“现阶段不再增加离线生产修改”为此前判断，本轮以新增 SR-PERF-01～03、SR-UI-01 为准。

河流实际约 `400s`，采样器比较约 `31s`、144 板构建 `368.529s`。首次因收益不足拒绝后仍会开启 aquifer hand-back 再判一次。同列并发探针已确认 8 次实际计算被统计为 1 miss、7 hit；终态计时也未冻结。证据保存于 `../_audit/三模组预热复核-20261223/`，均调用现有编译类完成，未启动游戏或隔离服。

优先拆判定原因、修 UI 并补真实计数，再评估同列共享与按噪声单元的批量采样。GPU 开关与玩家高度上限继续采用当前配置，不能靠缩小预热范围或跳过校验报告同口径提速。本轮为审查与文档交付，未重新执行历史全量。河流 → 长城完整发布保护 → 道路继续严格串行。

## 2026-12-23 离线范围复核

当前河流代码、构建和离线测试已经收口。`_recover/libs` 经过复核仍是本地兼容构建输入，不能删除。现阶段不再增加离线生产修改，剩余事项是 R7 的真实河口/跨板块、OpenCL 设备故障回退和整合包耗时验证，以及由维护者决定的上游分发授权。隔离服保持暂停，启动顺序仍为河流 → 长城完成并发布保护 → 道路。

本轮离线全量构建通过，`126/126` 测试用例、失败/错误/跳过均为 `0`。正式包 `build/libs/streamsreflowing-2.12.8-fix19.jar` 为 3,362,245 字节，SHA-256 `53FA91F95BBE24D7F8F64635D1E80C7FF1562268E379866F3ACEC6C6297BAD74`，接口包 `build/contract/streams-plan-api.jar` SHA-256 `6FC37F13C316EF105912BDD597445C99853B97DAF659462EC5E18DE7C1429FBD`。日志为 `build/verification-offline-closure-20261223.log`。

## 2026-12-20 河流离线实现与回归

`StreamsPrewarmService.Access` 移除了同仓反射，改为直接调用河流引擎、配置、板块键和缓存状态接口。启动缓存状态值、失败回退、内存就绪探测、板块枚举顺序与队列调度保持原有语义。停服时先关闭本世界预热会话，再有序关闭启动线程池；运行中的共享建板不会被中断，旧池引用清除后，下次会话会新建线程池。测试覆盖排队任务取消、运行中共享任务不被打断、旧池关闭和新会话重建。

`NetworkTracer` 的 64 格湖泊覆盖索引已提取为独立 `LakeCoverIndex`，命中顺序和精确覆盖检查保持一致。测试在正负坐标、桶边界、重叠湖泊输入顺序及空索引上，将索引结果逐点对照全表扫描。

OpenCL 事件组使用共享的 30 秒截止时间。事件完成后才执行阻塞读取，避免读取先于状态轮询无限等待。超时、设备错误和中断继续进入现有 GPU 失效处理，再由采样器对整批数据执行 CPU 回退。该期限只能结束重复返回 pending 的轮询，无法打断驱动卡在单次 JNI 调用内部的情况。

按同输入行为对照要求，`RiverCarverFeature`、`StreamsConfigFabric` 与 `OpenCLAccurateProgram` 的高耦合主流程本轮保留。它们包含反编译字段、共享可变状态、配置迁移或 GPU 资源生命周期，当前没有足以证明整条输出不变的夹具。

河流仓使用命令进程内的 JDK 21，执行 `gradlew --offline --max-workers=2 test remapJar planContractJar --rerun-tasks` 成功，10 项任务全部重新执行。32 份 JUnit XML 共 126 项，失败、错误、跳过均为 0。日志为 `build/verification-river-lifecycle-gpu-20261220.log`。GPU 回退调用链已由源码核对，事件等待器已通过纯 Java 测试，真实设备故障与 CPU 整批回退仍待 R7 验证。

| 构件 | 字节 | SHA-256 |
| --- | ---: | --- |
| `build/libs/streamsreflowing-2.12.8-fix19.jar` | 3362010 | `F35E8D897E2AAD288EC59748F88EFF49221E7B774950BAAA7C42C5D33EEF9F4E` |
| `build/contract/streams-plan-api.jar` | 11953 | `6FC37F13C316EF105912BDD597445C99853B97DAF659462EC5E18DE7C1429FBD` |

客户端 `maxRiverPlanY=1` 保持原值，本轮未部署客户端包，隔离服保持暂停。真实世界的河口连通、跨板块连续性、OpenCL 驱动挂起表现与实际耗时仍待 R7。

## 2026-12-19 河湖高度与启动发布离线批次

基线 `a4886c8`。复现并修复 `SR-Y-02`，湖泊的施工、近岸查询、区块早筛与地物避让统一应用当前 `maxRiverPlanY`，与冻结预览保持一致。超过上限的湖泊返回空结果，等于上限和负高度保持原有配置语义。湖出口仍用原始湖网计算几何，避免热改上限时重建河网。地物探针缓存原始水位，在读取端按当前上限过滤。

`SR-LIFE-01` 的重复广播已修复，两个生命周期入口只成功发布一次。发布回调失败时仍可重试，禁用预热的显式放行与运行期串行顺序继续保留。`SR-CFG-02` 已核对 15 个历史键及额外的 `generateRivers` 孤儿键并补文档。该批次当时列出的线程池收尾、同仓反射、湖泊索引提取及大文件边界评估已在 2026-12-20 离线批次完成，结果见本交接文档首节和[任务清单](TASKS.md)。

离线验证使用命令进程内的 JDK 21，执行 `gradlew --offline --max-workers=2 test remapJar planContractJar`。119 项测试全部通过，跳过、失败、错误均为 0。修复前的超限湖泊及重复发布断言均已实测失败，日志分别为 `build/verification-lake-height-red.log`、`build/verification-readiness-idempotent-red.log`，最终全量日志为 `build/verification-river-offline-20261219.log`。

| 构件 | 字节 | SHA-256 |
| --- | ---: | --- |
| `build/libs/streamsreflowing-2.12.8-fix19.jar` | 3362379 | `B01593B048AE8EC770E0BCD78AA71C80D164B68B429F0CE42C6B4680CE66A460` |
| `build/contract/streams-plan-api.jar` | 11953 | `6FC37F13C316EF105912BDD597445C99853B97DAF659462EC5E18DE7C1429FBD` |

本批次只完成源码、离线测试和构建，实际整合包画面、流体与耗时仍待实机核对。客户端保留本批次开始前的已启用包与配置，`maxRiverPlanY=1` 已只读核对。隔离服保持暂停，串行顺序为河流 → 长城完成并发布保护 → 道路。

## 2026-12-19 全仓外审复核与地图优先安排

本轮复核清单见[道路仓统一实施清单](../roadweaver-next/docs/2026-12-19-audit-tasks.md)。最高规划 Y 保留玩家可配置的施工上限语义，本轮河流离线进度与剩余项见上方记录。

隔离服保持暂停，开局严格执行河流 → 长城完成并发布保护 → 道路。当前实施道路、河流、长城与必要公共 API，其余生态问题仅保留审查记录。


## 2026-12-19 客户端部署

北京时间 10 时 34 分，按维护者授权替换 WAYFARING 实例中已启用的本模组包，部署后完整 SHA-256 与构建产物一致。启用 JAR 总数仍为 524，其他文件的名称、大小及修改时间逐项一致。隔离服暂停，游戏启动和实际运行验证待安排。

| 文件 | 字节 | SHA-256 |
| --- | ---: | --- |
| `streamsreflowing-2.12.8-fix19.jar` | 3362215 | `158BD8DE8391857E34F33FB5951EA500AA7CA84C3E7C90C9C299BE129696AED5` |

回滚旧包收于工作区 `_audit/client-mod-deploy-20261219-103455/previous-six.zip`，同目录 `manifest.json` 记录六包前后摘要及安装核对。备份位于客户端 `mods` 之外。按当前启用清单更新，保留禁用和缺席项目。

> 本文件按时间倒序保留各轮开发、验证、负控变异与构建记录。本地私人目录路径已作脱敏处理；来源边界与公开构建方法见下方专节及 [构建文档](docs/development/building.md)。

[项目介绍](README.md) · [更新日志](CHANGELOG.md) · [待办任务](TASKS.md) · [已知问题](docs/maintenance/known-issues.md)

---

## 2026-12-18 配置和远景修复

- B01 将扫描间隔和高度输入框的长度从数值范围推导，允许高度为负。翻页、窗口缩放和保存都先读取当前页，包括两项预热半径。
- B09 按区块冻结高度上限，水面与河床均在上限内才发布远景柱。引擎标识和高度共同组成修订号。预览继续只读已发布河网。
- 本机代理交由用户级 Gradle 配置。JDK 21 执行 `gradlew --offline --max-workers=2 test remapJar planContractJar` 成功，JUnit 115 项全部通过，含多位输入限制、负号与湖河交界边界。契约包为最新状态，本地 `streamsreflowing-2.12.8-fix19.jar` SHA-256 为 `158BD8DE8391857E34F33FB5951EA500AA7CA84C3E7C90C9C299BE129696AED5`。
- 实机待验收项见[任务清单](TASKS.md)。合装严格按河流、长城、道路顺序启动。

## 来源与分发边界

上游是 **nicejohn** 的 StreamsReflowing `2.12.8`（Minecraft `1.21.1` Fabric），模组元数据声明 **All Rights Reserved**。本仓库用于适配开发与源码维护，派生源码和成品的公开分发须获原作者明确授权。

- 原始基线包 `StreamsReflowing-1.21.1-fabric-2.12.8.jar` SHA-256：`55916c7e334fe9776fa262bc7ca167b9f9417e5982f0cb61d5fa55955bdbc1cb`（恢复记录见 `git show 1e2df19`）。
- 仓库内嵌 OpenCL 地形采样适配层源自 **shiroha-233** 的 RoadWeaver OpenCL 实现，遵循 MIT 协议（见 `src/main/resources/META-INF/LICENSE-roadweaver-opencl.txt`）。

---

## 构建与验证速览

详细步骤见 [构建与测试指南](docs/development/building.md)。核心流程如下：

1. 先在同级 `plaincraft-worldgen-api` 仓库执行 `:api:contractJar :api-fabric:devModJar`。
2. 准备兼容输入目录（含 DistantHorizonsApi 7.2.0、Sable 2.0.6、SableBeyond 0.5.0 原始发行包），通过 `-PcompatInputDir=<目录>` 传入（未指定时默认读取本地 `_recover/libs`）。
3. 使用 JDK 21 与 Gradle 9.4.1 执行：

```powershell
& $gradle test remapJar planContractJar --daemon --console=plain
```

正式成品输出至 `build/libs/`，零游戏依赖的消费端契约包输出至 `build/contract/streams-plan-api.jar`（供长城与道路 `compileOnly` 使用）。

---

## 交接记录（时间倒序）

### 2026-11-28 · `2.12.8-fix19` · 群系、维度与河道早筛

1. **改动**：按实际水平群系格分类陆地、海洋和原版河流；结构与洞穴回调通过 `GenerationRiverRouting` 按 `RandomState` 找本世界河网，非主世界 API 不创建河网。区块河道早筛处理所有可能覆盖的河段，保留既有半径和边距。
2. **采样与缓存**：混合采样保留精确锚点、按网格校正奇偶，批量采样海洋哨兵统一；缺配置时不开 GPU。水文缓存指纹加入生成规则版号和干旱下限，长城粗采身份也纳入版号；河网临时文件独立写入后替换，文件布局不变。
3. **验证**：JDK 21 / Gradle 9.4.1，112 项 JUnit 零跳过、失败、错误；`remapJar`、`planContractJar` 成功，日志 `build/river-audit-final.log`。
4. **变异**：固定群系坐标 → 实际群系格断言红；未知生成状态回落任意引擎 → 同种子维度隔离断言红；只取最近河段 → 宽河覆盖断言红；估值覆盖精确锚点 → 高度对拍红；省略干旱下限 → 缓存失效断言红；复用固定临时路径 → 其他写者占位文件丢失，测试红。各组精确恢复。
5. **未验证项**：未启动完整整合包，未用同种子复核实际河口、跨板块连通和下界/末地 Mixin；非阻塞跨模组水文查询、实际高度门统一、河岸生成顺序与帧耗时仍需独立夹具或实机数据。
6. **交付状态**：本机正式 JAR 与契约包已构建，**尚未部署替换目标整合包实例或启动客户端验收**，不修改玩家存档。

### 2026-11-28 · `2.12.8-fix18` · 向长城选线提供当前存档的河湖查询范围

1. **改动**：在 `RiverPlanApi` 公开本存档开局预热完成的半径和影响河道的规则标识（`MacroWaterScope`）。长城在半长圆域中只在双方范围交集查询正式河槽和湖泊，不把岸带、预览未命中或其他存档的结果当河道。
2. **顺序与隔离**：长城和道路在对应世界的启动状态已明确后再继续。世界卸载时原有的河流会话（`WorldBoundRiverSession`）不能再拿到有效范围；未安装或禁用时不要求加载河流引擎。
3. **验证与负控**：`RiverPlanApiTest`、`WorldBoundRiverSessionTest`、`RiverStartupReadinessTest` 的 17 项隔离 JUnit 全过；移除世界卸载检查后对应测试失败。消费端另有岸带误判、湖泊缺失、错会话放行负控，均已触发失败。
4. **部署记录（2026-11-28 统一交付）**：完整回归 107 项（失败和跳过均为 0）；`2.12.8-fix18` 正式 JAR 已安装至本地整合包实例并备份旧包，部署后 SHA-256 与构建件一致：`216661ade11590629184e6cb095a554f134abaf50925e0a9655d1cb84bdf5be7`。尚未启动客户端或复测原失败种子。
5. **未验证项**：未跑完整整合包、未测密集河网查询耗时、缓存淘汰后的耗时及该种子实机分布。

### 2026-11-27 · 远景河槽专用查询

1. **改动**：为河流远景增加河槽专用查询。沿用原候选和距离优先级，干列无需生成河岸或最近河段的样本对象。
2. **验证**：涵盖 2880 次与冻结实现对拍的湿列和干列查询。107 项 JUnit 全过，零失败和跳过，正式包和契约包构建通过（日志 `build/channel-preview-final.log`）。
3. **负控**：将所有河槽查询置空，湿列对拍期望 `RiverSample` 却收到 `null`，守卫实测失败。恢复源码后全量通过（日志 `build/channel-preview-mutation.log`）。
4. **未验证项**：尚无整包帧率、分配率和密集河网尾延迟测量，需跟进同种子新档真实密集河网查询耗时。
5. **基线**：开工基线 `23fbf71`，行为等价，可单独回退。

### 2026-11-26 · `2.12.8-fix17` · 外河查询流式去重

1. **改动**：`nearestCoveringForeign` 跨桶同一河段只投影一次；先排除原河链，单桶不启用代次位集，查询范围只扫描有效桶。保持完整 `RiverSample`、原桶序及等距最小编号。`inAnyChannel` 两种优化原型经基准否决，生产方法原样保留，不为密集收益牺牲早停路径。
2. **验证**：完整 107 项 JUnit，skipped/failures/errors 均 0；`test` / `remapJar` / `planContractJar` 成功。新测试覆盖跨索引连续调用、代次回卷、编号 4095、等距与整链排除及原布尔首命中；冻结实现 2880 混合查询逐字段对拍（日志 `build/streaming-final.log`）。
3. **负控**：丢弃所有跨桶外河候选、代次不推进、等距错误取大编号，三组分别触发 `RiverStreamingQueryTest` 断言失败（非编译失败）；逐个恢复（记录于 `build/streaming-mutations.json`）。
4. **合成基准（非实机加速比）**：交替 21 批 × 4096 查询的合成外河 P50：长段 miss 2004→623 ns、密集 15225→4441 ns、整链排除 199→151 ns、界外 26→10 ns；单桶 43→52 ns（布尔原型单桶 76→511 ns 已撤回）。完整结果在 `build/streaming-query-benchmark-4.log`，禁止直接换算为游戏加速倍率。
5. **部署与未验证项**：已安装至本地整合包实例并备份旧包，构件 SHA-256 为 `55d74cdec8a32ee6849c11176ef2cfb460bb0ba80b645abb5609fbfbf382409a`。未修改玩家存档，完整整合包画面与帧率待重启验收。开工基线 `810d15f`。

### 2026-11-25 · 后续查询优化只读复核

1. **复核结论**：未改生产代码（仍为 `fix16`）。核对 `NearestRiverIndex` 的 `nearestCoveringForeign` / `inAnyChannel`：同一局部河段编号确实写入多个空间桶，存在重复投影；`inAnyChannel` 已有首命中立即返回，不能为去重先收集全量候选。
2. **建议方案**：在原桶循环边扫边用现有 epoch 位集判首次访问，不存候选数组、不排序，保留桶序、等距取小 ID 和首命中。先用冻结实现对拍完整结果，再分场景微基准，有明显回退不提交。
3. **基线**：`ad943ca`（仅文档交接）。

### 2026-11-25 · `2.12.8-fix16` · 冻结远景匹配真实河道

1. **改动**：远景按 `sampleTiered` 选择实际覆盖列的河道，避免近窄河挡住远宽河。抽取 `RiverWaterGeometry` 复用原施工湖出口上游 6 格水位过渡，冻结湖邻板范围补 6 格，仅只读 `peek`、不建板。未改真实河网算法与缓存格式。
2. **验证与负控**：103 项 JUnit 全过，`remapJar` 与 `planContractJar` 通过；新增同板宽窄河反例和真实 `RiverEngine.plan` 对拍，禁止调用地形 `sampler` 与写存储端口。负控：`sampleTiered` 退回 `sample` → 覆盖宽河测试红；去掉湖出口过渡 → 真实 engine 水 79 而预览 77，对拍红。
3. **交付与未验证项**：代码提交 `d4c51503`（基线 `a4489c1`），正式包 SHA-256 为 `60483e6d58b13bd5a736da1a98e7fbf502c475f98dc76c7e3e4eea25eb098032`，已安装至本地整合包实例并备份旧包。湖床仍为 `GEOMETRY` 近似，完整整合包河床/流体画面与帧率未验收。

### 2026-11-25 · `2.12.8-fix15` · 河网几何远景

1. **改动**：注册 `"rivers"` 远景提供方，从当前世界已就绪邻板河网冻结引用读取河床、水面及清空区间。`peek` 不认领任务、不等待 future、不读盘；任一所需邻板未知则返回 `UNAVAILABLE`。输出 `GEOMETRY`，真实岸材、流体与装饰由实际区块覆盖。
2. **验证与负控**：101 项 JUnit 全过（日志 `build/preview-final.log`），`remapJar`、`planContractJar` 通过。负控：河床从水面减深度改为加深度，`RiverPreviewTest` 红，恢复后通过（`build/preview-mutation-inverted-bed.log`）。
3. **交付与未验证项**：基线 `a30bc1d`，要求世界生成 API `>= 1.2.0`，`906cd5d` 已推送主分支；`fix15` 已安装至本地整合包实例并备份旧包，SHA-256 为 `604b29905898ddfeaaed81d1a036ee0152a92d3d6f884ef6ffe4546872f445de`。未测完整整合包密集河网尾延迟与远景实机画面。

### 2026-11-24 · 密集河网查询对照

1. **改动**：为冻结索引对照增加可选耗时采样（`test --tests '*NearestRiverIndexEquivalenceTest' -PriverQueryBenchmark` 输出 `RIVER_QUERY_BENCH`）；普通回归不跑计时。
2. **验证**：99 项单测零跳过、零失败，`remapJar` 成功。64 段、每批 4096 查询、15 批交替测试校验值一致；重叠长段旧/新 P50 为 `14.64/2.43 μs`，短河段为 `6.32/1.36 μs`（按批平均每查询中位数，不可直接等同游戏内耗时）。基线 `5d98b91`。

### 2026-11-24 · 热路径优化

1. **改动**：低邻河查询复用河段编号工作区，跨桶重复段只投影一次，不能刷新最低高程的候选不再开平方；桶扫描先裁到索引实际范围。
2. **验证**：99 项单测通过；冻结索引对照覆盖 2880 次查询，整板河段和湖掩码签名守卫通过；`remapJar` 与 `planContractJar` 成功。基线 `6fa0af1`，无需迁移缓存或存档。

### 2026-11-23 · 工程文档整理基线

1. **改动**：合并来源、构建与交接，单独整理版本历史（清理前记录见 `git show 9b1bdd7:HANDOFF.md` 与 `git show 9b1bdd7:RECOVERY.md`）。
2. **验证**：99 项单测零跳过和失败，`remapJar` 与 `planContractJar` 验证成功。
