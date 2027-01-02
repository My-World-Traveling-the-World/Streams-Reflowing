/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.core.grid;

import dev.streamsreflowing.compat.streamscontrol.StreamsSamplerModeController;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateDomain;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;

public final class LowResGrid {
    public final int nx;
    public final int nz;
    public final int spacing;
    public final int originX;
    public final int originZ;
    private final double[] a;
    private final boolean[] b;
    private static final int c = Math.max(1, Runtime.getRuntime().availableProcessors() - 2);
    private static final AtomicLong d = new AtomicLong();
    private static final ThreadPoolExecutor e = new ThreadPoolExecutor(c, c, 0L, TimeUnit.MILLISECONDS, new PriorityBlockingQueue<Runnable>(), runnable -> {
        Thread thread = new Thread(runnable, "streamsreflowing-sampler");
        thread.setDaemon(true);
        thread.setPriority(1);
        return thread;
    });
    private static final int PARALLEL_CELLS = 4096;
    // 不规则板边只给采样池提交有效列，短批次间仍能插入有逐圈依赖的长洪泛。
    private static final int GRID_BATCHES_PER_WORKER = 4;
    // 单圈最多提前四块粗格的任务量。排在窗口之前的行带即使连续遇到新洪泛也会先执行。
    private static final int FLOOD_ADVANCE_PER_WORKER = 4 * GRID_BATCHES_PER_WORKER;
    private static final AtomicInteger g = new AtomicInteger();
    private static volatile int[] h = new int[0];
    private static final int MAX_PREFETCH_BANDS = 64;
    private static final ThreadLocal<BuildFocus> BUILD_FOCUS = new ThreadLocal<>();
    private record BuildFocus(int x, int z, PlateSource source) {
        boolean background() {
            return source.kind() == PlateSource.Kind.PREFETCH
                    || source == PlateSource.PLAN_API && !StreamsSamplerModeController.isInitialGeneration();
        }

        // 用有限的提前量给视野和前瞻让路，持续移动时旧任务也能轮到。
        int advance() {
            return switch (source) {
                case PLAYER_VIEW, TELEPORT -> 2 * MAX_PREFETCH_BANDS;
                case PLAN_API -> MAX_PREFETCH_BANDS + MAX_PREFETCH_BANDS / 2;
                case LOOKAHEAD, PORTAL -> MAX_PREFETCH_BANDS;
                default -> 0;
            };
        }
    }
    private static final double j = 8.0;
    private static final double k = 1.0;
    private long[] l;
    private int oceanColumns;
    private int cachedColumns;
    private int sampledColumns = -1;
    private long queueNanos;
    private long runNanos;

    public static void setBackgroundThrottle(int n) {
        if (g.get() > 0) {
            LowResGrid.a(c);
            return;
        }
        LowResGrid.a(n >= 4 ? c : (n == 3 ? Math.max(2, c * 3 / 4) : (n == 2 ? Math.max(2, c / 3) : (n == 1 ? Math.max(2, c / 5) : 1))));
    }

    /**
     * 登记一个「紧急等待者」：调用方即将阻塞等待某个 plate，这段时间 sampler 池可按满宽跑。
     *
     * <p>返回本次是否真的计了数。prefetch 线程不计数（它自己就是被让路的对象），因此
     * 调用方必须据此决定 finally 里要不要调 {@link #urgentWaiterDone()}。否则计数器会单向
     * 漂负，{@code g > 0} 恒假，依赖它的让路逻辑与配额快路径会静默失效。
     */
    public static boolean noteUrgentWaiter() {
        String caller = Thread.currentThread().getName();
        if (caller.startsWith("streamsreflowing-prefetch") || caller.startsWith("Streams-Runtime-Prewarm-")) {
            return false;
        }
        g.incrementAndGet();
        LowResGrid.a(c);
        return true;
    }

    public static void urgentWaiterDone() {
        g.decrementAndGet();
    }

    public static int urgentWaiterCount() {
        return g.get();
    }

    public static void setFocusPoints(int[] nArray) {
        h = nArray != null ? nArray : new int[]{};
    }

