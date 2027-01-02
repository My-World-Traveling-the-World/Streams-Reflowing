/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.river.RiverSample;
import dev.streamsreflowing.core.river.RiverSegment;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

public final class NearestRiverIndex {
    private static final double a = 16.0;
    private static final double b = 4.0;
    private static final double c = 6.0;
    private static final double d = 6.0;
    private static final double e = 64.0;
    private final List<RiverSegment> f;
    private final double[] g;
    private final double[] h;
    private final double[] i;
    private final double[] j;
    private final double[] k;
    private final double[] l;
    private final double[] m;
    private final double[] n;
    private final double[] o;
    private final double[] p;
    private final double[] q;
    private final double[] r;
    private final double s;
    private final boolean[] t;
    private final double[] u;
    private final boolean[] v;
    private final double[] w;
    private final int[] x;
    private final int y;
    // 同一段跨多个桶，大部分板的本地编号只需 16 位。超出无符号范围时保留 int。
    private final char[] narrowIds;
    private final int[] wideIds;
    private final Object queryIdentity = new Object();
    private final int[] ab;
    private final int ac;
    private final int ad;
    private final int ae;
    private final int af;
    private static final ThreadLocal<TieredCand[]> A = ThreadLocal.withInitial(() -> {
        TieredCand[] tieredCandArray = new TieredCand[64];
        for (int i = 0; i < tieredCandArray.length; ++i) {
            tieredCandArray[i] = new TieredCand();
        }
        return tieredCandArray;
    });
    private static final ThreadLocal<int[]> B = ThreadLocal.withInitial(() -> new int[1]);
    private static final ThreadLocal<long[]> C = ThreadLocal.withInitial(() -> new long[1]);
    private static final ThreadLocal<RiverCandidateCollector> D = ThreadLocal.withInitial(RiverCandidateCollector::new);

    /** 常驻索引的数组载荷。河段对象由 RiverNetwork 单独计入。 */
    long arrayBytes() {
        long segmentArrays = (14L * Double.BYTES + Integer.BYTES + 2) * x.length;
        long ids = narrowIds == null ? (long) Integer.BYTES * wideIds.length
                : (long) Character.BYTES * narrowIds.length;
        return segmentArrays + ids + (long) Integer.BYTES * ab.length;
    }

