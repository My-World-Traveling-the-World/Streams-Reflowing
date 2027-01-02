package dev.streamsreflowing.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 旧版全量指纹与新版水文输入的边界。 */
class ModSetFingerprintTest {
    @Test void preflightUpdatesRecognizeBothExistingPlateFormats() {
        String road = "roadweaver@2.3.1-1.21.1-plaincraft-direct-core.0.9.";
        String chunky = "plaincraft-chunky-autogen@0.7.";
        var current = ModSetFingerprint.keysFor(List.of(road + "327", chunky + "60-chunky-runtime", "tectonic@1"), Set.of());
        var old = ModSetFingerprint.keysFor(List.of(road + "325", chunky + "58-chunky-runtime", "tectonic@1"), Set.of());
        assertEquals(old.current(), current.current());
        var wall = "plaincraft_great_wall@0.7.";
        assertEquals(ModSetFingerprint.keysFor(List.of(road + "327", chunky + "60-chunky-runtime",
                        wall + "162-api-standardization"), Set.of()),
                ModSetFingerprint.keysFor(List.of(road + "328", chunky + "61-chunky-runtime",
                        wall + "163-api-standardization"), Set.of()));
        assertTrue(current.legacy().contains(ModSetFingerprint.of(List.of(road + "326", chunky + "59-chunky-runtime", "tectonic@1"))));
        assertTrue(!current.legacy().contains(ModSetFingerprint.of(List.of(road + "326", chunky + "59-chunky-runtime", "tectonic@2"))));
    }

