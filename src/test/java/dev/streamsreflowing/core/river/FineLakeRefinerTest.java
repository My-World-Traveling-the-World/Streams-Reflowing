package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.plate.PlateLattice;
import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 使用独立冻结算法，连掩码和统计累加也对拍；夹具必须同时产生成功湖与拒绝。 */
class FineLakeRefinerTest {
    private static final PlateDomain DOMAIN = new PlateDomain(new PlateLattice(17, 192, 0), new PlateKey(0, 0));

    @Test void bowlProducesIdenticalNonemptyLake() {
        var sampler = bowl(96, 96, 25);
        var grid = grid(sampler);
        Lake lake = compare(cells(grid, 96, 96, 25), 60, sampler, grid, 0);
        assertNotNull(lake);
        assertTrue(java.util.Arrays.stream(lake.mask()).map(Long::bitCount).sum() > 100);
        assertTrue(lake.covers(96, 96));
    }

    @Test void highBankStopsSamplingAndPreservesMaskAndStatistics() {
        var terrain = bowl(96, 96, 25);
        var grid = grid(terrain);
        var cells = cells(grid, 96, 96, 25);
        var oldCalls = new java.util.concurrent.atomic.LongAdder();
        var newCalls = new java.util.concurrent.atomic.LongAdder();
        double[] before = new double[2], after = new double[2];
        var old = FrozenFineLakeRefiner.refine(cells, 60, (x, z) -> {
            oldCalls.increment();
            return terrain.groundHeight(x, z);
        }, grid, DOMAIN, 0, before, new boolean[grid.size()], new long[8]);
        var lake = FineLakeRefiner.refine(cells, 60, (x, z) -> {
            newCalls.increment();
            return terrain.groundHeight(x, z);
        }, grid, DOMAIN, 0, after, new TouchedCellMask(grid.size()), new long[8]);
        assertNotNull(lake);
        assertArrayEquals(old.mask(), lake.mask());
        assertArrayEquals(before, after);
        System.out.println("FineLake groundHeight calls before=" + oldCalls.sum() + " after=" + newCalls.sum());
        assertTrue(newCalls.sum() < 841, "同列多条入口仍在重复取高");
    }

    @Test void blockedFirstApproachDoesNotSealOtherSidesOfAShoreCell() {
        var base = bowl(96, 96, 31);
        var grid = grid(base);
        var cells = cells(grid, 96, 96, 24);
        // 散布在三格步距中间的细脊只截住一条来向，目标低地仍能从另一侧进水。
        int accepted = 0;
        var counts = new LakeLevelTrials.Counts();
        for (int offset = 0; offset < 11; offset++) {
            int phase = offset;
            TerrainSampler ridges = (x, z) -> (x + z * 7 + phase) % 11 == 0 ? 74 : base.groundHeight(x, z);
            var expected = compare(cells, 60, ridges, grid, 0);
            var actual = FineLakeRefiner.refineSingleLevel(cells, 60, ridges, grid, DOMAIN, 0,
                    new double[2], new TouchedCellMask(grid.size()), new long[8], counts);
            compareLake(expected, actual);
            if (actual != null) accepted++;
        }
        assertTrue(accepted > 0);
        assertEquals(0, counts.leakChecks);
        assertTrue(counts.reusedColumns > 0, "细脊挡住首个来向后，下一圈应复用目标列");
    }

    @Test void repeatedLevelsReplayExactDepthsAndMeasureTheUnderlyingCacheSeparately() {
        var base = bowl(96, 96, 25);
        TerrainSampler terrain = (x, z) -> base.height(x, z) + (x + 7 * z) % 19 / 23.0;
        var grid = grid(terrain);
        var cells = cells(grid, 96, 96, 25);
        for (int capacity : new int[]{0, 64, 262144}) {
            var before = new CachingTerrainSampler(terrain, capacity);
            var after = new CachingTerrainSampler(terrain, capacity);
            var counts = new LakeLevelTrials.Counts();
            var trials = new LakeLevelTrials(after, grid, DOMAIN, 0, new TouchedCellMask(grid.size()),
                    new long[8], counts);
            for (int level : new int[]{60, 58, 59}) {
                var lake = compareTrial(trials, cells, level, before, grid, 0);
                assertNotNull(lake);
                assertEquals(level, lake.level());
            }
            assertEquals(3, counts.trials);
            assertEquals(2, counts.reusedShapes);
            long originalComputations = before.stats().computations();
            long actualComputations = after.stats().computations();
            long originalRequests = before.hits() + before.stats().sharedWaits() + originalComputations;
            assertTrue(counts.groundRequests < originalRequests / 2);
            if (capacity == 262144) assertEquals(originalComputations, actualComputations);
            else assertTrue(actualComputations < originalComputations);
            System.out.printf("Lake levels capacity=%d requests=%d->%d computations=%d->%d shapes=%d hits=%d%n",
                    capacity, originalRequests, counts.groundRequests, originalComputations, actualComputations,
                    counts.reusedShapes, counts.reusedColumns);
        }
    }

