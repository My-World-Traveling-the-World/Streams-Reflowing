package dev.streamsreflowing.flow;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RawFlowTileStoreTest {
    @TempDir Path dir;

    @AfterEach
    void close() {
        RawFlowTileStore.close();
        RawFlowTiles.clear();
    }

    @Test
    void dirtyRegionEvictionPreservesDataAndCapsRetainedBytes() {
        RawFlowTileStore.initStore(dir, 42L);
        RawFlowTileStore.store(-32, -1, sampleTile());
        long oneRegion = RawFlowTileStore.estimatedHeapBytes();
        assertTrue(oneRegion > 1024);
        RawFlowTileStore.store(-32, -1, sampleTile());
        assertEquals(oneRegion, RawFlowTileStore.estimatedHeapBytes());
        // 回放报告中的 57,344 块，给每个区块独立水流数组，验证持续写入时不会随里程增长。
        long plateau = 0;
        for (int region = 0; region < 56; region++) {
            for (int i = 0; i < 1024; i++) {
                RawFlowTileStore.store((region - 1) * 32 + i % 32, i / 32 - 32, sampleTile());
            }
            if (region + 1 == RawFlowTileStore.MAX_REGIONS) plateau = RawFlowTileStore.estimatedHeapBytes();
            if (region + 1 > RawFlowTileStore.MAX_REGIONS) assertEquals(plateau, RawFlowTileStore.estimatedHeapBytes());
        }
        assertTrue(plateau > 16L << 20 && plateau < 18L << 20);
        assertTrue(Files.isRegularFile(dir.resolve("t.-1.-1.srt")));
        assertTile(sampleTile(), RawFlowTileStore.load(-32, -1));
        assertEquals(plateau, RawFlowTileStore.estimatedHeapBytes());
        RawFlowTileStore.close();
        assertEquals(0, RawFlowTileStore.estimatedHeapBytes());
    }

    @Test
    void failedEvictionKeepsTilesUntilAFlushSucceeds() throws IOException {
        Path blocker = Files.createDirectory(dir.resolve("t.0.0.srt"));
        Files.writeString(blocker.resolve("blocker"), "occupied");
        RawFlowTileStore.initStore(dir, 42L);
        for (int i = 0; i <= RawFlowTileStore.MAX_REGIONS; i++) {
            RawFlowTileStore.store(i * 32, 0, sampleTile());
        }
        assertTile(sampleTile(), RawFlowTileStore.load(0, 0));
        Files.move(blocker, dir.resolve("occupied"));
        RawFlowTileStore.flush();
        RawFlowTileStore.initStore(dir, 42L);
        assertTile(sampleTile(), RawFlowTileStore.load(0, 0));
    }

    @Test
    void readOnlyWorkloadAlsoBoundsTheHotTileCache() {
        RawFlowTileStore.initStore(dir, 42L);
        var original = sampleTile();
        for (int i = 0; i <= RawFlowTiles.MAX_CACHED; i++) {
            RawFlowTileStore.store(i % 32, i / 32, original);
        }
        RawFlowTileStore.close();
        RawFlowTileStore.initStore(dir, 42L);
        for (int i = 0; i <= RawFlowTiles.MAX_CACHED; i++) {
            assertNotNull(RawFlowTiles.get(i % 32, i / 32));
        }
        var changed = sampleTile();
        changed.dirX()[0] = 45;
        RawFlowTileStore.store(0, 0, changed);
        assertTile(changed, RawFlowTiles.get(0, 0));
    }

    @Test
    void versionOneHeightsUseBigEndianAndNoTrailingData() throws IOException {
        var tile = sampleTile();
        Path file = dir.resolve("t.0.0.srt");
        for (boolean extraByte : new boolean[]{false, true}) {
            try (var out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))) {
                out.writeInt(1397904433);
                out.writeInt(1);
                out.writeLong(42L);
                var present = new byte[128];
                present[0] = 1;
                out.write(present);
                out.write(tile.dirX());
                out.write(tile.dirZ());
                for (short y : tile.surfaceY()) out.writeShort(y);
                if (extraByte) out.writeByte(0);
            }
            RawFlowTileStore.initStore(dir, 42L);
            var restored = RawFlowTileStore.load(0, 0);
            if (extraByte) assertNull(restored);
            else assertTile(tile, restored);
        }
    }

    @Test
    void damagedGzipTrailerDiscardsTheWholeRegionAndAllowsRebuild() throws IOException {
        RawFlowTileStore.initStore(dir, 123L);
        var tile = sampleTile();
        RawFlowTileStore.store(-32, 0, tile);
        RawFlowTileStore.store(-1, 31, tile);
        RawFlowTileStore.close();
        Path file = dir.resolve("t.-1.0.srt");
        byte[] original = Files.readAllBytes(file);
        byte[] badCrc = original.clone();
        badCrc[badCrc.length - 8] ^= 1;
        for (byte[] damaged : new byte[][]{badCrc, Arrays.copyOf(original, original.length - 1)}) {
            Files.write(file, damaged);
            RawFlowTileStore.initStore(dir, 123L);
            assertNull(RawFlowTileStore.load(-32, 0));
            assertNull(RawFlowTileStore.load(-1, 31));
            RawFlowTileStore.store(-1, 31, tile);
            RawFlowTileStore.close();
            RawFlowTileStore.initStore(dir, 123L);
            assertNull(RawFlowTileStore.load(-32, 0));
            assertTile(tile, RawFlowTileStore.load(-1, 31));
            RawFlowTileStore.close();
        }
    }

    @Test
    void failedPublicationRetriesOnNextFlushWithoutAnotherStore() throws IOException {
        Path target = Files.createDirectory(dir.resolve("t.0.0.srt"));
        Files.writeString(target.resolve("blocker"), "occupied");
        RawFlowTileStore.initStore(dir, 42L);
        var tile = sampleTile();
        RawFlowTileStore.store(0, 0, tile);
        RawFlowTileStore.flush();
        try (var files = Files.list(dir)) {
            assertEquals(1L, files.count(), "发布失败必须清理本次临时文件");
        }
        Files.move(target, dir.resolve("occupied"));
        RawFlowTileStore.flush();
        RawFlowTileStore.initStore(dir, 42L);
        assertTile(tile, RawFlowTileStore.load(0, 0));
    }

    private static RawFlowTiles.Tile sampleTile() {
        var tile = new RawFlowTiles.Tile(new byte[256], new byte[256], new short[256]);
        for (int i = 0; i < 256; i++) {
            tile.dirX()[i] = (byte) i;
            tile.dirZ()[i] = (byte) -i;
            tile.surfaceY()[i] = (short) (i - 64);
        }
        tile.surfaceY()[255] = RawFlowTiles.NO_SURFACE;
        return tile;
    }

    private static void assertTile(RawFlowTiles.Tile expected, RawFlowTiles.Tile actual) {
        assertNotNull(actual);
        assertArrayEquals(expected.dirX(), actual.dirX());
        assertArrayEquals(expected.dirZ(), actual.dirZ());
        assertArrayEquals(expected.surfaceY(), actual.surfaceY());
    }
}
