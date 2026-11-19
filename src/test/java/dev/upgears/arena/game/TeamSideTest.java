package dev.upgears.arena.game;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class TeamSideTest {

    @Test
    void opponentIsTheOtherTeam() {
        assertEquals(TeamSide.RED, TeamSide.BLUE.opponent());
        assertEquals(TeamSide.BLUE, TeamSide.RED.opponent());
    }

    @Test
    void idsAreStable() {
        assertEquals("blue", TeamSide.BLUE.id());
        assertEquals("red", TeamSide.RED.id());
        assertNotEquals(TeamSide.BLUE.id(), TeamSide.RED.id());
    }
}