    private static long a(int n, int n2) {
        int[] nArray = h;
        long l = Long.MAX_VALUE;
        int n3 = 0;
        while (n3 + 1 < nArray.length) {
            long l2 = nArray[n3] - n;
            long l3 = nArray[n3 + 1] - n2;
            long l4 = l2 * l2 + l3 * l3;
            if (l4 < l) {
                l = l4;
            }
            n3 += 2;
        }
        return l;
    }

    public static void enterBuildFocus(int x, int z, PlateSource source) {
        BUILD_FOCUS.set(new BuildFocus(x, z, source));
    }

    public static void exitBuildFocus() {
        BUILD_FOCUS.remove();
    }

    public static int samplerWidth() {
        return e.getCorePoolSize();
    }

    public static int samplerFullWidth() {
        return c;
    }

    private static void a(int n) {
        // 多个建板者和运行期调节共用线程池，core/max 必须作为一组更新。
        synchronized (e) {
            if (e.getCorePoolSize() == n && e.getMaximumPoolSize() == n) {
                return;
            }
            if (n >= e.getMaximumPoolSize()) {
                e.setMaximumPoolSize(n);
                e.setCorePoolSize(n);
            } else {
                e.setCorePoolSize(n);
                e.setMaximumPoolSize(n);
            }
        }
    }

    public LowResGrid(PlateDomain plateDomain, TerrainSampler terrainSampler, StreamsConfig streamsConfig) {
        this.spacing = streamsConfig.gridSpacing();
        this.originX = plateDomain.minX;
        this.originZ = plateDomain.minZ;
        this.nx = Math.max(1, (plateDomain.maxX - plateDomain.minX) / this.spacing + 1);
        this.nz = Math.max(1, (plateDomain.maxZ - plateDomain.minZ) / this.spacing + 1);
        this.a = new double[this.nx * this.nz];
        this.b = new boolean[this.nx * this.nz];
        int n = Math.max(this.spacing, streamsConfig.terrainSampleSpacing());
        if (n > this.spacing) {
            this.a(plateDomain, terrainSampler, streamsConfig, n);
        } else if (terrainSampler.batchCapable()) {
            this.a(plateDomain, terrainSampler, streamsConfig);
        } else if (this.nx * this.nz >= PARALLEL_CELLS) {
            this.b(plateDomain, terrainSampler, streamsConfig);
        } else {
            this.a(0, this.nz, plateDomain, terrainSampler, streamsConfig);
        }
    }

    /** 以下统计只计普通 CPU 粗格，其他路径以 -1 表示未走该分支。 */
    public int sampledColumns() { return sampledColumns; }
    public int oceanColumns() { return oceanColumns; }
    public int cachedColumns() { return cachedColumns; }
    public long queueMillis() { return TimeUnit.NANOSECONDS.toMillis(queueNanos); }
    public long runMillis() { return TimeUnit.NANOSECONDS.toMillis(runNanos); }

    private static boolean inside(PlateDomain domain, int x, int z, double margin) {
        // 到边界的距离非负。零留白时无需再遍历一遍九个种子并开方。
        return domain.contains(x, z) && (margin <= 0 || domain.borderDistance(x, z) >= margin);
    }

    private void a(PlateDomain plateDomain, TerrainSampler terrainSampler, StreamsConfig streamsConfig) {
        int n;
        int[] nArray = new int[this.nx * this.nz];
        int[] nArray2 = new int[this.nx * this.nz];
        int[] nArray3 = new int[this.nx * this.nz];
        int n2 = 0;
        for (int i = 0; i < this.nz; ++i) {
            for (n = 0; n < this.nx; ++n) {
                boolean bl;
                int n3 = this.worldX(n);
                int n4 = this.worldZ(i);
                int n5 = this.idx(n, i);
                this.b[n5] = bl = inside(plateDomain, n3, n4, streamsConfig.borderMargin());
                if (!bl) continue;
                nArray[n2] = n3;
                nArray2[n2] = n4;
                nArray3[n2] = n5;
                ++n2;
            }
        }
        double[] dArray = new double[n2];
        terrainSampler.heightsBatch(nArray, nArray2, dArray, n2);
        for (n = 0; n < n2; ++n) {
            this.a[nArray3[n]] = dArray[n];
        }
    }

