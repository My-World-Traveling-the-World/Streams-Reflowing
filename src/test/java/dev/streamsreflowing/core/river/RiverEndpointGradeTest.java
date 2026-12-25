package dev.streamsreflowing.core.river;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 相同 XZ 两半的端点保留各自标高，原生长键索引不能合并哈希碰撞或丢失填方下界。 */
class RiverEndpointGradeTest {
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
