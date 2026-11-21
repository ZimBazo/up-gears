package dev.upgears.arena.network;

import dev.upgears.arena.UpGearsArena;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * One offered loadout as the server knows it.
 *
 * <p>Deliberately carries no display text: TaCZ stores names as translation keys
 * ({@code tacz.gun.ak47.name}) that only the client's gun packs can resolve, so the client translates
 * {@link #nameKey()} itself and looks up the icon from its own client index.</p>
 */
public record LoadoutOption(ResourceLocation id, String nameKey, String category, String ammoKey,
                            int magazine, String fireModes) {
    public static final StreamCodec<RegistryFriendlyByteBuf, LoadoutOption> STREAM_CODEC =
            StreamCodec.composite(
                    ResourceLocation.STREAM_CODEC, LoadoutOption::id,
                    ByteBufCodecs.stringUtf8(128), LoadoutOption::nameKey,
                    ByteBufCodecs.stringUtf8(32), LoadoutOption::category,
                    ByteBufCodecs.stringUtf8(128), LoadoutOption::ammoKey,
                    ByteBufCodecs.VAR_INT, LoadoutOption::magazine,
                    ByteBufCodecs.stringUtf8(32), LoadoutOption::fireModes,
                    LoadoutOption::new);

    public LoadoutOption {
        if (id == null) throw new IllegalArgumentException("loadout id must not be null");
        nameKey = nameKey == null ? "" : nameKey;
        category = category == null ? "" : category;
        ammoKey = ammoKey == null ? "" : ammoKey;
        fireModes = fireModes == null ? "" : fireModes;
    }

    /** Convenience for tests and debug output. */
    public static LoadoutOption of(String id, String nameKey, String category) {
        return new LoadoutOption(ResourceLocation.parse(id), nameKey, category, "", 0, "");
    }

    @Override
    public String toString() {
        return UpGearsArena.MOD_ID + " loadout " + id + " [" + category + "] " + nameKey;
    }
}