    private void a(int n, int n2, PlateDomain plateDomain, TerrainSampler terrainSampler, StreamsConfig streamsConfig) {
        for (int i = n; i < n2; ++i) {
            for (int j = 0; j < this.nx; ++j) {
                boolean bl;
                int n3 = this.worldX(j);
                int n4 = this.worldZ(i);
                int n5 = this.idx(j, i);
                this.b[n5] = bl = inside(plateDomain, n3, n4, streamsConfig.borderMargin());
                if (!bl) continue;
                this.a[n5] = terrainSampler.height(n3, n4);
            }
        }
    }

    private void b(PlateDomain plateDomain, TerrainSampler terrainSampler, StreamsConfig streamsConfig) {
        LowResGrid.a(this.nz, (n, n2) -> this.a(n, n2, plateDomain, terrainSampler, streamsConfig));
    }

    private void a(PlateDomain domain, TerrainSampler sampler, StreamsConfig config, int step) {
        int startX = Math.floorDiv(originX, step) * step;
        int startZ = Math.floorDiv(originZ, step) * step;
        int width = (worldX(nx - 1) - startX) / step + 2;
        int height = (worldZ(nz - 1) - startZ) / step + 2;
        double[] samples = new double[width * height];
        boolean[] required = new boolean[samples.length];
        // 建板线程完成掩码与插值，避免两次在取高长队后面等待纯算术任务。
        for (int row = 0; row < nz; row++) {
            int z = worldZ(row);
            int sampleRow = (z - startZ) / step * width;
            for (int col = 0; col < nx; col++) {
                int x = worldX(col);
                int cell = idx(col, row);
                if (!inside(domain, x, z, config.borderMargin())) continue;
                b[cell] = true;
                int corner = sampleRow + (x - startX) / step;
                required[corner] = required[corner + 1] = true;
                required[corner + width] = required[corner + width + 1] = true;
            }
        }
        if (sampler.useHybridGridFill()) {
            this.a(sampler, config, step, startX, startZ, width, height, samples, required);
        } else {
            boolean batch = sampler.batchCapable();
            int[] columns = new int[required.length];
            int count = 0;
            for (int i = 0; i < required.length; i++) {
                if (!required[i]) continue;
                // 批采样按原顺序提交全部角点。普通 CPU 路径只让未知的列进入采样池。
                if (!batch) {
                    double known = sampler.knownGridHeight(startX + i % width * step, startZ + i / width * step);
                    if (!Double.isNaN(known)) {
                        samples[i] = known;
                        if (known == TerrainSampler.OCEAN_SKIP_HEIGHT) oceanColumns++;
                        else cachedColumns++;
                        continue;
                    }
                }
                columns[count++] = i;
            }
            if (batch) {
                int[] xs = new int[count];
                int[] zs = new int[count];
                double[] values = new double[count];
                for (int i = 0; i < count; i++) {
                    xs[i] = startX + columns[i] % width * step;
                    zs[i] = startZ + columns[i] / width * step;
                }
                sampler.heightsBatch(xs, zs, values, count);
                for (int i = 0; i < count; i++) samples[columns[i]] = values[i];
            } else {
                sampleColumns(sampler, step, startX, startZ, width, columns, count, samples);
            }
        }
        for (int row = 0; row < nz; row++) {
            int offsetZ = worldZ(row) - startZ;
            int sampleRow = offsetZ / step * width;
            double fz = (double) (offsetZ % step) / step;
            for (int col = 0; col < nx; col++) {
                int cell = idx(col, row);
                if (!b[cell]) continue;
                int offsetX = worldX(col) - startX;
                int corner = sampleRow + offsetX / step;
                double fx = (double) (offsetX % step) / step;
                a[cell] = a(samples[corner], samples[corner + 1],
                        samples[corner + width], samples[corner + width + 1], fx, fz);
            }
        }
    }

    private void sampleColumns(TerrainSampler sampler, int step, int startX, int startZ, int width,
                               int[] columns, int count, double[] samples) {
        sampledColumns = count;
        if (count == 0) return;
        // 以实际列数分配短批次，避免最后几个采样者独自承担一整行陆地。
        var firstStart = new AtomicLong();
        long submitted = System.nanoTime();
        runBands(count, (from, to) -> {
            firstStart.compareAndSet(0, System.nanoTime());
            for (int index = from; index < to; index++) {
                int corner = columns[index];
                samples[corner] = sampler.sampleGridHeight(
                        startX + corner % width * step, startZ + corner / width * step);
            }
        }, false, GRID_BATCHES_PER_WORKER);
        queueNanos = firstStart.get() - submitted;
        runNanos = System.nanoTime() - firstStart.get();
    }

