package dev.streamsreflowing.worldgen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModEnvironment;

/** 保留未知通用模组的版本。河流自身的生成行为由 HYDROLOGY_REVISION 管理。 */
public final class ModSetFingerprint {
    private static final Set<String> NON_TERRAIN = Set.of(
            "java", "streamsreflowing", "plaincraft-autotune", "plaincraft-worldgen-config-menu",
            "livingwind", "diorama", "voxy", "vss", "plaincraft_voxy_homeostaticseasons_compat");

    record Keys(long current, List<Long> legacy) {}
    private static Keys loaded;

    private ModSetFingerprint() {
    }

    public static long current() {
        return keys().current();
    }

    static synchronized Keys keys() {
        if (loaded == null) loaded = readMods();
        return loaded;
    }

    private static Keys readMods() {
        var all = new ArrayList<String>();
        var clients = new HashSet<String>();
        for (var container : FabricLoader.getInstance().getAllMods()) {
            var metadata = container.getMetadata();
            all.add(metadata.getId() + "@" + metadata.getVersion().getFriendlyString());
            if (metadata.getEnvironment() == ModEnvironment.CLIENT) clients.add(metadata.getId());
        }
        return keysFor(all, clients);
    }

    static Keys keysFor(List<String> all, Set<String> clients) {
        var terrain = new ArrayList<String>();
        var previous = new ArrayList<String>();
        for (String entry : all) {
            String id = entry.substring(0, entry.indexOf('@'));
            if (!clients.contains(id) && !NON_TERRAIN.contains(id)) terrain.add(entry);
            previous.add(id.equals("streamsreflowing") ? "streamsreflowing@2.12.8-fix20" : entry);
        }
        // fix20 把全部版本写入指纹。仅接受完整匹配的旧发布组合，仍校验种子和每项水文参数。
        var legacy = new ArrayList<Long>();
        legacy.add(of(previous));
        int compat = previous.indexOf("plaincraft_voxy_homeostaticseasons_compat@0.2.2-local");
        if (compat >= 0) {
            previous.set(compat, "plaincraft_voxy_homeostaticseasons_compat@0.2.1-local");
            legacy.add(of(previous));
        }
        // 上一轮帧率修复前的发布组合，有些外围板块仍由这版写出。
        int autoTune = previous.indexOf("plaincraft-autotune@0.1.35-local");
        if (autoTune >= 0 && previous.stream().noneMatch(entry -> entry.startsWith("livingwind@"))) {
            previous.set(autoTune, "plaincraft-autotune@0.1.34-local");
            previous.add("livingwind@1.4.2");
            legacy.add(of(previous));
        }
        return new Keys(of(terrain), List.copyOf(legacy));
    }

    /**
     * 纯函数形态：同样的模组集合（与顺序无关）得到同样的指纹；任何一条 id/版本变化都会改变它。
     * 包内可见，供单测直接覆盖，不需要加载器运行时。
     */
    static long of(Iterable<String> modIdAndVersion) {
        List<String> sorted = new ArrayList<>();
        for (String entry : modIdAndVersion) {
            if (entry != null) {
                sorted.add(entry);
            }
        }
        sorted.sort(null);
        long hash = 1469598103934665603L;
        for (String entry : sorted) {
            for (int i = 0; i < entry.length(); i++) {
                hash = (hash ^ entry.charAt(i)) * 1099511628211L;
            }
            hash = (hash ^ '\n') * 1099511628211L;
        }
        return hash;
    }
}
