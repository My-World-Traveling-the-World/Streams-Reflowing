/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.core.SanctuaryAreas;
import dev.streamsreflowing.platform.Services;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;

public final class StreamBiomeBlacklist {
    public static final TagKey<Biome> NO_STREAMS = TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("streamsreflowing", "no_streams"));
    private static volatile String a;
    private static volatile Set<ResourceLocation> b;
    private static volatile Set<String> c;
    private static volatile List<TagKey<Biome>> d;

    private StreamBiomeBlacklist() {
    }

    public static boolean isBlocked(Holder<Biome> holder) {
        return isBlocked(holder, SanctuaryAreas.EMPTY, 0, 0);
    }

    public static boolean isBlocked(Holder<Biome> holder, SanctuaryAreas areas, int x, int z) {
        return areas.contains(x, z) || isBiomeBlocked(holder, areas);
    }

    /** 一次地物生成内复用噪声群系，巨构边界和配置仍按每列判定。 */
    static final class ChunkChecks {
        private final WorldGenLevel level;
        private long[] cells;
        private Holder<Biome>[] biomes;

        ChunkChecks(WorldGenLevel level) {
            this.level = level;
        }

        @SuppressWarnings("unchecked")
        boolean isBlocked(SanctuaryAreas areas, int x, int y, int z) {
            if (areas.contains(x, z)) return true;
            // 空区块和整块受保护时不分配数组。每个水平群系格只保留最近一次查询的高度。
            if (biomes == null) {
                cells = new long[16];
                biomes = (Holder<Biome>[]) new Holder<?>[16];
            }
            int qx = x >> 2, qy = y >> 2, qz = z >> 2;
            int slot = (qx & 3) * 4 + (qz & 3);
            long cell = BlockPos.asLong(qx, qy, qz);
            if (biomes[slot] == null || cells[slot] != cell) {
                biomes[slot] = level.getUncachedNoiseBiome(qx, qy, qz);
                cells[slot] = cell;
            }
            return isBiomeBlocked(biomes[slot], areas);
        }
    }

    private static boolean isBiomeBlocked(Holder<Biome> holder, SanctuaryAreas areas) {
        // 圈外列可能与圈内共用一个 4×4 群系格。仅替代有实际边界的那座巨构的内置标签，
        // 其他群系、另一座未接入的巨构和用户显式配置的全部黑名单仍然生效。
        if (holder.is(NO_STREAMS) && !hasExactBounds(holder, areas)) {
            return true;
        }
        StreamBiomeBlacklist.a();
        List<TagKey<Biome>> list = d;
        for (int i = 0; i < list.size(); ++i) {
            if (!holder.is(list.get(i))) continue;
            return true;
        }
        Set<ResourceLocation> set = b;
        Set<String> set2 = c;
        if (set.isEmpty() && set2.isEmpty()) {
            return false;
        }
        ResourceKey resourceKey = holder.unwrapKey().orElse(null);
        return resourceKey != null && (set.contains(resourceKey.location()) || set2.contains(resourceKey.location().getNamespace()));
    }

    private static boolean hasExactBounds(Holder<Biome> holder, SanctuaryAreas areas) {
        var key = holder.unwrapKey().orElse(null);
        if (key == null) return false;
        var id = key.location();
        return switch (id.getPath()) {
            case "erdtree_sanctuary", "erdtree_sanctuary_core", "erdtree_sanctuary_outer",
                 "erdtree_sanctuary_transition" -> switch (id.getNamespace()) {
                case "plaincraft_erdtree_sanctuary" -> areas.tree() != null;
                case "ac_nailong_1" -> areas.city() != null;
                default -> false;
            };
            default -> false;
        };
    }

    private static void a() {
        String string = Services.PLATFORM.streamBiomeBlacklist();
        if (string == null) {
            string = "";
        }
        if (string.equals(a)) {
            return;
        }
        HashSet<ResourceLocation> hashSet = new HashSet<ResourceLocation>();
        HashSet<String> hashSet2 = new HashSet<String>();
        ArrayList<TagKey<Biome>> arrayList = new ArrayList<TagKey<Biome>>();
        for (String string2 : string.split(",")) {
            ResourceLocation resourceLocation;
            String string3 = string2.trim();
            if (string3.isEmpty()) continue;
            if (string3.startsWith("#")) {
                resourceLocation = ResourceLocation.tryParse(string3.substring(1));
                if (resourceLocation == null) continue;
                arrayList.add(TagKey.create(Registries.BIOME, resourceLocation));
                continue;
            }
            if (string3.endsWith(":*")) {
                hashSet2.add(string3.substring(0, string3.length() - 2));
                continue;
            }
            if (string3.indexOf(58) < 0) {
                hashSet2.add(string3);
                continue;
            }
            resourceLocation = ResourceLocation.tryParse(string3);
            if (resourceLocation == null) continue;
            hashSet.add(resourceLocation);
        }
        b = hashSet;
        c = hashSet2;
        d = arrayList;
        a = string;
    }

    static {
        b = Set.of();
        c = Set.of();
        d = List.of();
    }
}

