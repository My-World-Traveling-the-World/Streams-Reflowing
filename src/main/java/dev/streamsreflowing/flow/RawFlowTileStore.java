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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class RawFlowTileStore {
    private static final int MAGIC = 1397904433;
    private static final int VERSION = 1;
    private static final int REGION_CHUNKS = 32;
    private static final int PER_REGION = 1024;
    private static volatile Path storeDir;
    private static volatile long fingerprint;
    private static final Map<Long, Region> REGIONS;

    private RawFlowTileStore() {
    }

    public static synchronized void initStore(Path dir, long fp) {
        storeDir = dir;
        fingerprint = fp;
        REGIONS.clear();
    }

    private static boolean enabled() {
        return storeDir != null;
    }

    private static long regionKey(int rx, int rz) {
        return (long)rx << 32 ^ (long)rz & 0xFFFFFFFFL;
    }

    private static int slot(int cx, int cz) {
        return Math.floorMod(cz, 32) * 32 + Math.floorMod(cx, 32);
    }

    public static RawFlowTiles.Tile load(int cx, int cz) {
        if (!RawFlowTileStore.enabled()) {
            return null;
        }
        int rx = Math.floorDiv(cx, 32);
        int rz = Math.floorDiv(cz, 32);
        Region region = REGIONS.computeIfAbsent(RawFlowTileStore.regionKey(rx, rz), k -> RawFlowTileStore.readRegion(rx, rz));
        return region.tiles[RawFlowTileStore.slot(cx, cz)];
    }

    public static void store(int cx, int cz, RawFlowTiles.Tile tile) {
        if (!RawFlowTileStore.enabled()) {
            return;
        }
        int rx = Math.floorDiv(cx, 32);
        int rz = Math.floorDiv(cz, 32);
        Region region = REGIONS.computeIfAbsent(RawFlowTileStore.regionKey(rx, rz), k -> RawFlowTileStore.readRegion(rx, rz));
        region.tiles[RawFlowTileStore.slot((int)cx, (int)cz)] = tile;
        region.dirty = true;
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
        if (!RawFlowTileStore.enabled()) {
            return;
        }
        for (Map.Entry<Long, Region> e : REGIONS.entrySet()) {
            Region region = e.getValue();
            if (!region.dirty) continue;
            region.dirty = false;
            long k = e.getKey();
            RawFlowTileStore.writeRegion((int)(k >> 32), (int)k, region);
        }
    }

    private static void writeRegion(int rx, int rz, Region region) {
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
            Constants.LOG.debug("Saved flow-tile region ({},{}): {} chunks with flow", rx, rz, count);
        }
        catch (IOException | RuntimeException e) {
            region.dirty = true;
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
        storeDir = null;
    }

    static {
        REGIONS = new ConcurrentHashMap<Long, Region>();
    }

    private static final class Region {
        final RawFlowTiles.Tile[] tiles = new RawFlowTiles.Tile[1024];
        volatile boolean dirty;

        private Region() {
        }
    }
}

