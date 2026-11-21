package dev.upgears.arena.game;

import dev.upgears.arena.ArenaConfig;
import dev.upgears.arena.block.SpawnMarkerBlocks;
import dev.upgears.arena.network.ArenaPayloads;
import dev.upgears.arena.network.LoadoutOption;
import dev.upgears.arena.network.ArenaPayloads.MatchHudState;
import dev.upgears.arena.network.ArenaPayloads.ScoreboardState;
import dev.upgears.arena.network.ArenaPayloads.TeamPlayer;
import com.mojang.logging.LogUtils;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.portal.DimensionTransition;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.util.DefaultGunAttachments;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Server-side state for the initial single-arena team deathmatch. */
public final class MatchState {
    public enum Phase { IDLE, RUNNING, FINISHED }

    /** Why a spawn protection window ended; logged once per window so the game log explains every close. */
    public enum ProtectionEnd {
        TIMER, MOVEMENT, STANCE, JUMP, ATTACK, GUNFIRE, DISCONNECT, LOADOUT_FAILED, MATCH_END, MANUAL
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<MinecraftServer, MatchState> INSTANCES = new HashMap<>();
    private static final String KEY_PROTECTION_ACTIVE = "upgearsarena:protection_active";
    private static final String KEY_PROTECTION_UNTIL = "upgearsarena:spawn_protection_until";
    private static final String KEY_SPAWN_X = "upgearsarena:spawn_x";
    private static final String KEY_SPAWN_Y = "upgearsarena:spawn_y";
    private static final String KEY_SPAWN_Z = "upgearsarena:spawn_z";
    private static final String KEY_SPAWN_SETTLE_UNTIL = "upgearsarena:spawn_settle_until";
    /**
     * Ticks after a spawn in which displacement and stance are ignored and the movement origin is
     * re-sampled. A spawn teleport puts the player up to a block above the floor (and the marker
     * block itself has no collision), so the drop and ground snap of the first ticks are not player
     * input. Without this the movement rule ended protection - and with it the loadout menu - on the
     * very first tick after every respawn.
     */
    private static final int SPAWN_SETTLE_TICKS = 20;
    /** How often the open loadout window is re-sent while protection runs (countdown only, no catalogue). */
    private static final int LOADOUT_REFRESH_INTERVAL_TICKS = 20;
    /** Server-side backlog of shared kill feed lines; clients only keep a few of them on screen. */
    private static final int MAX_RECENT_KILLS = 8;
    /** A gun hit only counts as the killing headshot when it landed within this many ticks of the death. */
    private static final long HEADSHOT_WINDOW_TICKS = 5L;
    private final MinecraftServer server;
    private final Map<UUID, TeamSide> teams = new HashMap<>();
    private final Map<UUID, PlayerStats> stats = new HashMap<>();
    private final Map<UUID, Map<UUID, Long>> recentDamage = new HashMap<>();
    private final Map<UUID, net.minecraft.resources.ResourceLocation> selectedLoadouts = new HashMap<>();
    /** Last loadout window id handed to a player; ids only grow so late states are always detectable. */
    private final Map<UUID, Long> loadoutWindowSeq = new HashMap<>();
    /** Window id of the menu currently offered to a player, absent when the menu is closed. */
    private final Map<UUID, Long> openLoadoutWindows = new HashMap<>();
    /** Operator preview windows from {@code /arena debug loadout}; closed by the tick loop, not the client. */
    private final Map<UUID, DebugLoadoutWindow> debugLoadoutWindows = new HashMap<>();
    /** Hard cap on the offered catalogue; the installed packs currently hold 127 guns. */
    private static final int MAX_LOADOUTS = 512;
    private final Deque<RecentKill> recentKills = new ArrayDeque<>();
    private final Map<UUID, GunHit> pendingGunHits = new HashMap<>();
    private int nextKillFeedId = 1;
    private final ArenaSpawnData spawnData;
    private Phase phase = Phase.IDLE;
    private int ticksRemaining;
    private int blueKills;
    private int redKills;

    private MatchState(MinecraftServer server) {
        this.server = server;
        this.spawnData = ArenaSpawnData.get(server);
    }

    public static MatchState get(MinecraftServer server) { return INSTANCES.computeIfAbsent(server, MatchState::new); }
    public static void remove(MinecraftServer server) { INSTANCES.remove(server); }
    public Phase phase() { return phase; }
    public boolean isRunning() { return phase == Phase.RUNNING; }
    public boolean isParticipant(UUID id) { return teams.containsKey(id); }
    public TeamSide team(UUID id) { return teams.get(id); }
    public PlayerStats stats(UUID id) { return stats.computeIfAbsent(id, ignored -> new PlayerStats()); }
    public int kills(TeamSide side) { return side == TeamSide.BLUE ? blueKills : redKills; }
    public int ticksRemaining() { return ticksRemaining; }

    public boolean join(ServerPlayer player, TeamSide side) {
        if (isRunning()) return false;
        teams.put(player.getUUID(), side);
        stats.computeIfAbsent(player.getUUID(), ignored -> new PlayerStats());
        syncScoreboardTeams();
        return true;
    }

    public boolean leave(ServerPlayer player) {
        if (isRunning()) return false;
        teams.remove(player.getUUID());
        stats.remove(player.getUUID());
        recentDamage.remove(player.getUUID());
        selectedLoadouts.remove(player.getUUID());
        forgetLoadoutWindows(player.getUUID());
        forgetKillFeed(player.getUUID());
        syncScoreboardTeams();
        return true;
    }

    public int teamSize(TeamSide side) { return (int) teams.values().stream().filter(side::equals).count(); }
    public List<UUID> members(TeamSide side) {
        return teams.entrySet().stream().filter(entry -> entry.getValue() == side).map(Map.Entry::getKey).toList();
    }

