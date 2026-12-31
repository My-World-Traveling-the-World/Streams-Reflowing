package dev.streamsreflowing.compat.streamscontrol;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 驱动真实会话租约与计数器，覆盖缓存探测、失败和旧世界迟到回调。 */
class StartupProgressUiTest {
    @Test void panelKeepsCacheChecksSeparateFromReadinessAndUsesTheCurrentSession() {
        var session = session();
        var config = new StreamsPrewarmConfig(true, true, 92, 8, 1, 20, 11, 1, 3, 140);
        StreamsStartupProgress.configure(session, config);
        session.beginCache(3, 3);
        session.cacheChecked(RiverEngine.PLATE_RESTORED);
        session.cacheChecked(RiverEngine.PLATE_MISSING);
        var cache = StreamsStartupProgress.snapshot();
        var panel = RiverLoadingPanel.from(cache);
        assertEquals(RiverLoadingPanel.text("check"), panel.heading());
        assertEquals(RiverLoadingPanel.text("remaining", "1"), panel.secondary());
        assertEquals(RiverLoadingPanel.text("cpu", "92"), RiverLoadingPanel.sampling(cache).value());
        session.cacheChecked(RiverEngine.PLATE_MISSING);
        session.progress(3, 1, 3);
        var building = StreamsStartupProgress.snapshot();
        assertEquals(RiverLoadingPanel.text("remaining", "2"), RiverLoadingPanel.from(building).secondary());
        assertEquals(RiverLoadingPanel.text("active", 0, 3, 11), RiverLoadingPanel.workers(building).value());
        session.buildPlate(new PlateKey(-2, 4), () -> {
            assertEquals(RiverLoadingPanel.text("longest"), RiverLoadingPanel.from(StreamsStartupProgress.snapshot()).second().label());
            return PlateSource.Result.BUILT;
        });
        session.finish(false);
        assertEquals(RiverLoadingPanel.text("buildFail"), RiverLoadingPanel.from(StreamsStartupProgress.snapshot()).heading());
        var next = session();
        StreamsStartupProgress.configure(session, config);
        assertNull(StreamsStartupProgress.snapshot().config());
        next.failAndClose();
        assertEquals(RiverLoadingPanel.text("initFail"), RiverLoadingPanel.from(StreamsStartupProgress.snapshot()).heading());
    }

    @Test void stoppedAndUninitializedSessionsNeverReportCacheTime() {
        var first = session();
        first.failAndClose();
        var failed = StreamsStartupProgress.snapshot();
        assertEquals(failed.elapsedMillis(), failed.initMillis());
        assertEquals(0L, failed.cacheMillis());
        StreamsStartupProgress.clear();
        var idle = StreamsStartupProgress.snapshot();
        assertEquals(0L, idle.initMillis());
        assertEquals(0L, idle.cacheMillis());
    }

    @AfterEach void clear() { StreamsStartupProgress.clear(); }
    private RiverStartupSession session() { var s = new RiverStartupSession(() -> {}, () -> {}); s.enter(); return s; }

    @Test void fastRestoreSkipsBuildCardAndStillReleasesTheSession() {
        var session = session();
        session.beginCache(2, 2);
        session.cacheChecked(RiverEngine.PLATE_RESTORED);
        session.cacheChecked(RiverEngine.PLATE_READY);
        var cache = StreamsStartupProgress.snapshot();
        assertEquals(cache.elapsedMillis() >= 750, cache.showCard());
        session.finish(true);
        var done = StreamsStartupProgress.snapshot();
        assertFalse(done.showCard());
        assertEquals(100, done.percent());
        assertEquals(1, done.restoredPlates());
        assertEquals(1, done.sharedPlates());
        var partial = session();
        partial.progress(2, 1, 2);
        assertTrue(StreamsStartupProgress.snapshot().showCard());
        partial.failAndClose();
        assertTrue(StreamsStartupProgress.snapshot().showCard());
    }

