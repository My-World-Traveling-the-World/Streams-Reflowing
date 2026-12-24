package dev.streamsreflowing.compat.streamscontrol.gpu;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** 真实资源读取入口同时覆盖目录与 JAR 类路径，全程不接触 OpenCL 设备。 */
class OpenCLKernelResourceTest {
    private static final String RUNTIME = OpenCLRuntime.class.getName();

    @Test void runtimeReadsPackagedKernelAndInjectsOptionalNoiseTable() throws Exception {
        verifyKernel(OpenCLRuntime.class);
    }

    @Test void runtimeReadsKernelFromJarClasspath(@TempDir Path directory) throws Exception {
        Path jar = directory.resolve("streams-kernel.jar");
        try (var output = new JarOutputStream(Files.newOutputStream(jar))) {
            for (String resource : new String[] {
                    "dev/streamsreflowing/compat/streamscontrol/gpu/OpenCLRuntime.class",
                    "dev/streamsreflowing/compat/streamscontrol/gpu/OpenCLRuntime$RuntimeKey.class",
                    "dev/streamsreflowing/compat/streamscontrol/gpu/LithostitchedKernelSupport.class",
                    "streamsreflowing/opencl/StreamsExactHeightKernel.cl"
            }) {
                try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
                    assertNotNull(input, resource);
                    output.putNextEntry(new JarEntry(resource));
                    input.transferTo(output);
                    output.closeEntry();
                }
            }
        }
        try (var loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, getClass().getClassLoader()) {
            @Override public URL getResource(String name) {
                if (name.equals("streamsreflowing/opencl/StreamsExactHeightKernel.cl")) {
                    return findResource(name);
                }
                return super.getResource(name);
            }

            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.startsWith(RUNTIME)
                        && !name.equals(LithostitchedKernelSupport.class.getName())) {
                    return super.loadClass(name, resolve);
                }
                synchronized (getClassLoadingLock(name)) {
                    Class<?> type = findLoadedClass(name);
                    if (type == null) type = findClass(name);
                    if (resolve) resolveClass(type);
                    return type;
                }
            }
        }) {
            Class<?> runtime = loader.loadClass(RUNTIME);
            assertSame(loader, runtime.getClassLoader());
            assertEquals(jar.toUri().toURL(), runtime.getProtectionDomain().getCodeSource().getLocation());
            assertEquals("jar", runtime.getResource(
                    "/streamsreflowing/opencl/StreamsExactHeightKernel.cl").getProtocol());
            verifyKernel(runtime);
        }
    }

    private static void verifyKernel(Class<?> runtime) throws Exception {
        var method = runtime.getDeclaredMethod("readKernelSource");
        method.setAccessible(true);
        String source = (String) method.invoke(null);
        assertTrue(source.contains(OpenCLRuntime.ACCURATE_LATTICE_KERNEL));
        assertTrue(source.contains(OpenCLRuntime.ACCURATE_HEIGHT_KERNEL));
        assertTrue(source.contains("lithostitched_rand_vecs3d"));
        assertFalse(source.contains("/*__LITHOSTITCHED_FAST_NOISE_TABLE__*/"));
    }
}