    @Test
    void sameModSetIsOrderIndependent() {
        long a = ModSetFingerprint.of(List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix6",
                "fabric-api@0.116.17+1.21.1"));
        long b = ModSetFingerprint.of(List.of("fabric-api@0.116.17+1.21.1",
                "streamsreflowing@2.12.8-fix6", "minecraft@1.21.1"));
        assertEquals(a, b);
    }

    @Test
    void anyVersionChangeChangesTheFingerprint() {
        long base = ModSetFingerprint.of(List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix6"));
        long versionBump = ModSetFingerprint.of(List.of("minecraft@1.21.1",
                "streamsreflowing@2.12.8-fix7"));
        long addedMod = ModSetFingerprint.of(List.of("minecraft@1.21.1",
                "streamsreflowing@2.12.8-fix6", "roadweaver@2.3.1"));
        assertNotEquals(base, versionBump);
        assertNotEquals(base, addedMod);
    }

    @Test
    void emptyModSetIsStable() {
        assertEquals(ModSetFingerprint.of(List.of()), ModSetFingerprint.of(List.of()));
    }

    @Test
    void previousPackWithWindMatchesOnlyWhenWorldgenModsStillAgree() {
        var current = ModSetFingerprint.keysFor(List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix21",
                "plaincraft-autotune@0.1.35-local", "plaincraft_voxy_homeostaticseasons_compat@0.2.2-local"), Set.of());
        var previous = List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix20", "livingwind@1.4.2",
                "plaincraft-autotune@0.1.34-local", "plaincraft_voxy_homeostaticseasons_compat@0.2.1-local");
        assertTrue(current.legacy().contains(ModSetFingerprint.of(previous)));
        var changed = new java.util.ArrayList<>(previous);
        changed.add("new-terrain@1");
        org.junit.jupiter.api.Assertions.assertFalse(current.legacy().contains(ModSetFingerprint.of(changed)));
    }

    @Test
    void mergedVoxyRestoresTheSameLegacyPlateAsTheStandaloneCompat() {
        var clients = Set.of("plaincraft_pack_bootstrap", "plaincraft-muonium-quiet");
        var merged = List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix25", "voxy@0.2.15-beta",
                "vss@0.3.8-fabric-1.21.1", "plaincraft-autotune@0.1.36-local", "tectonic@1",
                "plaincraft_great_wall@0.7.162-api-standardization", "plaincraft-chunky-autogen@0.7.55-chunky-runtime",
                "roadweaver@2.3.1-1.21.1-plaincraft-direct-core.0.9.324", "plaincraft_adorable_hamster_food_stack_fix@0.1.2-local",
                "plaincraft_pack_bootstrap@0.4.1-menu-v5", "plaincraft-muonium-quiet@1.0.1");
        var previous = new java.util.ArrayList<>(List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix20",
                "voxy@0.2.15-beta", "vss@0.3.8-fabric-1.21.1", "plaincraft-autotune@0.1.35-local", "tectonic@1",
                "plaincraft_great_wall@0.7.158-api-standardization", "plaincraft-chunky-autogen@0.7.52-chunky-runtime",
                "roadweaver@2.3.1-1.21.1-plaincraft-direct-core.0.9.322", "plaincraft_adorable_hamster_food_stack_fix@0.1.1-local",
                "plaincraft_pack_bootstrap@0.4.0-photon-profile-v4", "plaincraft-muonium-quiet@1.0.0"));
        previous.add("plaincraft_voxy_homeostaticseasons_compat@0.2.2-local");
        var keys = ModSetFingerprint.keysFor(merged, clients);
        assertEquals(ModSetFingerprint.keysFor(previous, clients).current(), keys.current());
        assertTrue(keys.legacy().contains(ModSetFingerprint.of(previous)));
        previous.set(previous.size() - 1, "plaincraft_voxy_homeostaticseasons_compat@0.2.1-local");
        assertTrue(keys.legacy().contains(ModSetFingerprint.of(previous)));
        previous.set(5, "tectonic@2");
        org.junit.jupiter.api.Assertions.assertFalse(keys.legacy().contains(ModSetFingerprint.of(previous)));
    }

    @Test
    void wallWalkwayAndTreeReadFixesCanReuseThePreviousRiverPlan() {
        var clients = Set.of("opticores", "plaincraft_pack_bootstrap");
        var previous = List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix21",
                "plaincraft_great_wall@0.7.158-api-standardization", "plaincraft-chunky-autogen@0.7.52-chunky-runtime",
                "plaincraft-autotune@0.1.35-local", "opticores@1.1.1", "plaincraft_pack_bootstrap@0.4.0-photon-profile-v4");
        var next = List.of("minecraft@1.21.1", "streamsreflowing@2.12.8-fix22",
                "plaincraft_great_wall@0.7.159-api-standardization", "plaincraft-chunky-autogen@0.7.53-chunky-runtime",
                "plaincraft-autotune@0.1.36-local", "opticores@1.1.1+plaincraft.sodium0813", "plaincraft_pack_bootstrap@0.4.1-menu-v5");
        var keys = ModSetFingerprint.keysFor(next, clients);
        assertEquals(ModSetFingerprint.keysFor(previous, clients).current(), keys.current());
        var clearance = new java.util.ArrayList<>(next);
        clearance.set(1, "streamsreflowing@2.12.8-fix23");
        clearance.set(2, "plaincraft_great_wall@0.7.160-api-standardization");
        assertEquals(keys, ModSetFingerprint.keysFor(clearance, clients));
        clearance.add("roadweaver@2.3.1-1.21.1-plaincraft-direct-core.0.9.322");
        var revised = new java.util.ArrayList<>(clearance);
        revised.set(1, "streamsreflowing@2.12.8-fix24");
        revised.set(2, "plaincraft_great_wall@0.7.161-api-standardization");
        revised.set(3, "plaincraft-chunky-autogen@0.7.54-chunky-runtime");
        revised.set(revised.size() - 1, "roadweaver@2.3.1-1.21.1-plaincraft-direct-core.0.9.323");
        assertEquals(ModSetFingerprint.keysFor(clearance, clients), ModSetFingerprint.keysFor(revised, clients));
        var fix20 = new java.util.ArrayList<>(previous);
        fix20.set(1, "streamsreflowing@2.12.8-fix20");
        assertTrue(keys.legacy().contains(ModSetFingerprint.of(fix20)));
        fix20.add("roadweaver@2.3.1-1.21.1-plaincraft-direct-core.0.9.322");
        fix20.add("plaincraft-worldgen-config-menu@0.3.4-local");
        revised.add("plaincraft-worldgen-config-menu@0.3.6-local");
        assertTrue(ModSetFingerprint.keysFor(revised, clients).legacy().contains(ModSetFingerprint.of(fix20)));
        var future = new java.util.ArrayList<>(next);
        future.set(2, "plaincraft_great_wall@future");
        assertNotEquals(keys.current(), ModSetFingerprint.keysFor(future, clients).current());
    }

    @Test
    void itemOnlyReleasePreservesBothPreviousPlateFormatsButUnknownBuildsInvalidate() {
        var items = List.of("minecraft@1.21.1", "daily_totem@1.6.2+1.21.1", "nws200@1.0.0+1.21.1");
        var keys = ModSetFingerprint.keysFor(items, Set.of());
        assertEquals(ModSetFingerprint.of(List.of("minecraft@1.21.1")), keys.current());
        assertTrue(keys.legacy().contains(ModSetFingerprint.of(items)));
        assertNotEquals(keys.current(), ModSetFingerprint.keysFor(List.of("minecraft@1.21.1", "daily_totem@2"), Set.of()).current());
    }

    @Test
    void runtimeSchedulingReleaseKeepsExistingHydrology() {
        var clients = Set.of("plaincraft_hyperspeed_lod_cruise");
        var old = ModSetFingerprint.keysFor(List.of("streamsreflowing@2.12.8-fix26",
                "plaincraft-chunky-autogen@0.7.55-chunky-runtime", "plaincraft_hyperspeed_lod_cruise@0.2.4-honest-version"), clients);
        var current = ModSetFingerprint.keysFor(List.of("streamsreflowing@2.12.8-fix28",
                "plaincraft-chunky-autogen@0.7.57-chunky-runtime", "plaincraft_hyperspeed_lod_cruise@0.2.5"), clients);
        assertEquals(old.current(), current.current());
        assertNotEquals(old.current(), ModSetFingerprint.keysFor(List.of(
                "plaincraft-chunky-autogen@future"), clients).current());
    }

    @Test
    void clientAndPerformanceChangesKeepTheSameRiverPlan() {
        var before = ModSetFingerprint.keysFor(List.of("minecraft@1.21.1", "tectonic@1", "livingwind@1.4.2",
                "plaincraft-autotune@0.1.34-local", "streamsreflowing@2.12.8-fix20", "vss@1"), Set.of());
        var after = ModSetFingerprint.keysFor(List.of("tectonic@1", "minecraft@1.21.1", "voxy@2", "diorama@2",
                "plaincraft-autotune@0.1.35-local", "streamsreflowing@2.12.8-fix21", "vss@2",
                "new-client@2", "plaincraft_voxy_homeostaticseasons_compat@0.2.2-local"), Set.of("new-client"));
        assertEquals(before.current(), after.current());
        assertNotEquals(before.current(), ModSetFingerprint.keysFor(
                List.of("minecraft@1.21.1", "tectonic@2"), Set.of()).current());
        assertNotEquals(before.current(), ModSetFingerprint.keysFor(
                List.of("minecraft@1.21.1", "tectonic@1", "unknown@1"), Set.of()).current());
    }
}
