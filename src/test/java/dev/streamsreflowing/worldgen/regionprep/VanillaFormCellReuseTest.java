package dev.streamsreflowing.worldgen.regionprep;

import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import com.mojang.serialization.Lifecycle;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 实际宿主的完整密度树对照，覆盖地表扫描以及相邻列复用的全部插值节点。 */
class VanillaFormCellReuseTest {
    @Test void completeHostDensityTreeMatchesFreshEvaluationForEveryColumnAndSemanticMode() throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var registries = VanillaRegistries.createLookup();
        var access = new RegistryAccess.ImmutableRegistryAccess(List.of(
                copy(registries, Registries.NOISE),
                copy(registries, Registries.DENSITY_FUNCTION)));
        long previousTotal = 0;
        long sharedTotal = 0;
        var fingerprints = new java.util.HashSet<String>();
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED)) {
            var settings = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(preset).value();
            var noise = settings.noiseSettings();
            for (long seed : List.of(0L, 20261224L)) {
                var state = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
                // 数据生成器的 Holder 属于虚拟注册表，重绑到测试的真实注册表，保留同一个已播种噪声对象。
                var density = state.router().finalDensity().mapAll(
                        new net.minecraft.world.level.levelgen.DensityFunction.Visitor() {
                            @Override public net.minecraft.world.level.levelgen.DensityFunction apply(
                                    net.minecraft.world.level.levelgen.DensityFunction function) { return function; }
                            @Override public net.minecraft.world.level.levelgen.DensityFunction.NoiseHolder visitNoise(
                                    net.minecraft.world.level.levelgen.DensityFunction.NoiseHolder holder) {
                                return new net.minecraft.world.level.levelgen.DensityFunction.NoiseHolder(
                                        access.registryOrThrow(Registries.NOISE).getHolderOrThrow(holder.noiseData().unwrapKey().orElseThrow()),
                                        holder.noise());
                            }
                        });
                var form = FieldFormBuilder.build(access, seed, settings.useLegacyRandomSource(),
                        density, noise.minY(), noise.minY() + noise.height(), noise.getCellHeight());
                assertNotNull(form.calibrationFingerprint);
                assertTrue(fingerprints.add(form.calibrationFingerprint), "不同种子和预设应分别校准");
                var reopened = FieldFormBuilder.build(access, seed, settings.useLegacyRandomSource(),
                        density, noise.minY(), noise.minY() + noise.height(), noise.getCellHeight());
                assertEquals(form.calibrationFingerprint, reopened.calibrationFingerprint);
                var warm = new FormEval(form);
                var cold = new FormEval(form);
                var complete = new FormEval(form);
                var cachedComplete = new FormSparseScanTest.CompleteReference(form);
                var previous = new FormAdjacentCellReuseTest.SingleCellReference(form);
                int columns = 0;
                long coldColumnBuilds = 0;
                for (boolean pin : List.of(true, false)) for (boolean floats : List.of(false, true)) {
                    warm.d = pin; warm.f = floats;
                    cold.d = pin; cold.f = floats;
                    complete.d = pin; complete.f = floats;
                    cachedComplete.eval.d = pin; cachedComplete.eval.f = floats;
                    previous.eval.d = pin; previous.eval.f = floats;
                    for (int z = -8; z < 0; z++) for (int x = -8; x < 0; x++) {
                        // 强制冷评估跨单元，完整角点计算仍由原求值器执行。
                        height(cold, x + 4096, z, noise.minY(), noise.height(), noise.getCellHeight(), noise.getCellWidth());
                        long before = cold.cornerBuilds();
                        double actual = height(warm, x, z, noise.minY(), noise.height(),
                                noise.getCellHeight(), noise.getCellWidth());
                        assertEquals(height(cold, x, z, noise.minY(), noise.height(),
                                noise.getCellHeight(), noise.getCellWidth()), actual, 0);
                        assertEquals(FormSparseScanTest.completeHeight(complete, x, z, noise.minY(),
                                noise.minY() + noise.height(), noise.getCellHeight(), noise.getCellWidth(), 0), actual, 0,
                                "完整主世界密度树与未裁剪的全角点入口逐列一致");
                        assertEquals(cachedComplete.height(x, z, noise.minY(), noise.minY() + noise.height(),
                                noise.getCellHeight(), noise.getCellWidth(), 0), actual, 0);
                        assertEquals(previous.height(x, z, noise.minY(), noise.minY() + noise.height(),
                                noise.getCellHeight(), noise.getCellWidth(), 0), actual, 0);
                        coldColumnBuilds += cold.cornerBuilds() - before;
                        columns++;
                    }
                }
                assertEquals(512, cold.cornerBuilds());
                assertEquals(columns, coldColumnBuilds);
                assertEquals(64, warm.cornerBuilds());
                assertTrue(warm.cornerValueComputations() < complete.cornerValueComputations());
                assertTrue(warm.cornerValueComputations() < cachedComplete.eval.cornerValueComputations(),
                        "本批收益须和已有同单元复用比较，不能把旧复用收益再次算入");
                previousTotal += previous.eval.cornerValueComputations();
                sharedTotal += warm.cornerValueComputations();
                System.out.printf("VANILLA_FORM_REUSE seed=%d columns=%d coldColumnCorners=%d warmCorners=%d invalidationProbes=%d%n",
                        seed, columns, coldColumnBuilds, warm.cornerBuilds(), cold.cornerBuilds() - coldColumnBuilds);
                System.out.printf("VANILLA_FORM_SCAN preset=%s seed=%d completeCornerValues=%d cachedCompleteCornerValues=%d warmCornerValues=%d%n",
                        preset.location(), seed, complete.cornerValueComputations(),
                        cachedComplete.eval.cornerValueComputations(), warm.cornerValueComputations());
                System.out.printf("VANILLA_FORM_ADJACENT preset=%s seed=%d columns=%d previousCornerValues=%d sharedCornerValues=%d%n",
                        preset.location(), seed, columns, previous.eval.cornerValueComputations(),
                        warm.cornerValueComputations());
                var sparse = new FormEval(form);
                var sparseReference = new FormSparseScanTest.CompleteReference(form);
                var previousSparse = new FormAdjacentCellReuseTest.SingleCellReference(form);
                for (boolean pin : List.of(true, false)) for (boolean floats : List.of(false, true)) {
                    sparse.d = sparseReference.eval.d = pin;
                    sparse.f = sparseReference.eval.f = floats;
                    previousSparse.eval.d = pin;
                    previousSparse.eval.f = floats;
                    for (int column = 0; column < 16; column++) {
                        int x = column * 137 - 1025;
                        int z = column * -223 + 2047;
                        assertEquals(sparseReference.height(x, z, noise.minY(), noise.minY() + noise.height(),
                                noise.getCellHeight(), noise.getCellWidth(), 0),
                                height(sparse, x, z, noise.minY(), noise.height(),
                                        noise.getCellHeight(), noise.getCellWidth()), 0);
                        assertEquals(previousSparse.height(x, z, noise.minY(), noise.minY() + noise.height(),
                                noise.getCellHeight(), noise.getCellWidth(), 0),
                                height(sparse, x, z, noise.minY(), noise.height(),
                                        noise.getCellHeight(), noise.getCellWidth()), 0);
                    }
                }
                System.out.printf("VANILLA_FORM_SPARSE preset=%s seed=%d columns=64 cachedCompleteCornerValues=%d lazyCornerValues=%d%n",
                        preset.location(), seed, sparseReference.eval.cornerValueComputations(),
                        sparse.cornerValueComputations());
                assertEquals(previousSparse.eval.cornerValueComputations(), sparse.cornerValueComputations(),
                        "远隔稀疏列没有共享角点时，实际子树工作量应与原有纵向按需缓存相同");
            }
        }
        assertTrue(sharedTotal < previousTotal,
                "相邻角点复用收益须与本批前的纵向按需单元缓存比较");
    }

    private static double height(FormEval eval, int x, int z, int minY, int height, int cellHeight, int cellWidth) {
        return eval.surfaceHeight(x, z, minY, minY + height, cellHeight, cellWidth, 0,
                new double[height / cellHeight + 1]);
    }

    private static <T> Registry<T> copy(HolderLookup.Provider provider,
            net.minecraft.resources.ResourceKey<? extends Registry<T>> key) {
        HolderLookup.RegistryLookup<T> lookup = provider.lookupOrThrow(key);
        var registry = new MappedRegistry<>(key, Lifecycle.stable());
        lookup.listElements().forEach(holder -> registry.register(holder.key(), holder.value(), RegistrationInfo.BUILT_IN));
        return registry.freeze();
    }
}