    public NearestRiverIndex(List<RiverSegment> list, double d, int n, double d2) {
        int n2;
        RiverSegment riverSegment;
        int n3;
        int n4;
        this.f = list;
        this.y = Math.max(1, n);
        this.s = d2;
        int n21 = Integer.MAX_VALUE;
        int n22 = Integer.MAX_VALUE;
        int n23 = Integer.MIN_VALUE;
        int n24 = Integer.MIN_VALUE;
        for (n4 = 0; n4 < list.size(); ++n4) {
            RiverSegment riverSegment2 = list.get(n4);
            int n5 = this.a(riverSegment2.minX() - d);
            int n6 = this.a(riverSegment2.maxX() + d);
            int n7 = this.b(riverSegment2.minZ() - d);
            int n8 = this.b(riverSegment2.maxZ() + d);
            if (n5 < n21) {
                n21 = n5;
            }
            if (n6 > n23) {
                n23 = n6;
            }
            if (n7 < n22) {
                n22 = n7;
            }
            if (n8 > n24) {
                n24 = n8;
            }
        }
        int n25 = n23 < n21 ? 0 : (n23 - n21 + 1) * (n24 - n22 + 1);
        this.ac = n25 == 0 ? 0 : n21;
        this.ad = n25 == 0 ? 0 : n22;
        this.ae = n25 == 0 ? 0 : n23 - n21 + 1;
        this.af = n25 == 0 ? 0 : n24 - n22 + 1;
        this.ab = new int[n25 + 1];
        for (n4 = 0; n4 < list.size(); ++n4) {
            RiverSegment riverSegment2 = list.get(n4);
            int n5 = this.a(riverSegment2.minX() - d);
            int n6 = this.a(riverSegment2.maxX() + d);
            int n7 = this.b(riverSegment2.minZ() - d);
            int n8 = this.b(riverSegment2.maxZ() + d);
            for (int i = n5; i <= n6; ++i) {
                int n9 = i - this.ac;
                for (int j = n7; j <= n8; ++j) {
                    int n10 = n9 + this.ae * (j - this.ad) + 1;
                    this.ab[n10] = this.ab[n10] + 1;
                }
            }
        }
        for (int i = 1; i <= n25; ++i) {
            this.ab[i] = this.ab[i] + this.ab[i - 1];
        }
        int entries = this.ab[n25];
        boolean narrow = list.size() <= Character.MAX_VALUE + 1;
        this.narrowIds = narrow ? new char[entries] : null;
        this.wideIds = narrow ? null : new int[entries];
        for (n4 = 0; n4 < list.size(); ++n4) {
            RiverSegment riverSegment2 = list.get(n4);
            int n5 = this.a(riverSegment2.minX() - d);
            int n6 = this.a(riverSegment2.maxX() + d);
            int n7 = this.b(riverSegment2.minZ() - d);
            int n8 = this.b(riverSegment2.maxZ() + d);
            for (int i = n5; i <= n6; ++i) {
                int n9 = i - this.ac;
                for (int j = n7; j <= n8; ++j) {
                    int n10 = n9 + this.ae * (j - this.ad);
                    int at = this.ab[n10]++;
                    if (narrow) narrowIds[at] = (char) n4;
                    else wideIds[at] = n4;
                }
            }
        }
        // 每个桶的写游标现在恰为下一个桶的起点，整体右移恢复偏移表。
        System.arraycopy(this.ab, 0, this.ab, 1, n25);
        this.ab[0] = 0;
        n4 = list.size();
        this.g = new double[n4];
        this.h = new double[n4];
        this.i = new double[n4];
        this.j = new double[n4];
        this.k = new double[n4];
        this.l = new double[n4];
        this.m = new double[n4];
        this.n = new double[n4];
        this.o = new double[n4];
        this.p = new double[n4];
        this.q = new double[n4];
        this.r = new double[n4];
        for (int i = 0; i < n4; ++i) {
            RiverSegment riverSegment3 = list.get(i);
            this.p[i] = riverSegment3.w1();
            this.q[i] = riverSegment3.w2();
            double d3 = Math.max(riverSegment3.w1(), riverSegment3.w2());
            double d4 = d3 + Math.max(5.0, d3 * d2);
            this.r[i] = d4 * d4;
            double d5 = riverSegment3.x2() - riverSegment3.x1();
            double d6 = riverSegment3.z2() - riverSegment3.z1();
            this.g[i] = riverSegment3.x1();
            this.h[i] = riverSegment3.z1();
            this.i[i] = d5;
            this.j[i] = d6;
            this.k[i] = d5 * d5 + d6 * d6;
            this.l[i] = Math.min(riverSegment3.x1(), riverSegment3.x2());
            this.m[i] = Math.max(riverSegment3.x1(), riverSegment3.x2());
            this.n[i] = Math.min(riverSegment3.z1(), riverSegment3.z2());
            this.o[i] = Math.max(riverSegment3.z1(), riverSegment3.z2());
        }
        this.t = new boolean[list.size()];
        this.v = new boolean[list.size()];
        this.u = new double[list.size()];
        Arrays.fill(this.u, Double.MAX_VALUE);
        var steepestByEnd = new HashMap<Long, Integer>(list.size() * 2);
        var lastByStart = new HashMap<Long, Integer>(list.size() * 2);
        // 汇流和分叉只需知道是否唯一，把重复标志放在最终被选中的河段上。
        boolean[] multipleStarts = new boolean[list.size()];
        boolean[] multipleEnds = new boolean[list.size()];
        for (int i = 0; i < list.size(); ++i) {
            var segment = list.get(i);
            multipleStarts[i] = lastByStart.put(a(segment.x1(), segment.z1()), i) != null;
            long end = a(segment.x2(), segment.z2());
            Integer previous = steepestByEnd.get(end);
            if (previous != null && !(a(segment) > a(list.get(previous)))) {
                multipleEnds[previous] = true;
                continue;
            }
            multipleEnds[i] = previous != null;
            steepestByEnd.put(end, i);
        }
        int[] downstream = new int[list.size()];
        int[] upstream = new int[list.size()];
        for (n3 = 0; n3 < list.size(); ++n3) {
            var segment = list.get(n3);
            downstream[n3] = lastByStart.getOrDefault(a(segment.x2(), segment.z2()), -1);
            upstream[n3] = steepestByEnd.getOrDefault(a(segment.x1(), segment.z1()), -1);
        }
        block8: for (n3 = 0; n3 < list.size(); ++n3) {
            int n9 = n3;
            double d7 = 0.0;
            for (int i = 0; i < 64; ++i) {
                int next = downstream[n9];
                if (next < 0) {
                    this.t[n3] = d7 <= 6.0;
                    this.u[n3] = d7;
                    continue block8;
                }
                riverSegment = list.get(n9);
                if (next == n9 || (d7 += Math.hypot(riverSegment.x2() - riverSegment.x1(), riverSegment.z2() - riverSegment.z1())) > 64.0) continue block8;
                n9 = next;
            }
        }
        block10: for (n3 = 0; n3 < list.size(); ++n3) {
            int n10 = n3;
            double d8 = 0.0;
            for (int i = 0; i < 64; ++i) {
                riverSegment = list.get(n10);
                int previous = upstream[n10];
                if (previous < 0 || previous == n10) {
                    this.v[n3] = d8 <= 6.0;
                    continue block10;
                }
                if ((d8 += Math.hypot(riverSegment.x2() - riverSegment.x1(), riverSegment.z2() - riverSegment.z1())) > 6.0) continue block10;
                n10 = previous;
            }
        }
        double[] localGrades = new double[list.size()];
        for (n2 = 0; n2 < list.size(); ++n2) {
            localGrades[n2] = upstreamGrade(n2, upstream);
        }
        this.w = new double[list.size()];
        for (n2 = 0; n2 < list.size(); ++n2) {
            double grade = localGrades[n2];
            int current = n2;
            double distance = 0.0;
            for (int i = 0; i < 64 && distance < 16.0; i++) {
                int previous = upstream[current];
                if (previous < 0 || previous == current) break;
                grade = Math.max(grade, localGrades[previous]);
                var segment = list.get(previous);
                distance += Math.hypot(segment.x2() - segment.x1(), segment.z2() - segment.z1());
                current = previous;
            }
            this.w[n2] = grade;
        }
        this.x = new int[list.size()];
        for (int i = 0; i < x.length; ++i) {
            x[i] = i;
        }
        for (int start : lastByStart.values()) {
            int end = upstream[start];
            if (end < 0 || multipleStarts[start] || multipleEnds[end]) continue;
            NearestRiverIndex.a(x, end, start);
        }
        for (int i = 0; i < this.x.length; ++i) {
            this.x[i] = NearestRiverIndex.a(x, i);
        }
    }