    @Test void aColdScanAndHalfOfTheActualBuildsShowZeroAndHalfReady() {
        var s = session(); s.beginCache(144, 7);
        assertTrue(StreamsStartupProgress.snapshot().active());
        assertEquals(StreamsStartupProgress.Stage.CACHE_CHECK, StreamsStartupProgress.snapshot().stage());
        for (int i = 0; i < 144; i++) s.cacheChecked(RiverEngine.PLATE_MISSING);
        var cache = StreamsStartupProgress.snapshot();
        assertEquals(144, cache.checkedPlates());
        assertEquals(0, cache.completedPlates());
        assertEquals(0, cache.percent());
        s.progress(144, 0, 7);
        for (int i = 0; i < 72; i++) s.buildPlate(new PlateKey(i, 0), () -> PlateSource.Result.BUILT);
        var build = StreamsStartupProgress.snapshot();
        assertEquals(StreamsStartupProgress.Stage.BUILDING, build.stage());
        assertEquals(72, build.builtPlates());
        assertEquals(72, build.completedPlates());
        assertEquals(50, build.percent());
        for (int i = 72; i < 144; i++) s.buildPlate(new PlateKey(i, 0), () -> PlateSource.Result.BUILT);
        s.finish(true);
        assertEquals(100, StreamsStartupProgress.snapshot().percent());
        assertFalse(StreamsStartupProgress.snapshot().active());
    }

    @Test void mixedHitsAndLateRestoresCountTheirActualSources() {
        var s = session();
        s.beginCache(5, 2);
        s.cacheChecked(RiverEngine.PLATE_RESTORED);
        s.cacheChecked(RiverEngine.PLATE_READY);
        for (int i = 0; i < 3; i++) s.cacheChecked(RiverEngine.PLATE_MISSING);
        var checking = StreamsStartupProgress.snapshot();
        assertEquals(5, checking.checkedPlates());
        assertEquals(2, checking.completedPlates());
        assertEquals(1, checking.restoredPlates());
        assertEquals(1, checking.sharedPlates());
        s.progress(5, 2, 2);
        assertEquals(checking.percent(), StreamsStartupProgress.snapshot().percent());
        assertEquals(3, s.buildPlate(new PlateKey(1, 0), () -> PlateSource.Result.RESTORED));
        assertEquals(4, s.buildPlate(new PlateKey(2, 0), () -> PlateSource.Result.SHARED));
        assertEquals(5, s.buildPlate(new PlateKey(3, 0), () -> PlateSource.Result.BUILT));
        s.finish(true);
        var done = StreamsStartupProgress.snapshot();
        assertEquals(2, done.alreadyReadyPlates());
        assertEquals(2, done.restoredPlates());
        assertEquals(2, done.sharedPlates());
        assertEquals(1, done.builtPlates());
        assertEquals(s.restored(), done.restoredPlates());
        assertEquals(s.built(), done.builtPlates());
    }

