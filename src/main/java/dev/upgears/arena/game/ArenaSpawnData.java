package dev.upgears.arena.game;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.saveddata.SavedData;
import dev.upgears.arena.block.SpawnMarkerBlocks;
import dev.upgears.arena.network.ArenaPayloads;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Persisted, dimension-aware spawn marker index for one world. */
public final class ArenaSpawnData extends SavedData {
    private static final String DATA_NAME = "upgearsarena_spawns";
    private static final Factory<ArenaSpawnData> FACTORY = new Factory<>(ArenaSpawnData::new, ArenaSpawnData::load);
    private static final Map<MinecraftServer, ArrayDeque<ChunkAccess>> PENDING_CHUNKS = new java.util.IdentityHashMap<>();

    private final Map<TeamSide, List<MatchState.SpawnPoint>> spawns = new EnumMap<>(TeamSide.class);

    private ArenaSpawnData() {
        for (TeamSide side : TeamSide.values()) spawns.put(side, new ArrayList<>());
    }

    public static ArenaSpawnData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public List<MatchState.SpawnPoint> spawns(TeamSide side) {
        return List.copyOf(spawns.get(side));
    }

    public void add(TeamSide side, ServerLevel level, BlockPos pos, boolean marker) {
        List<MatchState.SpawnPoint> points = spawns.get(side);
        MatchState.SpawnPoint point = new MatchState.SpawnPoint(level.dimension(), pos.immutable(), marker);
        if (!points.contains(point)) {
            points.add(point);
            setDirty();
            ArenaPayloads.syncMarkers(level.getServer());
        }
    }

    public void remove(TeamSide side, ServerLevel level, BlockPos pos, boolean marker) {
        if (spawns.get(side).removeIf(point -> point.dimension().equals(level.dimension())
                && point.pos().equals(pos) && point.marker() == marker)) {
            setDirty();
            ArenaPayloads.syncMarkers(level.getServer());
        }
    }

    /** Replace indexed markers for one loaded chunk with those actually present in its block states. */
    public boolean reconcileChunk(ResourceKey<Level> dimension, ChunkPos chunk,
                                      List<MatchState.SpawnPoint> blue, List<MatchState.SpawnPoint> red) {
        boolean changed = removeChunk(TeamSide.BLUE, dimension, chunk);
        changed |= removeChunk(TeamSide.RED, dimension, chunk);
        changed |= addChunk(TeamSide.BLUE, blue);
        changed |= addChunk(TeamSide.RED, red);
        if (changed) setDirty();
        return changed;
    }

    private boolean removeChunk(TeamSide side, ResourceKey<Level> dimension, ChunkPos chunk) {
        return spawns.get(side).removeIf(point -> point.marker() && point.dimension().equals(dimension)
                && new ChunkPos(point.pos()).equals(chunk));
    }

    private boolean addChunk(TeamSide side, List<MatchState.SpawnPoint> points) {
        boolean changed = false;
        List<MatchState.SpawnPoint> indexed = spawns.get(side);
        for (MatchState.SpawnPoint point : points) {
            if (!indexed.contains(point)) {
                indexed.add(point);
                changed = true;
            }
        }
        return changed;
    }

    public static void queueChunk(ChunkAccess chunk) {
        if (!(chunk.getLevel() instanceof ServerLevel level)) return;
        PENDING_CHUNKS.computeIfAbsent(level.getServer(), ignored -> new ArrayDeque<>()).addLast(chunk);
    }

    public static void processQueuedChunks(MinecraftServer server) {
        ArrayDeque<ChunkAccess> chunks = PENDING_CHUNKS.get(server);
        if (chunks == null) return;
        for (int i = 0; i < 16 && !chunks.isEmpty(); i++) scanChunk(chunks.removeFirst());
        if (chunks.isEmpty()) PENDING_CHUNKS.remove(server);
    }

    public static void clearQueuedChunks(MinecraftServer server) {
        PENDING_CHUNKS.remove(server);
    }

    private static void scanChunk(ChunkAccess chunk) {
        if (!(chunk.getLevel() instanceof ServerLevel level)) return;
        ArenaSpawnData data = get(level.getServer());
        List<MatchState.SpawnPoint> blue = new ArrayList<>();
        List<MatchState.SpawnPoint> red = new ArrayList<>();
        ChunkPos chunkPos = chunk.getPos();
        var blueBlock = SpawnMarkerBlocks.BLUE_SPAWN.get();
        var redBlock = SpawnMarkerBlocks.RED_SPAWN.get();
        var sections = chunk.getSections();
        int minY = chunk.getMinBuildHeight();
        for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
            var section = sections[sectionIndex];
            if (!section.maybeHas(state -> state.is(blueBlock) || state.is(redBlock))) continue;
            int sectionY = minY + sectionIndex * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        var state = section.getBlockState(x, y, z);
                        if (state.is(blueBlock)) {
                            blue.add(new MatchState.SpawnPoint(level.dimension(),
                                    chunkPos.getBlockAt(x, sectionY + y, z), true));
                        } else if (state.is(redBlock)) {
                            red.add(new MatchState.SpawnPoint(level.dimension(),
                                    chunkPos.getBlockAt(x, sectionY + y, z), true));
                        }
                    }
                }
            }
        }
        if (data.reconcileChunk(level.dimension(), chunkPos, blue, red)) {
            ArenaPayloads.syncMarkers(level.getServer());
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        for (TeamSide side : TeamSide.values()) {
            for (MatchState.SpawnPoint point : spawns.get(side)) {
                CompoundTag entry = new CompoundTag();
                entry.putString("team", side.id());
                entry.putString("dimension", point.dimension().location().toString());
                entry.putInt("x", point.pos().getX());
                entry.putInt("y", point.pos().getY());
                entry.putInt("z", point.pos().getZ());
                entry.putBoolean("marker", point.marker());
                entries.add(entry);
            }
        }
        tag.put("spawns", entries);
        return tag;
    }

    static ArenaSpawnData load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ArenaSpawnData data = new ArenaSpawnData();
        ListTag entries = tag.getList("spawns", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            TeamSide side = switch (entry.getString("team")) {
                case "blue" -> TeamSide.BLUE;
                case "red" -> TeamSide.RED;
                default -> null;
            };
            ResourceLocation dimensionId = ResourceLocation.tryParse(entry.getString("dimension"));
            if (side == null || dimensionId == null) continue;
            ResourceKey<Level> dimension = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, dimensionId);
            BlockPos pos = new BlockPos(entry.getInt("x"), entry.getInt("y"), entry.getInt("z"));
            data.spawns.get(side).add(new MatchState.SpawnPoint(dimension, pos, entry.getBoolean("marker")));
        }
        return data;
    }
}
