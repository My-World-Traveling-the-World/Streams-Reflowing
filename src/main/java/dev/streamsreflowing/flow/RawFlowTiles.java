/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.flow;

import java.util.LinkedHashMap;

public final class RawFlowTiles {
    public static final int COLUMNS = 256;
    public static final short NO_SURFACE = Short.MIN_VALUE;
    static final int MAX_CACHED = 4096;
    private static final LinkedHashMap<Long, Tile> CACHE = new LinkedHashMap<>();

    private RawFlowTiles() {
    }

    private static long key(int cx, int cz) {
        return (long)cx << 32 ^ (long)cz & 0xFFFFFFFFL;
    }

    public static synchronized void put(int cx, int cz, Tile tile) {
        RawFlowTileStore.store(cx, cz, tile);
        remember(key(cx, cz), tile);
    }

    public static synchronized Tile get(int cx, int cz) {
        long key = key(cx, cz);
        Tile tile = CACHE.get(key);
        if (tile != null) return tile;
        tile = RawFlowTileStore.load(cx, cz);
        if (tile != null) remember(key, tile);
        return tile;
    }

    private static void remember(long key, Tile tile) {
        CACHE.put(key, tile);
        if (CACHE.size() > MAX_CACHED) CACHE.pollFirstEntry();
    }

    public static synchronized void clear() {
        CACHE.clear();
    }

    public record Tile(byte[] dirX, byte[] dirZ, short[] surfaceY) {
    }
}