    @Test void changingHeightThresholdRidgeAndPoolOriginRecomputeOnlyTheNeededDecisions() {
        var base = bowl(96, 96, 31);
        var grid = grid(base);
        TerrainSampler terrain = (x, z) -> (x + z * 7) % 11 == 0 ? 59 : base.groundHeight(x, z);
        var counts = new LakeLevelTrials.Counts();
        var trials = new LakeLevelTrials(terrain, grid, DOMAIN, 0, new TouchedCellMask(grid.size()),
                new long[8], counts);
        var cells = cells(grid, 96, 96, 24);
        var high = compareTrial(trials, cells, 60, terrain, grid, 0);
        var low = compareTrial(trials, cells, 59, terrain, grid, 0);
        assertNotNull(high);
        assertNotNull(low);
        assertFalse(java.util.Arrays.equals(high.mask(), low.mask()));
        compareTrial(trials, cells(grid, 108, 96, 24), 58, terrain, grid, 0);
        assertEquals(0, counts.reusedShapes);
        assertTrue(counts.reusedColumns > 0);
    }

    @Test void rejectedTrialsAndSentinelsCannotLeakIntoTheNextBasin() {
        TerrainSampler leaking = (x, z) -> 40;
        var grid = grid(leaking);
        var cells = cells(grid, 6, 96, 25);
        var counts = new LakeLevelTrials.Counts();
        var scratch = new TouchedCellMask(grid.size());
        var trials = new LakeLevelTrials(leaking, grid, DOMAIN, 12, scratch, new long[8], counts);
        assertNull(compareTrial(trials, cells, 60, leaking, grid, 12));
        assertNull(compareTrial(trials, cells, 58, leaking, grid, 12));
        assertEquals(1, counts.reusedShapes);
        TerrainSampler ocean = (x, z) -> TerrainSampler.OCEAN_SKIP_HEIGHT;
        var other = new LakeLevelTrials(ocean, grid, DOMAIN, 12, scratch, new long[8], counts);
        assertNull(compareTrial(other, cells, 60, ocean, grid, 12));
        assertNull(compareTrial(other, cells, 58, ocean, grid, 12));
        assertEquals(1, counts.reusedShapes);
        assertEquals(0, counts.reusedColumns);
    }

    private static Lake compareTrial(LakeLevelTrials trials, List<Integer> cells, int level,
                                     TerrainSampler sampler, LowResGrid grid, double margin) {
        double[] expectedStats = {7, 3}, actualStats = {7, 3};
        var expected = FineLakeRefiner.refine(cells, level, sampler, grid, DOMAIN, margin,
                expectedStats, new TouchedCellMask(grid.size()), new long[8]);
        var actual = trials.refine(cells, level, actualStats);
        assertArrayEquals(expectedStats, actualStats);
        compareLake(expected, actual);
        return actual;
    }

