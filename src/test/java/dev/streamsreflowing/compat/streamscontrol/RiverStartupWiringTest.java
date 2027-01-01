package dev.streamsreflowing.compat.streamscontrol;

import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmService.PlateRef;
import dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmService.RuntimeScan;
import dev.streamsreflowing.core.plate.PlateKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 静态接线守卫只保证入口未旁路结果门，不冒充 Minecraft Mixin 运行时验证。 */
class RiverStartupWiringTest {
    private static final Path MAIN = Path.of("src/main/java/dev/streamsreflowing");

    @Test
    void bothLifecycleHooksUsePublisherGate() throws Exception {
        String source = Files.readString(MAIN.resolve("fabric/mixin/StreamsServerLifecycleMixin.java"));
        assertEquals(2, source.split(java.util.regex.Pattern.quote(
                "StreamsPrewarmService.publishStartupReadiness(level);"), -1).length - 1);
        assertFalse(source.contains("RiverReadinessBroadcast.publishReady("));
        assertTrue(source.contains("StreamsPrewarmService.stop((MinecraftServer) (Object) this);"));
        assertTrue(source.contains("RiverReadinessBroadcast.reset();"));
    }

    @Test
    void stoppedWorldKeepsItsTerminalStatusAndCannotReopenAPlanEngine() throws Exception {
        String service = Files.readString(MAIN.resolve("compat/streamscontrol/StreamsPrewarmService.java"));
        assertTrue(service.contains("STATES = new MapMaker().weakKeys().makeMap()"));
        assertFalse(service.contains("STATES.remove(level)"), "旧世界的 STOPPED 不能退回 NOT_STARTED");
        String provider = Files.readString(MAIN.resolve("compat/StreamsPlanProvider.java"));
        assertTrue(provider.contains("StreamsWorldgen.engineForPlan(level, active)"));
        String worldgen = Files.readString(MAIN.resolve("worldgen/StreamsWorldgen.java"));
        assertTrue(worldgen.contains("if (!active.getAsBoolean())"));
    }

    @Test
    void serviceRecordsAllFailurePathsAndStopsWorldGate() throws Exception {
        String source = Files.readString(MAIN.resolve("compat/streamscontrol/StreamsPrewarmService.java"));
        assertTrue(source.contains("if (!state.startup.begin()) return;"));
        assertTrue(source.contains("state.startup.disabled();"));
        assertTrue(source.contains("throw new IllegalStateException(\"Streams startup engine unavailable\");"));
        // 原因须随结果门保存，否则公开失败查询只能给出没有上下文的FAILED。
        assertTrue(source.contains("state.startup.failed(unwrap(failure));"));
        assertTrue(source.contains("state.startup.completeWhen(combined.whenComplete("));
        assertTrue(source.contains("state.startup.publishIfReady(() -> {"));
        assertTrue(source.contains("state.startup.stop();"));
        // 结果门与进度租约是两个契约；只保护ready仍会留下旧任务污染新进度。
        assertTrue(source.contains("state.startupWork.close();"));
        // 校验相邻调用的顺序，Windows 检出使用 CRLF 不该改变结果。
        assertTrue(java.util.regex.Pattern.compile("state\\.startup\\.stop\\(\\);\\s+state\\.startupWork\\.close\\(\\);")
                .matcher(source).find());
        assertTrue(source.contains("state.startupWork.submitPlates(executor, missing.size(), workers,"));
        assertTrue(source.contains("session.submitPlates(executor, plates.size(), workers,"));
        assertFalse(source.contains("StreamsStartupProgress.setCompleted("));
        assertFalse(source.contains("StreamsStartupProgress.finish();"));
        assertFalse(source.contains("startupFuture"));
    }

    @Test void runtimeRetryBypassesUnchangedCenterAndStopsWithWorld() throws Exception {
        String source = Files.readString(MAIN.resolve("compat/streamscontrol/StreamsPrewarmService.java"));
        // 行为测试走生产队列；另守正式扫描没有绕开重试与停止端口。
        assertTrue(source.contains("if (!unfinished && state.runtimeWork.retryCount() == 0) return;"));
        assertTrue(source.contains("scheduled += scan.schedule(plates, state.runtimeWork,"));
        assertTrue(source.contains("state.playerCenters.keySet().removeIf(uuid -> !isOnline(level, uuid));"));
        assertTrue(source.contains("state.runtimeWork.submit(plate, RUNTIME_EXECUTOR,"));
        assertTrue(source.contains("state.runtimeWork.close();"));
        assertTrue(source.contains("STARTUP_EXECUTOR.stop();"));
        assertTrue(source.contains("state.runtimeWork.retainCoverage(activeCoverage);"));
        assertTrue(source.contains("state.playerCenters.clear();"));
    }

