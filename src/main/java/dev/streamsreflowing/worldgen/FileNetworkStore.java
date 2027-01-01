/*
 * Decompiled with CFR 0.152.
 */
package dev.streamsreflowing.worldgen;

import dev.streamsreflowing.Constants;
import dev.streamsreflowing.core.cache.NetworkStore;
import dev.streamsreflowing.core.config.StreamsConfig;
import dev.streamsreflowing.core.plate.PlateKey;
import dev.streamsreflowing.core.river.Lake;
import dev.streamsreflowing.core.river.NetworkTracer;
import dev.streamsreflowing.core.river.RiverNetwork;
import dev.streamsreflowing.core.river.RiverSegment;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.LongStream;

public final class FileNetworkStore
implements NetworkStore {
    /** 生成行为版号也提供给水文消费者；文件布局版本单独维护。 */
    public static final long HYDROLOGY_REVISION = 0x43414C4942525631L;
    private static final int MAGIC = 1397902897;
    /**
     * 文件版本号。数字一变，上一版写出的所有 {@code r.<cx>.<cz>.srn} 都会在文件头校验处被拒收
     * 并按「未命中」重建。只有布局变化才升文件版本，生成行为另改水文版号。
     */
    private static final int b = 29;
    private static final int MAX_SEGMENTS = 20_000_000;
    private static final int MAX_LAKES = 1_000_000;
    private static final int MAX_MASK_WORDS = 4_000_000;
    private static final int HEADER_BYTES = 2 * Integer.BYTES + Long.BYTES;
    private static final int SEGMENT_BYTES = 8 * Double.BYTES;
    private static final int LAKE_HEADER_BYTES = 8 * Integer.BYTES;
    private final Path f;
    private final StreamsConfig g;
    private final long h;
    private final long flowFingerprint;
    private volatile boolean i;
    private final long[] legacyFingerprints;
    /**
     * 已确认存在可用缓存的 plate。load/save 双向维护；{@link #isStored} 只在未命中记忆时
     * 才去读 16 字节文件头，避免预热每块板都 stat 一次。
     */
    private final ConcurrentHashMap<PlateKey, AtomicBoolean> storedKeys = new ConcurrentHashMap<>();
    /** 首次遇到文件头不匹配时只告警一次，避免一次预热刷 144 行同样的日志。 */
    private final AtomicBoolean mismatchReported = new AtomicBoolean();

    public FileNetworkStore(Path path, long l, StreamsConfig streamsConfig) {
        this(path, l, streamsConfig, 0L);
    }

    public FileNetworkStore(Path path, long l, StreamsConfig streamsConfig, long modSetSalt) {
        this(path, l, streamsConfig, new ModSetFingerprint.Keys(modSetSalt, List.of()));
    }

    FileNetworkStore(Path path, long l, StreamsConfig streamsConfig, ModSetFingerprint.Keys keys) {
        this.f = path;
        this.g = streamsConfig;
        var network = networkInputs(streamsConfig);
        this.h = FileNetworkStore.a(l, network, keys.current());
        this.flowFingerprint = FileNetworkStore.a(l, streamsConfig, keys.current());
        // 旧文件按当时的完整参数校验。成功读完后由原有迁移路径写回河网标识。
        this.legacyFingerprints = LongStream.concat(LongStream.of(flowFingerprint),
                keys.legacy().stream().flatMapToLong(salt -> LongStream.of(
                        FileNetworkStore.a(l, streamsConfig, salt), FileNetworkStore.a(l, network, salt))))
                .filter(key -> key != h).distinct().toArray();
    }

    public long fingerprint() {
        return this.h;
    }

    long flowFingerprint() {
        return flowFingerprint;
    }

    /** 板块只存河段和湖掩码。河深、岸线噪声与护堤在读回后由当前施工参数决定。 */
    private static StreamsConfig networkInputs(StreamsConfig config) {
        var defaults = StreamsConfig.defaults();
        var network = config.withAppearance(config.meanderStrength(), config.baseWidth(), config.maxWidth(),
                        defaults.streamDepth())
                .withBankNoise(defaults.bankNoise())
                .withContainmentBerm(defaults.containmentBerm());
        if (!config.connectNearbyWater()) network = network.withConnect(false, defaults.connectRadius());
        // 河口判定查询集合，配置项的顺序、首尾空格和重复项不参与判定。
        if (config.outletBiomes() == null) return network;
        var outlets = java.util.Arrays.stream(config.outletBiomes().split(","))
                .map(String::trim).filter(entry -> !entry.isEmpty()).distinct().sorted().toList();
        return network.withOutletBiomes(String.join(",", outlets));
    }

    @Override
    public RiverNetwork load(PlateKey plateKey) {
        Path path = this.f.resolve(FileNetworkStore.a(plateKey));
        AtomicBoolean known = this.storedKeys.get(plateKey);
        if (!Files.isRegularFile(path)) {
            if (known != null) known.set(false);
            return null;
        }
        // 保存成功会换掉标记，迟到的旧文件读取失败不能抹掉新文件的命中。
        AtomicBoolean state = known != null ? known : this.storedKeys.computeIfAbsent(plateKey, ignored -> new AtomicBoolean());
        RiverNetwork network = null;
        boolean upgrade = false;
        try (FileChannel file = FileChannel.open(path);
             DataInputStream in = new DataInputStream(new BufferedInputStream(Channels.newInputStream(file)))) {
            Header header = readHeader(in);
            if (header != Header.MISMATCH) {
                network = readNetwork(plateKey, in, file.size());
                upgrade = header == Header.LEGACY;
            } else {
                this.reportMismatch(plateKey);
            }
        } catch (IOException | RuntimeException exception) {
            Constants.LOG.warn("Failed to read cached river region {} ({}); rebuilding", plateKey, exception.toString());
        }
        state.set(network != null);
        if (upgrade && network != null) save(plateKey, network, state);
        return network;
    }

    private RiverNetwork readNetwork(PlateKey key, DataInputStream in, long fileBytes) throws IOException {
        // 先扣除两项计数及全部定长记录，剩余字节只允许用于湖掩码。分配前校验同一打开文件的长度。
        int segmentCount = in.readInt();
        long remaining = fileBytes - HEADER_BYTES - 2 * Integer.BYTES - (long) segmentCount * SEGMENT_BYTES;
        if (segmentCount < 0 || segmentCount > MAX_SEGMENTS || remaining < 0) return null;
        var segments = new ArrayList<RiverSegment>(segmentCount);
        for (int i = 0; i < segmentCount; i++) {
            segments.add(new RiverSegment(readFinite(in), readFinite(in), readFinite(in), readFinite(in),
                    readFinite(in), readFinite(in), readFinite(in), readFinite(in)));
        }
        int lakeCount = in.readInt();
        remaining -= (long) lakeCount * LAKE_HEADER_BYTES;
        if (lakeCount < 0 || lakeCount > MAX_LAKES || remaining < 0) return null;
        var lakes = new ArrayList<Lake>(lakeCount);
        for (int i = 0; i < lakeCount; i++) {
            int level = in.readInt();
            int depth = in.readInt();
            int spacing = in.readInt();
            int minX = in.readInt();
            int minZ = in.readInt();
            int width = in.readInt();
            int height = in.readInt();
            int words = in.readInt();
            remaining -= (long) words * Long.BYTES;
            if (spacing <= 0 || width <= 0 || height <= 0 || words > MAX_MASK_WORDS || remaining < 0
                    || words != ((long) width * height + 63) / Long.SIZE) return null;
            long[] mask = new long[words];
            for (int j = 0; j < words; j++) mask[j] = in.readLong();
            lakes.add(new Lake(level, depth, spacing, minX, minZ, width, height, mask));
        }
        if (remaining != 0) return null;
        RiverNetwork network = NetworkTracer.assemble(key, segments, lakes, this.g);
        NetworkTracer.dumpLoadedSegments(key, segments, lakes);
        Constants.LOG.debug("Loaded river region {} from cache ({} segments, {} lakes)", key, segmentCount, lakeCount);
        return network;
    }

    private static double readFinite(DataInputStream in) throws IOException {
        double value = in.readDouble();
        if (!Double.isFinite(value)) throw new IOException("Non-finite river segment");
        return value;
    }

    @Override
    public void save(PlateKey plateKey, RiverNetwork riverNetwork) {
        save(plateKey, riverNetwork, null);
    }

    private void save(PlateKey plateKey, RiverNetwork riverNetwork, AtomicBoolean upgradeFrom) {
        Path temporary = null;
        try {
            this.a();
            Path path = this.f.resolve(FileNetworkStore.a(plateKey));
            // 超时重算和原任务可能并行完成；各写各的临时文件，读者只看到完整板块。
            temporary = Files.createTempFile(this.f, FileNetworkStore.a(plateKey) + ".", ".tmp");
            List<RiverSegment> list = riverNetwork.segments();
            try (DataOutputStream dataOutputStream = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary)));){
                dataOutputStream.writeInt(MAGIC);
                dataOutputStream.writeInt(b);
                dataOutputStream.writeLong(this.h);
                dataOutputStream.writeInt(list.size());
                for (RiverSegment object2 : list) {
                    dataOutputStream.writeDouble(object2.x1());
                    dataOutputStream.writeDouble(object2.z1());
                    dataOutputStream.writeDouble(object2.y1());
                    dataOutputStream.writeDouble(object2.w1());
                    dataOutputStream.writeDouble(object2.x2());
                    dataOutputStream.writeDouble(object2.z2());
                    dataOutputStream.writeDouble(object2.y2());
                    dataOutputStream.writeDouble(object2.w2());
                }
                List<Lake> list2 = riverNetwork.lakes();
                dataOutputStream.writeInt(list2.size());
                Iterator iterator = list2.iterator();
                while (iterator.hasNext()) {
                    Lake lake = (Lake)iterator.next();
                    dataOutputStream.writeInt(lake.level());
                    dataOutputStream.writeInt(lake.digDepth());
                    dataOutputStream.writeInt(lake.spacing());
                    dataOutputStream.writeInt(lake.cellMinX());
                    dataOutputStream.writeInt(lake.cellMinZ());
                    dataOutputStream.writeInt(lake.cellsWide());
                    dataOutputStream.writeInt(lake.cellsHigh());
                    long[] lArray = lake.mask();
                    dataOutputStream.writeInt(lArray.length);
                    for (long l : lArray) {
                        dataOutputStream.writeLong(l);
                    }
                }
            }
            // 只串行化最终发布。旧缓存迁移不能覆盖同时完成的新建板。
            synchronized (storedKeys) {
                if (upgradeFrom != null && storedKeys.get(plateKey) != upgradeFrom) return;
                try {
                    Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
                }
                temporary = null;
                this.storedKeys.put(plateKey, new AtomicBoolean(true));
            }
        }
        catch (IOException | RuntimeException exception) {
            Constants.LOG.warn("Failed to persist river region {} ({})", (Object)plateKey, (Object)exception.toString());
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException failure) {
                    Constants.LOG.debug("无法清理河网缓存临时文件 {}：{}", temporary, failure.toString());
                }
            }
        }
    }

    /**
     * 该 plate 是否已有可用产物。命中过 load/save 的直接答 yes；否则只读 16 字节文件头
     * （magic + 版本号 + 指纹）判断，绝不解析段/湖内容，也绝不构建网络。
     */
    @Override
    public boolean isStored(PlateKey plateKey) {
        return this.storedKeys.computeIfAbsent(plateKey, key -> new AtomicBoolean(headerMatches(key))).get();
    }

    /** 文件头是否与本次会话的镜像口径一致：magic、版本号、指纹（种子/配置/模组集）。 */
    private boolean headerMatches(PlateKey plateKey) {
        Path path = this.f.resolve(FileNetworkStore.a(plateKey));
        if (!Files.isRegularFile(path)) {
            return false;
        }
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(path), HEADER_BYTES))) {
            return readHeader(in) != Header.MISMATCH;
        } catch (IOException | RuntimeException exception) {
            // 截断/损坏：安全降级为未命中，绝不向外抛。
            return false;
        }
    }

    private enum Header { CURRENT, LEGACY, MISMATCH }

    private Header readHeader(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC || in.readInt() != b) return Header.MISMATCH;
        long stored = in.readLong();
        if (stored == h) return Header.CURRENT;
        for (long legacy : legacyFingerprints) {
            if (stored == legacy) return Header.LEGACY;
        }
        return Header.MISMATCH;
    }

    private void reportMismatch(PlateKey plateKey) {
        if (!this.mismatchReported.compareAndSet(false, true)) return;
        Constants.LOG.info("Streams river plate cache ignored for {}: file version or fingerprint "
                + "(world seed / hydrology rules / terrain mods) differs from this session; "
                + "only mismatched plates will be rebuilt.", plateKey);
    }

    private void a() throws IOException {
        if (!this.i) {
            Files.createDirectories(this.f, new FileAttribute[0]);
            this.i = true;
        }
    }

    private static String a(PlateKey plateKey) {
        return "r." + plateKey.cx() + "." + plateKey.cz() + ".srn";
    }

    /**
     * 整份 plate 缓存的失效指纹（FNV-1a）。
     *
     * <p>参与运算的每一项变化都会让磁盘上所有 {@code r.<cx>.<cz>.srn} 被文件头校验拒收：
     * 文件版本号 b、世界种子 l、模组集盐 modSetSalt，以及下面覆盖 plateScale / 采样步长
     * （terrainSampleSpacing）/ 格距 / 各种宽度与湖参的全部 StreamsConfig 字段。</p>
     */
    private static long a(long l, StreamsConfig streamsConfig, long modSetSalt) {
        long l2 = 1469598103934665603L;
        l2 = FileNetworkStore.a(l2, b);
        // 有符号高度二分改变了地形估算，旧校准与据此生成的河网都必须重新计算。
        l2 = FileNetworkStore.a(l2, HYDROLOGY_REVISION);
        l2 = FileNetworkStore.a(l2, l);
        l2 = FileNetworkStore.a(l2, modSetSalt);
        l2 = FileNetworkStore.a(l2, streamsConfig.seaLevel());
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.plateScale()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.plateJitter()));
        l2 = FileNetworkStore.a(l2, streamsConfig.gridSpacing());
        l2 = FileNetworkStore.a(l2, streamsConfig.terrainSampleSpacing());
        l2 = FileNetworkStore.a(l2, streamsConfig.valleySnapRadius());
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.minRiverAccumulation()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.wetnessMultiplier()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.wetnessDryFloor()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.baseWidth()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.maxWidth()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.widthScale()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.borderMargin()));
        l2 = FileNetworkStore.a(l2, streamsConfig.smoothingPasses());
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.meanderStrength()));
        l2 = FileNetworkStore.a(l2, streamsConfig.seaLevelExtension());
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.reconnectRadius()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.wetnessDryCutoff()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.wetnessWetReference()));
        l2 = FileNetworkStore.a(l2, streamsConfig.sinkRooted() ? 1L : 0L);
        l2 = FileNetworkStore.a(l2, streamsConfig.growFromWater() ? 1L : 0L);
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.growDensity()));
        l2 = FileNetworkStore.a(l2, streamsConfig.confineToBanks() ? 1L : 0L);
        // 保留原字段顺序，兼容旧板块和按完整施工参数保存的流场。
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.streamDepth()));
        l2 = FileNetworkStore.a(l2, streamsConfig.stepDeltaY());
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.bankWidth()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.bankSlope()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.bankNoise()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.bankSteepFactor()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.ditchInset()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.aRiver()));
        l2 = FileNetworkStore.a(l2, streamsConfig.connectNearbyWater() ? 1L : 0L);
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.connectRadius()));
        l2 = FileNetworkStore.a(l2, streamsConfig.containmentBerm() ? 1L : 0L);
        l2 = FileNetworkStore.a(l2, streamsConfig.minSeaChainNodes());
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.lakeMinArea()));
        l2 = FileNetworkStore.a(l2, Double.doubleToLongBits(streamsConfig.lakeMaxArea()));
        l2 = FileNetworkStore.a(l2, streamsConfig.outletBiomes() == null ? 0L : (long)streamsConfig.outletBiomes().hashCode());
        return l2;
    }

    private static long a(long l, long l2) {
        return (l ^ l2) * 1099511628211L;
    }
}

