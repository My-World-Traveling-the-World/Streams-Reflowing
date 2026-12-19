# 配置说明

[返回文档中心](../README.md) · [安装指南](installation.md) · [已知问题](../maintenance/known-issues.md)

Streams Reflowing 在 Fabric 端使用三份 `.properties` 配置文件与两套自定义河岸 JSON 目录，全部位于游戏/服务端实例的 `config/` 目录下：

| 文件 / 目录 | 作用范围 | 热重载支持 |
| --- | --- | --- |
| `config/streamsreflowing.properties` | 河网地形、水体物理、群系与兼容总控 | 仅运行期字段由 WatchService 监听重载；改变河网布局的字段需重载世界并在新区块生效 |
| `config/streamsreflowing-client.properties` | 客户端粒子、水声音效与加载提示 | 保存后自动热重载（纯客户端） |
| `config/plaincraft-streams-prewarm.properties` | 开局/游玩预热、并发线程、OpenCL 与 `maxRiverPlanY` | 建议重启游戏或服务端生效；`maxRiverPlanY` 由运行时每次查询读取 |
| `config/streamsreflowing/bank_styles/` | 自定义河岸方块样式（JSON） | 需重启游戏或执行数据包 `/reload` |
| `config/streamsreflowing/bank_features/` | 自定义岸边植物/地物（JSON） | 需重启游戏或执行数据包 `/reload` |

> [!NOTE]
> `StreamsConfigFabric.startWatching()` 会在启动后以 300 ms 防抖监听 `streamsreflowing.properties` 与 `streamsreflowing-client.properties` 的磁盘改动并重载（仅运行期物理/粒子选项可立即生效）。此外，`StreamsServerLifecycleMixin` 也会在 `SERVER_STARTING` 时重新加载一次配置。

---

## 一、主配置：`config/streamsreflowing.properties`

### 1.1 总开关与群系控制

| 配置键 | 默认值 | 可选值 / 范围 | 说明 |
| --- | --- | --- | --- |
| `generateStreams` | `true` | `true` / `false` | 是否生成溪流与河流。与 `generateLakes` 同时为 `false` 时完全跳过水文采样与建板 |
| `generateLakes` | `true` | `true` / `false` | 是否在地形盆地中生成蓄水湖泊 |
| `rebiomeStreams` | `1` | `0` / `1` / `2` | `0` 保留原群系；`1` 设为匹配的原版/模组河岸群系；`2` 设为随周边土地染色的 `streamsreflowing:stream` 变色龙河流 |
| `rebiomeLakes` | `1` | `0` / `1` / `2` | 湖泊群系重映射模式，含义同 `rebiomeStreams` |
| `welcomeMessage` | `true` | `true` / `false` | 玩家首次进入世界时是否在聊天栏提示欢迎与配置说明 |

### 1.2 质量预设与流域尺度（`QualityPreset`）

`terrainAccuracyLevel`（旧键名 `qualityPreset` 会自动迁移为本键）统一决定网格采样精度、流域板块尺寸、雪层清理及自动植被级别：

| 预设档位 | `gridSpacing` | `plateScale` | `terrainSampleSpacing` | `valleySnapRadius` | `prefetchRadius` | `clearFloatingSnow` | `terrainSamplingMode` | 参考单板耗时（Tectonic） |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `POTATO` | `24` | `512` | `48` | `0` | `1` | `false` | `0` | ~3s |
| `LOW` | `20` | `768` | `40` | `8` | `1` | `false` | `1` | ~8s |
| **`MEDIUM`**（默认） | `16` | `768` | `32` | `8` | `1` | `true` | `1` | ~15s |
| `HIGH` | `12` | `1024` | `24` | `8` | `1` | `true` | `1` | ~45s |
| `EXTREME` | `8` | `1536` | `16` | `4` | `1` | `true` | `1` | ~4min |
| `MAX` | `6` | `2048` | `0` | `2` | `1` | `true` | `2` | ~45min |

| 配置键 | 默认值 | 范围 | 说明 |
| --- | --- | --- | --- |
| `terrainAccuracyLevel` | `MEDIUM` | `POTATO`..`MAX` | 核心质量与性能旋钮；更改后会影响河网布局与缓存指纹 |
| `plateSize` | `-1`（`auto`） | `-1` 或 `256..8192` | 手动覆盖流域板块边长（方块）。`-1` 跟随预设；增大可延伸内陆河长但会拉长跨界单次建板耗时 |

### 1.3 水文形态与河网生成（影响水文缓存指纹）

