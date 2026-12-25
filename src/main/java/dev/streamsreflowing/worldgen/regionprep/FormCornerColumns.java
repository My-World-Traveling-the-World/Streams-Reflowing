package dev.streamsreflowing.worldgen.regionprep;

import java.util.Arrays;

/** 最近单元的四条角点列，移动时复用共享边并重排原有值数组。 */
final class FormCornerColumns {
    final int[] xs = new int[4];
    final int[] zs = new int[4];
    final int[] lowest = new int[4];
    private final int[] nextLowest = new int[4];
    private final int[] sources = new int[4];
    private double[][] buffer;

    void reset() {
        buffer = null;
    }

    double[][] move(double[][] values, boolean compatible, int minX, int minZ, int width, int layers) {
        if (buffer == null || buffer.length != values.length) buffer = new double[values.length][];
        int used = 0;
        Arrays.fill(sources, -1);
        for (int corner = 0; corner < 4; corner++) {
            nextLowest[corner] = layers;
            int x = minX + (corner & 1) * width;
            int z = minZ + (corner >>> 1) * width;
            if (!compatible) continue;
            for (int source = 0; source < 4; source++) {
                if (xs[source] != x || zs[source] != z) continue;
                sources[corner] = source;
                nextLowest[corner] = lowest[source];
                used |= 1 << source;
                break;
            }
        }
        if (used != 0) {
            for (int corner = 0; corner < 4; corner++) {
                if (sources[corner] < 0) {
                    int source = Integer.numberOfTrailingZeros(~used);
                    sources[corner] = source;
                    used |= 1 << source;
                }
                for (int marker = 0; marker < values.length / 4; marker++) {
                    buffer[marker * 4 + corner] = values[marker * 4 + sources[corner]];
                }
            }
            var previousBuffer = values;
            values = buffer;
            buffer = previousBuffer;
            System.arraycopy(nextLowest, 0, lowest, 0, 4);
        } else {
            Arrays.fill(lowest, layers);
        }
        xs[0] = xs[2] = minX;
        xs[1] = xs[3] = minX + width;
        zs[0] = zs[1] = minZ;
        zs[2] = zs[3] = minZ + width;
        return values;
    }
}