    private int segmentId(int at) {
        return narrowIds != null ? narrowIds[at] : wideIds[at];
    }

    private static int a(int[] nArray, int n) {
        while (nArray[n] != n) {
            nArray[n] = nArray[nArray[n]];
            n = nArray[n];
        }
        return n;
    }

    private static void a(int[] nArray, int n, int n2) {
        int n3;
        int n4 = NearestRiverIndex.a(nArray, n);
        if (n4 != (n3 = NearestRiverIndex.a(nArray, n2))) {
            nArray[n4] = n3;
        }
    }

    private double upstreamGrade(int current, int[] upstream) {
        var segment = f.get(current);
        double drop = segment.y1() - segment.y2();
        double distance = Math.hypot(segment.x2() - segment.x1(), segment.z2() - segment.z1());
        for (int i = 0; i < 64 && distance < 4.0; i++) {
            int previous = upstream[current];
            if (previous < 0 || previous == current) break;
            segment = f.get(previous);
            drop += segment.y1() - segment.y2();
            distance += Math.hypot(segment.x2() - segment.x1(), segment.z2() - segment.z1());
            current = previous;
        }
        return distance > 1.0E-6 ? Math.max(0.0, drop) / distance : 0.0;
    }

    private static double a(RiverSegment riverSegment) {
        double d = Math.hypot(riverSegment.x2() - riverSegment.x1(), riverSegment.z2() - riverSegment.z1());
        return d > 1.0E-6 ? (riverSegment.y1() - riverSegment.y2()) / d : 0.0;
    }

