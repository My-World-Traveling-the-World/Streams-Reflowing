/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.fabric.mixin;

import dev.streamsreflowing.api.RiverPlanApi;
import dev.streamsreflowing.fabric.StreamsConfigFabric;
import dev.streamsreflowing.worldgen.StreamsWorldgen;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={Structure.class})
public abstract class StructureMixin {
    @Inject(method={"generate"}, at={@At(value="RETURN")}, cancellable=true)
    private void streamsreflowing$keepFootprintOffRivers(RegistryAccess registries, ChunkGenerator generator,
            BiomeSource biomes, RandomState state, StructureTemplateManager templates, long seed,
            ChunkPos chunk, int references, LevelHeightAccessor heights, Predicate<Holder<Biome>> validBiome,
            CallbackInfoReturnable<StructureStart> cir) {
        if (!StreamsConfigFabric.generateRivers()) {
            return;
        }
        StructureStart start = cir.getReturnValue();
        // 结构试摆同样会进入这里，不能拿另一个维度的河网决定是否保留。
        if (start == null || !start.isValid()) return;
        var pieces = start.getPieces();
        if (StreamsWorldgen.structureFootprintOnStream(state, start.getBoundingBox(),
                RiverPlanApi.isStructureSurvey(validBiome),
                pieces.size() > 1 ? pieces.stream().map(StructurePiece::getBoundingBox).toList() : List.of())) {
            cir.setReturnValue(StructureStart.INVALID_START);
        }
    }
}

