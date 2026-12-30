package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.ColumnKey;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.grid.LowResGrid;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 单板四轮校正只改变标高。跨岸地面高度和投影范围按原坐标复用，候选标高每轮重算。 */
final class RiverGradeCapture {
    private final List<RiverSegment> segments;
    private final TerrainSampler terrain;
    private final int[] chains;
    private final double cellSize;
    private final double radius;
    private final double bankWidth;
    private final Map<Long, List<Integer>> buckets = new HashMap<>();
    private final Map<Long, Double> bankHeights = new ConcurrentHashMap<>();
    private final double[] grades;

    RiverGradeCapture(List<RiverSegment> segments, StreamsConfig config, TerrainSampler terrain) {
        this.segments = segments;
        this.terrain = terrain;
        this.chains = RiverChains.chainIds(segments);
        this.cellSize = Math.max(8.0, config.maxWidth() * 2.0);
        this.radius = Math.max(config.maxWidth() * 2.0 + 2.0, 40.0);
        this.bankWidth = config.bankWidth();
        this.grades = new double[segments.size()];
        if (segments.size() < 2 || Arrays.stream(chains).allMatch(id -> id == chains[0])) return;
        for (int index = 0; index < segments.size(); index++) {
            RiverSegment segment = segments.get(index);
            int minX = (int) Math.floor(segment.minX() / cellSize);
            int maxX = (int) Math.floor(segment.maxX() / cellSize);
            int minZ = (int) Math.floor(segment.minZ() / cellSize);
            int maxZ = (int) Math.floor(segment.maxZ() / cellSize);
            for (int col = minX; col <= maxX; col++) {
                for (int row = minZ; row <= maxZ; row++) {
                    buckets.computeIfAbsent(ColumnKey.pack(col, row), key -> new ArrayList<>()).add(index);
                }
            }
        }
    }

    double[] sample(int[] floors) {
        for (int i = 0; i < grades.length; i++) grades[i] = segments.get(i).y2();
        if (buckets.isEmpty()) return grades;
        // 需要跨岸取高的段集中在少数河链上，空闲采样工人可以接手下一段。
        LowResGrid.parallelForUneven(grades.length, index -> {
            if (floors[index] != Integer.MIN_VALUE && floors[index] >= grades[index]) return;
            grades[index] = lowestReachableGrade(segments.get(index), chains[index]);
        });
        return grades;
    }

    private double lowestReachableGrade(RiverSegment segment, int chain) {
        double x = (segment.x1() + segment.x2()) * 0.5;
        double z = (segment.z1() + segment.z2()) * 0.5;
        double width = segment.widthAt(0.5);
        int minX = (int) Math.floor((x - radius) / cellSize);
        int maxX = (int) Math.floor((x + radius) / cellSize);
        int minZ = (int) Math.floor((z - radius) / cellSize);
        int maxZ = (int) Math.floor((z + radius) / cellSize);
        double threshold = segment.y2() - 1.0;
        var candidates = new ArrayList<GradeCandidate>();
        boolean finite = true;
        for (int col = minX; col <= maxX; col++) {
            for (int row = minZ; row <= maxZ; row++) {
                var bucket = buckets.get(ColumnKey.pack(col, row));
                if (bucket == null) continue;
                for (int index : bucket) {
                    if (chains[index] == chain) continue;
                    RiverSegment other = segments.get(index);
                    double t = other.clampParam(x, z);
                    double distance = other.distanceAt(x, z, t);
                    double otherWidth = other.widthAt(t);
                    boolean crossBank = distance > width + otherWidth + 2.0;
                    if (crossBank) {
                        double reach = width + Math.max(5.0, width * bankWidth)
                                + otherWidth + Math.max(5.0, otherWidth * bankWidth);
                        if (distance > Math.min(40.0, reach)) continue;
                    }
                    double grade = other.gradeAt(t);
                    // 原有近岸用严格小于，跨岸则排除大于等于。两者遇 NaN 的行为不同。
                    if (crossBank ? grade >= threshold : !(grade < threshold)) continue;
                    finite &= Double.isFinite(grade);
                    candidates.add(new GradeCandidate(grade, crossBank,
                            other.x1() + (other.x2() - other.x1()) * t,
                            other.z1() + (other.z2() - other.z1()) * t));
                }
            }
        }
        // 原算法取所有可达候选的严格最小值。等高（包括正负零）保持桶序，非有限值沿用原序逐个更新。
        if (finite && candidates.size() > 1) candidates.sort(GradeCandidate.BY_GRADE);
        double lowest = Double.NaN;
        for (var candidate : candidates) {
            if (!Double.isNaN(lowest) && candidate.grade >= lowest) continue;
            if (candidate.crossBank && blocked(x, z, segment.y2(), candidate)) continue;
            lowest = candidate.grade;
            if (finite) break;
        }
        return Double.isNaN(lowest) ? segment.y2() : Math.min(segment.y2(), lowest);
    }

    private record GradeCandidate(double grade, boolean crossBank, double x, double z) {
        static final Comparator<GradeCandidate> BY_GRADE =
                Comparator.comparingDouble(candidate -> candidate.grade == 0.0 ? 0.0 : candidate.grade);
    }

    private boolean blocked(double x, double z, double endHeight, GradeCandidate candidate) {
        double highest = Double.NEGATIVE_INFINITY;
        for (int step = 1; step <= 3; step++) {
            double fraction = step / 4.0;
            int probeX = (int) Math.round(x + (candidate.x - x) * fraction);
            int probeZ = (int) Math.round(z + (candidate.z - z) * fraction);
            long key = ColumnKey.of(probeX, probeZ);
            Double ground = bankHeights.get(key);
            if (ground == null) {
                // 底层采样器合并在途取高。避免在并发表锁内等待耗时的地形计算。
                ground = terrain.groundHeight(probeX, probeZ);
                if (!ground.isNaN()) bankHeights.put(key, ground);
            }
            highest = Math.max(highest, ground);
        }
        return highest >= endHeight + 5.0;
    }
}
