package dev.upgears.arena.command;

import dev.upgears.arena.game.TeamSide;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ArenaCommandsTest {

    @Test
    void parseEnglishTeams() {
        assertEquals(TeamSide.BLUE, ArenaCommands.parseTeam("blue"));
        assertEquals(TeamSide.RED, ArenaCommands.parseTeam("red"));
        assertEquals(TeamSide.RED, ArenaCommands.parseTeam("RED"));
    }

    @Test
    void parseRussianTeams() {
        assertEquals(TeamSide.BLUE, ArenaCommands.parseTeam("синяя"));
        assertEquals(TeamSide.BLUE, ArenaCommands.parseTeam("синий"));
        assertEquals(TeamSide.RED, ArenaCommands.parseTeam("красная"));
        assertEquals(TeamSide.RED, ArenaCommands.parseTeam("красный"));
    }

    @Test
    void rejectUnknownTeam() {
        assertThrows(IllegalArgumentException.class, () -> ArenaCommands.parseTeam("green"));
    }
}