    @Test void clippedOrLeakingSeedSkipsExactHeightButEnclosedSeedRetainsSpill() throws Exception {
        var terrain = bowl(96, 96, 31);
        var grid = grid(terrain);
        var stage = NetworkTracer.class.getDeclaredMethod("detectBasin", LowResGrid.class, TerrainSampler.class,
                List.class, int.class, LakeLevelTrials.Counts.class);
        stage.setAccessible(true);
        var counts = new LakeLevelTrials.Counts();
        var calls = new java.util.concurrent.atomic.LongAdder();
        TerrainSampler counted = (x, z) -> {
            calls.increment();
            return terrain.height(x, z);
        };
        var edge = grid.idx(0, 1);
        assertNull(stage.invoke(null, grid, counted, List.of(edge), edge, counts));
        var center = cells(grid, 96, 96, 6).getFirst();
        assertNull(stage.invoke(null, grid, counted, List.of(center), edge, counts));
        assertEquals(0, calls.sum());
        var basin = stage.invoke(null, grid, counted, List.of(center), center, counts);
        assertNotNull(basin);
        var spill = basin.getClass().getDeclaredMethod("spill");
        spill.setAccessible(true);
        assertEquals(75.0, spill.invoke(basin));
        assertTrue(calls.sum() > 0);
        assertEquals(calls.sum(), counts.exactRequests);
        assertTrue(counts.exactRequests <= counts.fullWindowColumns);
    }

    @Test void dryAndDomainBorderRejectIdentically() {
        TerrainSampler dry = (x, z) -> 70;
        var grid = grid(dry);
        assertNull(compare(cells(grid, 96, 96, 25), 60, dry, grid, 0));
        TerrainSampler wet = (x, z) -> 40;
        var wetGrid = grid(wet);
        assertNull(compare(cells(wetGrid, 6, 96, 25), 60, wet, wetGrid, 12));
    }

    @Test void shuffledTranslatedBasinsKeepExactMaskAndAccumulation() {
        var random = new Random(781623);
        int succeeded = 0;
        for (int i = 0; i < 20; i++) {
            int x = 65 + random.nextInt(60), z = 65 + random.nextInt(60);
            var sampler = bowl(x, z, 18 + random.nextInt(16));
            var grid = grid(sampler);
            var list = cells(grid, x, z, 29);
            Collections.shuffle(list, random);
            if (compare(list, 60, sampler, grid, 0) != null) succeeded++;
        }
        assertEquals(20, succeeded);
    }

    @Test void productionTracerDelegatesTheRealFineStage() {
        // 从整板入口进入单水位分支，检查精采三格掩码确实进入最终河网。
        TerrainSampler sampler = (x, z) -> (x - 96) * (x - 96) + (z - 96) * (z - 96) < 25 * 25
                ? 67 : 63 + (x + z) / 8.0;
        var config = StreamsConfig.defaults(12, 1, 192, 0, 0)
                .withMinRiverAccumulation(2).withLakeArea(96, 60_000);
        var network = NetworkTracer.build(DOMAIN, sampler, (x, y, z) -> 1, config, 17);
        assertEquals(1, network.lakes().size());
        Lake actual = network.lakes().getFirst();
        assertEquals(3, actual.spacing());
        assertTrue(actual.covers(96, 96));
    }

    @Test void confirmedOutflowCutsOffWideFloodEvenWithTheEngineCache() {
        TerrainSampler wet = (x, z) -> 42;
        var grid = grid(wet);
        var pool = cells(grid, 96, 96, 31);
        for (int capacity : new int[]{0, 262144}) {
            var before = new CachingTerrainSampler(wet, capacity);
            var after = new CachingTerrainSampler(wet, capacity);
            var counts = new LakeLevelTrials.Counts();
            assertNull(FineLakeRefiner.refine(pool, 60, before, grid, DOMAIN, 0,
                    new double[2], new TouchedCellMask(grid.size()), new long[8]));
            assertNull(FineLakeRefiner.refineSingleLevel(pool, 60, after, grid, DOMAIN, 0,
                    new double[2], new TouchedCellMask(grid.size()), new long[8], counts));
            assertEquals(1, counts.singleFloods);
            assertEquals(1, counts.earlyLeaks);
            assertEquals(counts.groundRequests, after.stats().computations() + after.stats().cacheHits());
            assertTrue(after.stats().computations() < before.stats().computations() * 3 / 4);
            System.out.printf("Single-level leak capacity=%d computations=%d -> %d%n", capacity,
                    before.stats().computations(), after.stats().computations());
        }
    }

