package dev.streamsreflowing.worldgen.compat;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** 可选 API 夹具只存在于独立加载器，主测试环境继续保持未安装 RTF。 */
final class RtfBridgeFixture extends URLClassLoader {
    private static final String PREFIX = "raccoonman.reterraforged.world.worldgen.";
    private static final String BRIDGE = RTFBridge.class.getName();
    private static final String ACCESS = RtfCellAccess.class.getName();
    private final Class<?> bridge;

    private RtfBridgeFixture(URL[] urls) throws ClassNotFoundException {
        super(urls, RtfBridgeFixture.class.getClassLoader());
        bridge = loadClass(BRIDGE);
    }

    static RtfBridgeFixture absent() throws Exception {
        return new RtfBridgeFixture(new URL[0]);
    }

    static RtfBridgeFixture compile(Path directory, boolean wrongHeightType) throws Exception {
        return compile(directory, wrongHeightType, false);
    }

    static RtfBridgeFixture compile(Path directory, boolean wrongHeightType, boolean fatalInitializer)
            throws Exception {
        String heightType = wrongHeightType ? "double" : "float";
        Map<String, String> sources = Map.of(
                "RTFRandomState", """
                        public class RTFRandomState {
                            public GeneratorContext context;
                            public GeneratorContext generatorContext() { return context; }
                        }
                        """,
                "GeneratorContext", """
                        public class GeneratorContext {
                            public cell.heightmap.WorldLookup lookup;
                            public cell.heightmap.Levels levels = new cell.heightmap.Levels();
                        }
                        """,
                "cell.heightmap.Levels", """
                        public class Levels { public int worldHeight = 384; }
                        """,
                "cell.Cell", """
                        public class Cell {
                            public %s height;
                            public Object terrain;
                            public float riverWaterLevel;
                            public long owner;
                        }
                        """.formatted(heightType),
                "cell.terrain.TerrainType", fatalInitializer ? """
                        public class TerrainType {
                            public static final Object RIVER = river();
                            private static Object river() { throw new StackOverflowError("fixture fatal"); }
                        }
                        """ : """
                        public class TerrainType { public static final Object RIVER = new Object(); }
                        """,
                "cell.heightmap.WorldLookup", """
                        public class WorldLookup {
                            public final java.util.concurrent.atomic.AtomicInteger calls =
                                    new java.util.concurrent.atomic.AtomicInteger();
                            public final java.util.concurrent.atomic.AtomicInteger failures =
                                    new java.util.concurrent.atomic.AtomicInteger();
                            public volatile java.util.concurrent.CountDownLatch entered;
                            public volatile java.util.concurrent.CountDownLatch release;
                            public volatile Error fatal;
                            public raccoonman.reterraforged.world.worldgen.cell.Cell applyCell(
                                    raccoonman.reterraforged.world.worldgen.cell.Cell cell,
                                    int x, int z, boolean cache) {
                                calls.incrementAndGet();
                                if (cache) throw new AssertionError("cache flag");
                                long thread = Thread.currentThread().threadId();
                                if (cell.owner != 0 && cell.owner != thread) {
                                    throw new AssertionError("mutable cell shared between threads");
                                }
                                cell.owner = thread;
                                if (entered != null) {
                                    entered.countDown();
                                    try { release.await(); }
                                    catch (InterruptedException failure) {
                                        Thread.currentThread().interrupt();
                                        throw new IllegalStateException(failure);
                                    }
                                }
                                if (failures.getAndUpdate(value -> Math.max(0, value - 1)) > 0) {
                                    throw new IllegalStateException("fixture sample failure");
                                }
                                if (fatal != null) throw fatal;
                                cell.height = (x - z) / 1000.0f;
                                cell.terrain = x < 0
                                        ? raccoonman.reterraforged.world.worldgen.cell.terrain.TerrainType.RIVER
                                        : null;
                                cell.riverWaterLevel = (float) cell.height + 0.025f;
                                return cell;
                            }
                        }
                        """,
                "IFlowFieldHolder", """
                        public interface IFlowFieldHolder {
                            ChunkFlowField reterraforged$getFlowField();
                        }
                        """,
                "ChunkFlowField", """
                        public class ChunkFlowField {
                            public boolean rivers = true;
                            public byte[] grid = new byte[256];
                            public boolean hasRivers() { return rivers; }
                            public byte[] getRawGrid() { return grid; }
                        }
                        """,
                "FlowHolder", """
                        public class FlowHolder implements IFlowFieldHolder {
                            public ChunkFlowField field = new ChunkFlowField();
                            public ChunkFlowField reterraforged$getFlowField() { return field; }
                        }
                        """);
        List<SimpleJavaFileObject> units = new ArrayList<>();
        sources.forEach((name, body) -> {
            int split = name.lastIndexOf('.');
            String packageName = PREFIX.substring(0, PREFIX.length() - 1)
                    + (split < 0 ? "" : "." + name.substring(0, split));
            String source = "package " + packageName + ";\n"
                    + body.replace("cell.heightmap.", PREFIX + "cell.heightmap.");
            units.add(new SimpleJavaFileObject(URI.create(
                    "string:///" + (PREFIX + name).replace('.', '/') + ".java"),
                    javax.tools.JavaFileObject.Kind.SOURCE) {
                @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return source;
                }
            });
        });
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("RTF 入口测试需要 JDK");
        try (var files = compiler.getStandardFileManager(null, null, null)) {
            if (!compiler.getTask(null, files, null, List.of("--release", "21", "-d",
                    directory.toString()), null, units).call()) {
                throw new IllegalStateException("RTF API 夹具编译失败");
            }
        }
        return new RtfBridgeFixture(new URL[] {directory.toUri().toURL()});
    }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!name.startsWith(PREFIX) && !name.startsWith(BRIDGE) && !name.startsWith(ACCESS)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> type = findLoadedClass(name);
            if (type == null && name.startsWith(PREFIX)) type = findClass(name);
            if (type == null) {
                try (var input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    if (input == null) throw new ClassNotFoundException(name);
                    byte[] bytes = input.readAllBytes();
                    type = defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            if (resolve) resolveClass(type);
            return type;
        }
    }

    Object create(String name) throws Exception {
        return loadClass(PREFIX + name).getConstructor().newInstance();
    }

    Object world(Object lookup) throws Exception {
        Object context = create("GeneratorContext");
        context.getClass().getField("lookup").set(context, lookup);
        Object world = create("RTFRandomState");
        ready(world, context);
        return world;
    }

    void ready(Object world, Object context) throws Exception {
        world.getClass().getField("context").set(world, context);
    }

    boolean available() throws Exception {
        return (boolean) invoke(bridge.getMethod("available"), null);
    }

    Object handle(Object world) throws Exception {
        return invoke(bridge.getMethod("handleFor", Object.class), null, world);
    }

    byte[] flow(Object holder) throws Exception {
        return (byte[]) invoke(bridge.getMethod("flowUnderlay", Object.class), null, holder);
    }

    Object query(Object handle, String name, int x, int z) throws Exception {
        return invoke(handle.getClass().getMethod(name, int.class, int.class), handle, x, z);
    }

    AtomicInteger counter(Object lookup, String name) throws Exception {
        return (AtomicInteger) lookup.getClass().getField(name).get(lookup);
    }

    void block(Object lookup, CountDownLatch entered, CountDownLatch release) throws Exception {
        lookup.getClass().getField("entered").set(lookup, entered);
        lookup.getClass().getField("release").set(lookup, release);
    }

    private static Object invoke(Method method, Object target, Object... arguments) throws Exception {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception cause) throw cause;
            if (failure.getCause() instanceof Error cause) throw cause;
            throw failure;
        }
    }
}