    private static long a(double d, double d2) {
        long l = Math.round(d * 16.0) & 0xFFFFFFFFL;
        long l2 = Math.round(d2 * 16.0) & 0xFFFFFFFFL;
        return l << 32 | l2;
    }

    public RiverSample nearest(double d, double d2, double d3) {
        if (this.f.isEmpty()) {
            return null;
        }
        int[] nArray = this.a(d, d2, d3);
        double d4 = Double.MAX_VALUE;
        int n = -1;
        double d5 = 0.0;
        double d6 = d3;
        int n2 = 0;
        while (nArray[n2] >= 0) {
            int n3 = nArray[n2];
            double d9 = d < this.l[n3] ? this.l[n3] - d : (d > this.m[n3] ? d - this.m[n3] : 0.0);
            double d10 = d2 < this.n[n3] ? this.n[n3] - d2 : (d2 > this.o[n3] ? d2 - this.o[n3] : 0.0);
            if (!(d9 * d9 + d10 * d10 > d6 * d6)) {
                double d11;
                double d12;
                double d13 = this.j[n3];
                double d14;
                double d15 = this.i[n3];
                double d16 = this.k[n3];
                d14 = d16 <= 1.0E-9 ? 0.0 : ((d14 = ((d - this.g[n3]) * d15 + (d2 - this.h[n3]) * d13) / d16) < 0.0 ? 0.0 : (d14 > 1.0 ? 1.0 : d14));
                double d17 = this.g[n3] + d15 * d14;
                double d18 = d - d17;
                double d19 = Math.sqrt(d18 * d18 + (d12 = d2 - (d11 = this.h[n3] + (d13 = this.j[n3]) * d14)) * d12);
                if (d19 < d4 || d19 == d4 && n3 < n) {
                    d4 = d19;
                    n = n3;
                    d6 = d19 < d3 ? d19 : d3;
                    d5 = d14;
                }
            }
            ++n2;
        }
        if (n < 0 || d4 > d3) {
            return null;
        }
        return this.a(n, d5, d4);
    }

    public RiverSample nearestTiered(double d, double d2, double d3) {
        return nearestTiered(d, d2, d3, false);
    }

    /** 远景只渲染河槽，干列不需要为最近河岸构造采样对象。 */
    public RiverSample nearestChannel(double x, double z, double radius) {
        return nearestTiered(x, z, radius, true);
    }