    @Test void singleLevelFloodChecksThePlateEdgeAndNegativeWorldCoordinates() {
        // 与实测板宽、板号及粗格数一致的合成盆。向南先碰到板界。
        var domain = new PlateDomain(new PlateLattice(17, 512, 0), new PlateKey(4, -2));
        TerrainSampler wet = (x, z) -> 42;
        var grid = new LowResGrid(domain, wet, StreamsConfig.defaults(24, 1, 512, 0, 0));
        var pool = new ArrayList<Integer>();
        for (int row = -2; row <= 2; row++) {
            for (int col = -3; col <= 3; col++) {
                if (Math.abs(row) == 2 && Math.abs(col) == 3) continue;
                pool.add(grid.idx(21 + col, 28 + row));
            }
        }
        grid.overrideHeight(grid.idx(21, 28), 40);
        assertEquals(31, pool.size());
        var before = new CachingTerrainSampler(wet, 262144);
        var after = new CachingTerrainSampler(wet, 262144);
        var counts = new LakeLevelTrials.Counts();
        assertNull(FineLakeRefiner.refine(pool, 60, before, grid, domain, 4,
                new double[2], new TouchedCellMask(grid.size()), new long[8]));
        assertNull(FineLakeRefiner.refineSingleLevel(pool, 60, after, grid, domain, 4,
                new double[2], new TouchedCellMask(grid.size()), new long[8], counts));
        assertEquals(1, counts.earlyLeaks);
        assertTrue(after.stats().computations() < before.stats().computations());
        System.out.printf("Synthetic 31-cell plate (4,-2) computations=%d -> %d%n",
                before.stats().computations(), after.stats().computations());
    }

    @Test void wideFrontProvesAnOppositeOutletWithoutFloodingEveryIntermediateRing() {
        var window = new FineLakeRefiner.Window(64, 64, 41, 41, DOMAIN, 0);
        var visited = new boolean[41 * 41];
        var front = new ArrayList<Integer>();
        for (int row = 11; row < 30; row++) front.add(row * 41 + 12);
        front.add(20 * 41 + 28);
        for (int cell : front) visited[cell] = true;
        // 西侧连续十九条探线均被细脊挡住。东口距边界十二步，须逐列确认完整 36 格。
        for (boolean ridge : List.of(false, true)) {
            var samples = new SingleLevelSamples((x, z) -> z == 124 && x >= 148 && !(ridge && x == 183) ? 42 : 70);
            for (int wave = 0; wave < 8; wave++) {
                assertFalse(samples.leaks(front, 40, visited, window, 60));
            }
            assertEquals(!ridge, samples.leaks(front, 40, visited, window, 60));
            var counts = new LakeLevelTrials.Counts();
            samples.report(counts);
            assertTrue(counts.groundRequests <= 41, "西岸最多五个干目标，东岸最多三十六列");
        }
    }

    @Test void wideFloodChecksTheRecessedOutletAndPreservesASealedLake() {
        var grid = grid((x, z) -> 42);
        grid.overrideHeight(grid.idx(grid.nx / 2, grid.nz / 2), 40);
        var pool = cells(grid, 96, 96, 31);
        for (boolean ridge : List.of(false, true)) {
            // 第九圈西岸到达 x=66，唯一出口在退后一格的 (69,87)。x=47 是两目标之间的细脊。
            TerrainSampler terrain = (x, z) -> {
                if (x < 66 && z != 87 || x > 144 || z < 48 || z > 144) return 70;
                return ridge && x == 47 ? 60 : 42;
            };
            var before = new CachingTerrainSampler(terrain, 262144);
            var after = new CachingTerrainSampler(terrain, 262144);
            var counts = new LakeLevelTrials.Counts();
            double[] expectedStats = new double[2], actualStats = new double[2];
            Lake expected = FineLakeRefiner.refine(pool, 60, before, grid, DOMAIN, 0,
                    expectedStats, new TouchedCellMask(grid.size()), new long[8]);
            Lake actual = FineLakeRefiner.refineSingleLevel(pool, 60, after, grid, DOMAIN, 0,
                    actualStats, new TouchedCellMask(grid.size()), new long[8], counts);
            compareLake(expected, actual);
            if (ridge) {
                assertNotNull(expected);
                assertArrayEquals(expectedStats, actualStats);
                assertEquals(0, counts.earlyLeaks);
            } else {
                assertNull(expected);
                assertEquals(1, counts.earlyLeaks);
                assertEquals(9, counts.waves);
                assertTrue(after.stats().computations() < before.stats().computations());
            }
        }
    }

