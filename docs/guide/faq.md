# 常见问题（FAQ）

[返回文档中心](../README.md) · [配置说明](configuration.md) · [已知问题](../maintenance/known-issues.md)

---

### 1. 为什么在已有存档里修改 `terrainAccuracyLevel` 或 `wetnessMultiplier` 后，老区域没变化、新老区块交界处河流断开了？

因为 `terrainAccuracyLevel`、`plateSize`、`wetnessMultiplier`、`wetnessDryFloor`、`growDensity`、`minStreamLength`、`lakeMinArea`、`lakeMaxArea`、`widthScale`、`baseWidth`、`maxWidth`、`meanderStrength`、`outletBiomes` 与 `connectNearbyWater` 属于**改变水系网络拓扑**的参数：
- 本模组将水文计算结果按模组集与配置指纹持久化在 `saves/<存档名>/streamsreflowing/<维度>/r.<cx>.<cz>.srn` 中。
- 指纹一旦变化，未生成的新区块会按新参数重新构建河网，而已经生成落盘的 Minecraft 区块地形不会回溯改造，因此交界处必然错位。
- **建议**：在开新档前确定好上述参数；如仅想调整声音、粒子、水流漂浮速度或 `rebiomeStreams` 染色模式，可随时在现有存档安全调整。

---

### 2. 更新模组列表或调整 `wetnessDryFloor` 后，进入旧存档为什么会重新预热一遍？

从 `2.12.8-fix21` 起，重进存档先按板块读回已有河网。启动范围内全部命中时，日志显示 `reuse=ALL` 和 `built=0`。缓存检查在 750 毫秒内完成时省去进度卡，遇到缺板或错误则立即显示。

`fix22` 识别长城 0.7.158 → 0.7.159、Chunky AutoGen 0.7.52 → 0.7.53 的等价水文输入，兼容这批整合包的巨构圣物和随身听。河网复用完成后仍按顺序启动长城和道路。

世界种子、`wetnessDryFloor` 等河网参数、水文规则版号和可能影响地形的模组版本仍参与校验。纯客户端模组以及 AutoTune、VSS、Voxy、Diorama 和 Living Wind 等已确认与河网无关的组件从新版指纹中排除。未知通用模组按版本校验。旧版 `fix20` 的完整指纹与兼容发布组合一致时，首次读取时自动迁移。校验失败的板块单独重建。

---

### 3. 旧配置中的 `gpuTerrainSampling` 怎么处理？

新版直接使用 CPU 采样池，加载旧文件时跳过此键。可保留原文件，也可移除此行。调整河网并发请使用预热与性能页的采样线程及并行建板数。道路和 C2ME 的 GPU 选项分别在各自的设置中管理。

---

### 4. 为什么高山可能没有河流？

1. 河流与湖泊共用 `maxRiverPlanY` 施工高度上限，默认 `140`。超过上限的水面或河床不会进入实际生成、水文接口或远景预览，恰好等于上限时保留。玩家可在 `config/plaincraft-streams-prewarm.properties` 中设置 `-64..3200` 范围内的高度。
2. 低于海平面的值也会保存并生效。热改只影响后续查询与新生成区块，已生成的河湖保持原状。

---

### 5. 如何修改重扫间隔和河流高度？

进入设置第 2 页，输入重扫间隔（20 至 1200 tick）和高度（-64 至 3200），点击完成保存。旧包遇到输入截断时，可在游戏关闭后编辑 `config/plaincraft-streams-prewarm.properties`。

---

### 6. 下界和末地为什么完全没有河流，`/streams` 指令也报错？

本模组仅支持主世界（`minecraft:overworld`）。自 `2.12.8-fix19` 起，洞穴与结构回调通过 `GenerationRiverRouting` 严格按主世界 `RandomState` 路由，非主世界调用 `RiverPlanApi.startup(world)` 会明确返回 `Phase.DISABLED`（`"河流只支持主世界"`），确保不同维度间以及同种子多存档间零串扰。

---

### 7. 没有安装本模组的原版客户端能否加入安装了本模组的服务端？

取决于流体模式：
- **默认模式（`forceBakedFluid=false`、`legacyStreamFluid=false` 且服务端未装 Flowing Fluids）**：河流使用原版 `minecraft:water` 方块并由客户端流场增强；未装模组的玩家**可以加入**，但不会看到客户端自定义流水粒子与顺流加速动画。
- **专用流体模式（`forceBakedFluid=true` 或安装 Flowing Fluids 且 `bakedFluidWhenFlowingFluids=true`）**：通道内放置 `streamsreflowing:stream` 注册方块，此时所有客户端**必须**安装相同版本的 Streams Reflowing。
