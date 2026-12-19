package dev.streamsreflowing.core.river;

import java.util.Arrays;
import java.util.List;

/**
 * 按湖泊覆盖范围建立 64 格分桶索引。每个湖登记到其掩码可能覆盖的全部桶，
 * 查询时仍使用 {@link Lake#covers(int, int)} 精确确认，因此命中结果与全表扫描一致。
 * 桶内保留湖泊输入顺序，确保调用方原有的先命中优先级不变。
 */
final class LakeCoverIndex {
    private static final int BUCKET_SIZE = 64;

    private final int minBucketX;
    private final int minBucketZ;
    private final int bucketWidth;
    private final int bucketHeight;
    private final int[] starts;
    private final int[] lakeIndexes;

    LakeCoverIndex(List<Lake> lakes) {
        int minimumX = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;

        for (Lake lake : lakes) {
            int[] bounds = bucketBounds(lake);
            minimumX = Math.min(minimumX, bounds[0]);
            maximumX = Math.max(maximumX, bounds[1]);
            minimumZ = Math.min(minimumZ, bounds[2]);
            maximumZ = Math.max(maximumZ, bounds[3]);
        }

        if (lakes.isEmpty()) {
            minimumX = 0;
            minimumZ = 0;
            maximumX = 0;
            maximumZ = 0;
        }

        minBucketX = minimumX;
        minBucketZ = minimumZ;
        bucketWidth = maximumX - minimumX + 1;
        bucketHeight = maximumZ - minimumZ + 1;

        int bucketCount = bucketWidth * bucketHeight;
        int[] counts = new int[bucketCount + 1];
        for (Lake lake : lakes) {
            int[] bounds = bucketBounds(lake);
            for (int bucketZ = bounds[2] - minimumZ; bucketZ <= bounds[3] - minimumZ; bucketZ++) {
                for (int bucketX = bounds[0] - minimumX; bucketX <= bounds[1] - minimumX; bucketX++) {
                    counts[bucketZ * bucketWidth + bucketX + 1]++;
                }
            }
        }

        for (int index = 0; index < bucketCount; index++) {
            counts[index + 1] += counts[index];
        }
        starts = counts;
        lakeIndexes = new int[counts[bucketCount]];
        int[] nextIndexes = Arrays.copyOf(counts, bucketCount);

        for (int lakeIndex = 0; lakeIndex < lakes.size(); lakeIndex++) {
            int[] bounds = bucketBounds(lakes.get(lakeIndex));
            for (int bucketZ = bounds[2] - minimumZ; bucketZ <= bounds[3] - minimumZ; bucketZ++) {
                for (int bucketX = bounds[0] - minimumX; bucketX <= bounds[1] - minimumX; bucketX++) {
                    int bucket = bucketZ * bucketWidth + bucketX;
                    lakeIndexes[nextIndexes[bucket]++] = lakeIndex;
                }
            }
        }
    }

    private static int[] bucketBounds(Lake lake) {
        int halfSpacing = lake.spacing() >> 1;
        int firstX = lake.cellMinX() - halfSpacing;
        int firstZ = lake.cellMinZ() - halfSpacing;
        return new int[]{
                Math.floorDiv(firstX, BUCKET_SIZE),
                Math.floorDiv(firstX + lake.cellsWide() * lake.spacing() - 1, BUCKET_SIZE),
                Math.floorDiv(firstZ, BUCKET_SIZE),
                Math.floorDiv(firstZ + lake.cellsHigh() * lake.spacing() - 1, BUCKET_SIZE)
        };
    }

    int bucket(int x, int z) {
        int bucketX = Math.floorDiv(x, BUCKET_SIZE) - minBucketX;
        int bucketZ = Math.floorDiv(z, BUCKET_SIZE) - minBucketZ;
        if (bucketX < 0 || bucketX >= bucketWidth || bucketZ < 0 || bucketZ >= bucketHeight) {
            return -1;
        }
        return bucketZ * bucketWidth + bucketX;
    }

    int from(int bucket) {
        return bucket < 0 ? 0 : starts[bucket];
    }

    int to(int bucket) {
        return bucket < 0 ? 0 : starts[bucket + 1];
    }

    int item(int index) {
        return lakeIndexes[index];
    }
}
