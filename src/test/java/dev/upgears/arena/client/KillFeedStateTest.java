package dev.upgears.arena.client;

import dev.upgears.arena.network.ArenaPayloads.KillFeedEntry;
import dev.upgears.arena.network.ArenaPayloads.KillFeedUpdate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KillFeedStateTest {

    private static KillFeedEntry entry(int id, String killer, String weapon, String victim) {
        return new KillFeedEntry(id, killer, victim, weapon, "tacz:modern_kinetic_gun", "tacz:ak47",
                KillFeedEntry.TEAM_BLUE, KillFeedEntry.TEAM_RED, false);
    }

    @Test
    void appendedKillsStayNewestFirst() {
        KillFeedState state = new KillFeedState();
        state.apply(new KillFeedUpdate(false, List.of(entry(1, "Алиса", "AK-47", "Боб"))), 0L);
        state.apply(new KillFeedUpdate(false, List.of(entry(2, "Кэрол", "M4A1", "Дэйв"))), 10L);

        List<KillFeedState.Line> lines = state.lines();
        assertEquals(2, lines.size());
        assertEquals(2, lines.get(0).entry().id());
        assertEquals(1, lines.get(1).entry().id());
    }

    @Test
    void feedKeepsAtMostFiveLines() {
        KillFeedState state = new KillFeedState();
        for (int id = 1; id <= KillFeedState.MAX_LINES + 4; id++) {
            state.apply(new KillFeedUpdate(false, List.of(
                    entry(id, "Убийца" + id, "Оружие" + id, "Жертва" + id))), id);
        }
        assertEquals(KillFeedState.MAX_LINES, state.size());
        assertEquals(KillFeedState.MAX_LINES + 4, state.lines().get(0).entry().id());
        assertEquals(5, state.lines().get(KillFeedState.MAX_LINES - 1).entry().id());
    }

    @Test
    void duplicateIdsAreIgnored() {
        KillFeedState state = new KillFeedState();
        KillFeedUpdate update = new KillFeedUpdate(false, List.of(entry(9, "Алиса", "AK-47", "Боб")));
        state.apply(update, 0L);
        state.apply(update, 50L);
        assertEquals(1, state.size());
    }

    @Test
    void replaceKeepsServerOrderAndDropsOldLines() {
        KillFeedState state = new KillFeedState();
        state.apply(new KillFeedUpdate(false, List.of(entry(1, "Алиса", "AK-47", "Боб"))), 0L);
        List<KillFeedEntry> backlog = new ArrayList<>();
        // The server sends its backlog newest first, mirroring the on-screen order.
        for (int id = 17; id >= 10; id--) backlog.add(entry(id, "К" + id, "W" + id, "Ж" + id));
        state.apply(new KillFeedUpdate(true, backlog), 100L);

        assertEquals(KillFeedState.MAX_LINES, state.size());
        assertEquals(17, state.lines().get(0).entry().id());
        assertEquals(13, state.lines().get(KillFeedState.MAX_LINES - 1).entry().id());
    }

    @Test
    void emptyReplaceClearsTheFeed() {
        KillFeedState state = new KillFeedState();
        state.apply(new KillFeedUpdate(false, List.of(entry(1, "Алиса", "AK-47", "Боб"))), 0L);
        state.apply(new KillFeedUpdate(true, List.of()), 10L);
        assertTrue(state.isEmpty());
    }

    @Test
    void linesExpireAndFadeOut() {
        KillFeedState state = new KillFeedState();
        state.apply(new KillFeedUpdate(false, List.of(entry(1, "Алиса", "AK-47", "Боб"))), 0L);
        KillFeedState.Line line = state.lines().get(0);

        assertEquals(1.0F, KillFeedState.alpha(line, 0L));
        assertEquals(1.0F, KillFeedState.alpha(line, KillFeedState.LIFETIME_MS - KillFeedState.FADE_OUT_MS));
        float fading = KillFeedState.alpha(line, KillFeedState.LIFETIME_MS - KillFeedState.FADE_OUT_MS / 2);
        assertTrue(fading > 0.0F && fading < 1.0F, "expected partial alpha, got " + fading);
        assertEquals(0.0F, KillFeedState.alpha(line, KillFeedState.LIFETIME_MS));

        state.prune(KillFeedState.LIFETIME_MS + 1);
        assertTrue(state.isEmpty());
    }

    @Test
    void lineTextFollowsCsLayout() {
        assertEquals("Алиса [AK-47] Боб", KillFeedState.plainText(entry(1, "Алиса", "AK-47", "Боб")));
        // Unarmed kill and environment death degrade gracefully instead of printing empty brackets.
        assertEquals("Алиса [Без оружия] Боб", KillFeedState.plainText(entry(2, "Алиса", "Без оружия", "Боб")));
        assertEquals("Падение Боб", KillFeedState.plainText(entry(3, "Падение", "", "Боб")));
        assertFalse(KillFeedState.plainText(entry(3, "Падение", "", "Боб")).contains("[]"));
    }
}
