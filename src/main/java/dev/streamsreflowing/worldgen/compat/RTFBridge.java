/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.worldgen.compat;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.ColumnKey;
import dev.streamsreflowing.flow.RTFFlowUnderlay;
import dev.streamsreflowing.platform.Services;
import java.lang.invoke.WrongMethodTypeException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RTFBridge {
    private static volatile boolean a;
    private static volatile Surface b;
    private static final Map<Object, Object> c;
    private static final Object d;
    private static final AtomicBoolean e;

    private RTFBridge() {
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * Enabled force condition propagation
     * Lifted jumps to return sites
     */
    private static Surface a() {
        if (a) return b;
        Class<RTFBridge> clazz = RTFBridge.class;
        synchronized (RTFBridge.class) {
            if (a) return b;
            if (!Boolean.getBoolean("streamsreflowing.nortf")) {
                try {
                    b = new Surface();
                    Constants.LOG.debug("Streams Reflowing: ReTerraForged bridge available.");
                }
                catch (LinkageError | ReflectiveOperationException | WrongMethodTypeException throwable) {
                    b = null;
                    Constants.LOG.debug("Streams Reflowing: no ReTerraForged bridge ({}).", (Object)throwable.toString());
                }
            }
            a = true;
            // ** MonitorExit[var0] (shouldn't be in output)
            return b;
        }
    }

    public static boolean available() {
        return Services.PLATFORM.reterraforgedCompat() && RTFBridge.a() != null;
    }

    public static byte[] flowUnderlay(Object object) {
        if (!Services.PLATFORM.reterraforgedCompat()) {
            return null;
        }
        Surface surface = RTFBridge.a();
        try {
            if (surface == null || object == null || !surface.k.isInstance(object)) {
                return null;
            }
            Object object2 = surface.l.invoke(object, new Object[0]);
            if (object2 == null || !((Boolean)surface.m.invoke(object2, new Object[0])).booleanValue()) {
                return null;
            }
            return RTFFlowUnderlay.convert((byte[])surface.n.invoke(object2, new Object[0]));
        }
        catch (LinkageError | ReflectiveOperationException throwable) {
            return null;
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static Handle handleFor(Object object) {
        Object object2;
        if (!Services.PLATFORM.reterraforgedCompat()) {
            return null;
        }
        Surface surface = RTFBridge.a();
        if (surface == null || object == null) {
            return null;
        }
        Object object3 = c;
        synchronized (object3) {
            Object object4 = c.get(object);
            if (object4 != null) {
                return object4 == d ? null : (Handle)object4;
            }
        }
        object3 = null;
        boolean bl = false;
        try {
            if (Class.forName("raccoonman.reterraforged.world.worldgen.RTFRandomState").isInstance(object)) {
                object2 = surface.a.invoke(object, new Object[0]);
                if (object2 == null) {
                    bl = true;
                } else {
                    Object object5 = surface.b.get(object2);
                    Object object6 = surface.c.get(object2);
                    if (object5 != null && object6 != null) {
                        object3 = new Handle(surface, object5, surface.d.getInt(object6));
                        Constants.LOG.info("Streams Reflowing: reading terrain and rivers from ReTerraForged for this world.");
                    }
                }
            }
        }
        catch (LinkageError | ReflectiveOperationException throwable) {
            Constants.LOG.debug("Streams Reflowing: RTF handle failed ({}).", (Object)throwable.toString());
        }
        if (bl) {
            RTFBridge.b();
            return null;
        }
        object2 = c;
        synchronized (object2) {
            c.put(object, object3 == null ? d : object3);
        }
        return (Handle)object3;
    }

    private static void b() {
        if (e.compareAndSet(false, true)) {
            Constants.LOG.warn("Streams Reflowing: ReTerraForged is installed but its terrain was not available when this world's streams were prepared, so heights are being read the slow way. If stream generation is slow here, please report this line.");
        }
    }

    static {
        c = new WeakHashMap<Object, Object>();
        d = new Object();
        e = new AtomicBoolean();
    }

    private static final class Surface {
        final Method a;
        final Field b;
        final Field c;
        final Field d;
        final Method e;
        final Constructor<?> f;
        final Field g;
        final Field h;
        final Field i;
        final Object j;
        final Class<?> k;
        final Method l;
        final Method m;
        final Method n;
        final RtfCellAccess cells;

        Surface() throws ReflectiveOperationException {
            Class<?> clazz = Class.forName("raccoonman.reterraforged.world.worldgen.RTFRandomState");
            Class<?> clazz2 = Class.forName("raccoonman.reterraforged.world.worldgen.GeneratorContext");
            Class<?> clazz3 = Class.forName("raccoonman.reterraforged.world.worldgen.cell.heightmap.WorldLookup");
            Class<?> clazz4 = Class.forName("raccoonman.reterraforged.world.worldgen.cell.heightmap.Levels");
            Class<?> clazz5 = Class.forName("raccoonman.reterraforged.world.worldgen.cell.Cell");
            Class<?> clazz6 = Class.forName("raccoonman.reterraforged.world.worldgen.cell.terrain.TerrainType");
            this.a = clazz.getMethod("generatorContext", new Class[0]);
            this.b = clazz2.getField("lookup");
            this.c = clazz2.getField("levels");
            this.d = clazz4.getField("worldHeight");
            this.e = clazz3.getMethod("applyCell", clazz5, Integer.TYPE, Integer.TYPE, Boolean.TYPE);
            this.f = clazz5.getConstructor(new Class[0]);
            this.g = clazz5.getField("height");
            this.h = clazz5.getField("terrain");
            this.i = clazz5.getField("riverWaterLevel");
            this.j = clazz6.getField("RIVER").get(null);
            this.k = Class.forName("raccoonman.reterraforged.world.worldgen.IFlowFieldHolder");
            Class<?> clazz7 = Class.forName("raccoonman.reterraforged.world.worldgen.ChunkFlowField");
            this.l = this.k.getMethod("reterraforged$getFlowField", new Class[0]);
            this.m = clazz7.getMethod("hasRivers", new Class[0]);
            this.n = clazz7.getMethod("getRawGrid", new Class[0]);
            this.cells = new RtfCellAccess(this.e, this.g, this.h, this.i, this.j);
        }
    }

    public static final class Handle {
        private final Surface a;
        private final Object b;
        private final int c;
        private final ThreadLocal<Object> d;
        private static final int MAX_CACHED_COLUMNS = 400_000;
        private final Map<Long, RtfCellAccess.Sample> samples = new ConcurrentHashMap<>();
        private final Map<Long, CompletableFuture<RtfCellAccess.Sample>> pending = new ConcurrentHashMap<>();
        private final ArrayDeque<Long> insertionOrder = new ArrayDeque<>();

        Handle(Surface surface, Object object, int n) {
            this.a = surface;
            this.b = object;
            this.c = n;
            this.d = ThreadLocal.withInitial(() -> {
                try {
                    return surface.f.newInstance(new Object[0]);
                }
                catch (ReflectiveOperationException reflectiveOperationException) {
                    throw new IllegalStateException(reflectiveOperationException);
                }
            });
        }

        private RtfCellAccess.Sample sample(int x, int z) {
            long key = ColumnKey.of(x, z);
            var cached = samples.get(key);
            if (cached != null) return cached;
            var result = new CompletableFuture<RtfCellAccess.Sample>();
            var existing = pending.putIfAbsent(key, result);
            if (existing != null) return await(existing);
            try {
                cached = samples.get(key);
                if (cached == null) {
                    cached = a.cells.sample(b, d.get(), x, z, c);
                    retain(key, cached);
                }
                result.complete(cached);
                return cached;
            } catch (RuntimeException | Error failure) {
                result.completeExceptionally(failure);
                throw failure;
            } finally {
                pending.remove(key, result);
            }
        }

        private void retain(long key, RtfCellAccess.Sample sample) {
            // 只串行发布完成值和逐出一列，在途拥有者不参与容量清理。
            synchronized (insertionOrder) {
                if (samples.size() >= MAX_CACHED_COLUMNS) {
                    samples.remove(insertionOrder.removeFirst());
                }
                samples.put(key, sample);
                insertionOrder.addLast(key);
            }
        }

        private static RtfCellAccess.Sample await(CompletableFuture<RtfCellAccess.Sample> result) {
            try {
                return result.join();
            } catch (CompletionException failure) {
                if (failure.getCause() instanceof RuntimeException cause) throw cause;
                if (failure.getCause() instanceof Error cause) throw cause;
                throw failure;
            }
        }

        public double height(int n, int n2) {
            return sample(n, n2).height();
        }

        public boolean river(int n, int n2) {
            return sample(n, n2).river();
        }

        public double riverSurface(int n, int n2) {
            return sample(n, n2).riverSurface();
        }
    }
}

