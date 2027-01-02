/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.plate.PlateSource;
import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.core.terrain.CachingTerrainSampler;
import dev.streamsreflowing.core.terrain.TerrainSampler;
import dev.streamsreflowing.core.terrain.WetnessSampler;
import dev.streamsreflowing.flow.RawFlowTileStore;
import dev.streamsreflowing.flow.RawFlowTiles;
import dev.streamsreflowing.flow.StreamFlowGrid;
import dev.streamsreflowing.platform.Services;
import dev.streamsreflowing.worldgen.ChunkPlanCache;
import dev.streamsreflowing.worldgen.FileNetworkStore;
import dev.streamsreflowing.worldgen.RiverCarverFeature;
import dev.streamsreflowing.worldgen.RiverFlowFields;
import dev.streamsreflowing.worldgen.StreamBiomeBridge;
import dev.streamsreflowing.worldgen.StreamPrefetcher;
import dev.streamsreflowing.worldgen.StreamRiverFlowFeature;
import dev.streamsreflowing.worldgen.StreamSnowCleanupFeature;
import dev.streamsreflowing.worldgen.StreamVegetationFeature;
import dev.streamsreflowing.worldgen.WaterSkinFeature;
import dev.streamsreflowing.worldgen.compat.RTFBridge;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.storage.LevelResource;
import dev.streamsreflowing.worldgen.StreamTerrainCalibration.FastCal;
import dev.streamsreflowing.worldgen.StreamTerrainCalibration.MutableCtx;

public final class StreamsWorldgen {
    public static final TagKey<EntityType<?>> IGNORES_CURRENT;
    public static final ResourceLocation RIVER_CARVER_ID;
    public static final Feature<NoneFeatureConfiguration> RIVER_CARVER;
    public static final ResourceKey<ConfiguredFeature<?, ?>> RIVER_CONFIGURED;
    public static final ResourceKey<PlacedFeature> RIVER_PLACED;
    public static final ResourceLocation STREAM_VEGETATION_ID;
    public static final Feature<NoneFeatureConfiguration> STREAM_VEGETATION;
    public static final ResourceKey<ConfiguredFeature<?, ?>> STREAM_VEGETATION_CONFIGURED;
    public static final ResourceKey<PlacedFeature> STREAM_VEGETATION_PLACED;
    public static final TagKey<PlacedFeature> BIOME_BOOST_EXCLUDED;
    public static final TagKey<Biome> NO_BANK_GRASS;
    public static final TagKey<Block> UNDERWATER_VEGETATION_FLOOR;
    public static final ResourceLocation SNOW_CLEANUP_ID;
    public static final Feature<NoneFeatureConfiguration> SNOW_CLEANUP;
    public static final ResourceKey<ConfiguredFeature<?, ?>> SNOW_CLEANUP_CONFIGURED;
    public static final ResourceKey<PlacedFeature> SNOW_CLEANUP_PLACED;
    public static final ResourceLocation RIVER_FLOW_ID;
    public static final Feature<NoneFeatureConfiguration> RIVER_FLOW;
    public static final ResourceKey<ConfiguredFeature<?, ?>> RIVER_FLOW_CONFIGURED;
    public static final ResourceKey<PlacedFeature> RIVER_FLOW_PLACED;
    public static final ResourceLocation WATER_SKIN_ID;
    public static final Feature<NoneFeatureConfiguration> WATER_SKIN;
    public static final ResourceKey<ConfiguredFeature<?, ?>> WATER_SKIN_CONFIGURED;
    public static final ResourceKey<PlacedFeature> WATER_SKIN_PLACED;
    private static final Map<ServerLevel, RiverEngine> a;
    private static final double b = 6.0;
    private static final int c = 65536;
    private static final GenerationRiverRouting WORLDGEN_ENGINES = new GenerationRiverRouting();
    private static final double e = 0.390625;
    private static final int f = 200;
    private static final int g = 800;
    private static final int h = 768;
    private static final int i = 2;
    private static final int j = 80;
    private static final int k = 16;
    private static final int l = 6;
    private static final double n = 0.95;
    private static final double o = 6.0;
    private static final int p = 20;
    private static final int r = 40;
    private static final int s = 2000;
    private static final int t = 300;
    private static final int u = 384;
    private static final double v = 0.7;
    private static final double w = 0.5;
    private static final double C = 1.1;
    private static final int D = 120;
    private static final int E;
    private static final int F = 6;
    private static final ThreadLocal<MutableCtx> OPEN_CTX = ThreadLocal.withInitial(() -> new MutableCtx(0, 0, 0));

