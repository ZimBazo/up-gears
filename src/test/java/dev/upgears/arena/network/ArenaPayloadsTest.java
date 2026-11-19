package dev.upgears.arena.network;

import dev.upgears.arena.network.ArenaPayloads.LoadoutState;
import dev.upgears.arena.network.ArenaPayloads.MatchHudState;
import dev.upgears.arena.network.ArenaPayloads.MarkerPositions;
import dev.upgears.arena.network.ArenaPayloads.ScoreboardState;
import dev.upgears.arena.network.ArenaPayloads.SelectLoadout;
import dev.upgears.arena.network.ArenaPayloads.TeamPlayer;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaPayloadsTest {

    @Test
    void loadoutStateRoundTrip() {
        LoadoutState value = new LoadoutState(true, List.of(
                new LoadoutOption(ResourceLocation.parse("minecraft:test_gun"), "Тестовая винтовка")
        ));
        assertEquals(value, roundTrip(LoadoutState.STREAM_CODEC, value));
    }

    @Test
    void matchHudStateRoundTrip() {
        MatchHudState value = new MatchHudState(true, 7, 3, 123, List.of(
                "Алиса убил Боба [Тестовая винтовка] (ассисты: Карол)"
        ));
        assertEquals(value, roundTrip(MatchHudState.STREAM_CODEC, value));
    }

    @Test
    void scoreboardStateRoundTrip() {
        UUID blueId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        UUID redId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        ScoreboardState value = new ScoreboardState(true, true,
                List.of(new TeamPlayer(blueId, "Алиса", 5, 2, 1)),
                List.of(new TeamPlayer(redId, "Боб", 3, 4, 0)));
        assertEquals(value, roundTrip(ScoreboardState.STREAM_CODEC, value));
    }

    @Test
    void selectLoadoutRoundTrip() {
        SelectLoadout value = new SelectLoadout(ResourceLocation.parse("tacz:test_gun"));
        assertEquals(value, roundTrip(SelectLoadout.STREAM_CODEC, value));
    }

    @Test
    void markerPositionsRoundTrip() {
        // Longs are BlockPos.asLong() values, which are world coordinates independent of loaded chunks.
        MarkerPositions value = new MarkerPositions("minecraft:overworld", List.of(-1L, 123456L), List.of(789L));
        assertEquals(value, roundTrip(MarkerPositions.STREAM_CODEC, value));
    }

    private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            codec.encode(buffer, value);
            buffer.readerIndex(0);
            return codec.decode(buffer);
        } finally {
            buffer.release();
        }
    }
}
