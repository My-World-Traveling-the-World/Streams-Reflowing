# RiverPlanApi 完整 API 参考

[返回 API 概览](README.md) · [集成示例](examples.md)

**包名**：`dev.streamsreflowing.api`  
**主类**：`public final class RiverPlanApi`  
**契约版本号**：`public static final int VERSION = 1;`

> [!NOTE]
> 本文档中的全部类型、字段与方法签名均严格对应 `src/main/java/dev/streamsreflowing/api/RiverPlanApi.java` 与实现类 `dev.streamsreflowing.compat.StreamsPlanProvider`、`WorldBoundRiverSession`。

---

## 一、嵌套枚举（Enums）

### `RiverPlanApi.Availability`
表示调用 `RiverPlanApi.open(world)` 后的会话可用性：

| 枚举常量 | 含义 | `Open.session()` 状态 |
| --- | --- | --- |
| `AVAILABLE` | 提供方已安装且成功打开当前世界会话 | 必为非 `null` |
| `ABSENT` | 未安装河流提供方（`provider == null`） | 必为 `null` |
| `FAILED` | 打开失败（如非 `WorldGenLevel`、非主世界或抛出 `RuntimeException` / `LinkageError`） | 必为 `null` |

### `RiverPlanApi.Phase`
表示指定世界的开局预热阶段：

| 枚举常量 | 含义 |
| --- | --- |
| `NOT_STARTED` | 尚未安装提供方，或该世界尚未创建启动预热会话 |
| `BUILDING` | 正在磁盘探测缓存或并发构建出生点周围板块 |
| `COMPLETE` | 开局预热已全部成功完成 |
| `DISABLED` | 开局预热被配置禁用（`enabled=false` 或 `startupRadiusChunks <= 0`），或非主世界（`"河流只支持主世界"`） |
| `FAILED` | 预热初始化或建板出现异常（`Startup.reason()` 携带详情） |
| `STOPPED` | 所属世界已卸载、服务端已停止或引擎已被替换 |

---

## 二、嵌套记录（Records）

### `RiverPlanApi.Column`
```java
public record Column(
    boolean inChannel,
    boolean inCorridor,
    int waterSurfaceY,
    int bedY,
    double distance,
    double width
) {}
```
单个 `(x, z)` 方块列的水道规划信息（受 `maxRiverPlanY` 高度门控约束；超限或无河道时返回 `inChannel = false, inCorridor = false`）：
- `inChannel`：该列是否位于实际水道（河槽水面覆盖范围）内。
- `inCorridor`：该列是否位于河道走廊（含河岸带）内。
- `waterSurfaceY`：水面 Y 坐标（无河道时为 `Integer.MIN_VALUE`）。
- `bedY`：河床 Y 坐标（无河道时为 `Integer.MIN_VALUE`）。
- `distance`：到最近覆盖河段中心线的距离。
- `width`：对应河段的半宽基准值。

### `RiverPlanApi.Lake`
```java
public record Lake(boolean present, int surfaceY, int bedY) {}
```
单个 `(x, z)` 方块列的湖泊查询结果，受当前 `maxRiverPlanY` 上限约束。超过上限的湖泊返回 `present = false`，恰好等于上限时保留。
- `present`：该列是否位于河流引擎生成的湖泊内。
- `surfaceY` / `bedY`：湖泊水面与湖底 Y 坐标；`present == false` 时两者均为 `Integer.MIN_VALUE`。

### `RiverPlanApi.Plate`
```java
public record Plate(int x, int z) {}
```
流域板块逻辑坐标（对应内部 `PlateKey(cx, cz)`）。

### `RiverPlanApi.Startup`
```java
public record Startup(long session, Phase phase, String reason) {
    public Startup { Objects.requireNonNull(phase); Objects.requireNonNull(reason); }
}
```
- `session`：当前世界预热会话单调递增编号（未启动或失败回落时为 `0`）。
- `phase`：当前 `Phase` 状态。
- `reason`：当 `phase == FAILED`、禁用或未安装时的人类可读原因描述（非 `null`）。

