package dev.upgears.arena.event;

import dev.upgears.arena.game.MatchState;
import dev.upgears.arena.game.TeamSide;
import dev.upgears.arena.block.SpawnMarkerBlock;
import dev.upgears.arena.block.SpawnMarkerBlocks;
import dev.upgears.arena.game.ArenaSpawnData;
import dev.upgears.arena.network.ArenaPayloads;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import net.neoforged.fml.LogicalSide;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

public final class ArenaEvents {
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        ArenaSpawnData.processQueuedChunks(event.getServer());
        MatchState.get(event.getServer()).tick();
    }

    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning() && match.isParticipant(player.getUUID()) && match.protectionActive(player)) {
            match.endProtection(player, MatchState.ProtectionEnd.JUMP);
        }
    }

    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getShooter() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning() && match.isParticipant(player.getUUID()) && match.protectionActive(player)) {
            match.endProtection(player, MatchState.ProtectionEnd.GUNFIRE);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // Keep the client's global marker positions in the player's current dimension.
            if (player.tickCount % 20 == 0) ArenaPayloads.syncMarkers(player.getServer(), player);
            MatchState match = MatchState.get(player.getServer());
            if (match.isRunning()) match.onPlayerTick(player);
        }
    }

    @SubscribeEvent
    public static void onGunHit(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getHurtEntity() instanceof ServerPlayer victim)) return;
        MatchState match = MatchState.get(victim.getServer());
        if (!match.isRunning()) return;
        boolean victimParticipant = match.isParticipant(victim.getUUID());
        if (event.getAttacker() instanceof ServerPlayer attacker) {
            boolean attackerParticipant = match.isParticipant(attacker.getUUID());
            if (victimParticipant != attackerParticipant) {
                event.setCanceled(true);
                return;
            }
            if (victimParticipant && match.team(attacker.getUUID()) == match.team(victim.getUUID())) {
                event.setCanceled(true);
                return;
            }
        }
        if (victimParticipant && match.protectionActive(victim)) event.setCanceled(true);
        // Remember the weapon and TaCZ headshot flag of the latest valid gun hit; the kill feed
        // consumes it when that hit turns out to be the lethal one.
        if (!event.isCanceled() && victimParticipant && event.getAttacker() instanceof ServerPlayer attacker
                && match.isParticipant(attacker.getUUID())) {
            match.recordGunHit(victim.getUUID(), attacker.getUUID(), gunName(event.getGunId()),
                    event.getGunId(), event.isHeadShot());
        }
    }

    private static String gunName(net.minecraft.resources.ResourceLocation gunId) {
        if (gunId == null) return "";
        return com.tacz.guns.api.TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getPojo().getName())
                .filter(name -> name != null && !name.isBlank())
                .orElse("");
    }

    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        MatchState match = MatchState.get(victim.getServer());
        if (!match.isRunning()) return;
        boolean victimParticipant = match.isParticipant(victim.getUUID());
        Entity attacker = event.getSource().getEntity();
        if (attacker instanceof ServerPlayer attackerPlayer) {
            boolean attackerParticipant = match.isParticipant(attackerPlayer.getUUID());
            if (victimParticipant != attackerParticipant) {
                event.setCanceled(true);
                return;
            }
            if (victimParticipant && match.team(attackerPlayer.getUUID()) == match.team(victim.getUUID())) {
                event.setCanceled(true);
                return;
            }
            if (attackerParticipant && match.protectionActive(attackerPlayer)) {
                match.endProtection(attackerPlayer, MatchState.ProtectionEnd.ATTACK);
                event.setCanceled(true);
                return;
            }
        }
        if (victimParticipant && match.protectionActive(victim)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer victim) || event.getNewDamage() <= 0) return;
        MatchState match = MatchState.get(victim.getServer());
        if (!match.isRunning() || !match.isParticipant(victim.getUUID())) return;
        if (event.getSource().getEntity() instanceof ServerPlayer attacker) {
            match.recordDamage(victim.getUUID(), attacker.getUUID(), event.getNewDamage());
        }
    }

    @SubscribeEvent
    public static void onPlayerAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer attacker)) return;
        MatchState match = MatchState.get(attacker.getServer());
        if (!match.isRunning()) return;
        if (event.getTarget() instanceof ServerPlayer target) {
            boolean attackerParticipant = match.isParticipant(attacker.getUUID());
            boolean targetParticipant = match.isParticipant(target.getUUID());
            if (attackerParticipant != targetParticipant) {
                event.setCanceled(true);
                return;
            }
            if (attackerParticipant && match.team(target.getUUID()) == match.team(attacker.getUUID())) {
                event.setCanceled(true);
                return;
            }
        }
        if (!match.isParticipant(attacker.getUUID())) return;
        if (match.protectionActive(attacker)) {
            match.endProtection(attacker, MatchState.ProtectionEnd.ATTACK);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        MatchState match = MatchState.get(victim.getServer());
        if (match.isRunning() && match.isParticipant(victim.getUUID())) match.recordDeath(victim, event.getSource());
    }

    @SubscribeEvent
    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning() && match.isParticipant(player.getUUID())) {
            event.setDimensionTransition(match.respawnTransition(player, event.getDimensionTransition()));
            event.setCopyOriginalSpawnPosition(false);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MatchState match = MatchState.get(player.getServer());
            if (match.isRunning() && match.isParticipant(player.getUUID())) match.respawn(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MatchState match = MatchState.get(player.getServer());
            if (match.isRunning() && match.isParticipant(player.getUUID())) match.respawn(player);
            match.syncPlayerState(player);
            ArenaPayloads.syncMarkers(player.getServer(), player);
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (!match.isRunning() || !match.isParticipant(player.getUUID())) return;
        ItemStack stack = event.getEntity().getItem().copy();
        event.setCanceled(true);
        player.getInventory().placeItemBackInInventory(stack);
        player.containerMenu.broadcastChanges();
    }

    @SubscribeEvent
    public static void onDeathDrops(net.neoforged.neoforge.event.entity.living.LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning() && match.isParticipant(player.getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning() && match.isParticipant(player.getUUID())) {
            event.setCanPickup(net.neoforged.neoforge.common.util.TriState.FALSE);
        }
    }

    @SubscribeEvent
    public static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (event.getChunk().getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            ArenaSpawnData.queueChunk(event.getChunk());
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning()) {
            event.setCanceled(true);
            return;
        }
        // Spawn markers can only be removed while holding either team marker (barrier-like handling).
        if (event.getState().getBlock() instanceof SpawnMarkerBlock) {
            boolean holding = player.getMainHandItem().is(SpawnMarkerBlocks.BLUE_SPAWN_ITEM.get())
                    || player.getOffhandItem().is(SpawnMarkerBlocks.BLUE_SPAWN_ITEM.get())
                    || player.getMainHandItem().is(SpawnMarkerBlocks.RED_SPAWN_ITEM.get())
                    || player.getOffhandItem().is(SpawnMarkerBlocks.RED_SPAWN_ITEM.get());
            if (!holding) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (match.isRunning()) {
            event.setCanceled(true);
            return;
        }
    }

    @SubscribeEvent
    public static void onExplosion(net.neoforged.neoforge.event.level.ExplosionEvent.Detonate event) {
        if (!event.getLevel().isClientSide() && MatchState.get(event.getLevel().getServer()).isRunning()) {
            event.getAffectedBlocks().clear();
        }
    }

    @SubscribeEvent
    public static void onAmmoHitBlock(AmmoHitBlockEvent event) {
        if (!event.getLevel().isClientSide() && MatchState.get(event.getLevel().getServer()).isRunning()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MatchState match = MatchState.get(player.getServer());
        if (!match.isRunning() || !match.isParticipant(player.getUUID())) return;
        // No packets here: the connection is already closing, so the protection is just dropped and
        // logged (reason=DISCONNECT) and the next login re-grants it through the normal spawn path.
        match.onParticipantDisconnect(player);
        match.clearInventory(player);
        respawnCarpetFakePlayer(player);
    }

    // Carpet deliberately disconnects fake players when they die. For arena participants,
    // recreate that fake player on the next server tick; the login handler then restores
    // team, inventory and spawn protection through the normal respawn path.
    private static void respawnCarpetFakePlayer(ServerPlayer player) {
        if (!player.isDeadOrDying() || player.connection == null
                || !player.connection.getClass().getName().equals("carpet.patches.NetHandlerPlayServerFake")) return;
        MinecraftServer server = player.getServer();
        if (server == null) return;
        String name = player.getGameProfile().getName();
        String mode = player.gameMode.getGameModeForPlayer().getName();
        server.execute(() -> server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withPermission(4),
                "player " + name + " spawn in " + mode));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ArenaSpawnData.clearQueuedChunks(event.getServer());
        MatchState.remove(event.getServer());
    }

    private ArenaEvents() {}
}
