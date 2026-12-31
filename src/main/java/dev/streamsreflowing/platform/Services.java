/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.platform;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.platform.services.IPlatformHelper;
import java.util.ServiceLoader;

public final class Services {
    public static final IPlatformHelper PLATFORM = Services.load(IPlatformHelper.class);

    public static <T> T load(Class<T> clazz) {
        T loadedService = ServiceLoader.load(clazz).findFirst().orElseThrow(() -> new NullPointerException("Failed to load service for " + clazz.getName()));
        Constants.LOG.debug("Loaded {} for service {}", (Object)loadedService, (Object)clazz);
        return loadedService;
    }

    public static StreamsConfig networkConfig() {
        var platform = PLATFORM;
        int spacing = platform.gridSpacing();
        return StreamsConfig.defaults(spacing, platform.widthScale(), platform.plateScale(),
                        platform.terrainSampleSpacing(), platform.valleySnapRadius())
                .withMinRiverAccumulation(6.0)
                .withWetnessMultiplier(platform.wetnessMultiplier())
                .withWetnessDryFloor(platform.wetnessDryFloor())
                .withLakeArea(platform.generateLakes() ? platform.lakeMinArea() : Double.MAX_VALUE, platform.lakeMaxArea())
                .withMinSeaChainNodes(platform.minStreamLength() / spacing)
                .withOutletBiomes(platform.outletBiomes())
                .withConnect(platform.connectNearbyWater(), platform.connectRadius())
                .withSinkRooted(platform.sinkRooted())
                .withGrowDensity(platform.growDensity())
                .withConfineToBanks(platform.confineToBanks())
                .withContainmentBerm(platform.containmentBerm())
                .withAppearance(platform.meanderStrength(), platform.baseWidth(), platform.maxWidth(), platform.streamDepth())
                .withBankNoise(platform.bankNoise());
    }

    private Services() {
    }
}

