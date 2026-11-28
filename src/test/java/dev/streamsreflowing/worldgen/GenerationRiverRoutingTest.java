package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.config.StreamsConfig;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GenerationRiverRoutingTest {
    @Test void sameSeedStillRequiresTheExactWorldgenContext() {
        // 两次同种子生成不应共用河网；下界、末地都没有资格注册。
        net.minecraft.SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup = VanillaRegistries.createLookup().asGetterLookup();
        var first = RandomState.create(lookup, NoiseGeneratorSettings.OVERWORLD, 19);
        var second = RandomState.create(lookup, NoiseGeneratorSettings.OVERWORLD, 19);
        var nether = RandomState.create(lookup, NoiseGeneratorSettings.NETHER, 19);
        assertTrue(GenerationRiverRouting.supports(Level.OVERWORLD));
        assertFalse(GenerationRiverRouting.supports(Level.NETHER));
        assertFalse(GenerationRiverRouting.supports(Level.END));
        var routes = new GenerationRiverRouting();
        var a = new RiverEngine(19, StreamsConfig.defaults(), (x, z) -> 0);
        var b = new RiverEngine(19, StreamsConfig.defaults(), (x, z) -> 0);
        try {
            routes.attach(first, a);
            routes.attach(second, b);
            assertSame(a, routes.find(first));
            assertSame(b, routes.find(second));
            assertNull(routes.find(nether));
            routes.detach(first, b);
            assertSame(a, routes.find(first));
            routes.detach(first, a);
            assertNull(routes.find(first));
            assertSame(b, routes.find(second));
            b.close();
            assertNull(routes.find(second));
        } finally {
            a.close();
            b.close();
        }
    }
}
