# RiverPlanApi 集成与调用示例

[返回 API 概览](README.md) · [完整 API 参考](reference.md) · [构建与测试](../development/building.md)

---

## 一、在消费方项目中引入契约 JAR

### 1. 生成契约包
在 `streams-reflowing-src` 仓库中执行：

```powershell
./gradlew planContractJar --console=plain
```

生成的零依赖契约包位于：
`build/contract/streams-plan-api.jar`（仅包含 `dev/streamsreflowing/api/RiverPlanApi*.class`）。

### 2. Gradle 配置示例（参考长城与道路工程）
在消费方模组的 `build.gradle` 中按 `compileOnly` 引入（运行时由玩家安装的 Streams Reflowing 模组包提供实体类）：

```groovy
dependencies {
    def streamsPlanApi = rootProject.file(
        providers.gradleProperty('streamsPlanApiJar')
            .orElse('../streams-reflowing-src/build/contract/streams-plan-api.jar')
            .get()
    )
    if (streamsPlanApi.isFile()) {
        compileOnly files(streamsPlanApi)
        testImplementation files(streamsPlanApi)
    }
}
```

> [!TIP]
> 若消费方模组允许玩家在**未安装河流**时独立运行，调用 `RiverPlanApi` 的桥接类应当做延迟加载（例如先检查 `FabricLoader.getInstance().isModLoaded("streamsreflowing")` 或 `Class.forName("dev.streamsreflowing.api.RiverPlanApi")`），防止在无河流环境中触发类加载。

---

## 二、下游真实调用模式

### 示例 1：长城宏观选线冻结水文范围（参考 `MacroRiverWater`）
长城在构建宏观轴线前，先检查河流启动状态是否已到达 `COMPLETE`，再读取 `macroWaterScope()` 并在有效半径交集内查询 `column` 与 `lake`：

```java
import dev.streamsreflowing.api.RiverPlanApi;

public final class MacroWaterExample {
    public static RiverPlanApi.MacroWaterScope inspectScope(Object world) {
        if (!RiverPlanApi.isInstalled()) {
            return RiverPlanApi.MacroWaterScope.NONE;
        }
        RiverPlanApi.Startup status = RiverPlanApi.startup(world);
        if (status.phase() == RiverPlanApi.Phase.DISABLED) {
            return RiverPlanApi.MacroWaterScope.NONE;
        }
        if (status.phase() != RiverPlanApi.Phase.COMPLETE) {
            throw new IllegalStateException("河流预热尚未完成，禁止冻结宏观水网: " + status);
        }
        RiverPlanApi.Open opened = RiverPlanApi.open(world);
        if (opened.availability() != RiverPlanApi.Availability.AVAILABLE) {
            throw new IllegalStateException("无法打开河流计划会话: " + opened.reason());
        }
        return opened.session().macroWaterScope();
    }

    public static boolean isMacroWetColumn(RiverPlanApi.Session session, int x, int z) throws Exception {
        // 只查询正式河槽与湖泊；不把岸带 (inCorridor && !inChannel) 视作障碍水域
        return session.column(x, z).inChannel() || session.lake(x, z).present();
    }
}
```

> [!IMPORTANT]
> 请注意区分 `Column.inChannel()` 与 `Column.inCorridor()`：
> - `inChannel()` 表示实际河槽水面覆盖列；
> - `inCorridor()` 包含水面外侧的河岸斜坡带。选线与建桥判断水体障碍时应以 `inChannel()` 为准，或结合 `distance()` / `width()` 与 `lake(x, z).present()` 综合判定。

---

### 示例 2：道路规划器预热板块与柱列查询（参考 `StreamsPlanContractAccess`）
道路在区域规划阶段需要先枚举路径包围盒附近的流域板块并触发按需预热，随后逐列查询水深与河宽以决定是否架桥或绕行：

```java
import dev.streamsreflowing.api.RiverPlanApi;
import java.util.List;

public final class RoadHydrologyExample {
    public static RiverPlanApi.Session openOrThrow(Object serverLevel) {
        RiverPlanApi.Open opened = RiverPlanApi.open(serverLevel);
        if (opened.availability() != RiverPlanApi.Availability.AVAILABLE) {
            throw new IllegalStateException(
                "河流计划接口不可用 (" + opened.availability() + "): " + opened.reason());
        }
        return opened.session();
    }

    public static void prepareAreaAndQuery(RiverPlanApi.Session session, double centerX, double centerZ, double radius)
            throws Exception {
        List<RiverPlanApi.Plate> plates = session.platesNear(centerX, centerZ, radius);
        for (RiverPlanApi.Plate plate : plates) {
            session.prewarm(plate);
        }

        int sampleX = (int) Math.floor(centerX);
        int sampleZ = (int) Math.floor(centerZ);
        RiverPlanApi.Column col = session.column(sampleX, sampleZ);
        if (col.inChannel()) {
            int depth = col.waterSurfaceY() - col.bedY();
            // 根据水面高程、河宽与水深规划桥梁净空与桥墩
        }
    }
}
```

---

## 三、开发期注意事项

1. **禁止缓存跨世界的 `Session`**：不要把 `Session` 或 `identity()` 存入跨存档静态字段。`WorldBoundRiverSession` 会在世界卸载后使旧会话的所有查询抛出 `IllegalStateException`。
2. **注意异常传播语义**：当 `session.column(...)` 或 `session.lake(...)` 抛出异常时（如世界已停机），**绝不要把异常吞掉并当成「此处是旱地」**，应当中断当前规划批次或向上传递失败，以免生成错误穿水结构。
3. **非阻塞查询状态**：需要轮询或诊断预热进展时，调用 `RiverPlanApi.startup(world)`，它保证永不阻塞且永不隐式触发建板。
