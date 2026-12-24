package dev.streamsreflowing.fabric.net;

import dev.streamsreflowing.core.RiverEngine;
import dev.streamsreflowing.core.river.RiverFlowField;
import dev.streamsreflowing.fabric.StreamsConfigFabric;
import dev.streamsreflowing.flow.ClientFlowGrids;
import dev.streamsreflowing.flow.StreamFlowGrid;
import dev.streamsreflowing.platform.Services;
import dev.streamsreflowing.worldgen.RiverFlowFields;
import dev.streamsreflowing.worldgen.StreamPrefetcher;
import dev.streamsreflowing.worldgen.StreamsWorldgen;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/** 按玩家记录最终水流网格的送达状态，同一请求完成前只登记一次回调。 */
public final class StreamFlowNet {
    public static final ResourceLocation FLOW_ID = ResourceLocation.fromNamespaceAndPath("streamsreflowing", "flow_grid");
    private static final int SCAN_RADIUS_CAP = 16;
    private static final int SCAN_INTERVAL_TICKS = 10;
    private static int scanThrottle = 0;
    private static final Map<UUID, PlayerFlow> STATES = new ConcurrentHashMap<UUID, PlayerFlow>();

    private StreamFlowNet() {
    }

    public static void registerCommon() {
        PayloadTypeRegistry.playS2C().register(FlowGridPayload.TYPE, FlowGridPayload.CODEC);
    }

    private static long packKey(int x, int z) {
        return (long)x << 32 | (long)z & 0xFFFFFFFFL;
    }

    static boolean canReceive(ServerPlayer player) {
        return ServerPlayNetworking.canSend((ServerPlayer)player, FlowGridPayload.TYPE);
    }

    static void sendGrid(ServerPlayer player, int cx, int cz, byte[] grid) {
        if (ServerPlayNetworking.canSend((ServerPlayer)player, FlowGridPayload.TYPE)) {
            ServerPlayNetworking.send((ServerPlayer)player, (CustomPacketPayload)new FlowGridPayload(cx, cz, grid));
        }
    }

    public static void onServerTick(MinecraftServer server) {
        if (!StreamsConfigFabric.vanillaWaterFlow() || !Services.PLATFORM.generateRivers() && !Services.PLATFORM.flowVanillaRivers()) {
            return;
        }
        ServerLevel level = server.overworld();
        RiverEngine engine = StreamsWorldgen.engine(level);
        if (engine == null) {
            return;
        }
        if (++scanThrottle < 10) {
            return;
        }
        scanThrottle = 0;
        RiverFlowField.BiomeClass classifier = RiverFlowFields.classifierFor(level);
        RiverFlowField.OrientationField orient = RiverFlowFields.orientationFor(level);
        boolean flowRivers = StreamsConfigFabric.flowVanillaRivers();
        int view = Mth.clamp(server.getPlayerList().getViewDistance(), 2, 16);
        HashSet<UUID> present = new HashSet<UUID>();
        for (ServerPlayer player : level.players()) {
            present.add(player.getUUID());
            StreamFlowNet.scanPlayer(level, engine, classifier, orient, flowRivers, view, player);
        }
        STATES.keySet().retainAll(present);
    }

    private static void scanPlayer(ServerLevel level, RiverEngine engine, RiverFlowField.BiomeClass classifier, RiverFlowField.OrientationField orient, boolean flowRivers, int view, ServerPlayer player) {
        int cx = player.getBlockX() >> 4;
        int cz = player.getBlockZ() >> 4;
        PlayerFlow st = stateFor(player, engine);
        int keep = view + 2;
        st.delivery.retain(key -> Math.abs((int)(key >> 32) - cx) <= keep
                && Math.abs((int)key - cz) <= keep);
        for (int dx = -view; dx <= view; ++dx) {
            for (int dz = -view; dz <= view; ++dz) {
                int x = cx + dx;
                int z = cz + dz;
                if (st.delivery.delivered(StreamFlowNet.packKey(x, z))) continue;
                StreamFlowNet.deliver(player, st, level, engine, classifier, orient, flowRivers, x, z);
            }
        }
    }

    private static void deliver(ServerPlayer player, PlayerFlow st, ServerLevel level, RiverEngine engine, RiverFlowField.BiomeClass classifier, RiverFlowField.OrientationField orient, boolean flowRivers, int cx, int cz) {
        if (!StreamFlowNet.canReceive(player)) {
            return;
        }
        long key = StreamFlowNet.packKey(cx, cz);
        st.delivery.request(key, new FlowGridDelivery.Access() {
            @Override public byte[] cached() { return StreamFlowGrid.peek(cx, cz); }
            @Override public boolean incomplete() { return StreamFlowGrid.isIncomplete(cx, cz); }
            @Override public boolean current() {
                return !engine.isClosed() && STATES.get(player.getUUID()) == st
                        && player.serverLevel() == level;
            }
            @Override public void request(Runnable completion) {
                StreamPrefetcher.submitGridBuild(level, engine, classifier, orient,
                        flowRivers, cx, cz, true, completion);
            }
            @Override public void execute(Runnable delivery) { level.getServer().execute(delivery); }
            @Override public void send(byte[] grid) { StreamFlowNet.sendGrid(player, cx, cz, grid); }
        });
    }

    private static PlayerFlow stateFor(ServerPlayer player, RiverEngine engine) {
        return STATES.compute(player.getUUID(), (uuid, old) ->
                old != null && old.engine == engine && old.player == player
                        ? old : new PlayerFlow(engine, player));
    }

    public static void clearServer() {
        STATES.clear();
        scanThrottle = 0;
    }

    public static void onClientChunkUnload(int cx, int cz) {
        ClientFlowGrids.remove(cx, cz);
    }

    public static void onChunkSentToPlayer(ServerPlayer player, ServerLevel level, int cx, int cz) {
        if (!StreamsConfigFabric.vanillaWaterFlow() || !Services.PLATFORM.generateRivers() && !Services.PLATFORM.flowVanillaRivers()) {
            return;
        }
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        RiverEngine engine = StreamsWorldgen.engine(level);
        if (engine == null) {
            return;
        }
        PlayerFlow st = stateFor(player, engine);
        if (st.delivery.delivered(StreamFlowNet.packKey(cx, cz))) {
            return;
        }
        StreamFlowNet.deliver(player, st, level, engine, RiverFlowFields.classifierFor(level), RiverFlowFields.orientationFor(level), StreamsConfigFabric.flowVanillaRivers(), cx, cz);
    }

    public record FlowGridPayload(int cx, int cz, byte[] grid) implements CustomPacketPayload
    {
        public static final CustomPacketPayload.Type<FlowGridPayload> TYPE = new CustomPacketPayload.Type(FLOW_ID);
        public static final StreamCodec<RegistryFriendlyByteBuf, FlowGridPayload> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.cx());
            buf.writeVarInt(p.cz());
            buf.writeByteArray(p.grid());
        }, buf -> new FlowGridPayload(buf.readVarInt(), buf.readVarInt(), buf.readByteArray()));

        public CustomPacketPayload.Type<FlowGridPayload> type() {
            return TYPE;
        }
    }

    private static final class PlayerFlow {
        final RiverEngine engine;
        final ServerPlayer player;
        final FlowGridDelivery delivery = new FlowGridDelivery();

        private PlayerFlow(RiverEngine engine, ServerPlayer player) {
            this.engine = engine;
            this.player = player;
        }
    }
}