    @Test void wideShoreReusesUnspentStepsAndChargesUncacheableFailures() {
        var window = new FineLakeRefiner.Window(64, 64, 41, 41, DOMAIN, 0);
        var visited = new boolean[41 * 41];
        var front = new ArrayList<Integer>();
        for (int row = 11; row < 30; row++) front.add(row * 41 + 12);
        for (int cell : front) visited[cell] = true;
        var samples = new SingleLevelSamples((x, z) -> Double.NaN);
        for (int wave = 0; wave < 600; wave++) {
            assertFalse(samples.leaks(front, 40, visited, window, 60));
        }
        var counts = new LakeLevelTrials.Counts();
        samples.report(counts);
        assertTrue(counts.probeRounds > 3);
        assertTrue(counts.groundRequests <= 3 * 96, "每条探线首步即停，仍需扣一步");
    }

    @Test void narrowOutletNeedsAllThreeColumnsBeforeEarlyExit() {
        // 单格宽的低地只有四个前沿目标。中间一格有脊时必须退回常规洪泛。
        var window = new FineLakeRefiner.Window(64, 64, 17, 17, DOMAIN, 0);
        List<Integer> frontier = List.of(8 * 17 + 2);
        boolean[] visited = new boolean[17 * 17];
        visited[frontier.getFirst()] = true;
        var clear = new SingleLevelSamples((x, z) -> 42);
        assertTrue(clear.leaks(frontier, 4, visited, window, 60));
        var blocked = new SingleLevelSamples((x, z) -> x == 68 ? 60 : 42);
        assertFalse(blocked.leaks(frontier, 4, visited, window, 60));
        assertEquals(60, blocked.height(68, 88));
        var counts = new LakeLevelTrials.Counts();
        blocked.report(counts);
        assertEquals(1, counts.reusedColumns);
        assertEquals(4, counts.peakTargets);
    }

    @Test void narrowFrontSpendsTheRemainingStepsOnTheNextWetRow() {
        var window = new FineLakeRefiner.Window(64, 64, 41, 41, DOMAIN, 0);
        int first = 19 * window.width() + 2;
        int second = first + window.width();
        boolean[] visited = new boolean[window.width() * window.height()];
        visited[first] = visited[second] = true;
        for (boolean ridge : new boolean[]{true, false}) {
            var samples = new SingleLevelSamples((x, z) -> z != 124 ? 70 : ridge && x == 68 ? 60 : 42);
            assertEquals(!ridge, samples.leaks(List.of(first, second), 6, visited, window, 60));
            if (ridge) assertEquals(60, samples.height(68, 124));
            var counts = new LakeLevelTrials.Counts();
            samples.report(counts);
            assertEquals(1, counts.probeRounds);
            assertEquals(ridge ? 4 : 7, counts.groundRequests);
            assertEquals(ridge ? 1 : 0, counts.reusedColumns);
        }
    }

    @Test void visitedShoreDoesNotSpendTheOnlyProbeOnAClosedPath() {
        var window = new FineLakeRefiner.Window(64, 64, 25, 25, DOMAIN, 0);
        int closed = 11 * window.width() + 2;
        int open = closed + window.width();
        boolean[] visited = new boolean[window.width() * window.height()];
        visited[closed] = visited[open] = true;
        visited[closed - 1] = visited[open + 1] = true;
        var samples = new SingleLevelSamples((x, z) -> 42);
        // 四个待采目标只有一条试探线。首个来向已封，第二排向西仍能连续过水。
        assertTrue(samples.leaks(List.of(closed, open), 4, visited, window, 60));
        var counts = new LakeLevelTrials.Counts();
        samples.report(counts);
        assertEquals(6, counts.groundRequests);
        assertEquals(1, counts.earlyLeaks);
    }