| 配置键 | 默认值 | 范围 / 格式 | 说明 |
| --- | --- | --- | --- |
| `wetnessMultiplier` | `1.0` | 浮点数 | 全局汇水湿润倍率，同时放大河网密度与河道宽度/深度 |
| `wetnessDryFloor` | `0.02` | 浮点数 | 极干旱群系（沙漠/恶地）保底保留的水量比例，`0.0` 为完全无水 |
| `growDensity` | `0.75` | `0.1..2.0` | 支流分形细密度；越小支流越多越密，越大越稀疏 |
| `minStreamLength` | `50` | `0..2000` | 直入海洋的最短溪流长度（方块），`0` 为不过滤海岸短溪（干旱群系豁免） |
| `riverDrainageSize` | `1` | `1..3` | 原版河流流向计算范围倍率（相对板块面积，`1`/`2`/`3` 对应 1x/2x/4x 边长覆盖） |
| `lakeMinArea` | `1024.0` | 浮点数 | 形成湖泊的最小水域面积（方块） |
| `lakeMaxArea` | `0.0` | 浮点数 | 最大湖泊面积限制；`0.0` 表示自动无上限 |
| `widthScale` | `1.0` | 浮点数 | 河宽缩放系数 |
| `baseWidth` | `0.4` | 浮点数 | 源头最小半宽（方块） |
| `maxWidth` | `16.0` | 浮点数 | 入海干流最大半宽上限（方块） |
| `meanderStrength` | `1.2` | 浮点数 | 曲流蜿蜒程度（陡坡段仍会自动取直） |
| `streamDepth` | `0.34` | 浮点数 | 河床下切深度与河宽的比例 |
| `containmentBerm` | `true` | `true` / `false` | 当溪流横切斜坡时，自动修筑贴合地形的护堤防止水体侧漏 |
| `outletBiomes` | `#minecraft:is_river,#minecraft:is_ocean,#c:is_swamp,#c:is_wet` | 逗号分隔 ID / `#Tag` | 允许溪流注入的终点水体群系；留空则接受任意水体 |

### 1.4 河岸装饰、植被与群系黑名单

| 配置键 | 默认值 | 可选值 | 说明 |
| --- | --- | --- | --- |
| `customBanks` | `true` | `true` / `false` | 是否启用河床/水位线/坡岸方块换皮（来自 `bank_styles`） |
| `allWaterBanks` | `-1` | `-1` / `0` / `1` / `2` | 河岸样式与自定义岸边地物的作用范围：`-1` 跟随预设（全预设为 `1`）；`0` 仅本模组；`1` 含原版河流湖泊；`2` 再含海洋浅滩 |
| `vegetation` | `-1` | `-1` / `0` / `1` / `2` | 岸边植被：`-1` 自动（`POTATO` 为 `0`，其余 `1`）；`1` 简单草花蕨类；`2` 额外重放原群系植物与巨石 |
| `allWaterFlora` | `-1` | `-1` / `0` / `1` / `2` | 将岸边植被扩展至所有水体；`-1` 自动（`POTATO` 为 `0`，其余 `1`） |
| `floraRadius` | `5` | `>= 1` | 岸边植被向外扩散半径（方块） |
| `bankGrassPercent` | `20` | `0..100` | 水边生成简单草/花的基础概率（%） |
| `biomeBoostPercent` | `4` | `0..100` | 当 `vegetation=2` 或 `allWaterFlora=2` 时重放群系自带植物/岩石的概率（%） |
| `biomeBoostBlacklist` | `""` | 逗号分隔 PlacedFeature ID | 禁止在 `biome-boost` 中重放的地物（同时读取 `#streamsreflowing:biome_boost_excluded` 标签） |
| `streamBiomeBlacklist` | `terralith:yellowstone,terrestria:caldera` | ID / `#Tag` / `modid:*` / `modid` | 完全禁止生成溪流与湖泊的群系（同时读取 `#streamsreflowing:no_streams`） |
| `underwaterFlora` | `-1` | `-1` / `0` / `1` / `2` / `3` | 水下植物（海草等）：`-1` 自动（`POTATO`/`LOW` 为 `2`，`MEDIUM+` 为 `3`）；`0` 关；`1` 仅湖；`2` 湖+溪流；`3` 全水体 |
| `underwaterFloraPercent` | `15` | `0..100` | 水下植物生成概率（%） |
| `underwaterFloraBiomeBlacklist` | `""` | ID / `#Tag` / 通配符 | 禁用海草等水下植物的群系（与 `#streamsreflowing:no_underwater_flora` 合并） |
| `fastChunkLoading` | `true` | `true` / `false` | 配合 C2ME 等并行世界生成模组启用非阻塞区块让路（`ChunkStepDefer`） |

### 1.5 水体物理、实体与模组兼容

