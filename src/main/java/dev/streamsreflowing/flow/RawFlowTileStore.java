/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.flow;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.flow.RawFlowTiles;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class RawFlowTileStore {
    private static final int MAGIC = 1397904433;
    private static final int VERSION = 1;
    private static final int REGION_CHUNKS = 32;
    private static final int PER_REGION = REGION_CHUNKS * REGION_CHUNKS;
    // 与预生成半径无关。16 个全满区域约 17 MiB，磁盘失败的脏区域留到下一次 flush 重试。
    static final int MAX_REGIONS = 16;
    private static final long REGION_BYTES = 128L + (long) PER_REGION * Integer.BYTES;
    private static final long TILE_BYTES = 72L + (long) RawFlowTiles.COLUMNS * (2 + Short.BYTES);
    private static final LinkedHashMap<Long, Region> REGIONS = new LinkedHashMap<>(16, 0.75f, true);
    private static Path storeDir;
    private static long fingerprint;
    private static volatile long estimatedHeapBytes;

    private RawFlowTileStore() {
    }

    public static synchronized void initStore(Path dir, long fp) {
        storeDir = dir;
        fingerprint = fp;
        REGIONS.clear();
        estimatedHeapBytes = 0;
    }

    public static long estimatedHeapBytes() {
        return estimatedHeapBytes;
    }

    private static long regionKey(int rx, int rz) {
        return (long)rx << 32 ^ (long)rz & 0xFFFFFFFFL;
    }

    private static int slot(int cx, int cz) {
        return Math.floorMod(cz, REGION_CHUNKS) * REGION_CHUNKS + Math.floorMod(cx, REGION_CHUNKS);
    }

    public static synchronized RawFlowTiles.Tile load(int cx, int cz) {
        return storeDir == null ? null : regionFor(cx, cz).tiles[slot(cx, cz)];
    }

    public static synchronized void store(int cx, int cz, RawFlowTiles.Tile tile) {
        if (storeDir == null) return;
        Region region = regionFor(cx, cz);
        int slot = slot(cx, cz);
        if (region.tiles[slot] == null) {
            region.count++;
            estimatedHeapBytes += TILE_BYTES;
        }
        region.tiles[slot] = tile;
        region.dirty = true;
    }

    private static Region regionFor(int cx, int cz) {
        int rx = Math.floorDiv(cx, REGION_CHUNKS);
        int rz = Math.floorDiv(cz, REGION_CHUNKS);
        long key = regionKey(rx, rz);
        Region region = REGIONS.get(key);
        if (region == null) {
            trimTo(MAX_REGIONS - 1);
            region = readRegion(rx, rz);
            REGIONS.put(key, region);
            estimatedHeapBytes += REGION_BYTES + region.count * TILE_BYTES;
        }
        return region;
    }

    private static void trimTo(int limit) {
        var oldest = REGIONS.entrySet().iterator();
        while (REGIONS.size() > limit && oldest.hasNext()) {
            var entry = oldest.next();
            Region region = entry.getValue();
            if (region.retryOnFlush) continue;
            if (region.dirty) writeRegion(entry.getKey(), region);
            if (region.dirty) continue;
            oldest.remove();
            estimatedHeapBytes -= REGION_BYTES + region.count * TILE_BYTES;
        }
    }

    private static Path fileFor(int rx, int rz) {
        return storeDir.resolve("t." + rx + "." + rz + ".srt");
    }

    private static Region readRegion(int rx, int rz) {
        Region region = new Region();
        Path f = RawFlowTileStore.fileFor(rx, rz);
        if (!Files.isRegularFile(f)) {
            return region;
        }
        // 按区块传输 256 个大端 short，复用区域内的转换缓冲区。
        try (InputStream raw = Files.newInputStream(f);
             var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw, 8192)))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION || in.readLong() != fingerprint) {
                return region;
            }
            byte[] present = new byte[PER_REGION / Byte.SIZE];
            in.readFully(present);
            byte[] heightBytes = new byte[RawFlowTiles.COLUMNS * Short.BYTES];
            var heights = ByteBuffer.wrap(heightBytes).asShortBuffer();
            for (int i = 0; i < PER_REGION; i++) {
                if ((present[i >> 3] & 1 << (i & 7)) == 0) continue;
                byte[] dirX = new byte[RawFlowTiles.COLUMNS];
                byte[] dirZ = new byte[RawFlowTiles.COLUMNS];
                short[] surfaceY = new short[RawFlowTiles.COLUMNS];
                in.readFully(dirX);
                in.readFully(dirZ);
                in.readFully(heightBytes);
                heights.get(0, surfaceY);
                region.tiles[i] = new RawFlowTiles.Tile(dirX, dirZ, surfaceY);
                region.count++;
            }
            // GZIPInputStream 读到 EOF 才核对 CRC 和解压长度；额外正文也不能算完整区域。
            if (in.read() != -1) throw new IOException("Unexpected flow-tile data");
            return region;
        }
        catch (IOException | RuntimeException e) {
            Constants.LOG.debug("Flow-tile region ({},{}) unreadable, rebuilding: {}", rx, rz, e.toString());
            return new Region();
        }
    }

    public static synchronized void flush() {
        for (var entry : REGIONS.entrySet()) {
            Region region = entry.getValue();
            if (region.dirty) writeRegion(entry.getKey(), region);
        }
        trimTo(MAX_REGIONS);
    }

    private static void writeRegion(long key, Region region) {
        int rx = (int) (key >> 32);
        int rz = (int) key;
        Path tmp = null;
        try {
            Files.createDirectories(storeDir);
            byte[] present = new byte[PER_REGION / Byte.SIZE];
            int count = 0;
            for (int i = 0; i < PER_REGION; ++i) {
                if (region.tiles[i] == null || !RawFlowTileStore.hasFlow(region.tiles[i])) continue;
                int n = i >> 3;
                present[n] = (byte)(present[n] | (byte)(1 << (i & 7)));
                ++count;
            }
            Path target = fileFor(rx, rz);
            tmp = Files.createTempFile(storeDir, target.getFileName() + ".", ".tmp");
            try (OutputStream raw = Files.newOutputStream(tmp);
                 var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw, 8192)))) {
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeLong(fingerprint);
                out.write(present);
                byte[] heightBytes = new byte[RawFlowTiles.COLUMNS * Short.BYTES];
                var heights = ByteBuffer.wrap(heightBytes).asShortBuffer();
                for (int i = 0; i < PER_REGION; ++i) {
                    if ((present[i >> 3] & 1 << (i & 7)) == 0) continue;
                    RawFlowTiles.Tile t = region.tiles[i];
                    out.write(t.dirX());
                    out.write(t.dirZ());
                    heights.put(0, t.surfaceY(), 0, RawFlowTiles.COLUMNS);
                    out.write(heightBytes);
                }
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
            region.dirty = false;
            region.retryOnFlush = false;
            Constants.LOG.debug("Saved flow-tile region ({},{}): {} chunks with flow", rx, rz, count);
        }
        catch (IOException | RuntimeException e) {
            region.retryOnFlush = true;
            Constants.LOG.debug("Could not save flow-tile region ({},{}): {}", rx, rz, e.toString());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException failure) {
                    Constants.LOG.debug("Could not clean up flow-tile file {}: {}", tmp, failure.toString());
                }
            }
        }
    }

    private static boolean hasFlow(RawFlowTiles.Tile t) {
        for (int i = 0; i < t.dirX().length; ++i) {
            if (t.dirX()[i] == 0 && t.dirZ()[i] == 0) continue;
            return true;
        }
        return false;
    }

    public static synchronized void close() {
        RawFlowTileStore.flush();
        REGIONS.clear();
        estimatedHeapBytes = 0;
        storeDir = null;
    }

    private static final class Region {
        final RawFlowTiles.Tile[] tiles = new RawFlowTiles.Tile[PER_REGION];
        int count;
        boolean dirty;
        boolean retryOnFlush;

        private Region() {
        }
    }
}

