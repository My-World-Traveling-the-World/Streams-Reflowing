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

`FileNetworkStore` 的缓存文件头指纹不仅包含世界种子、地形与河网配置，还包含 `ModSetFingerprint`（已加载模组列表与版本盐值）、`HYDROLOGY_REVISION`（水文规则版号）以及自 `2.12.8-fix19` 起纳入的 `wetnessDryFloor`。任一要素变化都会使旧 `.srn` 缓存失效并安全重算（但不会破坏已生成的地形方块）。

---

### 3. 为什么模组默认关闭 `gpuTerrainSampling`（OpenCL GPU 采样）？我可以手动开启吗？

- PlainCraft 整合包策略在 `StreamsPrewarmConfig` 中将 `gpuTerrainSampling` 默认设为 `false`，将 OpenCL 硬件资源优先保留给 **C2ME** 与 **RoadWeaver**，同时规避部分显卡驱动（如特定 AMD 驱动下并发 OpenCL 引发的驱动挂起 / `0xC0000005` 异常）风险。
- 如确需测试，可在 `config/plaincraft-streams-prewarm.properties` 中设置 `gpuTerrainSampling=true`。注意在包含 `plaincraft-autotune` 的整合包中，预启动阶段可能会依据整包策略重置该值。

---

### 4. 为什么高山山顶或高空地形没有生成河流（而远景预览或水文理论上可能存在）？

1. **高度门控（`maxRiverPlanY`）**：`StreamsRiverHeightGateMixin` 会拦截水面或河床高于 `maxRiverPlanY`（默认 `140`）的查询，使地形生成与长城/道路将高海拔区视为普通陆地，防止出现悬空瀑布或奇异穿山河槽。可在 `config/plaincraft-streams-prewarm.properties` 中调高 `maxRiverPlanY`（上限 `3200`）。
2. **已知限制**：`RiverPreview` 目前未同步应用 `maxRiverPlanY`，因此在极高山区可能出现远景几何预览有河但实际走近无河的现象（见 [已知问题](../maintenance/known-issues.md#3-远景预览未应用-maxriverplany-高度门控)）。

---

### 5. 配置界面里无法在「重扫间隔」或「河流高度上限」输入超过 1 位的数字怎么办？

这是当前版本 `StreamsUnifiedConfigScreen` 的已知输入长度限制缺陷（详见 [已知问题](../maintenance/known-issues.md#1-配置界面多位数输入框被截断为-1-字符)）。请直接关闭游戏或回到标题页，用文本编辑器打开 `config/plaincraft-streams-prewarm.properties` 修改 `runtimeScanIntervalTicks`（默认 `1200`）与 `maxRiverPlanY`（默认 `140`），保存后重启生效。

---

### 6. 下界和末地为什么完全没有河流，`/streams` 指令也报错？

本模组仅支持主世界（`minecraft:overworld`）。自 `2.12.8-fix19` 起，洞穴与结构回调通过 `GenerationRiverRouting` 严格按主世界 `RandomState` 路由，非主世界调用 `RiverPlanApi.startup(world)` 会明确返回 `Phase.DISABLED`（`"河流只支持主世界"`），确保不同维度间以及同种子多存档间零串扰。

---

### 7. 没有安装本模组的原版客户端能否加入安装了本模组的服务端？

取决于流体模式：
- **默认模式（`forceBakedFluid=false`、`legacyStreamFluid=false` 且服务端未装 Flowing Fluids）**：河流使用原版 `minecraft:water` 方块并由客户端流场增强；未装模组的玩家**可以加入**，但不会看到客户端自定义流水粒子与顺流加速动画。
- **专用流体模式（`forceBakedFluid=true` 或安装 Flowing Fluids 且 `bakedFluidWhenFlowingFluids=true`）**：通道内放置 `streamsreflowing:stream` 注册方块，此时所有客户端**必须**安装相同版本的 Streams Reflowing。