    private StreamsWorldgen() {
    }

    private static boolean a(TerrainSampler terrainSampler, TerrainSampler terrainSampler2, BiomeSource biomeSource, Climate.Sampler sampler, int n) {
        long l = 0L;
        long l2 = 0L;
        int n2 = 0;
        for (int i = 0; i < 200 && n2 < 16; ++i) {
            int n3 = 768 * (i * 5 % 29 - 14);
            int n4 = 768 * (i * 7 % 23 - 11);
            if (biomeSource.getNoiseBiome(QuartPos.fromBlock(n3), n, QuartPos.fromBlock(n4), sampler).is(BiomeTags.IS_OCEAN)) continue;
            long l3 = System.nanoTime();
            terrainSampler.height(n3, n4);
            long l4 = System.nanoTime();
            terrainSampler2.height(n3, n4);
            l += l4 - l3;
            l2 += System.nanoTime() - l4;
            ++n2;
        }
        return l2 > 0L && n2 >= 8 && (double)l / (double)l2 > 0.7;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static RiverEngine engineIfPresent(ServerLevel serverLevel) {
        Map<ServerLevel, RiverEngine> map = a;
        synchronized (map) {
            return a.get(serverLevel);
        }
    }

    /** 和卸载共用注册锁，防止迟到的外部规划请求在清理后重新创建引擎。 */
    public static RiverEngine engineForPlan(WorldGenLevel level, BooleanSupplier active) {
        synchronized (a) {
            if (!active.getAsBoolean()) {
                throw new IllegalStateException("河流计划所属世界已停止");
            }
            return engine(level);
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static RiverEngine engine(WorldGenLevel worldGenLevel) {
        ServerLevel serverLevel = worldGenLevel.getLevel();
        if (!supports(worldGenLevel)) throw new IllegalArgumentException("河流只支持主世界");
        Map<ServerLevel, RiverEngine> map = a;
        synchronized (map) {
            double d2;
            RiverEngine riverEngine = a.get(serverLevel);
            if (riverEngine != null && !riverEngine.isClosed()) return riverEngine;
            ChunkGenerator chunkGenerator = serverLevel.getChunkSource().getGenerator();
            RandomState randomState = serverLevel.getChunkSource().randomState();
            long l = worldGenLevel.getSeed();
            final BiomeSource biomeSource = chunkGenerator.getBiomeSource();
            final Climate.Sampler sampler = randomState.sampler();
            TerrainSampler terrainSampler = StreamFormSampling.chooseGradeSampler((int n, int n2) -> chunkGenerator.getBaseHeight(n, n2, Heightmap.Types.OCEAN_FLOOR_WG, serverLevel, randomState), chunkGenerator, randomState, serverLevel, l);
            final ArrayList<TagKey<Biome>> arrayList = new ArrayList<TagKey<Biome>>();
            final HashSet<ResourceLocation> hashSet = new HashSet<ResourceLocation>();
            for (String object62 : Services.PLATFORM.outletBiomes().split(",")) {
                String n7 = object62.trim();
                if (n7.isEmpty()) continue;
                boolean bl5 = n7.charAt(0) == '#';
                ResourceLocation resourceLocation = ResourceLocation.tryParse(bl5 ? n7.substring(1) : n7);
                if (resourceLocation == null) {
                    Constants.LOG.warn("Streams Reflowing: ignoring unreadable outlet biome entry '{}'.", (Object)n7);
                    continue;
                }
                if (bl5) {
                    arrayList.add(TagKey.create(Registries.BIOME, resourceLocation));
                    continue;
                }
                hashSet.add(resourceLocation);
            }
            final boolean bl = !arrayList.isEmpty() || !hashSet.isEmpty();
            boolean fastOceanSkip = Services.PLATFORM.fastOceanSkip();
            final RTFBridge.Handle handle = Boolean.getBoolean("streamsreflowing.nortfheights") ? null : RTFBridge.handleFor(randomState);
            final RiverFlowField.BiomeClass biomeClass = Boolean.getBoolean("streamsreflowing.noshareoceancache") ? (n, n2) -> biomeSource.getNoiseBiome(QuartPos.fromBlock(n), QuartPos.fromBlock(chunkGenerator.getSeaLevel()), QuartPos.fromBlock(n2), sampler).is(BiomeTags.IS_OCEAN) ? 2 : 0 : RiverFlowFields.classifierFor(serverLevel);
            int seaLevel = chunkGenerator.getSeaLevel();
            FastCal fastCal = StreamTerrainCalibration.estimate(chunkGenerator, randomState, biomeSource, sampler,
                    QuartPos.fromBlock(seaLevel), terrainSampler, serverLevel);
            FastCal calibration = fastCal.gradePolicy() >= 1 || Boolean.getBoolean("streamsreflowing.hybridgrid") ? fastCal : new FastCal(terrainSampler, null, false, 0, null, null);
            if (calibration.gradePolicy() >= 1) {
                Constants.LOG.info("Streams Reflowing: fast terrain mode ENABLED for {}.", (Object)serverLevel.dimension().location());
            } else if (calibration.hybridGrid()) {
                Constants.LOG.info("Streams Reflowing: fast terrain mode PARTIALLY enabled for {}.", (Object)serverLevel.dimension().location());
            } else {
                Constants.LOG.info("Streams Reflowing: fast terrain mode OFF for {}.", (Object)serverLevel.dimension().location());
            }
            DensityFunction density = chunkGenerator instanceof NoiseBasedChunkGenerator
                    ? randomState.router().initialDensityWithoutJaggedness() : null;
            TerrainSampler gridSampler = new WorldgenGridSampler(
                    calibration.land(), terrainSampler, fastOceanSkip, handle, biomeClass) {
                @Override
                public boolean outletBiomeOk(int n, int n2, int n3) {
                    if (!bl) {
                        return true;
                    }
                    Holder<Biome> holder = biomeSource.getNoiseBiome(QuartPos.fromBlock(n), QuartPos.fromBlock(n2), QuartPos.fromBlock(n3), sampler);
                    for (TagKey tagKey : arrayList) {
                        if (!holder.is(tagKey)) continue;
                        return true;
                    }
                    return !hashSet.isEmpty() && holder.unwrapKey().map(resourceKey -> hashSet.contains(resourceKey.location())).orElse(false) != false;
                }

                @Override
                public int waterBiomeClass(int n, int n2) {
                    if (handle != null && handle.river(n, n2)) {
                        return 1;
                    }
                    return biomeClass.classify(n, n2);
                }

                @Override
                public int waterBiomeClassAt(int n, int n2, int n3) {
                    if (handle != null) {
                        return this.waterBiomeClass(n, n3);
                    }
                    Holder<Biome> holder = biomeSource.getNoiseBiome(QuartPos.fromBlock(n), QuartPos.fromBlock(n2), QuartPos.fromBlock(n3), sampler);
                    if (holder.is(BiomeTags.IS_OCEAN)) {
                        return 2;
                    }
                    return holder.is(BiomeTags.IS_RIVER) || holder.is(Biomes.RIVER) || holder.is(Biomes.FROZEN_RIVER) ? 1 : 0;
                }

                @Override
                public double riverSurface(int n, int n2) {
                    return handle != null ? handle.riverSurface(n, n2) : Double.NaN;
                }

                @Override
                public double groundHeight(int n, int n2) {
                    double d;
                    if (calibration.gradePolicy() == 2) {
                        return this.height(n, n2);
                    }
                    if (calibration.gradePolicy() == 1 && calibration.corr().gradeSafe(d = calibration.rawEst().height(n, n2))) {
                        return calibration.corr().correct(d) - 1.0;
                    }
                    return groundHeightExact(n, n2);
                }

                @Override
                public HeightQuerySharing heightQuerySharing() {
                    // RTF 高度、分段修正和海面高度各有独立语义；只合并已知同源的分支。
                    return HeightQuerySharing.forGradePolicy(calibration.gradePolicy(), handle == null && calibration.land() == terrainSampler);
                }

                @Override
                public boolean bakedCalibration() {
                    return calibration.baked();
                }

                @Override
                public boolean hasEstimate() {
                    return handle != null || calibration.estimator() != null;
                }

                @Override
                public boolean useHybridGridFill() {
                    return calibration.hybridGrid();
                }

                @Override
                public double estimate(int n, int n2) {
                    if (calibration.estimator() != null) {
                        return calibration.estimator().height(n, n2);
                    }
                    return handle != null ? handle.height(n, n2) : this.height(n, n2);
                }

                @Override
                public double surfaceHeight(int n, int n2) {
                    if (biomeClass.classify(n, n2) == 2) {
                        return seaLevel;
                    }
                    return chunkGenerator.getBaseHeight(n, n2, Heightmap.Types.WORLD_SURFACE_WG, serverLevel, randomState);
                }

                @Override
                public boolean openAt(int n, int n2, int n3) {
                    if (density == null) {
                        return (double)n2 > this.height(n, n3);
                    }
                    MutableCtx mutableCtx = OPEN_CTX.get();
                    mutableCtx.x = n;
                    mutableCtx.y = n2;
                    mutableCtx.z = n3;
                    return density.compute(mutableCtx) <= 0.390625;
                }
            };
            CachingTerrainSampler cachingTerrainSampler = new CachingTerrainSampler(gridSampler, 262144, -1000.0);
            WetnessSampler wetnessSampler = (n, n2, n3) -> Services.PLATFORM.biomeWetness(biomeSource.getNoiseBiome(QuartPos.fromBlock(n), QuartPos.fromBlock(n2), QuartPos.fromBlock(n3), sampler));
            RiverEngine riverEngine2 = new RiverEngine(l, Services.networkConfig(), cachingTerrainSampler, wetnessSampler);
            int n9 = riverEngine2.config().gridSpacing();
            riverEngine2.setSpeculativePrefetchPermit(
                    () -> dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmService.speculativePrefetchAllowed(serverLevel));
            if (System.getProperty("streamsreflowing.benchcalls") != null) {
                var classifier = RiverFlowFields.classifierFor(serverLevel);
                var estimator = fastCal.estimator();
                // 诊断沿用原两批坐标及读取顺序；计时与输出迁出，避免局部变量复用产生恒零。
                TerrainCallBenchmark.run(estimator == null ? null : estimator::height,
                        (x, z) -> chunkGenerator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                                serverLevel, randomState),
                        (x, z) -> classifier.classify(x, z));
            }
            riverEngine2.setBuildListener((plateKey, n2, n3, d, n4) -> {
                int n10 = n2 + n3;
                int n11 = n10 > 0 ? n3 * 100 / n10 : 0;
                var cacheStats = cachingTerrainSampler.stats();
                Constants.LOG.info("[SR-SAMPLE-CACHE] 板块构建后采样缓存 scope=engine_cumulative plate={} actualComputations={} sharedRequests={} cacheHits={} cacheMisses={} computeMs={} waitMs={} builderThread={}",
                        plateKey, cacheStats.computations(), cacheStats.sharedWaits(), cacheStats.cacheHits(),
                        cacheStats.cacheMisses(), cacheStats.computeNanos() / 1_000_000L,
                        cacheStats.waitNanos() / 1_000_000L, Thread.currentThread().getName());
                Constants.LOG.debug("Built river region {} @ gridSpacing {}: {} samples ({} real, {} ocean-skipped = {}%), {} segments, {} ms, sample-cache {}% hits, actualComputations={} sharedWaits={} computeMs={} waitMs={} builderThread={}",
                        plateKey, n9, n10, n2, n3, n11, n4, String.format("%.1f", d), cachingTerrainSampler.hitPercent(),
                        cacheStats.computations(), cacheStats.sharedWaits(), cacheStats.computeNanos() / 1_000_000L,
                        cacheStats.waitNanos() / 1_000_000L, Thread.currentThread().getName());
            });
            try {
                String string2 = serverLevel.dimension().location().toString().replace(':', '_').replace('/', '_');
                Path path2 = serverLevel.getServer().getWorldPath(LevelResource.ROOT).resolve("streamsreflowing").resolve(string2);
                FileNetworkStore fileNetworkStore = new FileNetworkStore(
                        path2, l, riverEngine2.config(), ModSetFingerprint.keys());
                riverEngine2.setNetworkStore(fileNetworkStore);
                if (serverLevel.dimension().equals(Level.OVERWORLD)) {
                    RiverFlowFields.initStore(path2, fileNetworkStore.flowFingerprint());
                    RawFlowTileStore.initStore(path2, fileNetworkStore.flowFingerprint());
                }
            }
            catch (RuntimeException runtimeException2) {
                Constants.LOG.warn("River network cache unavailable; networks won't persist this session ({})", (Object)runtimeException2.toString());
            }
            if (calibration.baked() || calibration.gradePolicy() >= 1 || calibration.hybridGrid()) {
                try {
                    String string3 = serverLevel.dimension().location().toString().replace(':', '_').replace('/', '_');
                    Path path3 = serverLevel.getServer().getWorldPath(LevelResource.ROOT).resolve("streamsreflowing").resolve(string3);
                    Path path5 = path3.resolve(StreamTerrainCalibration.CALIBRATION_FILENAME);
                    Path path = path3.resolve("estcost.flag");
                    double d3 = Services.PLATFORM.gradeWindowAbove();
                    double d4 = Services.PLATFORM.gradeWindowBelow();
                    try {
                        if (Files.isRegularFile(path, new LinkOption[0])) {
                            String iOException = Files.readString(path).trim();
                            if (iOException.startsWith("ON")) {
                                riverEngine2.setEstCostVerdict(1);
                            } else if (iOException.startsWith("OFF")) {
                                riverEngine2.setEstCostVerdict(2);
                            }
                        }
                    }
                    catch (IOException iOException) {
                        // empty catch block
                    }
                    riverEngine2.setEstCostPersist(arg_0 -> StreamsWorldgen.a(path, path5, d3, d4, arg_0));
                }
                catch (RuntimeException runtimeException3) {
                    // empty catch block
                }
            }
            riverEngine2.setSanctuaries(dev.streamsreflowing.compat.SanctuaryIntegration.read(serverLevel));
            riverEngine2.setStreamsEnabled(Services.PLATFORM.generateStreams());
            a.put(serverLevel, riverEngine2);
            StreamBiomeBridge.attach(riverEngine2, (x, y, z) -> biomeSource.getNoiseBiome(
                    QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), sampler));
            WORLDGEN_ENGINES.attach(randomState, riverEngine2);
            StreamPrefetcher.warmWorldOrigin(riverEngine2);
            return riverEngine2;
        }
    }

    public static boolean supports(WorldGenLevel level) {
        return GenerationRiverRouting.supports(level.getLevel().dimension());
    }

    public static RiverEngine engineForGeneration(RandomState state) {
        return WORLDGEN_ENGINES.find(state);
    }

    /** 只统计已发布河网和水流区域缓存。诊断不认领板块，也不等待地形采样或磁盘。 */
    public static long estimatedHeapBytes() {
        return WORLDGEN_ENGINES.estimatedPlateBytes() + RawFlowTileStore.estimatedHeapBytes();
    }

    public static boolean structureStartOnStream(RandomState state, StructureStart start, boolean survey) {
        var pieces = start.getPieces();
        // 原版地形适配会将起点外框沿三轴各扩展 12 格。单件结构也只按实际占地加统一留边。
        if (pieces.size() == 1) {
            return structureFootprintOnStream(state, pieces.getFirst().getBoundingBox(), survey);
        }
        return structureFootprintOnStream(state, start.getBoundingBox(), survey,
                pieces.stream().map(StructurePiece::getBoundingBox).toList());
    }

    public static boolean structureFootprintOnStream(RandomState state, BoundingBox boundingBox) {
        return structureFootprintOnStream(state, boundingBox, false);
    }

    public static boolean structureFootprintOnStream(RandomState state, BoundingBox boundingBox, boolean survey) {
        return structureFootprintOnStream(state, boundingBox, survey, List.of());
    }

    public static boolean structureFootprintOnStream(RandomState state, BoundingBox boundingBox, boolean survey,
                                                     List<BoundingBox> pieces) {
        RiverEngine riverEngine = engineForGeneration(state);
        if (riverEngine == null) return false;
        if (riverEngine.publishedStructuresOnly(survey)) {
            // 结构缺证时原本也直接保留建筑。启动阶段跳过旁路预取，实际区块仍由 ChunkStepDefer 等待河网。
            return riverEngine.testPublishedFootprint(() -> checkFootprint(riverEngine, boundingBox, pieces, false));
        }
        return checkFootprint(riverEngine, boundingBox, pieces, true);
    }

    private static boolean checkFootprint(RiverEngine riverEngine, BoundingBox boundingBox,
                                          List<BoundingBox> pieces, boolean requestMissing) {
        double d3 = (boundingBox.maxX() - boundingBox.minX()) / 2.0 + E + 1.0;
        double d4 = (boundingBox.maxZ() - boundingBox.minZ()) / 2.0 + E + 1.0;
        double centerX = (double)(boundingBox.minX() + boundingBox.maxX()) / 2.0;
        double centerZ = (double)(boundingBox.minZ() + boundingBox.maxZ()) / 2.0;
        // 缺板时复用上一次查询的邻板，不再按同一中心和半径重新枚举。
        var plates = riverEngine.platesNear(centerX, centerZ, Math.sqrt(d3 * d3 + d4 * d4));
        if (!riverEngine.platesReady(plates)) {
            if (requestMissing) StreamPrefetcher.requestPlates(riverEngine, plates, PlateSource.STRUCTURE);
            return false;
        }
        // 整座结构共用一次板块查询。多件结构逐件核对占地和高度，保留楼栋之间的河道。
        if (pieces.isEmpty()) return touchesWater(riverEngine, boundingBox);
        for (var piece : pieces) if (touchesWater(riverEngine, piece)) return true;
        return false;
    }

    private static boolean touchesWater(RiverEngine engine, BoundingBox box) {
        int minX = box.minX() - E, maxX = box.maxX() + E;
        int minZ = box.minZ() - E, maxZ = box.maxZ() + E;
        for (int x = minX; x <= maxX; x += 16) {
            for (int z = minZ; z <= maxZ; z += 16) {
                if (!engine.mayTouchStructureCorridor(x, z, E)) continue;
                int lastX = Math.min(maxX, x + 15 + E);
                int lastZ = Math.min(maxZ, z + 15 + E);
                for (int i = Math.max(minX, x - E); i <= lastX + 3; i += 4) {
                    for (int j = Math.max(minZ, z - E); j <= lastZ + 3; j += 4) {
                        var plan = engine.planLean(Math.min(i, lastX), Math.min(j, lastZ));
                        if (plan.inCorridor() && box.maxY() >= plan.waterSurfaceY() - 6) return true;
                    }
                }
            }
        }
        for (int x = minX; x <= maxX + 7; x += 8) {
            for (int z = minZ; z <= maxZ + 7; z += 8) {
                int level = engine.lakeSurfaceAt(Math.min(x, maxX), Math.min(z, maxZ));
                if (level != Integer.MIN_VALUE && box.maxY() >= level - 6) return true;
            }
        }
        return false;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static void unloadLevel(ServerLevel serverLevel) {
        RiverEngine riverEngine;
        Map<ServerLevel, RiverEngine> map = a;
        synchronized (map) {
            riverEngine = a.remove(serverLevel);
            if (riverEngine != null) {
                WORLDGEN_ENGINES.detach(serverLevel.getChunkSource().randomState(), riverEngine);
                StreamBiomeBridge.detach(riverEngine);
            }
        }
        if (riverEngine != null) {
            riverEngine.close();
            StreamPrefetcher.cancelGridBuilds(riverEngine);
        }
        RiverFlowFields.unloadLevel(serverLevel);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static void clearActive() {
        List<RiverEngine> closing;
        synchronized (a) {
            WORLDGEN_ENGINES.clear();
            StreamBiomeBridge.clear();
            closing = List.copyOf(a.values());
            a.clear();
        }
        // 等待回调脱离世界注册锁执行；先结案，再丢弃没有运行的队项。
        closing.forEach(RiverEngine::close);
        StreamPrefetcher.clearPending();
        RiverFlowFields.clear();
        StreamFlowGrid.clear();
        ChunkPlanCache.clear();
        RawFlowTileStore.close();
        RawFlowTiles.clear();
    }

    private static /* synthetic */ void a(Path path, Path path2, double d, double d2, int n) {
        try {
            Files.writeString(path, (CharSequence)(n == 2 ? "OFF\n" : "ON\n"), new OpenOption[0]);
            if (n == 2) {
                Files.writeString(path2, (CharSequence)("OFF " + d + " " + d2 + "\n"), new OpenOption[0]);
            }
        }
        catch (IOException iOException) {
            // empty catch block
        }
    }

    static {
        IGNORES_CURRENT = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "ignores_current"));
        RIVER_CARVER_ID = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "river_carver");
        RIVER_CARVER = new RiverCarverFeature(NoneFeatureConfiguration.CODEC);
        RIVER_CONFIGURED = ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "river"));
        RIVER_PLACED = ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "river"));
        STREAM_VEGETATION_ID = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "stream_vegetation");
        STREAM_VEGETATION = new StreamVegetationFeature(NoneFeatureConfiguration.CODEC);
        STREAM_VEGETATION_CONFIGURED = ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "stream_vegetation"));
        STREAM_VEGETATION_PLACED = ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "stream_vegetation"));
        BIOME_BOOST_EXCLUDED = TagKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "biome_boost_excluded"));
        NO_BANK_GRASS = TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "no_bank_grass"));
        UNDERWATER_VEGETATION_FLOOR = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "underwater_vegetation_floor"));
        SNOW_CLEANUP_ID = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "snow_cleanup");
        SNOW_CLEANUP = new StreamSnowCleanupFeature(NoneFeatureConfiguration.CODEC);
        SNOW_CLEANUP_CONFIGURED = ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "snow_cleanup"));
        SNOW_CLEANUP_PLACED = ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "snow_cleanup"));
        RIVER_FLOW_ID = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "river_flow");
        RIVER_FLOW = new StreamRiverFlowFeature(NoneFeatureConfiguration.CODEC);
        RIVER_FLOW_CONFIGURED = ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "river_flow"));
        RIVER_FLOW_PLACED = ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "river_flow"));
        WATER_SKIN_ID = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "water_skin");
        WATER_SKIN = new WaterSkinFeature(NoneFeatureConfiguration.CODEC);
        WATER_SKIN_CONFIGURED = ResourceKey.create(Registries.CONFIGURED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "water_skin"));
        WATER_SKIN_PLACED = ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "water_skin"));
        a = Collections.synchronizedMap(new WeakHashMap());
        E = Math.max(0, Integer.getInteger("streamsreflowing.structurepad", 8));
    }


}

