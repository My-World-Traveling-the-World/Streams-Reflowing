package dev.streamsreflowing.worldgen.compat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** 所有列查询经生产桥接初始化、世界句柄绑定及 Handle 缓存。 */
class RTFBridgeTest {
    @Test void absentOptionalApiDegradesEveryBridgeEntry() throws Exception {
        try (var fixture = RtfBridgeFixture.absent()) {
            assertFalse(fixture.available());
            assertNull(fixture.handle(new Object()));
            assertNull(fixture.flow(new Object()));
        }
    }

    @Test void incompatibleOptionalFieldTypeDisablesBridgeWithoutEscaping(@TempDir Path directory)
            throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, true)) {
            assertFalse(fixture.available());
            assertNull(fixture.handle(fixture.create("RTFRandomState")));
            assertNull(fixture.flow(fixture.create("FlowHolder")));
            assertFalse(fixture.available());
        }
    }

    @Test void fatalOptionalInitializerStillPropagates(@TempDir Path directory) throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, false, true)) {
            assertThrows(StackOverflowError.class, fixture::available);
        }
    }

    @Test void fatalSampleReleasesOwnerAndPreservesOriginalError(@TempDir Path directory) throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, false)) {
            Object lookup = fixture.create("cell.heightmap.WorldLookup");
            Object handle = fixture.handle(fixture.world(lookup));
            Error fatal = new StackOverflowError("fixture fatal sample");
            var field = lookup.getClass().getField("fatal");
            field.set(lookup, fatal);
            assertSame(fatal, assertThrows(StackOverflowError.class,
                    () -> fixture.query(handle, "height", -7, 2)));
            assertTrue(pending(handle).isEmpty());
            field.set(lookup, null);
            assertEquals((double) (-0.009f * 384), fixture.query(handle, "height", -7, 2));
            assertEquals(2, fixture.counter(lookup, "calls").get());
        }
    }

    @Test void realBridgeEntriesShareColumnsAndPreserveOptionalFlow(@TempDir Path directory)
            throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, false)) {
            assertTrue(fixture.available());
            assertNull(fixture.handle(new Object()));
            Object lookup = fixture.create("cell.heightmap.WorldLookup");
            Object world = fixture.world(lookup);
            Object handle = fixture.handle(world);
            assertNotNull(handle);
            assertSame(handle, fixture.handle(world));
            float expectedHeight = (-1234 - 97) / 1000.0f;
            assertEquals((double) (expectedHeight * 384), fixture.query(handle, "height", -1234, 97));
            assertEquals(true, fixture.query(handle, "river", -1234, 97));
            assertEquals((double) ((expectedHeight + 0.025f) * 384),
                    fixture.query(handle, "riverSurface", -1234, 97));
            assertEquals(1, fixture.counter(lookup, "calls").get());
            assertEquals(false, fixture.query(handle, "river", 10, 3));
            assertTrue(Double.isNaN((double) fixture.query(handle, "riverSurface", 10, 3)));
            assertEquals(2, fixture.counter(lookup, "calls").get());

            Object holder = fixture.create("FlowHolder");
            Object field = holder.getClass().getField("field").get(holder);
            byte[] raw = (byte[]) field.getClass().getField("grid").get(field);
            raw[0] = 0x28;
            byte[] converted = fixture.flow(holder);
            assertNotNull(converted);
            assertEquals(64, converted[0]);
            assertEquals(-1, converted[1]);
            field.getClass().getField("rivers").setBoolean(field, false);
            assertNull(fixture.flow(holder));
            assertNull(fixture.flow(new Object()));
        }
    }

    @Test void unreadyWorldAndFailedSampleRemainRetryable(@TempDir Path directory) throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, false)) {
            Object world = fixture.create("RTFRandomState");
            assertNull(fixture.handle(world));
            Object lookup = fixture.create("cell.heightmap.WorldLookup");
            Object context = fixture.create("GeneratorContext");
            context.getClass().getField("lookup").set(context, lookup);
            fixture.ready(world, context);
            Object handle = fixture.handle(world);
            assertNotNull(handle);
            fixture.counter(lookup, "failures").set(1);
            assertThrows(IllegalStateException.class, () -> fixture.query(handle, "height", -7, 2));
            assertEquals((double) (-0.009f * 384), fixture.query(handle, "height", -7, 2));
            assertEquals(true, fixture.query(handle, "river", -7, 2));
            assertEquals(2, fixture.counter(lookup, "calls").get());
        }
    }

    @Test void capacityBoundaryKeepsRecentColumnsAndInFlightOwner(@TempDir Path directory) throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, false);
             var workers = Executors.newFixedThreadPool(9)) {
            Object lookup = fixture.create("cell.heightmap.WorldLookup");
            Object handle = fixture.handle(fixture.world(lookup));
            int capacity = 400_000;
            long fillStarted = System.nanoTime();
            for (int x = 0; x < capacity; x++) fixture.query(handle, "height", x, 0);
            long fillNanos = System.nanoTime() - fillStarted;
            assertEquals(capacity, fixture.counter(lookup, "calls").get());
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            fixture.block(lookup, entered, release);
            var waiting = new ArrayList<java.util.concurrent.Future<Object>>();
            try {
                for (int index = 0; index < 8; index++) {
                    waiting.add(workers.submit(() -> fixture.query(handle, "height", -7, 2)));
                }
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var recent = workers.submit(() -> fixture.query(handle, "height", capacity - 1, 0));
                assertEquals((double) ((capacity - 1) / 1000.0f * 384), recent.get(5, TimeUnit.SECONDS));
                assertEquals(capacity + 1, fixture.counter(lookup, "calls").get(),
                        "容量边界不得清空已完成列，也不得移除同列在途拥有者");
            } finally {
                release.countDown();
            }
            for (var result : waiting) assertEquals((double) (-0.009f * 384), result.get(5, TimeUnit.SECONDS));
            fixture.block(lookup, null, null);
            var ready = new CountDownLatch(8);
            var start = new CountDownLatch(1);
            waiting.clear();
            for (int lane = 0; lane < 8; lane++) {
                int x = -1000 - lane;
                waiting.add(workers.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    Object height = fixture.query(handle, "height", x, 5);
                    assertEquals(true, fixture.query(handle, "river", x, 5));
                    assertEquals((double) (((x - 5) / 1000.0f + 0.025f) * 384),
                            fixture.query(handle, "riverSurface", x, 5));
                    assertTrue(completedSampleCount(handle) <= capacity);
                    return height;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (int lane = 0; lane < waiting.size(); lane++) {
                assertEquals((double) ((-1005 - lane) / 1000.0f * 384),
                        waiting.get(lane).get(5, TimeUnit.SECONDS));
            }
            for (int x = capacity - 1000; x < capacity; x++) fixture.query(handle, "river", x, 0);
            assertEquals(capacity + 9, fixture.counter(lookup, "calls").get());
            assertEquals(capacity, completedSampleCount(handle));
            fixture.query(handle, "height", 0, 0);
            assertEquals(capacity + 10, fixture.counter(lookup, "calls").get(),
                    "超过上限时逐出最旧完成值，保留其余列");
            assertEquals(capacity, completedSampleCount(handle));
            assertTrue(pending(handle).isEmpty());
            var order = handle.getClass().getDeclaredField("insertionOrder");
            order.setAccessible(true);
            assertEquals(capacity, ((java.util.Collection<?>) order.get(handle)).size());
            System.out.printf("RTF capacity=%d, retained=%d, recentRecomputations=0, "
                            + "sampleCalls=%d, pending=%d, fillMillis=%d%n",
                    capacity, completedSampleCount(handle), fixture.counter(lookup, "calls").get(),
                    pending(handle).size(), fillNanos / 1_000_000);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failureOrInterruptionReleasesSharedOwnerAndKeepsRetryableColumn(
            boolean interruptOwner, @TempDir Path directory) throws Exception {
        try (var fixture = RtfBridgeFixture.compile(directory, false);
             var workers = Executors.newFixedThreadPool(2)) {
            Object lookup = fixture.create("cell.heightmap.WorldLookup");
            Object handle = fixture.handle(fixture.world(lookup));
            fixture.counter(lookup, "failures").set(interruptOwner ? 0 : 1);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            fixture.block(lookup, entered, release);
            var owner = workers.submit(() -> fixture.query(handle, "height", -7, 2));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var waiter = workers.submit(() -> fixture.query(handle, "river", -7, 2));
                CompletableFuture<?> shared = pending(handle).values().iterator().next();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (shared.getNumberOfDependents() == 0 && System.nanoTime() < deadline) Thread.sleep(5);
                assertTrue(shared.getNumberOfDependents() > 0);
                Throwable ownerCause = null;
                if (interruptOwner) {
                    assertTrue(owner.cancel(true));
                    assertThrows(CancellationException.class, () -> owner.get(5, TimeUnit.SECONDS));
                } else {
                    release.countDown();
                    var ownerFailure = assertThrows(ExecutionException.class,
                            () -> owner.get(5, TimeUnit.SECONDS));
                    ownerCause = ownerFailure.getCause();
                }
                var waiterFailure = assertThrows(ExecutionException.class, () -> waiter.get(5, TimeUnit.SECONDS));
                assertInstanceOf(IllegalStateException.class, waiterFailure.getCause());
                if (ownerCause != null) assertSame(ownerCause, waiterFailure.getCause());
                assertEquals(1, fixture.counter(lookup, "calls").get());
                while (!pending(handle).isEmpty() && System.nanoTime() < deadline) Thread.sleep(5);
                assertTrue(pending(handle).isEmpty());
                fixture.block(lookup, null, null);
                assertEquals((double) (-0.009f * 384), fixture.query(handle, "height", -7, 2));
                assertEquals(2, fixture.counter(lookup, "calls").get());
            } finally {
                release.countDown();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Long, CompletableFuture<?>> pending(Object handle) throws Exception {
        var field = handle.getClass().getDeclaredField("pending");
        field.setAccessible(true);
        return (Map<Long, CompletableFuture<?>>) field.get(handle);
    }

    private static int completedSampleCount(Object handle) throws Exception {
        List<Map<?, ?>> maps = new ArrayList<>();
        for (var field : handle.getClass().getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(field.getType())) continue;
            field.setAccessible(true);
            maps.add((Map<?, ?>) field.get(handle));
        }
        return maps.stream().mapToInt(Map::size).max().orElse(0);
    }
}