    private void a(TerrainSampler terrainSampler, StreamsConfig streamsConfig, int n, int n2, int n3, int n4, int n7, double[] dArray, boolean[] blArray) {
        int n10 = Math.floorDiv(n2, n);
        int n11 = Math.floorDiv(n3, n);
        boolean[] blArray2 = new boolean[n4 * n7];
        for (int i = 0; i < n7; ++i) {
            boolean bl = (n11 + i & 1) == 0;
            for (int j = 0; j < n4; ++j) {
                int n12 = j + i * n4;
                if (!blArray[n12]) continue;
                if (bl && (n10 + j & 1) == 0) {
                    blArray2[n12] = true;
                    continue;
                }
                int n13 = (n10 + j & 1) == 0 ? j : j - 1;
                int n14 = bl ? i : i - 1;
                for (int k = 0; k <= 2; k += 2) {
                    for (int i2 = 0; i2 <= 2; i2 += 2) {
                        int n15 = n13 + i2;
                        int n16 = n14 + k;
                        if (n15 < 0 || n15 >= n4 || n16 < 0 || n16 >= n7) continue;
                        blArray2[n15 + n16 * n4] = true;
                    }
                }
            }
        }
        LowResGrid.a(n7, (n5, n6) -> {
            for (int i = n5; i < n6; ++i) {
                int wv = n3 + i * n;
                for (int j = 0; j < n4; ++j) {
                    int n8 = j + i * n4;
                    if (!blArray2[n8]) continue;
                    dArray[n8] = terrainSampler.height(n2 + j * n, wv);
                }
            }
        });
        double[] dArray2 = new double[n4 * n7];
        LowResGrid.a(n7, (n5, n6) -> {
            for (int i = n5; i < n6; ++i) {
                int wy = n3 + i * n;
                for (int j = 0; j < n4; ++j) {
                    int n8 = j + i * n4;
                    if (!blArray[n8] && !blArray2[n8]) continue;
                    // 估计值只用于校正插值，覆盖精确锚点会把整块高度偏移。
                    dArray2[n8] = terrainSampler.estimate(n2 + j * n, wy);
                }
            }
        });
        double d = (double)streamsConfig.seaLevel() + 8.0;
        LowResGrid.a(n7, (n8, n9) -> {
            for (int i = n8; i < n9; ++i) {
                boolean bl = (n11 + i & 1) == 0;
                int wr = n3 + i * n;
                for (int j = 0; j < n4; ++j) {
                    int wc = j + i * n4;
                    if (!blArray[wc] || blArray2[wc]) continue;
                    int n12 = n2 + j * n;
                    // 锚点奇偶按 X 网格坐标决定，不能取这一行的世界 Z。
                    int n13 = (n10 + j & 1) == 0 ? j : j - 1;
                    int n14 = bl ? i : i - 1;
                    dArray[wc] = LowResGrid.a(terrainSampler, dArray, dArray2, n4, n7, n13, n14, j, i, n12, wr, d);
                }
            }
        });
    }