    @Test void stationaryPlayerFinishesLargerCoverageThanTheFifoCache() {
        var scan = RuntimeScan.at(null, 0, 0, 500, 128);
        var work = new RuntimePrewarmQueue<PlateKey>(256, System::nanoTime);
        var plates = coverage(1156);
        var resident = new LinkedHashSet<PlateKey>();
        var visits = new ArrayList<PlateKey>();
        ToIntFunction<PlateKey> load = key -> {
            visits.add(key);
            if (resident.size() == 1024) resident.removeFirst();
            resident.add(key);
            return 1;
        };
        for (int remaining = plates.size(); remaining > 0; remaining -= 8) {
            assertEquals(Math.min(8, remaining), scan.schedule(plates, work, resident::contains, () -> 0, load));
        }
        assertEquals(0, scan.schedule(plates, work, resident::contains, () -> 0, load));
        assertEquals(plates.stream().map(PlateRef::key).toList(), visits);
    }

    @Test void depthLimitPausesAtFirstUnsubmittedPlateAndMovementResetsTheCursor() {
        var scan = RuntimeScan.at(null, -20, 5, 128, 16);
        var work = new RuntimePrewarmQueue<PlateKey>(256, System::nanoTime);
        var plates = coverage(3);
        var visits = new ArrayList<PlateKey>();
        ToIntFunction<PlateKey> load = key -> {
            visits.add(key);
            return 1;
        };
        assertEquals(1, scan.schedule(plates, work, key -> false, () -> 15 + visits.size(), load));
        var nearby = RuntimeScan.at(scan, -5, -10, 128, 16);
        assertSame(scan, nearby);
        assertEquals(2, nearby.schedule(plates, work, key -> false, () -> 0, load));
        assertEquals(plates.stream().map(PlateRef::key).toList(), visits);
        var moved = RuntimeScan.at(scan, -20, -11, 128, 16);
        assertEquals(3, moved.schedule(plates, work, key -> false, () -> 0, load));
        assertNotSame(moved, RuntimeScan.at(moved, -20, -11, 129, 16));
    }

    @Test void retryOnlyRevisitsFailedPlateWhenOtherCompletedPlatesHaveBeenEvicted() {
        var scan = RuntimeScan.at(null, 0, 0, 500, 128);
        var clock = new AtomicLong();
        var work = new RuntimePrewarmQueue<PlateKey>(256, clock::get);
        var plates = coverage(3);
        var visits = new ArrayList<PlateKey>();
        var access = new RuntimePrewarmQueue.Access<PlateKey>() {
            @Override public boolean permit() { return true; }
            @Override public boolean ready(PlateKey key) { return false; }
            @Override public void build(PlateKey key) {
                visits.add(key);
                if (visits.size() == 2) throw new IllegalStateException("第二块首次失败");
            }
            @Override public void retry(PlateKey key, RuntimePrewarmQueue.Reason reason, int attempt,
                                        long delay, Throwable failure) {
                assertEquals(RuntimePrewarmQueue.Reason.FAILED, reason);
            }
        };
        ToIntFunction<PlateKey> submit = key -> work.submit(key, Runnable::run, access);
        assertEquals(3, scan.schedule(plates, work, access::ready, () -> 0, submit));
        assertEquals(0, scan.schedule(plates, work, access::ready, () -> 0, submit));
        clock.set(TimeUnit.SECONDS.toNanos(1));
        assertEquals(1, scan.schedule(plates, work, access::ready, () -> 0, submit));
        assertEquals(plates.get(1).key(), visits.getLast());
        assertEquals(0, work.retryCount());
    }

    private static List<PlateRef> coverage(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> new PlateKey(index % 34, index / 34))
                .map(key -> new PlateRef(key, key.cx(), key.cz()))
                .toList();
    }
}
