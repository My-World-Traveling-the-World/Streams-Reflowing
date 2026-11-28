package dev.streamsreflowing.worldgen;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class RiverBiomeClassifierTest {
    @Test void classifiesDifferentQuartPositionsAndReusesOnlyTheMatchingEntry() {
        // 负坐标、互换坐标以及本地缓存桶冲突，都不能借用其他群系格的结果。
        var sampled = new ArrayList<List<Integer>>();
        var classifier = RiverFlowFields.cachedClassifier((x, z) -> {
            var key = List.of(x, z);
            sampled.add(key);
            if (key.equals(List.of(-1, 1))) return 2;
            if (key.equals(List.of(1, -1))) return 1;
            if (key.equals(List.of(0, 0))) return 0;
            return fail("群系采样跑到了请求以外的位置: " + key);
        });
        assertEquals(2, classifier.classify(-1, 4));
        assertEquals(2, classifier.classify(-4, 7));
        assertEquals(1, classifier.classify(4, -4));
        assertEquals(0, classifier.classify(0, 0));
        assertEquals(2, classifier.classify(-4, 4));
        assertEquals(List.of(List.of(-1, 1), List.of(1, -1), List.of(0, 0)), sampled);
    }
}
