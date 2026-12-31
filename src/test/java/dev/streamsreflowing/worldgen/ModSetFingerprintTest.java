package dev.streamsreflowing.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 旧版全量指纹与新版水文输入的边界。 */
class ModSetFingerprintTest {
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
