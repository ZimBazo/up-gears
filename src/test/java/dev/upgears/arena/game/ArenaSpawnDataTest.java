package dev.upgears.arena.game;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSpawnDataTest {

    @Test
    void spawnPointsSurviveSaveLoadRoundTrip() {
        CompoundTag input = new CompoundTag();
        ListTag entries = new ListTag();
        entries.add(entry("blue", "minecraft:overworld", 10, 64, -5, false));
        entries.add(entry("red", "minecraft:the_nether", -3, -12, 7, true));
        entries.add(entry("green", "minecraft:overworld", 0, 0, 0, false));
        entries.add(entry("blue", "not a location", 1, 2, 3, true));
        input.put("spawns", entries);

        ArenaSpawnData loaded = ArenaSpawnData.load(input, null);
        assertEquals(1, loaded.spawns(TeamSide.BLUE).size());
        assertEquals(1, loaded.spawns(TeamSide.RED).size());

        CompoundTag saved = loaded.save(new CompoundTag(), null);
        ArenaSpawnData reloaded = ArenaSpawnData.load(saved, null);

        assertEquals(loaded.spawns(TeamSide.BLUE), reloaded.spawns(TeamSide.BLUE));
        assertEquals(loaded.spawns(TeamSide.RED), reloaded.spawns(TeamSide.RED));

        MatchState.SpawnPoint blue = reloaded.spawns(TeamSide.BLUE).get(0);
        assertEquals(new BlockPos(10, 64, -5), blue.pos());
        assertEquals(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld")), blue.dimension());
        assertEquals(false, blue.marker());

        MatchState.SpawnPoint red = reloaded.spawns(TeamSide.RED).get(0);
        assertEquals(new BlockPos(-3, -12, 7), red.pos());
        assertEquals(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:the_nether")), red.dimension());
        assertTrue(red.marker());
    }

    @Test
    void emptySaveLoadProducesNoSpawns() {
        ArenaSpawnData loaded = ArenaSpawnData.load(new CompoundTag(), null);
        assertEquals(List.of(), loaded.spawns(TeamSide.BLUE));
        assertEquals(List.of(), loaded.spawns(TeamSide.RED));
    }

    private static CompoundTag entry(String team, String dimension, int x, int y, int z, boolean marker) {
        CompoundTag entry = new CompoundTag();
        entry.putString("team", team);
        entry.putString("dimension", dimension);
        entry.putInt("x", x);
        entry.putInt("y", y);
        entry.putInt("z", z);
        entry.putBoolean("marker", marker);
        return entry;
    }
}
