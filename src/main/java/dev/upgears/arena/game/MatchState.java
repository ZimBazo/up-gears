package dev.upgears.arena.game;

import dev.upgears.arena.ArenaConfig;
import dev.upgears.arena.block.SpawnMarkerBlocks;
import dev.upgears.arena.network.ArenaPayloads;
import dev.upgears.arena.network.LoadoutOption;
import dev.upgears.arena.network.ArenaPayloads.MatchHudState;
import dev.upgears.arena.network.ArenaPayloads.ScoreboardState;
import dev.upgears.arena.network.ArenaPayloads.TeamPlayer;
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
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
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

    private static final Map<MinecraftServer, MatchState> INSTANCES = new HashMap<>();
    private final MinecraftServer server;
    private final Map<UUID, TeamSide> teams = new HashMap<>();
    private final Map<UUID, PlayerStats> stats = new HashMap<>();
    private final Map<UUID, Map<UUID, Long>> recentDamage = new HashMap<>();
    private final Map<UUID, net.minecraft.resources.ResourceLocation> selectedLoadouts = new HashMap<>();
    private final List<String> killFeed = new ArrayList<>();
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
                && !spawnData.spawns(TeamSide.BLUE).isEmpty() && !spawnData.spawns(TeamSide.RED).isEmpty();
    }

    public boolean start() {
        if (!canStart()) return false;
        phase = Phase.RUNNING;
        ticksRemaining = ArenaConfig.ROUND_SECONDS.get() * 20;
        blueKills = 0;
        redKills = 0;
        recentDamage.clear();
        selectedLoadouts.clear();
        killFeed.clear();
        stats.values().forEach(PlayerStats::reset);
        syncScoreboardTeams();
        forEachParticipant(player -> {
            SpawnPoint point = chooseSpawn(team(player.getUUID()));
            if (point != null) teleportToSpawn(player, point);
            preparePlayer(player);
        });
        broadcast(Component.literal("Матч начался! Удачи!").withStyle(ChatFormatting.GOLD));
        syncMatchHud();
        syncScoreboardState(false);
        return true;
    }

    public void stop() { if (phase == Phase.RUNNING) finish(null); }
    public void tick() {
        if (phase != Phase.RUNNING) return;
        forEachParticipant(player -> {
            if (player.getPersistentData().getBoolean("upgearsarena:protection_active")
                    && player.getPersistentData().getLong("upgearsarena:spawn_protection_until") <= player.serverLevel().getGameTime()) {
                endProtection(player);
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
        if (!player.getPersistentData().getBoolean("upgearsarena:protection_active")) return false;
        if (player.getPersistentData().getLong("upgearsarena:spawn_protection_until") <= player.serverLevel().getGameTime()) {
            endProtection(player);
            return false;
        }
        return true;
    }

    public void grantSpawnProtection(ServerPlayer player) {
        player.getPersistentData().putLong("upgearsarena:spawn_protection_until",
                player.serverLevel().getGameTime() + ArenaConfig.SPAWN_PROTECTION_SECONDS.get() * 20L);
        player.getPersistentData().putDouble("upgearsarena:spawn_x", player.getX());
        player.getPersistentData().putDouble("upgearsarena:spawn_y", player.getY());
        player.getPersistentData().putDouble("upgearsarena:spawn_z", player.getZ());
        player.getPersistentData().putBoolean("upgearsarena:protection_active", true);
        syncLoadoutState(player, true);
    }

    public void endProtection(ServerPlayer player) {
        boolean wasActive = player.getPersistentData().getBoolean("upgearsarena:protection_active");
        player.getPersistentData().putBoolean("upgearsarena:protection_active", false);
        player.getPersistentData().putLong("upgearsarena:spawn_protection_until", 0L);
        if (wasActive && isRunning() && isParticipant(player.getUUID())) {
            if (!selectedLoadouts.containsKey(player.getUUID())) giveRandomLoadout(player);
        }
        if (wasActive) syncLoadoutState(player, false);
    }

    public void syncLoadoutState(ServerPlayer player, boolean active) {
        List<LoadoutOption> options = active ? availableLoadouts() : List.of();
        PacketDistributor.sendToPlayer(player, new ArenaPayloads.LoadoutState(active, options));
    }

    public boolean selectLoadout(ServerPlayer player, net.minecraft.resources.ResourceLocation id) {
        if (!isRunning() || !isParticipant(player.getUUID()) || !protectionActive(player)) return false;
        if (selectedLoadouts.containsKey(player.getUUID())) return false;
        if (!availableLoadouts().stream().anyMatch(option -> option.id().equals(id))) return false;
        if (!giveLoadout(player, id)) return false;
        selectedLoadouts.put(player.getUUID(), id);
        player.sendSystemMessage(Component.literal("Выбран комплект: " + loadoutName(id))
                .withStyle(team(player.getUUID()).color()));
        return true;
    }

    private List<LoadoutOption> availableLoadouts() {
        return TimelessAPI.getAllCommonGunIndex().stream()
                .filter(entry -> isValidLoadout(entry.getKey()))
                .sorted(Map.Entry.comparingByKey())
                .limit(128)
                .map(entry -> new LoadoutOption(entry.getKey(), entry.getValue().getPojo().getName() == null
                        ? entry.getKey().toString() : entry.getValue().getPojo().getName()))
                .toList();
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
        Vec3 origin = new Vec3(player.getPersistentData().getDouble("upgearsarena:spawn_x"),
                player.getPersistentData().getDouble("upgearsarena:spawn_y"),
                player.getPersistentData().getDouble("upgearsarena:spawn_z"));
        boolean moved = player.position().distanceToSqr(origin) > ArenaConfig.MOVEMENT_THRESHOLD.get();
        boolean stanceChanged = player.isCrouching() || player.isSwimming() || player.isVisuallySwimming();
        if (moved || stanceChanged) endProtection(player);
        return moved || stanceChanged;
    }

    public void recordDamage(UUID victim, UUID attacker, float amount) {
        if (!isRunning() || amount <= 0 || victim.equals(attacker) || !isParticipant(victim) || !isParticipant(attacker)) return;
        if (team(victim) == team(attacker)) return;
        recentDamage.computeIfAbsent(victim, ignored -> new HashMap<>()).merge(attacker,
                server.overworld().getGameTime(), Math::max);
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
        if (killerId != null) publishKillFeed(killerId, victim.getUUID(), source, assists);
        else {
            String message = serverName(victim.getUUID()) + " погиб";
            addKillFeed(message);
            broadcast(Component.literal(message));
        }
        syncScoreboardState(false);
        return new KillResult(killerId, assists, victimTeam);
    }

    public SpawnPoint chooseSpawn(TeamSide side) {
        List<SpawnPoint> points = spawnData.spawns(side).stream().filter(point -> {
            ServerLevel level = server.getLevel(point.dimension());
            if (level == null) return false;
            if (!point.marker()) return true;
            var marker = side == TeamSide.BLUE ? SpawnMarkerBlocks.BLUE_SPAWN.get() : SpawnMarkerBlocks.RED_SPAWN.get();
            return level.getBlockState(point.pos()).is(marker);
        }).toList();
        return points.isEmpty() ? null : points.get(server.overworld().random.nextInt(points.size()));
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
    }

    private void preparePlayer(ServerPlayer player) {
        clearInventory(player);
        grantSpawnProtection(player);
        net.minecraft.resources.ResourceLocation selected = selectedLoadouts.get(player.getUUID());
        if (selected != null) {
            if (!giveLoadout(player, selected)) {
                selectedLoadouts.remove(player.getUUID());
                endProtection(player);
            }
        }
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(20.0F);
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
        ItemStack gun = GunItemBuilder.create().setId(id).setAmmoCount(magazine).setAmmoInBarrel(true).build();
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
        forEachParticipant(player -> {
            endProtection(player);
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
        syncMatchHud();
        syncScoreboardState(true);
    }

    private void publishKillFeed(UUID killer, UUID victim, DamageSource source, Set<UUID> assists) {
        ItemStack weaponStack = source.getWeaponItem();
        String weapon = weaponStack == null || weaponStack.isEmpty()
                ? "" : " [" + weaponStack.getHoverName().getString() + "]";
        String assistText = assists.isEmpty() ? "" : " (ассисты: " + assists.stream().map(this::serverName)
                .reduce((a, b) -> a + ", " + b).orElse("") + ")";
        Component message = Component.literal(serverName(killer)).withStyle(team(killer).color())
                .append(Component.literal(" убил "))
                .append(Component.literal(serverName(victim)).withStyle(team(victim).color()))
                .append(Component.literal(weapon + assistText));
        addKillFeed(serverName(killer) + " убил " + serverName(victim) + weapon + assistText);
        broadcast(message);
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
                    Math.max(0, (ticksRemaining + 19) / 20), List.copyOf(killFeed)));
            List<TeamPlayer> blue = new ArrayList<>();
            List<TeamPlayer> red = new ArrayList<>();
            for (PlayerView view : playerViews()) {
                TeamPlayer viewPlayer = new TeamPlayer(view.uuid(), view.name(), view.kills(), view.deaths(), view.assists());
                List<TeamPlayer> target = view.team() == TeamSide.BLUE ? blue : red;
                if (target.size() < 64) target.add(viewPlayer);
            }
            PacketDistributor.sendToPlayer(player, new ScoreboardState(isRunning(), phase == Phase.FINISHED, blue, red));
            if (isRunning() && protectionActive(player)) syncLoadoutState(player, true);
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

    private void addKillFeed(String message) {
        killFeed.add(0, message.length() > 220 ? message.substring(0, 220) : message);
        if (killFeed.size() > 8) killFeed.remove(killFeed.size() - 1);
        syncMatchHud();
    }

    private void syncMatchHud() {
        MatchHudState payload = new MatchHudState(isRunning(), blueKills, redKills,
                Math.max(0, (ticksRemaining + 19) / 20), List.copyOf(killFeed));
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
}
