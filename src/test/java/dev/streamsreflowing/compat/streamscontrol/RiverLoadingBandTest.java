package dev.streamsreflowing.compat.streamscontrol;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 对照原有逐列画法，覆盖端点装饰越界、进度变化和明暗水体。 */
class RiverLoadingBandTest {
    @Test void cachedBanksKeepEveryPixelAndReduceDrawCalls() {
        for (int width : new int[]{1, 17, 280, 420, 800}) {
            for (int height : new int[]{48, 72}) {
                var band = new RiverLoadingBand(width, height);
                for (int limit : new int[]{0, 1, width / 2, width, width / 3}) {
                    for (boolean lit : new boolean[]{false, true}) {
                        int end = lit ? limit : width;
                        var original = new Canvas(width, height);
                        band.paintOriginalBanks(original, 0, end, lit);
                        var cached = new Canvas(width, height);
                        band.drawBanks(end, lit, cached);
                        assertArrayEquals(original.pixels, cached.pixels,
                                "width=" + width + " limit=" + end + " lit=" + lit);
                        if (width >= 280 && end == width) {
                            assertTrue(cached.calls < original.calls,
                                    "河岸绘制调用 " + original.calls + " -> " + cached.calls);
                        }
                    }
                }
            }
        }
    }

    @Test void mergedWaterMatchesTheOriginalCurveAndDepthAcrossProgressChanges() {
        for (int width : new int[]{1, 17, 280, 420, 800}) {
            int height = 72;
            var band = new RiverLoadingBand(width, height);
            for (int limit : new int[]{0, 1, width / 2, width}) {
                for (boolean lit : new boolean[]{false, true}) {
                    var original = new Canvas(width, height);
                    for (int x = 0; x < limit; x++) {
                        double t = x / (double) width;
                        int center = height / 2 + (int) Math.round(
                                9 * Math.sin(t * Math.PI * 2.0) + 4 * Math.sin(t * Math.PI * 5.0));
                        original.fill(x, center - 4, x + 1, center - 1, lit ? 0xFF7ADCF5 : 0xFF2A5A6E);
                        original.fill(x, center - 1, x + 1, center + 4, lit ? 0xFF3E9CC8 : 0xFF2A5A6E);
                    }
                    var cached = new Canvas(width, height);
                    band.drawWater(limit, lit, cached);
                    assertArrayEquals(original.pixels, cached.pixels);
                    if (width >= 280 && limit == width) {
                        assertTrue(cached.calls < original.calls);
                        System.out.printf("River water draw calls width=%d lit=%s original=%d merged=%d%n",
                                width, lit, original.calls, cached.calls);
                    }
                }
            }
        }
    }

    private static final class Canvas implements RiverLoadingBand.Painter {
        final int width;
        final int[] pixels;
        int calls;

        Canvas(int width, int height) {
            this.width = width + 32;
            pixels = new int[this.width * (height + 80)];
        }
        public void fill(int x1, int y1, int x2, int y2, int color) {
            calls++;
            for (int y = y1 + 32; y < y2 + 32; y++) {
                Arrays.fill(pixels, y * width + x1 + 8, y * width + x2 + 8, color);
            }
        }
    }
}
