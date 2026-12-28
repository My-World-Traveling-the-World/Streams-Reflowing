package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.SanctuaryAreas;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.ticks.LevelTickAccess;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * 河岸的配置地物会在起点之外落块。仅当装饰步骤可写的 3×3 区块碰到巨构时，
 * 给本次植被生成传入按实际落点限制写入的视图，包括地物内部的二次放置和叶距更新。
 */
record BankVegetationRegion(WorldGenLevel world, SanctuaryAreas areas) implements WorldGenLevel {
    static WorldGenLevel protect(WorldGenLevel world, SanctuaryAreas areas, int minX, int minZ) {
        if (!areas.intersects(minX - 16, minZ - 16, minX + 31, minZ + 31)) return world;
        return new BankVegetationRegion(world, areas);
    }

    private boolean outside(BlockPos pos) {
        return !areas.contains(pos.getX(), pos.getZ());
    }

    @Override public boolean ensureCanWrite(BlockPos pos) {
        return outside(pos) && world.ensureCanWrite(pos);
    }

    @Override public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursion) {
        return outside(pos) && world.setBlock(pos, state, flags, recursion);
    }

    @Override public boolean removeBlock(BlockPos pos, boolean moving) {
        return outside(pos) && world.removeBlock(pos, moving);
    }

    @Override public boolean destroyBlock(BlockPos pos, boolean drop, Entity entity, int depth) {
        return outside(pos) && world.destroyBlock(pos, drop, entity, depth);
    }

    @Override public boolean addFreshEntity(Entity entity) {
        return outside(entity.blockPosition()) && world.addFreshEntity(entity);
    }

    @Override public LevelTickAccess<Block> getBlockTicks() { return filteredTicks(world.getBlockTicks()); }
    @Override public LevelTickAccess<Fluid> getFluidTicks() { return filteredTicks(world.getFluidTicks()); }

    private <T> LevelTickAccess<T> filteredTicks(LevelTickAccess<T> ticks) {
        return new LevelTickAccess<>() {
            @Override public void schedule(ScheduledTick<T> tick) {
                if (outside(tick.pos())) ticks.schedule(tick);
            }
            @Override public boolean hasScheduledTick(BlockPos pos, T type) { return ticks.hasScheduledTick(pos, type); }
            @Override public boolean willTickThisTick(BlockPos pos, T type) { return ticks.willTickThisTick(pos, type); }
            @Override public int count() { return ticks.count(); }
        };
    }

    @Override public void setCurrentlyGenerating(Supplier<String> name) { world.setCurrentlyGenerating(name); }
    @Override public BlockState getBlockState(BlockPos pos) { return world.getBlockState(pos); }
    @Override public FluidState getFluidState(BlockPos pos) { return world.getFluidState(pos); }
    @Override public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> test) { return world.isStateAtPosition(pos, test); }
    @Override public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> test) { return world.isFluidAtPosition(pos, test); }
    @Override public int getHeight(Heightmap.Types type, int x, int z) { return world.getHeight(type, x, z); }
    @Override public int getMinBuildHeight() { return world.getMinBuildHeight(); }
    @Override public int getHeight() { return world.getHeight(); }
    @Override public int getSeaLevel() { return world.getSeaLevel(); }
    @Override public RandomSource getRandom() { return world.getRandom(); }
    @Override public long getSeed() { return world.getSeed(); }
    @Override public boolean isClientSide() { return world.isClientSide(); }
    @Override public boolean hasChunk(int x, int z) { return world.hasChunk(x, z); }
    @Override public float getShade(Direction direction, boolean shade) { return world.getShade(direction, shade); }
    @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return world.getBlockTint(pos, resolver); }
    @Override public int getSkyDarken() { return world.getSkyDarken(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return world.getBlockEntity(pos); }
    @Override public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> test, AABB box,
            Predicate<? super T> filter) { return world.getEntities(test, box, filter); }
    @Override public List<Entity> getEntities(Entity entity, AABB box, Predicate<? super Entity> filter) {
        return world.getEntities(entity, box, filter);
    }
    @Override public List<? extends Player> players() { return world.players(); }
    @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) { return world.getEntityCollisions(entity, box); }
    @Override public FeatureFlagSet enabledFeatures() { return world.enabledFeatures(); }
    @Override public long dayTime() { return world.dayTime(); }
    @Override public long nextSubTickCount() { return world.nextSubTickCount(); }
    @Override public void playSound(Player player, BlockPos pos, SoundEvent sound, SoundSource source, float volume, float pitch) {
        world.playSound(player, pos, sound, source, volume, pitch);
    }
    @Override public void addParticle(ParticleOptions options, double x, double y, double z, double dx, double dy, double dz) {
        world.addParticle(options, x, y, z, dx, dy, dz);
    }
    @Override public void levelEvent(Player player, int event, BlockPos pos, int data) { world.levelEvent(player, event, pos, data); }
    @Override public void gameEvent(Holder<GameEvent> event, Vec3 position, GameEvent.Context context) {
        world.gameEvent(event, position, context);
    }
    @Override public RegistryAccess registryAccess() { return world.registryAccess(); }
    @Override public DimensionType dimensionType() { return world.dimensionType(); }
    @Override public BiomeManager getBiomeManager() { return world.getBiomeManager(); }
    @Override public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) { return world.getUncachedNoiseBiome(x, y, z); }
    @Override public WorldBorder getWorldBorder() { return world.getWorldBorder(); }
    @Override public LevelLightEngine getLightEngine() { return world.getLightEngine(); }
    @Override public LevelData getLevelData() { return world.getLevelData(); }
    @Override public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) { return world.getCurrentDifficultyAt(pos); }
    @Override public ServerLevel getLevel() { return world.getLevel(); }
    @Override public MinecraftServer getServer() { return world.getServer(); }
    @Override public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean create) {
        return world.getChunk(x, z, status, create);
    }
    @Override public ChunkSource getChunkSource() { return world.getChunkSource(); }
    @Override public BlockGetter getChunkForCollisions(int x, int z) { return world.getChunkForCollisions(x, z); }
}
