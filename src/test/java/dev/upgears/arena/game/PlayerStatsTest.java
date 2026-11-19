package dev.upgears.arena.game;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlayerStatsTest {

    @Test
    void countersIncrementAndReset() {
        PlayerStats stats = new PlayerStats();
        assertEquals(0, stats.kills());
        assertEquals(0, stats.deaths());
        assertEquals(0, stats.assists());

        stats.addKill();
        stats.addKill();
        stats.addDeath();
        stats.addAssist();

        assertEquals(2, stats.kills());
        assertEquals(1, stats.deaths());
        assertEquals(1, stats.assists());

        stats.reset();

        assertEquals(0, stats.kills());
        assertEquals(0, stats.deaths());
        assertEquals(0, stats.assists());
    }
}