    private RiverSample nearestTiered(double d, double d2, double d3, boolean channelOnly) {
        if (this.f.isEmpty()) {
            return null;
        }
        int[] nArray = this.a(d, d2, d3);
        double d4 = Double.MAX_VALUE;
        int n = -1;
        double d5 = 0.0;
        double d6 = Double.MAX_VALUE;
        int n2 = -1;
        double d7 = 0.0;
        double d8 = Double.MAX_VALUE;
        int n3 = -1;
        double d9 = 0.0;
        double d10 = d3;
        int n4 = 0;
        while (nArray[n4] >= 0) {
            int n5 = nArray[n4];
            double d12 = d < this.l[n5] ? this.l[n5] - d : (d > this.m[n5] ? d - this.m[n5] : 0.0);
            double d13 = d2 < this.n[n5] ? this.n[n5] - d2 : (d2 > this.o[n5] ? d2 - this.o[n5] : 0.0);
            double d14 = d12 * d12 + d13 * d13;
            if (!(d14 > d10 * d10) || !(d14 > this.r[n5])) {
                double d15;
                double d16;
                double d17 = this.j[n5];
                double d18;
                double d19 = this.i[n5];
                double d20 = this.k[n5];
                d18 = d20 <= 1.0E-9 ? 0.0 : ((d18 = ((d - this.g[n5]) * d19 + (d2 - this.h[n5]) * d17) / d20) < 0.0 ? 0.0 : (d18 > 1.0 ? 1.0 : d18));
                double d21 = this.g[n5] + d19 * d18;
                double d22 = d - d21;
                double d23 = Math.sqrt(d22 * d22 + (d16 = d2 - (d15 = this.h[n5] + (d17 = this.j[n5]) * d18)) * d16);
                if (d23 < d4 || d23 == d4 && n5 < n) {
                    d4 = d23;
                    n = n5;
                    d10 = d23 < d3 ? d23 : d3;
                    d5 = d18;
                }
                if (d23 <= d3) {
                    double d24 = this.p[n5] + (this.q[n5] - this.p[n5]) * d18;
                    if (d23 <= d24 && (d23 < d8 || d23 == d8 && n5 < n3)) {
                        d8 = d23;
                        n3 = n5;
                        d9 = d18;
                    }
                    if (!channelOnly && d23 <= d24 + Math.max(5.0, d24 * this.s) && (d23 < d6 || d23 == d6 && n5 < n2)) {
                        d6 = d23;
                        n2 = n5;
                        d7 = d18;
                    }
                }
            }
            ++n4;
        }
        if (channelOnly) return n3 < 0 ? null : this.a(n3, d9, d8);
        if (n3 >= 0) {
            n = n3;
            d4 = d8;
            d5 = d9;
        } else if (n2 >= 0) {
            n = n2;
            d4 = d6;
            d5 = d7;
        }
        if (n < 0 || d4 > d3) {
            return null;
        }
        return this.a(n, d5, d4);
    }

    /*
     * WARNING - void declaration
     */
    private int[] a(double d, double d2, double d3) {
        int[] nArray;
        int n;
        int n2;
        int n3;
        long l;
        TieredCand[] tieredCandArray;
        int n4 = (int)Math.floor(d / 16.0);
        int n5 = (int)Math.floor(d2 / 16.0);
        long l2 = (long)n4 << 32 ^ (long)n5 & 0xFFFFFFFFL;
        for (TieredCand d4 : tieredCandArray = A.get()) {
            if (d4.identity != queryIdentity || d4.b != l2 || d4.c != d3) continue;
            return d4.d;
        }
        // 一条河段可跨多个桶；先去重，避免重复计算相同投影及大半径重复数组。
        RiverCandidateCollector collector = D.get();
        collector.begin(this.f.size());
        long[] lArray = C.get();
        if (lArray[0] != (l = l2 * 31L + Double.doubleToLongBits(d3) + (long)System.identityHashCode(this))) {
            lArray[0] = l;

            int n7 = this.a(d - d3);
            int n8 = this.a(d + d3);
            int n9 = this.b(d2 - d3);
            int n10 = this.b(d2 + d3);
            collectBuckets(collector, n7, n8, n9, n10);
            return collector.scratch();
        }
        double d4 = (double)n4 * 16.0;
        double d5 = (double)n5 * 16.0;
        int n11 = this.a(d4 - d3);
        int n12 = this.a(d4 + 16.0 + d3);
        int n13 = this.b(d5 - d3);
        int n14 = this.b(d5 + 16.0 + d3);
        // 热缓存只排序唯一河段：从M个桶条目排序改为M次位集判定加U个唯一项排序。
        collectBuckets(collector, n11, n12, n13, n14);
        int[] nArray8 = collector.sortedCopy();
        nArray = B.get();
        TieredCand tieredCand = tieredCandArray[nArray[0]];
        nArray[0] = nArray[0] + 1 & 63;
        // 工作线程可跨存档存活，缓存只需区分索引身份，避免长期引用整个河网。
        tieredCand.identity = queryIdentity;
        tieredCand.b = l2;
        tieredCand.c = d3;
        tieredCand.d = nArray8;
        return nArray8;
    }