    @Test void slowestPlateExcludesQueuedAndFinishedWorkAndMovesToNextOwner() throws Exception {
        var s = session();
        s.progress(3, 0, 2);
        var first = new PlateKey(4, -2);
        var second = new PlateKey(-6, 4);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var queue = new ArrayDeque<Runnable>();
        var queued = s.submit(queue::add, () -> s.buildPlate(new PlateKey(5, 5), () -> PlateSource.Result.BUILT));
        assertNull(StreamsStartupProgress.snapshot().slowestPlate());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var running = s.submit(pool, () -> s.buildPlate(first, () -> {
                started.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                return PlateSource.Result.BUILT;
            }));
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                var current = StreamsStartupProgress.snapshot();
                assertEquals(first, current.slowestPlate());
                s.buildPlate(second, () -> {
                    assertEquals(first, StreamsStartupProgress.snapshot().slowestPlate());
                    assertTrue(StreamsStartupProgress.snapshot().slowestMillis() >= current.slowestMillis());
                    release.countDown();
                    running.join();
                    assertEquals(second, StreamsStartupProgress.snapshot().slowestPlate());
                    return PlateSource.Result.BUILT;
                });
            } finally {
                release.countDown();
            }
        }
        assertNull(StreamsStartupProgress.snapshot().slowestPlate());
        queue.remove().run();
        queued.join();
        assertEquals(3, StreamsStartupProgress.snapshot().builtPlates());
        s.finish(true);
    }

    @Test void inFlightBuildCannotRemoveTheNextWorldsSlowestPlate() {
        var old = session();
        var key = new PlateKey(4, -2);
        old.progress(1, 0, 1);
        var fresh = new RiverStartupSession(() -> {}, () -> {});
        old.buildPlate(key, () -> {
            fresh.enter();
            fresh.progress(2, 0, 1);
            assertNull(StreamsStartupProgress.snapshot().slowestPlate());
            return PlateSource.Result.BUILT;
        });
        assertEquals(0, StreamsStartupProgress.snapshot().completedPlates());
        fresh.buildPlate(key, () -> {
            old.close();
            assertEquals(key, StreamsStartupProgress.snapshot().slowestPlate());
            return PlateSource.Result.BUILT;
        });
        fresh.close();
    }

    @Test void engineInitializationFailureIsVisibleBeforeAnyPlateExistsAndStopsTheClock() throws Exception {
        var session = session();
        assertTrue(StreamsStartupProgress.isVisible());
        assertEquals(StreamsStartupProgress.Stage.INITIALIZING, StreamsStartupProgress.snapshot().stage());
        session.failAndClose();
        var failed = StreamsStartupProgress.snapshot();
        assertTrue(StreamsStartupProgress.isVisible());
        assertEquals(0, failed.totalPlates());
        assertEquals(0, failed.percent());
        assertEquals(StreamsStartupProgress.Stage.INITIALIZING, failed.failureStage());
        Thread.sleep(10);
        assertEquals(failed.elapsedMillis(), StreamsStartupProgress.snapshot().elapsedMillis());
        session.close();
        assertFalse(StreamsStartupProgress.isVisible());
    }

    @Test void failingToAcquireTheSamplerPoolStillOwnsItsFailureCard() {
        var session = new RiverStartupSession(() -> { throw new IllegalStateException("采样池初始化失败"); }, () -> fail());
        assertThrows(IllegalStateException.class, session::enter);
        session.failAndClose();
        assertTrue(StreamsStartupProgress.isVisible());
        assertEquals(StreamsStartupProgress.Stage.FAILED, StreamsStartupProgress.snapshot().stage());
        assertEquals(StreamsStartupProgress.Stage.INITIALIZING, StreamsStartupProgress.snapshot().failureStage());
    }

    @Test void cacheFailurePreservesItsPercentageAndWorkersCountOnlyExecutingTasks() {
        var session = session();
        session.beginCache(10, 3);
        session.cacheChecked(RiverEngine.PLATE_RESTORED);
        int percent = StreamsStartupProgress.snapshot().percent();
        var queue = new ArrayDeque<Runnable>();
        var future = session.submit(queue::add, () -> assertEquals(1, StreamsStartupProgress.snapshot().activeWorkers()));
        assertEquals(0, StreamsStartupProgress.snapshot().activeWorkers());
        queue.remove().run();
        future.join();
        assertEquals(0, StreamsStartupProgress.snapshot().activeWorkers());
        session.failAndClose();
        assertEquals(percent, StreamsStartupProgress.snapshot().percent());
        assertEquals(StreamsStartupProgress.Stage.CACHE_CHECK, StreamsStartupProgress.snapshot().failureStage());
    }

    @Test void failedBuildIsNeverCountedAsSuccessfulAndFailureStaysVisible() {
        var s = session(); s.beginCache(3, 1);
        s.cacheChecked(RiverEngine.PLATE_READY);
        s.cacheChecked(RiverEngine.PLATE_MISSING);
        s.cacheChecked(RiverEngine.PLATE_MISSING);
        s.progress(3, 1, 1);
        assertThrows(IllegalStateException.class, () -> s.buildPlate(new PlateKey(4, -2), () -> {
            throw new IllegalStateException("模拟建板失败");
        }));
        s.finish(false);
        var failure = StreamsStartupProgress.snapshot();
        assertNull(failure.slowestPlate());
        assertEquals(0, failure.builtPlates());
        assertEquals(1, failure.completedPlates()); assertEquals(1, failure.failedPlates());
        assertEquals(StreamsStartupProgress.Stage.FAILED, failure.stage());
        assertFalse(failure.active()); assertTrue(failure.percent() < 100);
    }

    @Test void allCachedAndLateOldCallbacksHaveCorrectOwnership() {
        var old = session(); old.beginCache(2, 1);
        old.cacheChecked(RiverEngine.PLATE_RESTORED);
        old.cacheChecked(RiverEngine.PLATE_RESTORED);
        old.progress(2, 2, 1); old.finish(true);
        assertEquals(2, StreamsStartupProgress.snapshot().restoredPlates());
        assertEquals(0, StreamsStartupProgress.snapshot().builtPlates());
        assertEquals(100, StreamsStartupProgress.snapshot().percent());
        var fresh = session(); fresh.beginCache(10, 2);
        old.cacheChecked(RiverEngine.PLATE_RESTORED);
        old.buildPlate(new PlateKey(1, 0), () -> fail("旧世界已经关闭"));
        old.close();
        var current = StreamsStartupProgress.snapshot();
        assertEquals(0, current.checkedPlates()); assertEquals(0, current.failedPlates());
        assertEquals(StreamsStartupProgress.Stage.CACHE_CHECK, current.stage());
        assertTrue(current.active()); fresh.close();
    }

    @Test void initializationFailureCancelsQueuedWorkAndRetainsFailureUntilClose() {
        var queue = new ArrayDeque<Runnable>(); var s = session(); s.beginCache(2, 1);
        var work = s.submit(queue::add, () -> fail("cancelled task must not run"));
        assertEquals(1, queue.size()); s.failAndClose(); queue.remove().run();
        assertTrue(work.isCancelled());
        assertEquals(StreamsStartupProgress.Stage.FAILED, StreamsStartupProgress.snapshot().stage());
        // 世界停止必须清理失败卡片，新世界不得继承上一轮错误。
        s.close();
        assertEquals(StreamsStartupProgress.Stage.FINISHED, StreamsStartupProgress.snapshot().stage());
    }

    @Test void cardFitsEveryLogicalScreenWithoutDroppingRows() {
        // 从小窗口到4K逻辑尺寸遍历；先断言实际有内容，再核对四条屏幕边界。
        for (int width : new int[] {160, 240, 320, 426, 854, 1920}) {
            for (int height : new int[] {90, 180, 240, 360, 480, 1080}) {
                for (int rows : new int[] {1, 2, 7, 8, 10, 11}) {
                    var layout = LoadingCardLayout.fit(width, height, 280, rows);
                    assertTrue(layout.width() > 0 && layout.height() > 0);
                    assertTrue(layout.scale() > 0 && layout.scale() <= 1);
                    assertTrue(layout.x() >= 0 && layout.y() >= 0);
                    assertTrue(layout.x() + layout.width() * layout.scale() <= width + 0.001);
                    assertTrue(layout.y() + layout.height() * layout.scale() <= height + 0.001);
                    assertEquals(82 + rows * 12 + layout.bandHeight(), layout.height());
                }
            }
        }
        assertEquals(1F, LoadingCardLayout.fit(854, 480, 280, 8).scale());
        assertEquals(120, LoadingCardLayout.fit(854, 480, 280, 8).bandHeight());
    }

    @Test void startupClockSpansInitializationCacheAndFullyCachedCompletion() {
        var work = new RiverStartupSession(() -> {}, () -> {});
        long started = work.initialize();
        work.enter();
        work.beginCache(1, 1);
        work.cacheChecked(RiverEngine.PLATE_RESTORED);
        work.progress(1, 1, 1);
        assertEquals(started, work.initialize());
        work.finish(true);
        assertEquals(1, StreamsStartupProgress.snapshot().completedPlates());
    }

    @Test void productionPublishesCacheBeforeProbeAndDoesNotCountFailedBuild() throws Exception {
        var service = Files.readString(Path.of("src/main/java/dev/streamsreflowing/compat/streamscontrol/StreamsPrewarmService.java"));
        int start = service.indexOf("state.startupWork.beginCache(");
        int probe = service.indexOf("int[] states = primePlateStates(");
        assertTrue(start >= 0 && probe > start);
        assertTrue(service.contains("session.cacheChecked(states[slot]);"));
        assertTrue(service.contains("state.startupWork.buildPlate(plate.key(),"));
        assertTrue(service.contains("preparePlate(plate.key(), PlateSource.STARTUP)"));
        assertTrue(service.contains("state.startupWork.failAndClose();"));
        var renderer = Files.readString(Path.of("src/main/java/dev/streamsreflowing/compat/streamscontrol/client/StreamsLoadingProgressRenderer.java"));
        assertTrue(renderer.contains("RiverLoadingPanel.from(snapshot)"));
        assertTrue(renderer.contains("LoadingCardLayout.fit("));
        assertTrue(renderer.contains("graphics.pose().scale(layout.scale(), layout.scale(), 1F)"));
    }
}