| 配置键 | 默认值 | 说明 |
| --- | --- | --- |
| `spillOverWater` | `true` | 允许水流漫过静态水源表面以维持平滑下泄 |
| `spillOnStreamsOnly` | `true` | 将 `spillOverWater` 限制为仅作用于有流向网格的水体，避免改变全局原版水力学 |
| `boatsFloatOnFlowingWater` | `true` | 船只在流动溪水中保持浮起并顺流漂行，不被漫水压沉 |
| `waterMobsIgnoreFlow` | `true` | 水生生物（鱼、鱿鱼、美西螈、海豚、溺尸、守卫者及 `#streamsreflowing:ignores_current`）不受水流冲走 |
| `mobsHoldInCurrent` | `""` | 逗号分隔实体 ID，强制其在水流中保持位置（如 `minecraft:cow`） |
| `mobsDriftInCurrent` | `""` | 逗号分隔实体 ID，强制其随水流漂流（同时在两表出现时以漂流为准） |
| `itemDriftSpeed` | `3.0` | 掉落物在溪流中的最大漂流速度（格/秒） |
| `vesselDriftSpeed` | `30.0` | Sable 物理船只最大漂流速度（格/秒）；`0` 为禁用 |
| `vanillaWaterFlow` | `true` | 使用原版 `minecraft:water` 并通过区块流场网在客户端施加流动效果 |
| `flowVanillaRivers` | `true` | 为原版与地形模组的平直河流计算通向海洋的统一流向 |
| `reterraforgedCompat` | `true` | 启用 ReTerraForged 深度地形/河流桥接 |
| `physicsModWater` | `1` | `1` 自动关闭 Physics Mod 的 `liquidPhysics` 以免双重水面动画冲突；`0` 保留 |
| `bakedFluidWhenFlowingFluids` | `true` | 检测到 `flowing_fluids` 模组时自动改用专用流态水方块以防溪流被抽干 |
| `forceBakedFluid` | `false` | 强制始终使用专用 `streamsreflowing:stream` 水方块（开启后加入服务端需同步装 mod） |
| `legacyStreamFluid` | `false` | 仅独立服务端生效：注册 2.3–2.4 旧时代专用水方块以兼容老存档 |

### 1.6 实验性选项

| 配置键 | 默认值 | 说明 |
| --- | --- | --- |
| `connectNearbyWater` | `false` | 实验性：尝试把断头溪流向 `connectRadius` 内的另一条溪流（含邻板）下游桥接，会增加邻板建板开销 |
| `connectRadius` | `-1` | 断头溪流搜索连接半径（方块）；`< 8` 时自动采用 `24` |

---

## 二、客户端配置：`config/streamsreflowing-client.properties`

| 配置键 | 默认值 | 范围 | 说明 |
| --- | --- | --- | --- |
| `streamBubbles` | `2` | `0` / `1` / `2` | `0` 关闭；`1` 静态气泡；`2` 顺流漂动与瀑布飞沫路径气泡（开销最高） |
| `waterAmbience` | `1.0` | `0.0..2.0` | 溪流与远距离瀑布环境音效音量倍率 |
| `maxStreamParticles` | `3000` | `>= 0` | 每 Tick 最大流场粒子生成数量硬上限 |
| `streamParticleScanRadius` | `256` | `0..512` | 远距离瀑布白浪扫描半径（方块），内置距离 LOD；`0` 关闭 |
| `particlesOnVanillaWater` | `true` | `true` / `false` | 是否为原版河流、湖泊与瀑布生成白浪粒子 |
| `streamDebris` | `true` | `true` / `false` | 是否在水面生成随波漂流的树枝与落叶粒子 |
| `particleSize` | `1.0` | `0.05..8.0` | 瀑布飞沫粒子大小倍率（按面积反比自动调整数量以保持总雾量一致） |
| `particleDensity` | `1.0` | `0.0..8.0` | 瀑布飞沫粒子密度倍率（影响帧率最直接的开关） |
| `loadingNotice` | `true` | `true` / `false` | 创建世界加载界面的河流预热进度提示开关 |

---

## 三、预热、并发与高度门配置：`config/plaincraft-streams-prewarm.properties`