    /** 先裁到索引内再扫描，保留原桶顺序；大半径查询不再逐个跳过界外桶。 */
    private void collectBuckets(RiverCandidateCollector collector, int minX, int maxX, int minZ, int maxZ) {
        int fromX = Math.max(minX, this.ac), toX = Math.min(maxX, this.ac + this.ae - 1);
        int fromZ = Math.max(minZ, this.ad), toZ = Math.min(maxZ, this.ad + this.af - 1);
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                int bucket = x - this.ac + this.ae * (z - this.ad);
                if (narrowIds != null) collector.addRange(narrowIds, ab[bucket], ab[bucket + 1]);
                else collector.addRange(wideIds, ab[bucket], ab[bucket + 1]);
            }
        }
    }

    /** 按投影位置的实际宽度判任意河段；单条近溪不能遮住后面的宽河。 */
    public boolean anyCorridorWithin(double x, double z, double radius, double padding) {
        int minX = Math.max(ac, a(x - radius));
        int maxX = Math.min(ac + ae - 1, a(x + radius));
        int minZ = Math.max(ad, b(z - radius));
        int maxZ = Math.min(ad + af - 1, b(z + radius));
        if (minX > maxX || minZ > maxZ) return false;
        // 跨桶只投影每条河段一次；找到有效覆盖就停止，不构造河段样本。
        RiverCandidateCollector visited = null;
        if (minX != maxX || minZ != maxZ) {
            visited = D.get();
            visited.begin(f.size());
        }
        double radiusSquared = radius * radius;
        for (int bx = minX; bx <= maxX; bx++) for (int bz = minZ; bz <= maxZ; bz++) {
            int bucket = bx - ac + ae * (bz - ad);
            for (int at = ab[bucket]; at < ab[bucket + 1]; at++) {
                int id = segmentId(at);
                if (visited != null && !visited.firstVisit(id)) continue;
                double dxBox = Math.max(0, Math.max(l[id] - x, x - m[id]));
                double dzBox = Math.max(0, Math.max(n[id] - z, z - o[id]));
                if (dxBox * dxBox + dzBox * dzBox > radiusSquared) continue;
                double t = k[id] <= 1e-9 ? 0 : Math.clamp(((x - g[id]) * i[id] + (z - h[id]) * j[id]) / k[id], 0, 1);
                double dx = x - (g[id] + t * i[id]);
                double dz = z - (h[id] + t * j[id]);
                double distanceSquared = dx * dx + dz * dz;
                double width = p[id] + (q[id] - p[id]) * t;
                double reach = padding + width + Math.max(5, width * s);
                if (distanceSquared <= Math.min(radiusSquared, reach * reach)) return true;
            }
        }
        return false;
    }

    public boolean anyCorridorTouchesBox(double d, double d2, double d3, double d4) {
        if (this.f.isEmpty()) {
            return false;
        }
        int n = this.a(d);
        int n2 = this.a(d3);
        int n3 = this.b(d2);
        int n4 = this.b(d4);
        for (int i = n; i <= n2; ++i) {
            int n6 = i - this.ac;
            if (n6 < 0 || n6 >= this.ae) continue;
            for (int j = n3; j <= n4; ++j) {
                int n7 = j - this.ad;
                if (n7 < 0 || n7 >= this.af) continue;
                int n8 = n6 + this.ae * n7;
                for (int n9 = this.ab[n8]; n9 < this.ab[n8 + 1]; ++n9) {
                    int n5 = segmentId(n9);
                    double d7 = this.l[n5] > d3 ? this.l[n5] - d3 : (this.m[n5] < d ? d - this.m[n5] : 0.0);
                    double d8 = this.n[n5] > d4 ? this.n[n5] - d4 : (this.o[n5] < d2 ? d2 - this.o[n5] : 0.0);
                    if (!(d7 * d7 + d8 * d8 <= this.r[n5])) continue;
                    return true;
                }
            }
        }
        return false;
    }

    private RiverSample a(int n, double d, double d2) {
        double d3;
        RiverSegment riverSegment = this.f.get(n);
        double d4 = riverSegment.x2() - riverSegment.x1();
        double d5 = Math.sqrt(d4 * d4 + (d3 = riverSegment.z2() - riverSegment.z1()) * d3);
        double d6 = d5 > 1.0E-6 ? (riverSegment.y1() - riverSegment.y2()) / d5 : 0.0;
        double d7 = d5 > 1.0E-6 ? (riverSegment.x2() - riverSegment.x1()) / d5 : 0.0;
        double d8 = d5 > 1.0E-6 ? (riverSegment.z2() - riverSegment.z1()) / d5 : 0.0;
        return new RiverSample(d2, riverSegment.gradeAt(d), riverSegment.widthAt(d), d6, d7, d8, this.t[n], this.v[n], this.w[n], this.u[n], n);
    }

    public RiverSample nearestCoveringForeign(double d, double d2, double d3, int n) {
        if (this.f.isEmpty()) {
            return null;
        }
        int n2 = n >= 0 ? this.x[n] : Integer.MIN_VALUE;
        int n3 = Math.max(this.ac, this.a(d - d3));
        int n4 = Math.min(this.ac + this.ae - 1, this.a(d + d3));
        int n5 = Math.max(this.ad, this.b(d2 - d3));
        int n6 = Math.min(this.ad + this.af - 1, this.b(d2 + d3));
        if (n3 > n4 || n5 > n6) return null;
        // 单桶不可能重复编号；只为跨桶查询准备代次位集，保持原候选与等距取小编号规则。
        RiverCandidateCollector visited = null;
        if (n3 != n4 || n5 != n6) { visited = D.get(); visited.begin(this.f.size()); }
        double d4 = Double.MAX_VALUE;
        int n7 = -1;
        double d5 = 0.0;
        for (int i = n3; i <= n4; ++i) {
            int n16 = i - this.ac;
            for (int j = n5; j <= n6; ++j) {
                int n17 = j - this.ad;
                int n18 = n16 + this.ae * n17;
                double d6 = d4 < d3 ? d4 : d3;
                for (int n19 = this.ab[n18]; n19 < this.ab[n18 + 1]; ++n19) {
                    int n8 = segmentId(n19);
                    // 排除的整条河链不参与几何计算，也无需为它逐段标记代次。
                    if (this.x[n8] == n2) continue;
                    if (visited != null && !visited.firstVisit(n8)) continue;
                    double d7;
                    double d8;
                    double d9;
                    double d10 = this.j[n8];
                    double d11;
                    double d13 = d < this.l[n8] ? this.l[n8] - d : (d > this.m[n8] ? d - this.m[n8] : 0.0);
                    double d14 = d2 < this.n[n8] ? this.n[n8] - d2 : (d2 > this.o[n8] ? d2 - this.o[n8] : 0.0);
                    double d15 = d13 * d13 + d14 * d14;
                    if (d15 > d6 * d6 || d15 > this.r[n8]) continue;
                    double d16 = this.i[n8];
                    double d17 = this.k[n8];
                    d11 = d17 <= 1.0E-9 ? 0.0 : ((d11 = ((d - this.g[n8]) * d16 + (d2 - this.h[n8]) * d10) / d17) < 0.0 ? 0.0 : (d11 > 1.0 ? 1.0 : d11));
                    double d18 = this.g[n8] + d16 * d11;
                    double d19 = d - d18;
                    double d20 = Math.sqrt(d19 * d19 + (d9 = d2 - (d8 = this.h[n8] + (d10 = this.j[n8]) * d11)) * d9);
                    if (d20 > d3 || d20 > d4 || d20 == d4 && n8 >= n7 || !(d20 <= (d7 = this.p[n8] + (this.q[n8] - this.p[n8]) * d11) + Math.max(5.0, d7 * this.s))) continue;
                    d4 = d20;
                    n7 = n8;
                    d5 = d11;
                }
            }
        }
        return n7 < 0 ? null : this.a(n7, d5, d4);
    }

    public double lowerNeighborGrade(double d, double d2, double d3, int n, double d4, double d5) {
        if (this.f.isEmpty()) {
            return Double.NaN;
        }
        int n2 = n >= 0 ? this.x[n] : -1;
        double d6 = d4 - d5;
        int n3 = this.a(d - d3);
        int n4 = this.a(d + d3);
        int n5 = this.b(d2 - d3);
        int n6 = this.b(d2 + d3);
        double d7 = Double.NaN;
        // 低邻河只取最小高程。同一河段跨桶时投影结果相同，保留首次遇到的编号即可。
        var collector = D.get();
        collector.begin(this.f.size());
        collectBuckets(collector, n3, n4, n5, n6);
        int[] candidates = collector.scratch();
        for (int i = 0; candidates[i] >= 0; i++) {
            int id = candidates[i];
            if (id == n || this.x[id] == n2) continue;
            var segment = this.f.get(id);
            double param = segment.clampParam(d, d2);
            double grade = segment.gradeAt(param);
            // 不能降低当前结果时无需开平方；保留距离阈值与高程的原始比较。
            if (!(grade < d6) || (!Double.isNaN(d7) && !(grade < d7))
                    || segment.distanceAt(d, d2, param) > d3) continue;
            d7 = grade;
        }
        return d7;
    }

    public boolean inAnyChannel(double d, double d2, double d3) {
        if (this.f.isEmpty()) {
            return false;
        }
        int n = this.a(d - d3);
        int n2 = this.a(d + d3);
        int n3 = this.b(d2 - d3);
        int n4 = this.b(d2 + d3);
        for (int i = n; i <= n2; ++i) {
            int n6 = i - this.ac;
            if (n6 < 0 || n6 >= this.ae) continue;
            for (int j = n3; j <= n4; ++j) {
                int n7 = j - this.ad;
                if (n7 < 0 || n7 >= this.af) continue;
                int n8 = n6 + this.ae * n7;
                for (int n9 = this.ab[n8]; n9 < this.ab[n8 + 1]; ++n9) {
                    int n5 = segmentId(n9);
                    double d4;
                    RiverSegment riverSegment = this.f.get(n5);
                    if (!(riverSegment.distanceAt(d, d2, d4 = riverSegment.clampParam(d, d2)) <= riverSegment.widthAt(d4))) continue;
                    return true;
                }
            }
        }
        return false;
    }

    private int a(double d) {
        return (int)Math.floor(d / (double)this.y);
    }

    private int b(double d) {
        return (int)Math.floor(d / (double)this.y);
    }

    private static final class TieredCand {
        Object identity;
        long b;
        double c;
        int[] d;

        private TieredCand() {
        }
    }
}

