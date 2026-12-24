package dev.streamsreflowing.worldgen.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** 在可选适配初始化时绑定类型，逐列访问不再创建反射参数数组和装箱坐标。 */
final class RtfCellAccess {
    private final MethodHandle apply;
    private final MethodHandle height;
    private final MethodHandle terrain;
    private final MethodHandle riverWater;
    private final Object riverType;

    RtfCellAccess(Method apply, Field height, Field terrain, Field riverWater, Object riverType)
            throws IllegalAccessException {
        var lookup = MethodHandles.publicLookup();
        this.apply = lookup.unreflect(apply).asType(MethodType.methodType(void.class,
                Object.class, Object.class, int.class, int.class, boolean.class));
        this.height = lookup.unreflectGetter(height)
                .asType(MethodType.methodType(float.class, Object.class));
        this.terrain = lookup.unreflectGetter(terrain)
                .asType(MethodType.methodType(Object.class, Object.class));
        this.riverWater = lookup.unreflectGetter(riverWater)
                .asType(MethodType.methodType(float.class, Object.class));
        this.riverType = riverType;
    }

    Sample sample(Object lookup, Object cell, int x, int z, int worldHeight) {
        try {
            apply.invokeExact(lookup, cell, x, z, false);
            float ground = (float) height.invokeExact(cell) * worldHeight;
            boolean river = (Object) terrain.invokeExact(cell) == riverType;
            float surface = river ? (float) riverWater.invokeExact(cell) * worldHeight : Float.NaN;
            return new Sample(ground, river, surface);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("RTF 地形列读取失败", failure);
        }
    }

    /** 同列高度、河流标记及水面一起发布，淘汰时不会只剩半份证据。 */
    record Sample(float height, boolean river, float riverSurface) {}
}
