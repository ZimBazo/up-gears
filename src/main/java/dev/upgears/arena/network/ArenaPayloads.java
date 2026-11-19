package dev.upgears.arena.network;

import dev.upgears.arena.UpGearsArena;
import dev.upgears.arena.game.ArenaSpawnData;
import dev.upgears.arena.game.MatchState;
import dev.upgears.arena.game.TeamSide;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;
import java.util.UUID;

public final class ArenaPayloads {
    public record LoadoutState(boolean active, List<LoadoutOption> options) implements CustomPacketPayload {
        public static final Type<LoadoutState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "loadout_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LoadoutState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, LoadoutState::active,
                LoadoutOption.STREAM_CODEC.apply(ByteBufCodecs.list(128)), LoadoutState::options,
                LoadoutState::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MatchHudState(boolean active, int blueKills, int redKills, int secondsRemaining,
                                 List<String> killFeed) implements CustomPacketPayload {
        public static final Type<MatchHudState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "match_hud"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MatchHudState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, MatchHudState::active,
                ByteBufCodecs.VAR_INT, MatchHudState::blueKills,
                ByteBufCodecs.VAR_INT, MatchHudState::redKills,
                ByteBufCodecs.VAR_INT, MatchHudState::secondsRemaining,
                ByteBufCodecs.stringUtf8(768).apply(ByteBufCodecs.list(8)), MatchHudState::killFeed,
                MatchHudState::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TeamPlayer(UUID id, String name, int kills, int deaths, int assists) {
        public static final StreamCodec<RegistryFriendlyByteBuf, TeamPlayer> STREAM_CODEC = StreamCodec.composite(
                net.minecraft.core.UUIDUtil.STREAM_CODEC, TeamPlayer::id,
                ByteBufCodecs.stringUtf8(192), TeamPlayer::name,
                ByteBufCodecs.VAR_INT, TeamPlayer::kills,
                ByteBufCodecs.VAR_INT, TeamPlayer::deaths,
                ByteBufCodecs.VAR_INT, TeamPlayer::assists,
                TeamPlayer::new);
    }

    public record ScoreboardState(boolean matchActive, boolean resultsVisible, List<TeamPlayer> blue, List<TeamPlayer> red)
            implements CustomPacketPayload {
        public static final Type<ScoreboardState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "scoreboard_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ScoreboardState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, ScoreboardState::matchActive,
                ByteBufCodecs.BOOL, ScoreboardState::resultsVisible,
                TeamPlayer.STREAM_CODEC.apply(ByteBufCodecs.list(64)), ScoreboardState::blue,
                TeamPlayer.STREAM_CODEC.apply(ByteBufCodecs.list(64)), ScoreboardState::red,
                ScoreboardState::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SelectLoadout(ResourceLocation id) implements CustomPacketPayload {
        public static final Type<SelectLoadout> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "select_loadout"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SelectLoadout> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, SelectLoadout::id, SelectLoadout::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Server-owned marker positions for one dimension. The client renders them only while
     * holding one team marker, and rendering ignores depth, so server-provided positions are
     * visible through blocks regardless of loaded chunks.
     */
    public record MarkerPositions(String dimension, List<Long> blue, List<Long> red) implements CustomPacketPayload {
        public static final Type<MarkerPositions> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "marker_positions"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MarkerPositions> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(128), MarkerPositions::dimension,
                ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(4096)), MarkerPositions::blue,
                ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(4096)), MarkerPositions::red,
                MarkerPositions::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

        public List<BlockPos> bluePositions() { return blue.stream().map(BlockPos::of).toList(); }
        public List<BlockPos> redPositions() { return red.stream().map(BlockPos::of).toList(); }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playBidirectional(LoadoutState.TYPE, LoadoutState.STREAM_CODEC, ArenaPayloads::handleLoadoutState);
        registrar.playBidirectional(MatchHudState.TYPE, MatchHudState.STREAM_CODEC, ArenaPayloads::handleMatchHudState);
        registrar.playBidirectional(ScoreboardState.TYPE, ScoreboardState.STREAM_CODEC, ArenaPayloads::handleScoreboardState);
        registrar.playBidirectional(SelectLoadout.TYPE, SelectLoadout.STREAM_CODEC, ArenaPayloads::handleSelectLoadout);
        registrar.playBidirectional(MarkerPositions.TYPE, MarkerPositions.STREAM_CODEC, ArenaPayloads::handleMarkerPositions);
    }

    public static void syncMarkers(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) syncMarkers(server, player);
    }

    public static void syncMarkers(MinecraftServer server, ServerPlayer player) {
        ArenaSpawnData data = ArenaSpawnData.get(server);
        ResourceKey<Level> dimension = player.level().dimension();
        PacketDistributor.sendToPlayer(player, new MarkerPositions(
                dimension.location().toString(),
                markerPositions(data, TeamSide.BLUE, dimension),
                markerPositions(data, TeamSide.RED, dimension)));
    }

    private static List<Long> markerPositions(ArenaSpawnData data, TeamSide side, ResourceKey<Level> dimension) {
        return data.spawns(side).stream()
                .filter(point -> point.marker() && point.dimension().equals(dimension))
                .map(point -> point.pos().asLong())
                .toList();
    }

    private static void handleLoadoutState(LoadoutState payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setLoadoutState(payload));
    }

    private static void handleMatchHudState(MatchHudState payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setMatchHudState(payload));
    }

    private static void handleScoreboardState(ScoreboardState payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setScoreboardState(payload));
    }

    private static void handleSelectLoadout(SelectLoadout payload, IPayloadContext context) {
        if (!(context.player() instanceof net.minecraft.server.level.ServerPlayer player)) return;
        context.enqueueWork(() -> MatchState.get(player.getServer()).selectLoadout(player, payload.id()));
    }

    private static void handleMarkerPositions(MarkerPositions payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setMarkerPositions(payload));
    }

    private ArenaPayloads() {}
}
