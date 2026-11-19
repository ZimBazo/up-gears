package dev.upgears.arena.block;

import dev.upgears.arena.UpGearsArena;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.minecraft.world.level.block.Block;

public final class SpawnMarkerBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(UpGearsArena.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(UpGearsArena.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, UpGearsArena.MOD_ID);

    public static final DeferredBlock<SpawnMarkerBlock> BLUE_SPAWN = marker("blue_spawn", MapColor.COLOR_BLUE);
    public static final DeferredBlock<SpawnMarkerBlock> RED_SPAWN = marker("red_spawn", MapColor.COLOR_RED);
    public static final DeferredItem<BlockItem> BLUE_SPAWN_ITEM = ITEMS.register("blue_spawn", () -> new BlockItem(BLUE_SPAWN.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> RED_SPAWN_ITEM = ITEMS.register("red_spawn", () -> new BlockItem(RED_SPAWN.get(), new Item.Properties()));

    private static DeferredBlock<SpawnMarkerBlock> marker(String name, MapColor color) {
        return BLOCKS.register(name, id -> new SpawnMarkerBlock(BlockBehaviour.Properties.of().mapColor(color)
                .noCollission().noOcclusion().noLootTable().strength(0.5F, 3_600_000.0F)));
    }

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("upgearsarena", () ->
            CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.upgearsarena"))
                    .icon(() -> new ItemStack(BLUE_SPAWN_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(BLUE_SPAWN_ITEM.get());
                        output.accept(RED_SPAWN_ITEM.get());
                    })
                    .build());

    private SpawnMarkerBlocks() {}
}