    public List<PlayerView> playerViews() {
        return teams.entrySet().stream().map(entry -> {
            PlayerStats value = stats(entry.getKey());
            String name = server.getProfileCache().get(entry.getKey()).map(profile -> profile.getName()).orElse(entry.getKey().toString());
            return new PlayerView(entry.getKey(), name, entry.getValue(), value.kills(), value.deaths(), value.assists());
        }).sorted(Comparator.comparing((PlayerView view) -> view.team().ordinal())
                .thenComparing(PlayerView::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    public void addSpawn(TeamSide side, ServerLevel level, BlockPos pos) {
        spawnData.add(side, level, pos, false);
    }

    public void removeSpawn(TeamSide side, ServerLevel level, BlockPos pos) {
        spawnData.remove(side, level, pos, false);
    }

    public List<SpawnPoint> spawns(TeamSide side) { return spawnData.spawns(side); }
    public boolean canStart() {
        return phase != Phase.RUNNING && teamSize(TeamSide.BLUE) > 0 && teamSize(TeamSide.RED) > 0
                && !usableSpawns(TeamSide.BLUE).isEmpty() && !usableSpawns(TeamSide.RED).isEmpty();
    }

    public boolean start() {
        if (!canStart()) return false;
        phase = Phase.RUNNING;
        ticksRemaining = ArenaConfig.ROUND_SECONDS.get() * 20;
        blueKills = 0;
        redKills = 0;
        recentDamage.clear();
        selectedLoadouts.clear();
        openLoadoutWindows.clear();
        debugLoadoutWindows.clear();
        resetKillFeed();
        stats.values().forEach(PlayerStats::reset);
        syncScoreboardTeams();
        forEachParticipant(player -> {
            SpawnPoint point = chooseSpawn(team(player.getUUID()));
            if (point != null) teleportToSpawn(player, point);
            preparePlayer(player);
        });
        broadcast(Component.literal("Матч начался! Удачи!").withStyle(ChatFormatting.GOLD));
        LOGGER.info("Arena match started: blue={} red={} round={}s spawns blue={} red={}",
                teamSize(TeamSide.BLUE), teamSize(TeamSide.RED), ArenaConfig.ROUND_SECONDS.get(),
                spawnData.spawns(TeamSide.BLUE).size(), spawnData.spawns(TeamSide.RED).size());
        syncMatchHud();
        syncScoreboardState(false);
        return true;
    }

    /** Human readable readiness summary; {@code /arena start}/{@code /arena status} print it on failure. */
    public String readiness() {
        return "игроков: синих " + teamSize(TeamSide.BLUE) + ", красных " + teamSize(TeamSide.RED)
                + "; точек спавна: синих " + spawnData.spawns(TeamSide.BLUE).size()
                + " (рабочих " + usableSpawns(TeamSide.BLUE).size() + "), красных "
                + spawnData.spawns(TeamSide.RED).size()
                + " (рабочих " + usableSpawns(TeamSide.RED).size() + ")";
    }

    public void stop() { if (phase == Phase.RUNNING) finish(null); }
    public void tick() {
        long now = server.overworld().getGameTime();
        expireDebugLoadoutWindows(now);
        if (phase != Phase.RUNNING) return;
        forEachParticipant(player -> {
            if (!player.getPersistentData().getBoolean(KEY_PROTECTION_ACTIVE)) return;
            if (player.getPersistentData().getLong(KEY_PROTECTION_UNTIL) <= now) {
                endProtection(player, ProtectionEnd.TIMER);
            } else if (now % LOADOUT_REFRESH_INTERVAL_TICKS == 0L) {
                // Keep the client countdown in step with the server; a lost close then self-heals and
                // a stale number can never be the reason the panel disappears.
                refreshLoadoutState(player);
            }
        });
        if (--ticksRemaining <= 0) {
            TeamSide winner = blueKills == redKills ? null : blueKills > redKills ? TeamSide.BLUE : TeamSide.RED;
            finish(winner);
        } else if (ticksRemaining % 10 == 0) {
            syncMatchHud();
            syncScoreboardState(false);
        }
    }

    public boolean protectionActive(ServerPlayer player) {
        if (!player.getPersistentData().getBoolean(KEY_PROTECTION_ACTIVE)) return false;
        if (player.getPersistentData().getLong(KEY_PROTECTION_UNTIL) <= player.serverLevel().getGameTime()) {
            endProtection(player, ProtectionEnd.TIMER);
            return false;
        }
        return true;
    }

    public void grantSpawnProtection(ServerPlayer player) {
        long now = player.serverLevel().getGameTime();
        long until = now + ArenaConfig.SPAWN_PROTECTION_SECONDS.get() * 20L;
        player.getPersistentData().putLong(KEY_PROTECTION_UNTIL, until);
        player.getPersistentData().putLong(KEY_SPAWN_SETTLE_UNTIL, now + SPAWN_SETTLE_TICKS);
        player.getPersistentData().putBoolean(KEY_PROTECTION_ACTIVE, true);
        recordSpawnOrigin(player);
        net.minecraft.resources.ResourceLocation selected = selectedLoadouts.get(player.getUUID());
        LOGGER.info("Arena spawn protection granted: player={} seconds={} selected={} gameTime={} until={}",
                player.getGameProfile().getName(), (until - now) / 20L,
                selected == null ? "<none>" : selected, now, until);
        syncLoadoutState(player, true);
    }

    /** Re-samples the movement baseline; the spawn drop must never count as the player moving. */
    private void recordSpawnOrigin(ServerPlayer player) {
        player.getPersistentData().putDouble(KEY_SPAWN_X, player.getX());
        player.getPersistentData().putDouble(KEY_SPAWN_Y, player.getY());
        player.getPersistentData().putDouble(KEY_SPAWN_Z, player.getZ());
    }

    public void endProtection(ServerPlayer player) { endProtection(player, ProtectionEnd.MANUAL); }

    public void endProtection(ServerPlayer player, ProtectionEnd reason) {
        if (!player.getPersistentData().getBoolean(KEY_PROTECTION_ACTIVE)) {
            player.getPersistentData().putLong(KEY_PROTECTION_UNTIL, 0L);
            player.getPersistentData().putLong(KEY_SPAWN_SETTLE_UNTIL, 0L);
            return;
        }
        player.getPersistentData().putBoolean(KEY_PROTECTION_ACTIVE, false);
        player.getPersistentData().putLong(KEY_PROTECTION_UNTIL, 0L);
        player.getPersistentData().putLong(KEY_SPAWN_SETTLE_UNTIL, 0L);
        if (isRunning() && isParticipant(player.getUUID()) && !selectedLoadouts.containsKey(player.getUUID())) {
            giveRandomLoadout(player);
        }
        net.minecraft.resources.ResourceLocation selected = selectedLoadouts.get(player.getUUID());
        LOGGER.info("Arena spawn protection ended: player={} reason={} selected={} gameTime={}",
                player.getGameProfile().getName(), reason, selected == null ? "<none>" : selected,
                player.serverLevel().getGameTime());
        syncLoadoutState(player, false);
    }

    /** Opens the loadout menu with a fresh window id and the full catalogue. */
    public void syncLoadoutState(ServerPlayer player, boolean active) {
        if (!active) {
            closeLoadoutWindow(player);
            return;
        }
        long window = nextLoadoutWindowId(player);
        openLoadoutWindows.put(player.getUUID(), window);
        sendLoadoutWindow(player, window, availableLoadouts(), true);
    }

    /**
     * Re-sends the open window without the catalogue. Used once per second while protection runs and
     * after a pick is echoed back, so the client countdown always tracks the server deadline.
     */
    private void refreshLoadoutState(ServerPlayer player) {
        Long window = openLoadoutWindows.get(player.getUUID());
        if (window == null) return;
        sendLoadoutWindow(player, window, List.of(), false);
    }

    private void sendLoadoutWindow(ServerPlayer player, long window, List<LoadoutOption> options, boolean full) {
        String selected = selectedId(player);
        int seconds = protectionSecondsRemaining(player);
        PacketDistributor.sendToPlayer(player,
                new ArenaPayloads.LoadoutState(true, window, options, selected, seconds));
        if (full) {
            LOGGER.info("Arena loadout state sent: player={} active=true window={} options={} selected={} seconds={}",
                    player.getGameProfile().getName(), window, options.size(),
                    selected.isEmpty() ? "<none>" : selected, seconds);
        } else {
            LOGGER.debug("Arena loadout state sent: player={} active=true window={} options=<unchanged> "
                    + "selected={} seconds={}", player.getGameProfile().getName(), window,
                    selected.isEmpty() ? "<none>" : selected, seconds);
        }
    }

    /** Closes the menu. The close carries a newer window id, so it is never ignored as stale. */
    private void closeLoadoutWindow(ServerPlayer player) {
        long window = nextLoadoutWindowId(player);
        openLoadoutWindows.remove(player.getUUID());
        PacketDistributor.sendToPlayer(player, ArenaPayloads.LoadoutState.closed(window));
        LOGGER.info("Arena loadout state sent: player={} active=false window={}",
                player.getGameProfile().getName(), window);
    }

    /** Hands out a strictly increasing window id, which is what lets the client drop stale states. */
    private long nextLoadoutWindowId(ServerPlayer player) {
        long window = loadoutWindowSeq.getOrDefault(player.getUUID(), 0L) + 1L;
        loadoutWindowSeq.put(player.getUUID(), window);
        return window;
    }

    private String selectedId(ServerPlayer player) {
        net.minecraft.resources.ResourceLocation selected = selectedLoadouts.get(player.getUUID());
        return selected == null ? "" : selected.toString();
    }

    private void forgetLoadoutWindows(UUID playerId) {
        openLoadoutWindows.remove(playerId);
        debugLoadoutWindows.remove(playerId);
    }

    /** Operator preview of the loadout menu: the real catalogue with a countdown that closes it. */
    public void debugLoadout(ServerPlayer player, int seconds) {
        int safeSeconds = Math.max(1, seconds);
        long now = player.serverLevel().getGameTime();
        long window = nextLoadoutWindowId(player);
        openLoadoutWindows.put(player.getUUID(), window);
        debugLoadoutWindows.put(player.getUUID(), new DebugLoadoutWindow(window, now + safeSeconds * 20L));
        List<LoadoutOption> options = availableLoadouts();
        PacketDistributor.sendToPlayer(player, new ArenaPayloads.LoadoutState(true, window, options,
                selectedId(player), safeSeconds));
        LOGGER.info("Arena debug loadout window opened: player={} window={} options={} seconds={}",
                player.getGameProfile().getName(), window, options.size(), safeSeconds);
    }

    /** Closes expired {@code /arena debug loadout} previews; a running spawn window always wins. */
    private void expireDebugLoadoutWindows(long now) {
        if (debugLoadoutWindows.isEmpty()) return;
        var iterator = debugLoadoutWindows.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, DebugLoadoutWindow> entry = iterator.next();
            if (entry.getValue().until() > now) continue;
            iterator.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) continue;
            if (player.getPersistentData().getBoolean(KEY_PROTECTION_ACTIVE)) continue;
            Long open = openLoadoutWindows.get(entry.getKey());
            if (open != null && open.longValue() == entry.getValue().window()) closeLoadoutWindow(player);
            LOGGER.info("Arena debug loadout window expired: player={} window={}",
                    player.getGameProfile().getName(), entry.getValue().window());
        }
    }

    /** Whole seconds left on the current spawn protection, rounded up so the menu counts 8..1. */
    private int protectionSecondsRemaining(ServerPlayer player) {
        long until = player.getPersistentData().getLong(KEY_PROTECTION_UNTIL);
        return (int) Math.max(0, (until - player.serverLevel().getGameTime() + 19) / 20);
    }

    public boolean selectLoadout(ServerPlayer player, net.minecraft.resources.ResourceLocation id) {
        if (!isRunning() || !isParticipant(player.getUUID()) || !protectionActive(player)) return false;
        // Picking again while protected is allowed (for example after a respawn that keeps the old gun),
        // but re-sending the loadout the player already carries is a no-op.
        if (id.equals(selectedLoadouts.get(player.getUUID()))) return false;
        if (!availableLoadouts().stream().anyMatch(option -> option.id().equals(id))) return false;
        if (!giveLoadout(player, id)) return false;
        selectedLoadouts.put(player.getUUID(), id);
        player.sendSystemMessage(Component.literal("Выбран комплект: " + loadoutName(id))
                .withStyle(team(player.getUUID()).color()));
        // Push the pick back so the menu can show it as chosen instead of silently ignoring Enter.
        refreshLoadoutState(player);
        LOGGER.info("Arena loadout picked: player={} loadout={} selected={}",
                player.getGameProfile().getName(), id, selectedId(player));
        return true;
    }

    /**
     * The whole selectable catalogue, ordered the way the menu shows it: by TaCZ gun type, then the pack's
     * own {@code sort} field, then the id. Names, ammo names and fire modes are sent as translation keys
     * and resolved by the client, because the strings live in the gun packs, not on the server.
     */
    private List<LoadoutOption> availableLoadouts() {
        return TimelessAPI.getAllCommonGunIndex().stream()
                .filter(entry -> isValidLoadout(entry.getKey()))
                .sorted(Comparator
                        .comparingInt((Map.Entry<net.minecraft.resources.ResourceLocation, CommonGunIndex> entry) ->
                                LoadoutCategory.sortIndex(LoadoutCategory.normalize(entry.getValue().getType())))
                        .thenComparingInt(entry -> entry.getValue().getSort())
                        .thenComparing(Map.Entry::getKey))
                .limit(MAX_LOADOUTS)
                .map(entry -> toOption(entry.getKey(), entry.getValue()))
                .toList();
    }

    private LoadoutOption toOption(net.minecraft.resources.ResourceLocation id, CommonGunIndex index) {
        var pojo = index.getPojo();
        var gunData = index.getGunData();
        String nameKey = pojo == null || pojo.getName() == null || pojo.getName().isBlank()
                ? id.toString() : pojo.getName();
        String ammoKey = gunData == null || gunData.getAmmoId() == null ? ""
                : TimelessAPI.getCommonAmmoIndex(gunData.getAmmoId())
                        .map(ammo -> ammo.getPojo().getName())
                        .filter(name -> name != null && !name.isBlank())
                        .orElse(gunData.getAmmoId().toString());
        String fireModes = gunData == null ? "" : gunData.getFireModeSet().stream()
                .map(mode -> mode.name().toLowerCase(java.util.Locale.ROOT))
                .collect(java.util.stream.Collectors.joining("/"));
        return new LoadoutOption(id, nameKey, LoadoutCategory.normalize(index.getType()), ammoKey,
                gunData == null ? 0 : Math.max(0, gunData.getAmmoAmount()), fireModes);
    }

    private String loadoutName(net.minecraft.resources.ResourceLocation id) {
        return TimelessAPI.getCommonGunIndex(id).map(index -> index.getPojo().getName())
                .filter(java.util.Objects::nonNull).orElse(id.toString());
    }

    private boolean isValidLoadout(net.minecraft.resources.ResourceLocation id) {
        var index = TimelessAPI.getCommonGunIndex(id).orElse(null);
        if (index == null || index.getGunData() == null || index.getGunData().getAmmoId() == null) return false;
        ItemStack gun = GunItemBuilder.create().setId(id).setAmmoCount(Math.max(1, index.getGunData().getAmmoAmount()))
                .setAmmoInBarrel(true).build();
        ItemStack ammo = AmmoItemBuilder.create().setId(index.getGunData().getAmmoId()).setCount(1).build();
        return !gun.isEmpty() && IGun.getIGunOrNull(gun) != null && !ammo.isEmpty() && IAmmo.getIAmmoOrNull(ammo) != null;
    }

    public boolean onPlayerTick(ServerPlayer player) {
        if (!isRunning() || !isParticipant(player.getUUID()) || !protectionActive(player)) return false;
        long now = player.serverLevel().getGameTime();
        if (now < player.getPersistentData().getLong(KEY_SPAWN_SETTLE_UNTIL)) {
            // The spawn teleport can leave the player up to a block above the floor, and the client
            // only acknowledges a corrected position afterwards. Keep moving the baseline until the
            // player has settled so the drop and the ground snap do not count as walking away.
            recordSpawnOrigin(player);
            return false;
        }
        Vec3 origin = new Vec3(player.getPersistentData().getDouble(KEY_SPAWN_X),
                player.getPersistentData().getDouble(KEY_SPAWN_Y),
                player.getPersistentData().getDouble(KEY_SPAWN_Z));
        boolean moved = player.position().distanceToSqr(origin) > ArenaConfig.MOVEMENT_THRESHOLD.get();
        if (moved) {
            LOGGER.info("Arena spawn protection movement: player={} distance={} thresholdSq={}",
                    player.getGameProfile().getName(), Math.sqrt(player.position().distanceToSqr(origin)),
                    ArenaConfig.MOVEMENT_THRESHOLD.get());
            endProtection(player, ProtectionEnd.MOVEMENT);
            return true;
        }
        boolean stanceChanged = player.isCrouching() || player.isSwimming() || player.isVisuallySwimming();
        if (stanceChanged) {
            LOGGER.info("Arena spawn protection stance ended: player={} crouching={} swimming={} visuallySwimming={}",
                    player.getGameProfile().getName(), player.isCrouching(), player.isSwimming(),
                    player.isVisuallySwimming());
            endProtection(player, ProtectionEnd.STANCE);
        }
        return stanceChanged;
    }

    public void recordDamage(UUID victim, UUID attacker, float amount) {
        if (!isRunning() || amount <= 0 || victim.equals(attacker) || !isParticipant(victim) || !isParticipant(attacker)) return;
        if (team(victim) == team(attacker)) return;
        recentDamage.computeIfAbsent(victim, ignored -> new HashMap<>()).merge(attacker,
                server.overworld().getGameTime(), Math::max);
    }

    /**
     * Remembers the most recent gun hit on a victim so the kill feed can name the weapon (and the
     * TaCZ headshot flag) of the killing shot. Only called for live, valid match hits.
     */
    public void recordGunHit(UUID victim, UUID attacker, String weaponName, net.minecraft.resources.ResourceLocation gunId,
                             boolean headshot) {
        if (!isRunning() || !isParticipant(victim) || !isParticipant(attacker) || team(victim) == team(attacker)) return;
        pendingGunHits.put(victim, new GunHit(attacker, weaponName == null ? "" : weaponName, gunId,
                headshot, server.overworld().getGameTime()));
        // The attacker's client cannot know for sure that the shot registered, so the server is the one
        // that tells it: hit marker now, and the kill/headshot cue once the victim actually dies.
        sendHitFeedback(attacker, headshot, false);
    }

    /** Sends one combat cue to the attacker; only called for live, valid match hits. */
    private void sendHitFeedback(UUID attackerId, boolean headshot, boolean killed) {
        ServerPlayer attacker = server.getPlayerList().getPlayer(attackerId);
        if (attacker == null) return;
        PacketDistributor.sendToPlayer(attacker, new ArenaPayloads.HitFeedback(headshot, killed));
    }

    /** Drops per-player bookkeeping when a participant disconnects mid-match; no packets are sent. */
    public void onParticipantDisconnect(ServerPlayer player) {
        if (player.getPersistentData().getBoolean(KEY_PROTECTION_ACTIVE)) {
            LOGGER.info("Arena spawn protection ended: player={} reason={} gameTime={}",
                    player.getGameProfile().getName(), ProtectionEnd.DISCONNECT,
                    player.serverLevel().getGameTime());
        }
        player.getPersistentData().putBoolean(KEY_PROTECTION_ACTIVE, false);
        player.getPersistentData().putLong(KEY_PROTECTION_UNTIL, 0L);
        player.getPersistentData().putLong(KEY_SPAWN_SETTLE_UNTIL, 0L);
        forgetLoadoutWindows(player.getUUID());
        forgetKillFeed(player.getUUID());
    }

    public KillResult recordDeath(ServerPlayer victim, DamageSource source) {
        if (!isRunning() || !isParticipant(victim.getUUID())) return null;
        TeamSide victimTeam = team(victim.getUUID());
        stats(victim.getUUID()).addDeath();
        UUID attackerId = source.getEntity() instanceof ServerPlayer attacker ? attacker.getUUID() : null;
        long now = server.overworld().getGameTime();
        long window = ArenaConfig.ASSIST_WINDOW_SECONDS.get() * 20L;
        Map<UUID, Long> contributors = recentDamage.remove(victim.getUUID());
        UUID killerId = attackerId != null && isParticipant(attackerId) && team(attackerId) != victimTeam ? attackerId : null;
        if (killerId == null && contributors != null) {
            killerId = contributors.entrySet().stream()
                    .filter(entry -> entry.getValue() >= now - window && isParticipant(entry.getKey())
                            && team(entry.getKey()) != victimTeam)
                    .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        }
        if (killerId != null) {
            stats(killerId).addKill();
            if (team(killerId) == TeamSide.BLUE) blueKills++; else redKills++;
        }

        Set<UUID> assists = new HashSet<>();
        if (contributors != null) {
            for (Map.Entry<UUID, Long> entry : contributors.entrySet()) {
                UUID contributor = entry.getKey();
                if (!contributor.equals(killerId) && entry.getValue() >= now - window
                        && isParticipant(contributor) && team(contributor) != victimTeam) {
                    stats(contributor).addAssist();
                    assists.add(contributor);
                }
            }
        }
        syncScoreboardState(false);
        GunHit gunHit = pendingGunHits.remove(victim.getUUID());
        boolean headshot = killerId != null && gunHit != null && gunHit.headshot()
                && gunHit.attacker().equals(killerId) && now - gunHit.gameTime() <= HEADSHOT_WINDOW_TICKS;
        publishKillFeed(killerId, victim.getUUID(), source, headshot, gunHit);
        if (killerId != null && !killerId.equals(victim.getUUID())) sendHitFeedback(killerId, headshot, true);
        return new KillResult(killerId, assists, victimTeam);
    }

    /** Builds one authoritative kill feed line and pushes it to every match participant. */
    private void publishKillFeed(UUID killerId, UUID victimId, DamageSource source, boolean headshot, GunHit gunHit) {
        WeaponInfo weapon = killerId == null ? WeaponInfo.NONE : weaponInfo(killerId, source, gunHit);
        ArenaPayloads.KillFeedEntry entry = ArenaPayloads.KillFeedEntry.create(
                nextKillFeedId++,
                killerId == null ? deathCause(source) : serverName(killerId),
                serverName(victimId),
                killerId == null ? "" : weapon.name(),
                killerId == null ? "" : weapon.itemId(),
                killerId == null ? "" : weapon.gunId(),
                killerId == null ? null : team(killerId),
                team(victimId),
                headshot);
        recentKills.addFirst(new RecentKill(killerId, victimId, entry));
        while (recentKills.size() > MAX_RECENT_KILLS) recentKills.removeLast();
        int recipients = broadcastKillFeed(new ArenaPayloads.KillFeedUpdate(false, List.of(entry)));
        LOGGER.info("Arena kill feed #{} '{}' -> {} recipient(s)", entry.id(), entry.describe(), recipients);
    }

    /**
     * Operator-only feed line used by {@code /arena debug killfeed}. It travels through exactly the
     * same payload and client path as a real kill, but never touches stats, kills or the backlog.
     * The requesting player is always a recipient, so the feature can be checked without a match.
     */
    public ArenaPayloads.KillFeedEntry publishDebugKillFeed(ServerPlayer requester, String killerName,
                                                             String victimName, String weaponName, boolean headshot) {
        TeamSide killerTeam = teams.getOrDefault(requester.getUUID(), TeamSide.BLUE);
        TeamSide victimTeam = killerTeam == TeamSide.BLUE ? TeamSide.RED : TeamSide.BLUE;
        // Debug lines reuse the requester's held weapon for the icon, so /arena debug killfeed while
        // holding a gun proves the icon path without needing a second player.
        ItemStack held = requester.getMainHandItem();
        String itemId = held.isEmpty() ? ""
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        String gunId = held.isEmpty() ? "" : taczGunIdOf(held);
        ArenaPayloads.KillFeedEntry entry = ArenaPayloads.KillFeedEntry.create(nextKillFeedId++, killerName,
                victimName, weaponName, itemId, gunId, killerTeam, victimTeam, headshot);
        ArenaPayloads.KillFeedUpdate payload = new ArenaPayloads.KillFeedUpdate(false, List.of(entry));
        List<ServerPlayer> targets = new ArrayList<>();
        forEachParticipant(targets::add);
        if (!targets.contains(requester)) targets.add(requester);
        for (ServerPlayer target : targets) PacketDistributor.sendToPlayer(target, payload);
        LOGGER.info("Debug kill feed #{} '{}' -> {} recipient(s) (match {})", entry.id(), entry.describe(),
                targets.size(), phase);
        return entry;
    }

    /**
     * Display name plus the identity needed for the client-side icon: the item registry id, and for
     * TaCZ firearms the gun id (TaCZ models every gun from that id, so the icon matches the weapon).
     */
    private WeaponInfo weaponInfo(UUID killerId, DamageSource source, GunHit gunHit) {
        if (gunHit != null && !gunHit.weaponName().isBlank()) {
            String gunId = gunHit.gunId() == null ? "" : gunHit.gunId().toString();
            String itemId = gunHit.gunId() == null ? "" : taczGunItemId(gunHit.gunId());
            return new WeaponInfo(gunHit.weaponName(), itemId, gunId);
        }
        ItemStack weapon = source.getWeaponItem();
        if (weapon == null || weapon.isEmpty()) {
            ServerPlayer killer = server.getPlayerList().getPlayer(killerId);
            weapon = killer == null ? ItemStack.EMPTY : killer.getMainHandItem();
        }
        if (weapon == null || weapon.isEmpty()) return new WeaponInfo("Без оружия", "", "");
        String name = weapon.getHoverName().getString();
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(weapon.getItem()).toString();
        return new WeaponInfo(name.isBlank() ? "Оружие" : name, itemId, "");
    }

    /** TaCZ gun id of a held stack, or an empty string for anything that is not a TaCZ firearm. */
    private static String taczGunIdOf(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return "";
        net.minecraft.resources.ResourceLocation id = gun.getGunId(stack);
        return id == null ? "" : id.toString();
    }

    /** Registry id of the TaCZ gun item, resolved through the same builder the loadout uses. */
    private static String taczGunItemId(net.minecraft.resources.ResourceLocation gunId) {
        try {
            ItemStack stack = GunItemBuilder.create().setId(gunId).build();
            return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    /** Short Russian label for deaths without a player killer (fall damage, fire, void, ...). */
    private static String deathCause(DamageSource source) {
        return switch (source.type().msgId()) {
            case "fall", "fly_into_wall" -> "Падение";
            case "lava" -> "Лава";
            case "inFire", "onFire", "hotFloor" -> "Огонь";
            case "drown" -> "Утопление";
            case "explosion", "explosion.player" -> "Взрыв";
            case "outOfWorld" -> "Пустота";
            case "player_attack", "mob_attack" -> "Без оружия";
            default -> "Окружение";
        };
    }

    private int broadcastKillFeed(ArenaPayloads.KillFeedUpdate payload) {
        List<ServerPlayer> targets = new ArrayList<>();
        forEachParticipant(targets::add);
        for (ServerPlayer player : targets) PacketDistributor.sendToPlayer(player, payload);
        return targets.size();
    }

    /** Clears the backlog and every client list; used on match start and finish. */
    private void resetKillFeed() {
        recentKills.clear();
        pendingGunHits.clear();
        broadcastKillFeed(new ArenaPayloads.KillFeedUpdate(true, List.of()));
    }
    private void forgetKillFeed(UUID playerId) {
        pendingGunHits.remove(playerId);
        recentKills.removeIf(kill -> kill.involves(playerId));
    }

    public SpawnPoint chooseSpawn(TeamSide side) {
        List<SpawnPoint> points = usableSpawns(side);
        return points.isEmpty() ? null : points.get(server.overworld().random.nextInt(points.size()));
    }

    /**
     * Spawn points that can actually be used right now: an existing dimension, and for marker
     * points a surviving marker block. {@code canStart()} uses the same filter so a match is never
     * started with spawns whose blocks were broken during arena building.
     */
    public List<SpawnPoint> usableSpawns(TeamSide side) {
        return spawnData.spawns(side).stream().filter(point -> usableSpawn(side, point)).toList();
    }

    private boolean usableSpawn(TeamSide side, SpawnPoint point) {
        ServerLevel level = server.getLevel(point.dimension());
        if (level == null) return false;
        if (!point.marker()) return true;
        var marker = side == TeamSide.BLUE ? SpawnMarkerBlocks.BLUE_SPAWN.get() : SpawnMarkerBlocks.RED_SPAWN.get();
        return level.getBlockState(point.pos()).is(marker);
    }

    public DimensionTransition respawnTransition(ServerPlayer player, DimensionTransition original) {
        if (!isRunning() || !isParticipant(player.getUUID())) return original;
        SpawnPoint point = chooseSpawn(team(player.getUUID()));
        ServerLevel level = point == null ? null : server.getLevel(point.dimension());
        if (point == null || level == null) return original;
        BlockPos pos = point.pos();
        return new DimensionTransition(level, new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5),
                Vec3.ZERO, player.getYRot(), player.getXRot(), false, DimensionTransition.DO_NOTHING);
    }

    public void respawn(ServerPlayer player) {
        if (!isRunning() || !isParticipant(player.getUUID())) return;
        SpawnPoint point = chooseSpawn(team(player.getUUID()));
        if (point != null) teleportToSpawn(player, point);
        preparePlayer(player);
    }

    private void teleportToSpawn(ServerPlayer player, SpawnPoint point) {
        ServerLevel level = server.getLevel(point.dimension());
        if (level == null) return;
        BlockPos pos = point.pos();
        player.teleportTo(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                Set.of(), player.getYRot(), player.getXRot());
        // A player that died while falling must not carry that momentum, and a clean velocity keeps
        // the spawn drop to exactly the one block the spawn offset implies.
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
    }

    private void preparePlayer(ServerPlayer player) {
        clearInventory(player);
        net.minecraft.resources.ResourceLocation selected = selectedLoadouts.get(player.getUUID());
        if (selected != null && !giveLoadout(player, selected)) {
            // A gun pack that vanished must not abort the spawn. Dropping the stale pick keeps the
            // menu open so the player can choose again, and the fallback random loadout is handed
            // out when protection expires (endProtection already does that). Ending protection here
            // used to send "menu closed" in the same call as "menu open", which is exactly the
            // one-frame flash the menu showed on respawn.
            selectedLoadouts.remove(player.getUUID());
            LOGGER.warn("Arena spawn loadout restore failed: player={} loadout={} reason={} (protection kept)",
                    player.getGameProfile().getName(), selected, ProtectionEnd.LOADOUT_FAILED);
        }
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(20.0F);
        // Last: announce a state that already reflects the finished spawn (position, inventory, health).
        grantSpawnProtection(player);
    }

    private void giveRandomLoadout(ServerPlayer player) {
        List<LoadoutOption> options = availableLoadouts();
        if (!options.isEmpty()) {
            for (int attempt = 0; attempt < options.size(); attempt++) {
                LoadoutOption option = options.get(server.overworld().random.nextInt(options.size()));
                if (giveLoadout(player, option.id())) {
                    selectedLoadouts.put(player.getUUID(), option.id());
                    return;
                }
            }
        }
        player.sendSystemMessage(Component.literal("Не найдено доступное оружие TaCZ; сообщите администратору.")
                .withStyle(ChatFormatting.RED));
    }

    private boolean giveLoadout(ServerPlayer player, net.minecraft.resources.ResourceLocation id) {
        var gunData = TimelessAPI.getCommonGunIndex(id).map(CommonGunIndex::getGunData).orElse(null);
        if (gunData == null || gunData.getAmmoId() == null) return false;
        int magazine = Math.max(1, gunData.getAmmoAmount());
        ItemStack gun = GunItemBuilder.create().setId(id).setFireMode(gunData.getFireModeSet().get(0))
                .setHeatData(gunData.hasHeatData()).setAmmoInBarrel(true)
                .putAllVirtualAttachment(DefaultGunAttachments.defaults(id)).setAmmoCount(magazine).build();
        ItemStack ammo = AmmoItemBuilder.create().setId(gunData.getAmmoId()).setCount(magazine * 3).build();
        if (gun.isEmpty() || IGun.getIGunOrNull(gun) == null || ammo.isEmpty() || IAmmo.getIAmmoOrNull(ammo) == null) return false;
        clearInventory(player);
        player.getInventory().setItem(0, gun);
        player.getInventory().add(ammo);
        player.getInventory().selected = 0;
        player.containerMenu.broadcastChanges();
        return true;
    }

    public void clearInventory(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        inventory.clearContent();
        player.containerMenu.broadcastChanges();
    }

    private void finish(TeamSide winner) {
        phase = Phase.FINISHED;
        selectedLoadouts.clear();
        openLoadoutWindows.clear();
        debugLoadoutWindows.clear();
        forEachParticipant(player -> {
            endProtection(player, ProtectionEnd.MATCH_END);
            clearInventory(player);
            String headline = winner == null ? "Ничья!" : "Команда " + winner.displayName().toLowerCase() + " победила!";
            player.sendSystemMessage(Component.literal(headline).withStyle(winner == null ? ChatFormatting.GOLD : winner.color()));
            player.sendSystemMessage(Component.literal("Счёт: синяя " + blueKills + " — красная " + redKills));
            for (PlayerView view : playerViews()) {
                player.sendSystemMessage(Component.literal(view.name() + "  У " + view.kills() + "  С " + view.deaths() + "  А " + view.assists())
                        .withStyle(view.team().color()));
            }
        });
        broadcast(Component.literal("Матч завершён."));
        syncScoreboardTeams();
        resetKillFeed();
        syncMatchHud();
        syncScoreboardState(true);
    }

    private void syncScoreboardTeams() {
        Scoreboard scoreboard = server.getScoreboard();
        for (TeamSide side : TeamSide.values()) {
            String name = "upgears_" + side.id();
            PlayerTeam scoreboardTeam = scoreboard.getPlayerTeam(name);
            if (scoreboardTeam == null) scoreboardTeam = scoreboard.addPlayerTeam(name);
            scoreboardTeam.setDisplayName(side.component());
            scoreboardTeam.setColor(side.color());
            scoreboardTeam.setAllowFriendlyFire(false);
            scoreboardTeam.setSeeFriendlyInvisibles(true);
            scoreboardTeam.setDeathMessageVisibility(isRunning()
                    ? net.minecraft.world.scores.Team.Visibility.NEVER
                    : net.minecraft.world.scores.Team.Visibility.ALWAYS);
        }
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            PlayerTeam previous = scoreboard.getPlayersTeam(online.getScoreboardName());
            if (previous != null && previous.getName().startsWith("upgears_")) {
                scoreboard.removePlayerFromTeam(online.getScoreboardName(), previous);
            }
            TeamSide side = teams.get(online.getUUID());
            if (side != null) scoreboard.addPlayerToTeam(online.getScoreboardName(), scoreboard.getPlayerTeam("upgears_" + side.id()));
        }
    }

    private String serverName(UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        return online == null ? server.getProfileCache().get(id).map(profile -> profile.getName()).orElse("Игрок")
                : online.getGameProfile().getName();
    }

    public void syncPlayerState(ServerPlayer player) {
        if (isParticipant(player.getUUID())) {
            PacketDistributor.sendToPlayer(player, new MatchHudState(isRunning(), blueKills, redKills,
                    Math.max(0, (ticksRemaining + 19) / 20)));
            List<TeamPlayer> blue = new ArrayList<>();
            List<TeamPlayer> red = new ArrayList<>();
            for (PlayerView view : playerViews()) {
                TeamPlayer viewPlayer = new TeamPlayer(view.uuid(), view.name(), view.kills(), view.deaths(), view.assists());
                List<TeamPlayer> target = view.team() == TeamSide.BLUE ? blue : red;
                if (target.size() < 64) target.add(viewPlayer);
            }
            PacketDistributor.sendToPlayer(player, new ScoreboardState(isRunning(), phase == Phase.FINISHED, blue, red));
            // A player joining/returning mid-match still sees the recent kills of the arena.
            PacketDistributor.sendToPlayer(player, new ArenaPayloads.KillFeedUpdate(true,
                    recentKills.stream().map(RecentKill::entry).toList()));
            if (isRunning() && protectionActive(player)) {
                // Re-sync the picker: a state sent while the client was still loading the level can be
                // dropped, and the panel must appear on every spawn of a match participant.
                if (openLoadoutWindows.containsKey(player.getUUID())) refreshLoadoutState(player);
                else syncLoadoutState(player, true);
            }
        }
    }

    private void syncScoreboardState(boolean resultsVisible) {
        List<TeamPlayer> blue = new ArrayList<>();
        List<TeamPlayer> red = new ArrayList<>();
        for (PlayerView view : playerViews()) {
            TeamPlayer player = new TeamPlayer(view.uuid(), view.name(), view.kills(), view.deaths(), view.assists());
            List<TeamPlayer> target = view.team() == TeamSide.BLUE ? blue : red;
            if (target.size() < 64) target.add(player);
        }
        ScoreboardState payload = new ScoreboardState(isRunning(), resultsVisible, blue, red);
        forEachParticipant(player -> PacketDistributor.sendToPlayer(player, payload));
    }

    private void syncMatchHud() {
        MatchHudState payload = new MatchHudState(isRunning(), blueKills, redKills,
                Math.max(0, (ticksRemaining + 19) / 20));
        forEachParticipant(player -> PacketDistributor.sendToPlayer(player, payload));
    }

    private void broadcast(Component message) { server.getPlayerList().broadcastSystemMessage(message, false); }
    private void forEachParticipant(Consumer<ServerPlayer> action) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) if (isParticipant(player.getUUID())) action.accept(player);
    }

    public record PlayerView(UUID uuid, String name, TeamSide team, int kills, int deaths, int assists) {}
    public record SpawnPoint(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, BlockPos pos, boolean marker) {
        public SpawnPoint(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, BlockPos pos) {
            this(dimension, pos, false);
        }
    }
    public record KillResult(UUID killer, Set<UUID> assists, TeamSide victimTeam) {}
    private record RecentKill(UUID killerId, UUID victimId, ArenaPayloads.KillFeedEntry entry) {
        boolean involves(UUID playerId) { return playerId.equals(killerId) || playerId.equals(victimId); }
    }
    private record GunHit(UUID attacker, String weaponName, net.minecraft.resources.ResourceLocation gunId,
                          boolean headshot, long gameTime) {}

    /** One {@code /arena debug loadout} preview that closes itself on the server once {@code until} passes. */
    private record DebugLoadoutWindow(long window, long until) {}

    /** Weapon label plus the ids the client needs to draw its icon. */
    private record WeaponInfo(String name, String itemId, String gunId) {
        private static final WeaponInfo NONE = new WeaponInfo("", "", "");
    }
}
