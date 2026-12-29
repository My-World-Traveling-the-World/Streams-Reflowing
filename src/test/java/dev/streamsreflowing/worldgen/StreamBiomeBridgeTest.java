package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.config.StreamsConfig;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StreamBiomeBridgeTest {
    private static Biome stream;
    private static Holder<Biome> plains;
    private static Holder<Biome> desert;
    private final RiverEngine first = new RiverEngine(19, StreamsConfig.defaults(), (x, z) -> 0);
    private final RiverEngine second = new RiverEngine(19, StreamsConfig.defaults(), (x, z) -> 0);

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var biomes = VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME);
        stream = biomes.getOrThrow(Biomes.RIVER).value();
        plains = biomes.getOrThrow(Biomes.PLAINS);
        desert = biomes.getOrThrow(Biomes.DESERT);
    }

    @AfterEach void close() {
        StreamBiomeBridge.clear();
        first.close();
        second.close();
    }

    @Test void stoppingWorldReleasesClimateProbeAndSpawnSettings() {
        StreamBiomeBridge.attach(first, (x, y, z) -> plains);
        StreamBiomeBridge.set(first, stream, plains.value().getMobSettings());
        assertSame(plains, StreamBiomeBridge.probeFor(stream).at(0, 0, 0));
        assertSame(plains.value().getMobSettings(), StreamBiomeBridge.spawnsFor(stream));
        StreamsWorldgen.clearActive();
        StreamBiomeBridge.set(first, stream, plains.value().getMobSettings());
        assertNull(StreamBiomeBridge.probeFor(stream));
        assertNull(StreamBiomeBridge.spawnsFor(stream));
    }

    @Test void lateUnloadAndSnowCleanupCannotOverwriteTheNewWorldWithTheSameSeed() {
        StreamBiomeBridge.attach(first, (x, y, z) -> plains);
        StreamBiomeBridge.set(first, stream, plains.value().getMobSettings());
        StreamBiomeBridge.attach(second, (x, y, z) -> desert);
        StreamBiomeBridge.set(first, stream, plains.value().getMobSettings());
        assertNull(StreamBiomeBridge.probeFor(stream));
        assertNull(StreamBiomeBridge.spawnsFor(stream));

        StreamBiomeBridge.set(second, stream, desert.value().getMobSettings());
        StreamBiomeBridge.detach(first);
        StreamBiomeBridge.set(first, plains.value(), plains.value().getMobSettings());
        assertSame(desert, StreamBiomeBridge.probeFor(stream).at(-1, 63, -1));
        assertSame(desert.value().getMobSettings(), StreamBiomeBridge.spawnsFor(stream));
        assertNull(StreamBiomeBridge.probeFor(plains.value()));
        assertNull(StreamBiomeBridge.spawnsFor(plains.value()));

        StreamBiomeBridge.detach(second);
        StreamBiomeBridge.set(second, stream, desert.value().getMobSettings());
        assertNull(StreamBiomeBridge.probeFor(stream));
        assertNull(StreamBiomeBridge.spawnsFor(stream));
    }
}
