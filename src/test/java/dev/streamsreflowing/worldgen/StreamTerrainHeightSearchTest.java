package dev.streamsreflowing.worldgen;

import java.lang.reflect.Method;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 直接执行生产二分，覆盖世界底部、跨零区间和正高度正常对照。 */
class StreamTerrainHeightSearchTest {
    @Test void binarySearchUsesSignedWorldCoordinates() throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        Method estimate = StreamTerrainCalibration.class.getDeclaredMethod("a",
                DensityFunction.class, int.class, int.class, int.class, int.class, int.class);
        estimate.setAccessible(true);
        for (int expected : new int[]{-63, -30, -1, 0, 1, 15, 64, 318}) {
            DensityFunction density = DensityFunctions.yClampedGradient(expected - 1, expected, 1, 0);
            double actual = (double) estimate.invoke(null, density, -128, 64, -64, 319, 8);
            assertEquals(expected, actual, "正式高度估算应跨零保持二分边界");
        }
    }

    @Test void correctedEstimatorUsesANewCalibrationTable() {
        assertEquals("fastcal-v11.txt", StreamTerrainCalibration.CALIBRATION_FILENAME,
                "旧校准表建立在错误估算高度上，修复后必须重新校准");
    }
}
