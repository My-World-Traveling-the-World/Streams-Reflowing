package dev.streamsreflowing.core.river;

import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 相同 XZ 两半的端点保留各自标高，原生长键索引不能合并哈希碰撞或丢失填方下界。 */
class RiverEndpointGradeTest {
    @Test void lowestReachableChannelAvoidsHigherBankSamples() {
        var reads = new AtomicInteger();
        TerrainSampler terrain = (x, z) -> {
            reads.incrementAndGet();
            return 80;
        };
        // 两条外岸分别投影在 Z=8、12，最低者只需检查 Z=3、6、9。
        assertEquals(80, capture(terrain, Integer.MIN_VALUE, channel(8, 90), channel(12, 80)));
        assertEquals(3, reads.get());
        reads.set(0);
        assertEquals(70, capture(terrain, Integer.MIN_VALUE, channel(8, 90), channel(2, 70)));
        assertEquals(100, capture(terrain, 100, channel(8, 90), channel(12, 80)));
        assertEquals(0, reads.get());
    }

    @Test void ridgeThresholdAndNonFiniteValuesKeepOriginalGradeDecisions() {
        var high = channel(8, 90);
        var low = channel(12, 80);
        assertEquals(90, capture((x, z) -> z == 9 ? 105 : 80, Integer.MIN_VALUE, high, low));
        assertEquals(88, capture((x, z) -> 80, 88, high, low));
        // 后列 NaN 会改变三列最大值，第一列到达阻挡高度时仍须查完。
        assertEquals(80, capture((x, z) -> z == 3 ? 105 : z == 9 ? Double.NaN : 80,
                Integer.MIN_VALUE, high, low));
        var invalid = channel(12, Double.NaN);
        assertEquals(100, capture((x, z) -> 80, Integer.MIN_VALUE, high, invalid));
        assertEquals(90, capture((x, z) -> 80, Integer.MIN_VALUE, invalid, high));
    }

    @Test void nextRoundReusesTerrainButReadsTheNewGrade() {
        var reads = new AtomicInteger();
        var segments = new ArrayList<>(List.of(channel(0, 100), channel(8, 90)));
        var capture = new RiverGradeCapture(segments, StreamsConfig.defaults(8, 1, 384, 0, 0), (x, z) -> {
            reads.incrementAndGet();
            return 80;
        });
        int[] floors = {Integer.MIN_VALUE, Integer.MIN_VALUE};
        assertEquals(90, capture.sample(floors)[0]);
        segments.set(1, channel(8, 85));
        assertEquals(85, capture.sample(floors)[0]);
        assertEquals(3, reads.get());
    }

    private static RiverSegment channel(int z, double y) {
        return new RiverSegment(-1, z, y, 2, 1, z, y, 2);
    }

    private static double capture(TerrainSampler terrain, int floor, RiverSegment first, RiverSegment second) {
        var segments = new ArrayList<>(List.of(channel(0, 100), first, second));
        int[] floors = {floor, 100, 100};
        var capture = new RiverGradeCapture(segments, StreamsConfig.defaults(8, 1, 384, 0, 0), terrain);
        NetworkTracer.captureLowerGrades(segments, new int[3], floors, capture);
        return segments.getFirst().y2();
    }

    @Test void diagonalEndpointsPropagateFloorsWithoutAliasingNegativeCoordinates() throws Exception {
        int count = 1024;
        var segments = new ArrayList<RiverSegment>();
        int[] floors = new int[count];
        Arrays.fill(floors, Integer.MIN_VALUE);
        double[] heights = new double[count + 1];
        for (int i = 0; i <= count; i++) heights[i] = 100 + (i % 11) * 0.5;
        for (int i = 0; i < count; i++) {
            double x = (i - 512) * 4.0;
            segments.add(new RiverSegment(x, x, heights[i], 4, x + 4, x + 4, heights[i + 1], 4));
            if (i % 37 == 0) floors[i] = 105;
        }
        double[] floorAt = new double[count + 1];
        Arrays.fill(floorAt, Double.NEGATIVE_INFINITY);
        for (int i = 0; i < count; i++) {
            if (floors[i] == Integer.MIN_VALUE) continue;
            floorAt[i] = Math.max(floorAt[i], floors[i]);
            floorAt[i + 1] = Math.max(floorAt[i + 1], floors[i]);
        }
        for (int i = 0; i <= count; i++) {
            heights[i] = Math.max(heights[i], floorAt[i]);
            if (i > 0 && heights[i - 1] < heights[i])
                heights[i] = Math.max(heights[i - 1], floorAt[i]);
        }
        var solve = NetworkTracer.class.getDeclaredMethod("a", List.class, int[].class);
        solve.setAccessible(true);
        solve.invoke(null, segments, floors);
        for (int i = 0; i < count; i++) {
            assertEquals(heights[i], segments.get(i).y1(), "上游端点 " + i);
            assertEquals(Math.min(heights[i], heights[i + 1]), segments.get(i).y2(), "下游端点 " + i);
        }
    }
}
