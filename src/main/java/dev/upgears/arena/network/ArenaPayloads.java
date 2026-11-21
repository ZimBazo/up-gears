package dev.upgears.arena.network;

import dev.upgears.arena.UpGearsArena;
import dev.upgears.arena.game.ArenaSpawnData;
import dev.upgears.arena.game.MatchState;
import dev.upgears.arena.game.TeamSide;
import com.mojang.logging.LogUtils;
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
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

public final class ArenaPayloads {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Longest killer/victim name the feed accepts (a vanilla player name is at most 16 characters). */
    public static final int MAX_NAME_LENGTH = 32;
    /** Longest weapon label; TaCZ display names fit easily, anything longer is trimmed. */
    public static final int MAX_WEAPON_LENGTH = 48;
    /** Longest registry/gun id sent for the weapon icon (ids are short, this is a safety cap). */
    public static final int MAX_ID_LENGTH = 96;
    /**
     * Authoritative state of the loadout picker. {@code windowId} identifies one open menu: the server
     * only ever hands out increasing ids, so the client can drop a state (or a close) that arrives out
     * of order for an older window instead of shortening or hiding the current one.
     *
     * <p>An empty {@code options} list on an active state means "the offered guns did not change":
     * the one-per-second refresh only carries the countdown and the selection, because re-sending the
     * whole catalogue every second would be pure bandwidth. A new window always carries it.</p>
     */
    public record LoadoutState(boolean active, long windowId, List<LoadoutOption> options, String selectedId,
                               int secondsRemaining) implements CustomPacketPayload {
        public static final Type<LoadoutState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "loadout_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LoadoutState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, LoadoutState::active,
                ByteBufCodecs.VAR_LONG, LoadoutState::windowId,
                LoadoutOption.STREAM_CODEC.apply(ByteBufCodecs.list(128)), LoadoutState::options,
                ByteBufCodecs.stringUtf8(MAX_ID_LENGTH), LoadoutState::selectedId,
                ByteBufCodecs.VAR_INT, LoadoutState::secondsRemaining,
                LoadoutState::new);
        /** Menu closed: no catalogue, nothing selected, no countdown. */
        public static LoadoutState closed(long windowId) {
            return new LoadoutState(false, windowId, List.of(), "", 0);
        }
        /** Client-side "nothing is open"; the window id 0 never overrides a real server window. */
        public static LoadoutState closed() { return closed(0L); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Combat cue for the attacker, sent by the server so a client can never fake a hit or a kill.
     *
     * <p>Kept tiny on purpose: two flags, no names or weapon data - the kill feed already carries those and
     * this packet is sent once per bullet impact.</p>
     */
    public record HitFeedback(boolean headshot, boolean killed) implements CustomPacketPayload {
        public static final Type<HitFeedback> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "hit_feedback"));
        public static final StreamCodec<RegistryFriendlyByteBuf, HitFeedback> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, HitFeedback::headshot,
                ByteBufCodecs.BOOL, HitFeedback::killed,
                HitFeedback::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MatchHudState(boolean active, int blueKills, int redKills, int secondsRemaining) implements CustomPacketPayload {
        public static final Type<MatchHudState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "match_hud"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MatchHudState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, MatchHudState::active,
                ByteBufCodecs.VAR_INT, MatchHudState::blueKills,
                ByteBufCodecs.VAR_INT, MatchHudState::redKills,
                ByteBufCodecs.VAR_INT, MatchHudState::secondsRemaining,
                MatchHudState::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * One authoritative kill reported by the server and rendered as a CS-style line:
     * {@code killerName [weaponName] victimName}. Teams travel as small wire codes so the client
     * can colour both names without sending chat components over the network.
     */
    /**
     * One kill feed line. Besides display text it carries the weapon identity so the client can draw
     * the CS-style weapon icon: {@code weaponItemId} is the registry id of the weapon item, and
     * {@code weaponGunId} is the TaCZ gun id when the kill came from a TaCZ firearm (its item model is
     * resolved from that id, so every gun shows its own icon).
     */
    public record KillFeedEntry(int id, String killerName, String victimName, String weaponName,
                                String weaponItemId, String weaponGunId,
                                int killerTeam, int victimTeam, boolean headshot) {
        public static final int TEAM_BLUE = 0;
        public static final int TEAM_RED = 1;
        public static final int UNKNOWN_TEAM = -1;

        // Nine fields, so it is encoded explicitly instead of via the six-slot StreamCodec.composite.
        public static final StreamCodec<RegistryFriendlyByteBuf, KillFeedEntry> STREAM_CODEC = StreamCodec.of(
                (buffer, entry) -> {
                    buffer.writeVarInt(entry.id());
                    buffer.writeUtf(entry.killerName(), 160);
                    buffer.writeUtf(entry.victimName(), 160);
                    buffer.writeUtf(entry.weaponName(), 256);
                    buffer.writeUtf(entry.weaponItemId(), 256);
                    buffer.writeUtf(entry.weaponGunId(), 256);
                    buffer.writeVarInt(entry.killerTeam());
                    buffer.writeVarInt(entry.victimTeam());
                    buffer.writeBoolean(entry.headshot());
                },
                buffer -> new KillFeedEntry(
                        buffer.readVarInt(),
                        buffer.readUtf(160),
                        buffer.readUtf(160),
                        buffer.readUtf(256),
                        buffer.readUtf(256),
                        buffer.readUtf(256),
                        buffer.readVarInt(),
                        buffer.readVarInt(),
                        buffer.readBoolean()));

        public static int teamCode(TeamSide side) {
            if (side == null) return UNKNOWN_TEAM;
            return side == TeamSide.BLUE ? TEAM_BLUE : TEAM_RED;
        }

        /**
         * Canonical constructor for every feed line, real or debug: enforces the wire length limits
         * and maps teams to their codes, so no caller can build a line the client cannot decode.
         */
        public static KillFeedEntry create(int id, String killerName, String victimName, String weaponName,
                                           TeamSide killerTeam, TeamSide victimTeam, boolean headshot) {
            return create(id, killerName, victimName, weaponName, "", "", killerTeam, victimTeam, headshot);
        }

        public static KillFeedEntry create(int id, String killerName, String victimName, String weaponName,
                                           String weaponItemId, String weaponGunId,
                                           TeamSide killerTeam, TeamSide victimTeam, boolean headshot) {
            return new KillFeedEntry(id, truncate(killerName, MAX_NAME_LENGTH),
                    truncate(victimName, MAX_NAME_LENGTH), truncate(weaponName, MAX_WEAPON_LENGTH),
                    truncate(weaponItemId, MAX_ID_LENGTH), truncate(weaponGunId, MAX_ID_LENGTH),
                    teamCode(killerTeam), teamCode(victimTeam), headshot);
        }

        /** True when the line carries enough data for the client to draw a weapon icon. */
        public boolean hasWeaponIcon() {
            return !weaponItemId().isBlank() || !weaponGunId().isBlank();
        }

        /** {@code killer [weapon] victim} with blank parts skipped; used by logs and debug chat output. */
        public String describe() {
            StringBuilder builder = new StringBuilder();
            append(builder, killerName());
            if (weaponName() != null && !weaponName().isBlank()) append(builder, "[" + weaponName() + "]");
            append(builder, victimName());
            if (headshot()) append(builder, "(headshot)");
            return builder.toString();
        }

        private static void append(StringBuilder builder, String part) {
            if (part == null || part.isBlank()) return;
            if (builder.length() > 0) builder.append(' ');
            builder.append(part);
        }

        static String truncate(String value, int max) {
            if (value == null) return "";
            return value.length() <= max ? value : value.substring(0, Math.max(0, max - 1)) + "…";
        }
    }

    /**
     * Kill feed update. {@code replace == false} appends freshly reported kills (newest first is
     * produced by the server); {@code replace == true} drops the client list first and is used for
     * match start/finish and for the backlog a player receives when (re)joining a running match.
     */
    public record KillFeedUpdate(boolean replace, List<KillFeedEntry> entries) implements CustomPacketPayload {
        public static final Type<KillFeedUpdate> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "kill_feed"));
        public static final StreamCodec<RegistryFriendlyByteBuf, KillFeedUpdate> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, KillFeedUpdate::replace,
                KillFeedEntry.STREAM_CODEC.apply(ByteBufCodecs.list(16)), KillFeedUpdate::entries,
                KillFeedUpdate::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Operator-only HUD preview used by {@code /arena debug hud}: the client renders the normal
     * match HUD for {@code durationMillis} and then forgets it, so no fake state can linger.
     */
    public record HudPreview(int blueKills, int redKills, int secondsRemaining, int durationMillis)
            implements CustomPacketPayload {
        public static final Type<HudPreview> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "hud_preview"));
        public static final StreamCodec<RegistryFriendlyByteBuf, HudPreview> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, HudPreview::blueKills,
                ByteBufCodecs.VAR_INT, HudPreview::redKills,
                ByteBufCodecs.VAR_INT, HudPreview::secondsRemaining,
                ByteBufCodecs.VAR_INT, HudPreview::durationMillis,
                HudPreview::new);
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
        registrar.playBidirectional(KillFeedUpdate.TYPE, KillFeedUpdate.STREAM_CODEC, ArenaPayloads::handleKillFeedUpdate);
        registrar.playBidirectional(ScoreboardState.TYPE, ScoreboardState.STREAM_CODEC, ArenaPayloads::handleScoreboardState);
        registrar.playBidirectional(SelectLoadout.TYPE, SelectLoadout.STREAM_CODEC, ArenaPayloads::handleSelectLoadout);
        registrar.playBidirectional(HudPreview.TYPE, HudPreview.STREAM_CODEC, ArenaPayloads::handleHudPreview);
        registrar.playBidirectional(MarkerPositions.TYPE, MarkerPositions.STREAM_CODEC, ArenaPayloads::handleMarkerPositions);
        // Server -> client only: the attacker is the sole recipient of its own combat cues.
        registrar.playToClient(HitFeedback.TYPE, HitFeedback.STREAM_CODEC, ArenaPayloads::handleHitFeedback);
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
        // Logged before enqueueWork so a state that never reaches the render thread is still visible.
        LOGGER.debug("Loadout state received: active={} window={} options={} selected={} seconds={}",
                payload.active(), payload.windowId(), payload.options().size(), payload.selectedId(),
                payload.secondsRemaining());
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setLoadoutState(payload));
    }

    private static void handleMatchHudState(MatchHudState payload, IPayloadContext context) {        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setMatchHudState(payload));
    }

    private static void handleKillFeedUpdate(KillFeedUpdate payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        // Logged before enqueueWork so a packet that never reaches the render thread is still visible.
        LOGGER.info("Kill feed update received: replace={} entries={} {}", payload.replace(), payload.entries().size(),
                payload.entries().isEmpty() ? "" : payload.entries().get(0).describe());
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setKillFeed(payload));
    }

    private static void handleHitFeedback(HitFeedback payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        context.enqueueWork(() -> dev.upgears.arena.client.HitFeedback.push(payload.headshot(), payload.killed()));
    }

    private static void handleHudPreview(HudPreview payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        LOGGER.info("HUD preview received: {}s on screen for {}ms", payload.secondsRemaining(), payload.durationMillis());
        context.enqueueWork(() -> dev.upgears.arena.client.ArenaClient.setMatchHudPreview(
                new MatchHudState(true, payload.blueKills(), payload.redKills(), payload.secondsRemaining()),
                payload.durationMillis()));
    }

    /** Sends the operator HUD preview to one player; the client drops it after {@code durationMillis}. */
    public static void sendHudPreview(ServerPlayer player, int blueKills, int redKills, int secondsRemaining,
                                      int durationMillis) {
        PacketDistributor.sendToPlayer(player, new HudPreview(blueKills, redKills, secondsRemaining, durationMillis));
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