    private static double a(TerrainSampler terrainSampler, double[] dArray, double[] dArray2, int n, int n2, int n3, int n4, int n5, int n6, int n7, int n8, double d) {
        double d2;
        if (n3 < 0 || n4 < 0 || n3 + 2 >= n || n4 + 2 >= n2) {
            return terrainSampler.height(n7, n8);
        }
        int n9 = n3 + n4 * n;
        int n10 = n9 + 2;
        int n11 = n9 + 2 * n;
        int n12 = n11 + 2;
        double d3 = dArray[n9];
        double d4 = dArray[n10];
        double d5 = dArray[n11];
        double d6 = dArray[n12];
        if (d3 == TerrainSampler.OCEAN_SKIP_HEIGHT || d4 == TerrainSampler.OCEAN_SKIP_HEIGHT
                || d5 == TerrainSampler.OCEAN_SKIP_HEIGHT || d6 == TerrainSampler.OCEAN_SKIP_HEIGHT) {
            return terrainSampler.height(n7, n8);
        }
        double d7 = (double)(n5 - n3) / 2.0;
        double d8 = (double)(n6 - n4) / 2.0;
        double d9 = dArray2[n9];
        double d10 = dArray2[n10];
        double d11 = dArray2[n11];
        double d12 = dArray2[n12];
        double d13 = dArray2[n5 + n6 * n];
        double d14 = Math.min(Math.min(d9, d10), Math.min(d11, d12));
        double d15 = Math.max(Math.max(d9, d10), Math.max(d11, d12));
        if (d13 > d15 + 1.0 || d13 < d14 - 1.0) {
            return terrainSampler.height(n7, n8);
        }
        double d16 = LowResGrid.a(d3, d4, d5, d6, d7, d8);
        double d17 = d16 + (d13 - (d2 = LowResGrid.a(d9, d10, d11, d12, d7, d8)));
        if (d17 <= d || d16 <= d) {
            return terrainSampler.height(n7, n8);
        }
        return d17;
    }

    private static double a(double d, double d2, double d3, double d4, double d5, double d6) {
        double d7 = d + (d2 - d) * d5;
        double d8 = d3 + (d4 - d3) * d5;
        return d7 + (d8 - d7) * d6;
    }

    private static void a(int n, RowBand rowBand) {
        runBands(n, rowBand, false, 1);
    }

    private static void runBands(int n, RowBand rowBand, boolean prioritizeAtStartup, int batchesPerWorker) {
        if (n <= 0) {
            return;
        }
        if (Thread.currentThread().getName().startsWith("streamsreflowing-sampler")) {
            rowBand.run(0, n);
            return;
        }
        // 切分粒度跟随「当前 sampler 池的实际宽度」，不能写死硬件核数常量 c（= cores - 2）。
        // 预热结束后池宽常被压到 1~2，此时若仍切 min(c, n) 份，就是 N 份工作串行挤 1~2 个
        // 线程，白付队列与闩锁开销。上限仍用 c（满宽），下限 1，再按行数 n 收口。
        int poolWidth = Math.min(c, LowResGrid.samplerWidth());
        int workers = Math.min(poolWidth, n);
        var focus = BUILD_FOCUS.get();
        // 降至单线程时，运行期各建板者仍共用这一个采样者，包括只剩一列的短批次。
        if (workers <= 1 && (focus == null || focus.source() == PlateSource.STARTUP)) {
            rowBand.run(0, n);
            return;
        }
        int stride = Math.ceilDiv(n, workers * batchesPerWorker);
        boolean background = focus != null && focus.background();
        int advance;
        if (background) {
            // 河链和跨岸校正的单项工作量差异很大，不能随整板段数扩大单批。
            int limit = focus.source() == PlateSource.PLAN_API ? Math.max(8, Math.ceilDiv(n, MAX_PREFETCH_BANDS)) : 8;
            stride = Math.min(stride, limit);
            advance = focus.advance();
        } else {
            advance = prioritizeAtStartup && Thread.currentThread().getName().startsWith("Streams-Startup-Prewarm-")
                    ? poolWidth * FLOOD_ADVANCE_PER_WORKER : 0;
            LowResGrid.a(c);
        }
        // 后台各板只提前两轮。传送后按新位置提交剩余行带，已入队的排序键保持固定。
        // 已开工的旧板可能有区块等待，仍由原建板者完成并发布。
        int window = background ? workers * 2 : Math.ceilDiv(n, stride);
        for (int start = 0; start < n; ) {
            long distance = focus == null ? Long.MAX_VALUE : a(focus.x(), focus.z());
            int count = Math.min(window, Math.ceilDiv(n - start, stride));
            start = runWindow(rowBand, start, n, stride, count, background, distance, advance);
        }
    }