### `RiverPlanApi.MacroWaterScope`
```java
public record MacroWaterScope(int radiusBlocks, String waterRules) {
    public static final MacroWaterScope NONE = new MacroWaterScope(0, "");
    public MacroWaterScope {
        if (radiusBlocks < 0) throw new IllegalArgumentException("河网粗查半径不能为负");
        Objects.requireNonNull(waterRules);
    }
}
```
描述当前存档在开局阶段已真实完成预热且可信的宏观水文查询范围：
- `radiusBlocks`：已完成预热的半径（方块，等于 `startupRadiusChunks * 16`；未完成或关闭时为 `0`）。
- `waterRules`：包含所有影响湿列结果的规则指纹字符串（`engine.config() + ":hydrologyRev=" + FileNetworkStore.HYDROLOGY_REVISION + ":streams=" + generateStreams + ":maxY=" + maxRiverPlanY`），**不含**线程数、缓存冷热或会话 ID；供下游（如长城）校验宏观选线缓存是否需要失效。

### `RiverPlanApi.Open`
```java
public record Open(Availability availability, Session session, String reason) {
    public Open {
        Objects.requireNonNull(availability);
        Objects.requireNonNull(reason);
        if ((availability == Availability.AVAILABLE) != (session != null))
            throw new IllegalArgumentException("可用状态必须且只能携带会话");
    }
}
```

---

## 三、嵌套接口（Interfaces）

### `RiverPlanApi.Session`
世界绑定的只读水文查询会话（由 `WorldBoundRiverSession` 代理保护）：

```java
public interface Session {
    /** 供消费者去重；身份只在当前世界有效，不能序列化或跨世界复用。 */
    Object identity();

    Column column(int x, int z) throws Exception;

    Lake lake(int x, int z) throws Exception;

    List<Plate> platesNear(double x, double z, double radius) throws Exception;

    void prewarm(Plate plate) throws Exception;

    Startup startup();

    /** 老提供方未声明可信采样范围，消费者不能替它假定全域河网已经准备好。 */
    default MacroWaterScope macroWaterScope() { return MacroWaterScope.NONE; }
}
```

**方法行为说明**：
- `identity()`：返回底层 `RiverEngine` 实例引用，可用于在同一运行时周期内识别会话身份变化，禁止跨世界持久化。
- `column(x, z)`：查询柱列河道方案（内部调用 `RiverEngine.plan(x, z)`，自动受 `StreamsRiverHeightGateMixin` 高度门控约束）。
- `lake(x, z)`：查询柱列湖泊方案（内部调用 `RiverEngine.lakeAt(x, z)`）。
- `platesNear(x, z, radius)`：枚举坐标 `(x, z)` 周围半径 `radius` 内的全部流域板块列表（返回不可变快照 `List.copyOf(...)`）。
- `prewarm(plate)`：同步确保指定板块完成构建（内部调用 `engine.networkFor(...)`）。
- `startup()`：查询该会话关联世界的最新启动状态；若世界已卸载则直接返回 `Phase.STOPPED`。
- `macroWaterScope()`：返回本世界开局预热可信半径与水文规则指纹；仅当 `Startup.phase() == COMPLETE` 时非 `NONE`。

### `RiverPlanApi.Provider`
由提供方（`StreamsPlanProvider`）实现并注册到 `RiverPlanApi`：

```java
public interface Provider {
    Session open(Object world);
    Startup startup(Object world);
}
```

---

## 四、静态入口方法

| 方法签名 | 说明 |
| --- | --- |
| `public static boolean isInstalled()` | 检查是否已注册河流提供方（`provider != null`） |
| `public static synchronized void register(Provider implementation)` | 注册提供方实例；仅河流入口 `StreamsReflowingFabric.onInitialize()` 调用。重复注册同一实例幂等，注册不同实例抛 `IllegalStateException` |
| `public static Open open(Object world)` | 安全打开世界会话；未安装返回 `ABSENT`，异常/校验失败捕获 `RuntimeException \| LinkageError` 并返回 `FAILED` |
| `public static Startup startup(Object world)` | 非阻塞查询启动状态；未安装返回 `Startup(0, NOT_STARTED, ...)`，异常捕获并返回 `Phase.FAILED` |
| `public static String describe(Throwable failure)` | 将异常格式化为 `"<SimpleName>: <message>"` 并截断至最多 512 字符 |