    @Test void firstCertifiedOutletStopsTheRemainingProbes() throws Exception {
        TerrainSampler wet = (x, z) -> 42;
        var grid = grid(wet);
        grid.overrideHeight(grid.idx(grid.nx / 2, grid.nz / 2), 40);
        var pool = cells(grid, 96, 96, 31);
        var probeReads = new java.util.concurrent.atomic.LongAdder();
        var terrain = new CachingTerrainSampler((x, z) -> {
            // 窗口边界距中心 66 格，最后 8 步（24 格）只有外泄试探能到达。
            if (Math.max(Math.abs(x - 96), Math.abs(z - 96)) > 42) probeReads.increment();
            return 42;
        }, 262144);
        var counts = new LakeLevelTrials.Counts();
        // 从采样线程进入时子任务串行，精确核对首条贯通后还会派出多少次地形计算。
        var task = new java.util.concurrent.FutureTask<>(() -> FineLakeRefiner.refineSingleLevel(
                pool, 60, terrain, grid, DOMAIN, 0, new double[2],
                new TouchedCellMask(grid.size()), new long[8], counts));
        new Thread(task, "streamsreflowing-sampler-test").start();
        assertNull(task.get());
        assertEquals(1, counts.earlyLeaks);
        assertEquals(24, probeReads.sum());
    }

    @Test void unevenShorelineSchedulesEveryTargetExactlyOnce() {
        for (int size : new int[]{0, 1, 7, 512, 2670}) {
            var calls = new java.util.concurrent.atomic.AtomicIntegerArray(size);
            LowResGrid.parallelForUneven(size, calls::incrementAndGet);
            for (int i = 0; i < size; i++) assertEquals(1, calls.get(i));
        }
    }

    @Test void longFloodCanCertifyANewOutletAfterItsFirstPathHitsARidge() {
        var window = new FineLakeRefiner.Window(64, 64, 17, 17, DOMAIN, 0);
        boolean[] visited = new boolean[17 * 17];
        var samples = new SingleLevelSamples((x, z) -> x == 68 && z == 88 ? 60 : 42);
        int blocked = 8 * 17 + 2;
        visited[blocked] = true;
        assertFalse(samples.leaks(List.of(blocked), 4, visited, window, 60));
        int outlet = 9 * 17 + 2;
        visited[outlet] = true;
        for (int wave = 2; wave < 25; wave++) {
            assertFalse(samples.leaks(List.of(outlet), 4, visited, window, 60));
        }
        assertTrue(samples.leaks(List.of(outlet), 4, visited, window, 60));
        assertEquals(60, samples.height(68, 88));
        var counts = new LakeLevelTrials.Counts();
        samples.report(counts);
        assertEquals(2, counts.probeRounds);
        assertEquals(1, counts.earlyLeaks);
        assertEquals(1, counts.reusedColumns);
    }

    @Test void startupFloodSchedulesAllTargetsAfterNarrowAndEmptyWaves() throws Exception {
        var samples = new SingleLevelSamples((x, z) -> 42);
        for (int i = 0; i < 12; i++) samples.leaks(List.of(), 0, null, null, 60);
        var calls = new java.util.concurrent.atomic.AtomicIntegerArray(2670);
        var task = new java.util.concurrent.FutureTask<Void>(() -> {
            samples.sampleWave(0, calls::incrementAndGet);
            samples.sampleWave(1, calls::incrementAndGet);
            samples.sampleWave(calls.length() - 1, i -> calls.incrementAndGet(i + 1));
            return null;
        });
        new Thread(task, "Streams-Startup-Prewarm-test").start();
        task.get();
        for (int i = 0; i < calls.length(); i++) assertEquals(1, calls.get(i));
        var counts = new LakeLevelTrials.Counts();
        samples.report(counts);
        assertTrue(counts.waveQueueNanos >= 0 && counts.waveRunNanos >= 0);
    }

    @Test void sentinelColumnsCannotCertifyAnEarlyLeak() {
        var grid = grid((x, z) -> 42);
        var pool = cells(grid, 96, 96, 31);
        for (double sentinel : new double[]{Double.NaN, -1000, -1001}) {
            TerrainSampler terrain = (x, z) -> {
                int distance = Math.max(Math.abs(x - 96), Math.abs(z - 96));
                if (distance >= 54) return 72;
                return distance >= 45 ? sentinel : 44;
            };
            var counts = new LakeLevelTrials.Counts();
            double[] expectedStats = {7, 3}, actualStats = {7, 3};
            var expected = FineLakeRefiner.refine(pool, 60, terrain, grid, DOMAIN, 0,
                    expectedStats, new TouchedCellMask(grid.size()), new long[8]);
            var actual = FineLakeRefiner.refineSingleLevel(pool, 60, terrain, grid, DOMAIN, 0,
                    actualStats, new TouchedCellMask(grid.size()), new long[8], counts);
            assertNotNull(expected);
            compareLake(expected, actual);
            assertArrayEquals(expectedStats, actualStats);
            assertEquals(1, counts.leakChecks);
            assertEquals(0, counts.earlyLeaks);
        }
    }