    private static int runWindow(RowBand rowBand, int start, int n, int stride, int count,
                                 boolean background, long distance, int advance) {
        CountDownLatch done = new CountDownLatch(count);
        var failure = new AtomicReference<Throwable>();
        for (int band = 0; band < count; band++) {
            int from = start;
            int to = from + Math.min(stride, n - from);
            var task = new PrioritizedTask(background ? 1 : 0, distance, d.getAndIncrement(), advance, () -> {
                try {
                    rowBand.run(from, to);
                } catch (Throwable cause) {
                    failure.compareAndSet(null, cause);
                } finally {
                    done.countDown();
                }
            });
            try {
                e.execute(task);
            } catch (RejectedExecutionException rejected) {
                // 只接管未入队的这一段，已入队的列仍要等原任务完成。
                task.run();
            }
            start = to;
        }
        try {
            done.await();
        }
        catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("interrupted during parallel terrain sampling", interruptedException);
        }
        Throwable throwable = failure.get();
        if (throwable != null) {
            throw new RuntimeException("parallel terrain sampling failed", throwable);
        }
        return start;
    }

    public static void parallelFor(int n3, IntConsumer intConsumer) {
        LowResGrid.a(n3, (n, n2) -> {
            for (int i = n; i < n2; ++i) {
                intConsumer.accept(i);
            }
        });
    }

    /** 同一圈的高岸只查一次，过水要继续查两列，任务耗时差异大。空闲采样者逐组领取，仍在本圈全部完成后提交。 */
    public static void parallelForUneven(int groups, IntConsumer sample) {
        parallelForUneven(groups, sample, false);
    }

    public static void parallelForUneven(int groups, IntConsumer sample, boolean prioritizeAtStartup) {
        int workers = Math.min(groups, samplerWidth());
        var focus = BUILD_FOCUS.get();
        // 后台大板按短批次归还采样者，避免单次领工一直占到整板结束。
        if (workers <= 1 || focus != null && focus.background()) {
            parallelFor(groups, sample);
            return;
        }
        AtomicInteger next = new AtomicInteger();
        runBands(workers, (from, to) -> {
            for (int group = next.getAndIncrement(); group < groups; group = next.getAndIncrement()) {
                sample.accept(group);
            }
        }, prioritizeAtStartup, 1);
    }

    public int worldX(int n) {
        return this.originX + n * this.spacing;
    }

    public int worldZ(int n) {
        return this.originZ + n * this.spacing;
    }

    public int idx(int n, int n2) {
        return n + n2 * this.nx;
    }

    public int gi(int n) {
        return n % this.nx;
    }

    public int gj(int n) {
        return n / this.nx;
    }

    public boolean valid(int n, int n2) {
        return n >= 0 && n < this.nx && n2 >= 0 && n2 < this.nz;
    }

    public double height(int n) {
        return this.a[n];
    }

    public void overrideHeight(int n, double d) {
        this.a[n] = d;
    }

    public void markRiverOutlet(int n) {
        if (this.l == null) {
            this.l = new long[this.size() + 63 >>> 6];
        }
        int n2 = n >>> 6;
        this.l[n2] = this.l[n2] | 1L << (n & 0x3F);
    }

    public boolean riverOutlet(int n) {
        return this.l != null && (this.l[n >>> 6] & 1L << (n & 0x3F)) != 0L;
    }

    public boolean inDomain(int n) {
        return this.b[n];
    }

    public int size() {
        return this.nx * this.nz;
    }

    @FunctionalInterface
    private static interface RowBand {
        public void run(int var1, int var2);
    }

    private static final class PrioritizedTask implements Comparable<PrioritizedTask>, Runnable {
        private final int priority;
        private final long distance;
        private final long sequence;
        private final long order;
        private final Runnable task;

        PrioritizedTask(int priority, long distance, long sequence, int advance, Runnable task) {
            this.priority = priority;
            this.distance = distance;
            this.sequence = sequence;
            this.order = sequence - advance;
            this.task = task;
        }

        @Override
        public void run() {
            task.run();
        }

        @Override
        public int compareTo(PrioritizedTask other) {
            int result = Integer.compare(priority, other.priority);
            // 后台每 16 个行带内按距离排，跨窗口按有限提前后的次序排，远板不会一直被新任务插队。
            if (result == 0 && priority == 1) result = Long.compare(order >> 4, other.order >> 4);
            if (result == 0) result = Long.compare(distance, other.distance);
            if (result == 0) result = Long.compare(order, other.order);
            return result != 0 ? result : Long.compare(sequence, other.sequence);
        }
    }
}

