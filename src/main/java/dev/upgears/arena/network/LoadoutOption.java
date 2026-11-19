package dev.upgears.arena.network;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

public record LoadoutOption(ResourceLocation id, String name) {
    public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, LoadoutOption> STREAM_CODEC =
            StreamCodec.composite(
                    ResourceLocation.STREAM_CODEC, LoadoutOption::id,
                    ByteBufCodecs.stringUtf8(128), LoadoutOption::name,
                    LoadoutOption::new);
}
