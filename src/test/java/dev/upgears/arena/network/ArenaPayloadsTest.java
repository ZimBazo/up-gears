package dev.upgears.arena.network;

import dev.upgears.arena.game.TeamSide;
import dev.upgears.arena.network.ArenaPayloads.HitFeedback;
import dev.upgears.arena.network.ArenaPayloads.LoadoutState;
import dev.upgears.arena.network.ArenaPayloads.KillFeedEntry;
import dev.upgears.arena.network.ArenaPayloads.KillFeedUpdate;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaPayloadsTest {

    @Test
    void loadoutStateRoundTrip() {
        LoadoutState value = new LoadoutState(true, 42L, List.of(
                new LoadoutOption(ResourceLocation.parse("minecraft:test_gun"), "tacz.gun.test_gun.name",
                        "rifle", "tacz.ammo.556x45.name", 30, "auto/semi")
        ), "minecraft:test_gun", 6);
        assertEquals(value, roundTrip(LoadoutState.STREAM_CODEC, value));
    }

    @Test
    void countdownRefreshRoundTripKeepsTheWindow() {
        // The one-per-second refresh carries no catalogue, only the window and the countdown.
        LoadoutState value = new LoadoutState(true, 7L, List.of(), "", 5);
        LoadoutState decoded = roundTrip(LoadoutState.STREAM_CODEC, value);
        assertEquals(value, decoded);
        assertEquals(7L, decoded.windowId());
        assertTrue(decoded.options().isEmpty());
    }

    @Test
    void closedLoadoutStateCarriesNothing() {
        LoadoutState value = LoadoutState.closed(42L);
        assertEquals(false, value.active());
        assertEquals(42L, value.windowId());
        assertEquals(List.of(), value.options());
        assertEquals("", value.selectedId());
        assertEquals(0, value.secondsRemaining());
        assertEquals(value, roundTrip(LoadoutState.STREAM_CODEC, value));
        // The client-only "nothing open" constant must never be able to override a server window.
        assertEquals(0L, LoadoutState.closed().windowId());
    }

    @Test
    void hitFeedbackRoundTrip() {
        for (boolean headshot : new boolean[]{false, true}) {
            for (boolean killed : new boolean[]{false, true}) {
                HitFeedback value = new HitFeedback(headshot, killed);
                HitFeedback decoded = roundTrip(HitFeedback.STREAM_CODEC, value);
                assertEquals(value, decoded);
                assertEquals(headshot, decoded.headshot());
                assertEquals(killed, decoded.killed());
            }
        }
    }

    @Test
    void matchHudStateRoundTrip() {
        MatchHudState value = new MatchHudState(true, 7, 3, 123);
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
    void killFeedUpdateRoundTrip() {
        KillFeedUpdate value = new KillFeedUpdate(false, List.of(
                new KillFeedEntry(7, "Алиса", "Боб", "AK-47",
                        "tacz:modern_kinetic_gun", "tacz:ak47",
                        KillFeedEntry.TEAM_BLUE, KillFeedEntry.TEAM_RED, true),
                new KillFeedEntry(8, "Падение", "Кэрол", "", "", "",
                        KillFeedEntry.UNKNOWN_TEAM, KillFeedEntry.TEAM_BLUE, false)));
        assertEquals(value, roundTrip(KillFeedUpdate.STREAM_CODEC, value));
        assertTrue(value.entries().get(0).hasWeaponIcon());
        assertFalse(value.entries().get(1).hasWeaponIcon());
    }

    @Test
    void killFeedClearRoundTrip() {
        KillFeedUpdate value = new KillFeedUpdate(true, List.of());
        assertEquals(value, roundTrip(KillFeedUpdate.STREAM_CODEC, value));
    }

    @Test
    void killFeedTeamCodesStayStable() {
        assertEquals(0, KillFeedEntry.teamCode(TeamSide.BLUE));
        assertEquals(1, KillFeedEntry.teamCode(TeamSide.RED));
        assertEquals(KillFeedEntry.UNKNOWN_TEAM, KillFeedEntry.teamCode(null));
    }

    @Test
    void killFeedEntryFactoryTruncatesAndMapsTeams() {
        String longWeapon = "W".repeat(ArenaPayloads.MAX_WEAPON_LENGTH + 20);
        KillFeedEntry entry = KillFeedEntry.create(4, "A".repeat(ArenaPayloads.MAX_NAME_LENGTH + 5),
                "Боб", longWeapon, "I".repeat(ArenaPayloads.MAX_ID_LENGTH + 10), "G".repeat(ArenaPayloads.MAX_ID_LENGTH + 3),
                TeamSide.RED, TeamSide.BLUE, true);

        assertEquals(4, entry.id());
        assertEquals(ArenaPayloads.MAX_NAME_LENGTH, entry.killerName().length());
        assertEquals(ArenaPayloads.MAX_WEAPON_LENGTH, entry.weaponName().length());
        assertEquals(ArenaPayloads.MAX_ID_LENGTH, entry.weaponItemId().length());
        assertEquals(ArenaPayloads.MAX_ID_LENGTH, entry.weaponGunId().length());
        assertEquals(KillFeedEntry.TEAM_RED, entry.killerTeam());
        assertEquals(KillFeedEntry.TEAM_BLUE, entry.victimTeam());
        assertTrue(entry.headshot());
        // The trimmed line must still survive the wire codec unchanged.
        assertEquals(entry, roundTrip(KillFeedEntry.STREAM_CODEC, entry));

        KillFeedEntry environmentDeath = KillFeedEntry.create(5, "Падение", "Боб", "", null, TeamSide.BLUE, false);
        assertEquals(KillFeedEntry.UNKNOWN_TEAM, environmentDeath.killerTeam());
        assertEquals("Падение Боб", environmentDeath.describe());
        assertEquals("Алиса [AK-47] Боб (headshot)", KillFeedEntry.create(6, "Алиса", "Боб", "AK-47",
                TeamSide.BLUE, TeamSide.RED, true).describe());
        assertEquals("Алиса Боб", KillFeedEntry.create(7, "Алиса", "Боб", "", TeamSide.BLUE,
                TeamSide.RED, false).describe());
    }

    @Test
    void hudPreviewRoundTrip() {
        ArenaPayloads.HudPreview value = new ArenaPayloads.HudPreview(3, 2, 125, 20000);
        assertEquals(value, roundTrip(ArenaPayloads.HudPreview.STREAM_CODEC, value));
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
