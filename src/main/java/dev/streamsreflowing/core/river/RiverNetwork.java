/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.Lake;
import dev.streamsreflowing.core.river.NearestRiverIndex;
import dev.streamsreflowing.core.river.RiverSample;
import dev.streamsreflowing.core.river.RiverSegment;
import java.util.List;

public final class RiverNetwork {
    public static final int NO_LAKE = Integer.MIN_VALUE;
    private final Object identity = new Object();
    private final PlateKey a;
    private final List<RiverSegment> b;
    private final NearestRiverIndex c;
    private final List<Lake> d;
    private final long estimatedHeapBytes;

    public RiverNetwork(PlateKey plateKey, List<RiverSegment> list, NearestRiverIndex nearestRiverIndex, List<Lake> list2) {
        this.a = plateKey;
        this.b = list;
        this.c = nearestRiverIndex;
        this.d = list2;
        // 按压缩对象指针估算河段和湖泊。索引及位表直接用数组长度，诊断时无需重扫。
        long bytes = 256L + 84L * list.size();
        if (nearestRiverIndex != null) bytes += 512L + nearestRiverIndex.arrayBytes();
        for (Lake lake : list2) bytes += 68L + (long) Long.BYTES * lake.mask().length;
        this.estimatedHeapBytes = bytes;
    }

    public long estimatedHeapBytes() { return estimatedHeapBytes; }

    public PlateKey key() {
        return this.a;
    }

    /** 列缓存只需区分河网实例，同一板块重新装载后分配新身份。 */
    public Object cacheIdentity() {
        return identity;
    }

    public List<RiverSegment> segments() {
        return this.b;
    }

    public int segmentCount() {
        return this.b.size();
    }

    public List<Lake> lakes() {
        return this.d;
    }

    public RiverSample sample(double d, double d2, double d3) {
        return this.c.nearest(d, d2, d3);
    }

    public RiverSample sampleTiered(double d, double d2, double d3) {
        return this.c.nearestTiered(d, d2, d3);
    }

    public RiverSample sampleChannel(double x, double z, double radius) {
        return this.c.nearestChannel(x, z, radius);
    }

    public RiverSample sampleCoveringForeign(double d, double d2, double d3, int n) {
        return this.c.nearestCoveringForeign(d, d2, d3, n);
    }

    public boolean corridorTouchesBox(double d, double d2, double d3, double d4) {
        return this.c.anyCorridorTouchesBox(d, d2, d3, d4);
    }

    /** 区块早筛只需要知道是否有覆盖，不必为每个候选分配样本。 */
    public boolean corridorWithin(double x, double z, double radius, double padding) {
        return c.anyCorridorWithin(x, z, radius, padding);
    }

    public boolean inAnyChannel(double d, double d2, double d3) {
        return this.c.inAnyChannel(d, d2, d3);
    }

    public double lowerNeighborGrade(double d, double d2, double d3, int n, double d4, double d5) {
        return this.c.lowerNeighborGrade(d, d2, d3, n, d4, d5);
    }

    public Lake lakeAt(int n, int n2) {
        for (Lake lake : this.d) {
            if (!lake.covers(n, n2)) continue;
            return lake;
        }
        return null;
    }

    public int lakeLevelAt(int n, int n2) {
        Lake lake = this.lakeAt(n, n2);
        return lake == null ? Integer.MIN_VALUE : lake.level();
    }

    public Lake lakeNear(int n, int n2, int n3) {
        Lake lake = null;
        for (Lake lake2 : this.d) {
            if (!lake2.coversWithin(n, n2, n3) || lake != null && lake2.level() >= lake.level()) continue;
            lake = lake2;
        }
        return lake;
    }
}