| 配置键 | 默认值 | 范围 | 说明 |
| --- | --- | --- | --- |
| `enabled` | `true` | `true` / `false` | 开局预热总开关；设为 `false` 时跳过出生点预热（向长城/道路报告 `DISABLED`） |
| `runtimeEnabled` | `true` | `true` / `false` | 游玩期间后台河网规划总开关（不影响开局预热） |
| `gpuTerrainSampling` | `false` | `true` / `false` | **PlainCraft 策略默认关闭**：将 OpenCL 保留给 C2ME 与 RoadWeaver |
| `startupRadiusChunks` | `128` | `0..8192` | 开局在出生点周围预热的精确河网半径（区块，仅建水文板块，不生成 MC 区块）；`0` 关闭，受 `MAX_PREWARM_PLATES = 300_000` 保护 |
| `runtimeRadiusChunks` | `128` | `0..8192` | 游玩期间围绕在线玩家维持的低优先级预热半径（区块） |
| `runtimeStrideChunks` | `128` | `1..8192` | 玩家移动超过该区块距离后触发新一轮扫描（自动钳位至 `<= runtimeRadiusChunks`） |
| `runtimeScanIntervalTicks` | `1200` | `20..1200` | 游玩期定时扫描间隔（Tick，默认 1200 ticks = 60 秒，带 600 tick 相位偏移与 RoadWeaver 错峰） |
| `startupSamplerThreads` | `0` | `0..CPU核心数` | 开局地形采样线程数；`0` 按 CPU 核心与最大堆内存自动决定（推荐保持 `0`） |
| `runtimeSamplerThreads` | `2` | `1..min(8, CPU核心数)` | 游玩期地形采样线程数（还会受负载政策动态限流） |
| `startupPlateWorkers` | `0` | `0..min(12, CPU核心数)` | 开局并发建板拥有者数量；`0` 按采样线程池自动缩放 |
| `maxRiverPlanY` | `140` | `-64..3200` | 河流与湖泊的施工高度上限。水面或河床高于该 Y 时，实际生成、`RiverPlanApi` 与远景预览均返回无水道，恰好等于上限时保留 |

该值是玩家保存的生成规则。设置为 `1` 会限制海平面以上的新河湖施工，配置界面和维护脚本均应保留这个选择。热改后只影响后续查询与新生成区块，已生成地形保留原有状态。

---

## 四、自定义河岸样式与地物（JSON / 数据包）

模组启动时会在 `config/streamsreflowing/` 自动释放内置文档（`README.md` / `GUIDE.md`）与示例：

1. **河岸样式（`bank_styles`）**
   - 配置覆盖目录：`config/streamsreflowing/bank_styles/*.json`（示例参考在 `examples/` 下，含全部基础参考样式；模组内置共 **45 套** `bank_style` JSON）。
   - 数据包路径：`data/<namespace>/streamsreflowing/bank_style/<name>.json`。
   - 主要字段：`biomes`、`tags`、`exclude_biomes`、`exclude_tags`、`enabled`、`bed`、`waterline`、`bank`（支持单方块 ID、`streamsreflowing:chameleon` 或等权列表）、`bed_enabled` / `waterline_enabled` / `bank_enabled`、`waterline_below` / `waterline_above`、`underwater_noise` / `above_water_noise`。
   - 匹配优先级：精确 `biomes` > 标签数最多的 `tags` > 兜底默认样式；同级别下配置目录覆盖数据包。
2. **岸边地物（`bank_features`）**
   - 配置目录：`config/streamsreflowing/bank_features/*.json`（默认留空，示例见 `examples/example.json`）。
   - 数据包路径：`data/<namespace>/streamsreflowing/bank_feature/<name>.json`。
   - 字段：`features`（必需，PlacedFeature ID 列表）、`biomes`、`tags`、`exclude_biomes`、`exclude_tags`、`chance`（`0..100`，默认 `100`）。

---

## 五、游戏内配置界面（`StreamsUnifiedConfigScreen`）

可通过 **Mod Menu → StreamsReflowing** 或 **创建新世界 → 游戏页签 →「河流重流设置」** 打开两页式统一设置界面：

- **第 1 页（游戏与预热范围）**：`generateStreams`、`terrainAccuracyLevel`、`gpuTerrainSampling`、`boatsFloatOnFlowingWater`、`streamBubbles`、`particlesOnVanillaWater`、`streamDebris`、`loadingNotice`、`runtimeEnabled`、`startupRadiusChunks`、`runtimeRadiusChunks`。
- **第 2 页（性能与调度）**：`enabled`、`runtimeStrideChunks`、`runtimeScanIntervalTicks`、`startupSamplerThreads`、`runtimeSamplerThreads`、`startupPlateWorkers`、`maxRiverPlanY`。

> [!TIP]
> 重扫间隔支持 `20..1200` tick，河流高度支持 `-64..3200`。切换页面保留编辑值，点击完成后保存。

## 六、历史配置键核对

当前加载器只读取本页列出的正式键。独立审查列出的 15 个历史键均无读取方，分别是 `watershedSize`、`terrainFit`、`adaptiveGridRead`、`legacyStreamShaping`、`minLengthScope`、`widthFollowsSlope`、`widthFollowsClimate`、`widthVariation`、`depthFollowsTerrain`、`bendAsymmetry`、`channelBars`、`deltaMouths`、`bankFeatures`、`riverSeamAgreement`、`convergeSpills`。保留这些键不会改变当前生成结果。

`generateRivers` 同样不是可保存的配置键。代码中的同名方法返回 `generateStreams || generateLakes`，实际开关应分别修改 `generateStreams` 与 `generateLakes`。板块大小由 `plateSize` 或质量预设决定，历史的 `watershedSize` 不参与计算。本轮只核对读取路径，玩家配置文件由玩家继续维护。
