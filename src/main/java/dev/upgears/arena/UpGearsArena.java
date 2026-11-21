package dev.upgears.arena;

import dev.upgears.arena.block.SpawnMarkerBlocks;
import dev.upgears.arena.command.ArenaCommands;
import dev.upgears.arena.event.ArenaEvents;
import dev.upgears.arena.network.ArenaPayloads;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;

@Mod(UpGearsArena.MOD_ID)
public final class UpGearsArena {
    public static final String MOD_ID = "upgearsarena";

    public UpGearsArena(IEventBus modEventBus, ModContainer modContainer) {
        SpawnMarkerBlocks.BLOCKS.register(modEventBus);
        SpawnMarkerBlocks.ITEMS.register(modEventBus);
        SpawnMarkerBlocks.TABS.register(modEventBus);
        modContainer.registerConfig(ModConfig.Type.COMMON, ArenaConfig.SPEC);
        // Client-only HUD options live in their own file so a server never generates them.
        modContainer.registerConfig(ModConfig.Type.CLIENT, ArenaClientConfig.SPEC);
        modEventBus.addListener(ArenaPayloads::register);
        NeoForge.EVENT_BUS.register(ArenaEvents.class);
        NeoForge.EVENT_BUS.register(ArenaCommands.class);
    }

}