    @Test void blockedOutflowKeepsOtherEntrancesAndReusesTheProbedColumns() {
        var grid = grid((x, z) -> 42);
        var pool = cells(grid, 96, 96, 31);
        // 临界水位的细脊只占三格步距的中间一列，目标低地仍允许从侧方进入。
        var counts = new LakeLevelTrials.Counts();
        for (int offset = 0; offset < 6; offset++) {
            int ridge = 143 + offset;
            TerrainSampler terrain = (x, z) -> {
                if (x == ridge && z % 9 != 0) return 60;
                if (Math.abs(x - 96) > 54 || Math.abs(z - 96) > 54) return 72;
                return 44 + (x + z * 7) % 23 / 27.0;
            };
            var before = new CachingTerrainSampler(terrain, 0);
            var after = new CachingTerrainSampler(terrain, 0);
            double[] expectedStats = {7, 3}, actualStats = {7, 3};
            Lake expected = FineLakeRefiner.refine(pool, 60, before, grid, DOMAIN, 0,
                    expectedStats, new TouchedCellMask(grid.size()), new long[8]);
            Lake actual = FineLakeRefiner.refineSingleLevel(pool, 60, after, grid, DOMAIN, 0,
                    actualStats, new TouchedCellMask(grid.size()), new long[8], counts);
            assertNotNull(expected);
            compareLake(expected, actual);
            assertArrayEquals(expectedStats, actualStats);
            assertTrue(after.stats().computations() <= before.stats().computations());
        }
        assertEquals(6, counts.leakChecks);
        assertEquals(0, counts.earlyLeaks);
        assertTrue(counts.reusedColumns > 0);
    }

    static LowResGrid grid(TerrainSampler sampler) {
        return new LowResGrid(DOMAIN, sampler, StreamsConfig.defaults(12, 1, 192, 0, 0));
    }

    static TerrainSampler bowl(int cx, int cz, int radius) {
        return (x, z) -> (long)(x - cx) * (x - cx) + (long)(z - cz) * (z - cz) < radius * radius ? 48 : 75;
    }

    static ArrayList<Integer> cells(LowResGrid grid, int cx, int cz, int radius) {
        var result = new ArrayList<Integer>();
        for (int z = 0; z < grid.nz; z++) for (int x = 0; x < grid.nx; x++)
            if (Math.abs(grid.worldX(x) - cx) <= radius && Math.abs(grid.worldZ(z) - cz) <= radius)
                result.add(grid.idx(x, z));
        assertFalse(result.isEmpty());
        return result;
    }

    private static Lake compare(List<Integer> cells, int level, TerrainSampler sampler, LowResGrid grid, double margin) {
        double[] oldStats = { 7, 3 }, newStats = { 7, 3 };
        Lake expected = FrozenFineLakeRefiner.refine(cells, level, sampler, grid, DOMAIN, margin,
                oldStats, new boolean[grid.size()], new long[8]);
        Lake actual = FineLakeRefiner.refine(cells, level, sampler, grid, DOMAIN, margin,
                newStats, new TouchedCellMask(grid.size()), new long[8]);
        assertArrayEquals(oldStats, newStats);
        compareLake(expected, actual);
        return actual;
    }

    private static void compareLake(Lake expected, Lake actual) {
        if (expected == null) assertNull(actual);
        else {
            assertNotNull(actual);
            assertEquals(expected.level(), actual.level()); assertEquals(expected.digDepth(), actual.digDepth());
            assertEquals(expected.spacing(), actual.spacing());
            assertEquals(expected.cellMinX(), actual.cellMinX()); assertEquals(expected.cellMinZ(), actual.cellMinZ());
            assertEquals(expected.cellsWide(), actual.cellsWide()); assertEquals(expected.cellsHigh(), actual.cellsHigh());
            assertArrayEquals(expected.mask(), actual.mask());
        }
    }
}
