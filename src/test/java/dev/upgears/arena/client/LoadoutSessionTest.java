package dev.upgears.arena.client;

import dev.upgears.arena.game.LoadoutCategory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadoutSessionTest {
    private static LoadoutSession.Item item(String id, String category) {
        return new LoadoutSession.Item(id, id, category, "tacz.ammo.9mm.name", 15, "semi");
    }

    private static final List<LoadoutSession.Item> CATALOGUE = List.of(
            item("ak47", LoadoutCategory.RIFLE),
            item("glock_17", LoadoutCategory.PISTOL),
            item("m4a1", LoadoutCategory.RIFLE),
            item("ump45", LoadoutCategory.SMG),
            item("deagle", LoadoutCategory.PISTOL));

    private static List<LoadoutSession.Item> rifles(int count) {
        List<LoadoutSession.Item> items = new java.util.ArrayList<>(count);
        for (int index = 0; index < count; index++) items.add(item("rifle_" + index, LoadoutCategory.RIFLE));
        return items;
    }

    @Test
    void tabsAreOrderedByCategoryAndSkipEmptyOnes() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        assertEquals(List.of(LoadoutCategory.PISTOL, LoadoutCategory.RIFLE, LoadoutCategory.SMG), session.tabs());
        assertEquals(LoadoutCategory.PISTOL, session.activeTab());
    }

    @Test
    void visibleOnlyContainsTheOpenTab() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        assertEquals(List.of("glock_17", "deagle"), session.visible().stream().map(LoadoutSession.Item::id).toList());
        session.showTab(LoadoutCategory.RIFLE);
        assertEquals(List.of("ak47", "m4a1"), session.visible().stream().map(LoadoutSession.Item::id).toList());
        assertEquals("ak47", session.cursorItem().id());
    }

    @Test
    void cursorWrapsInsideTheOpenTab() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        assertTrue(session.moveCursor(-1));
        assertEquals("deagle", session.cursorItem().id());
        assertTrue(session.moveCursor(1));
        assertEquals("glock_17", session.cursorItem().id());
    }

    @Test
    void tabsAreSwitchedWithWrapAround() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        assertTrue(session.moveTab(1));
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals("ak47", session.cursorItem().id());
        assertTrue(session.moveTab(-1));
        assertEquals(LoadoutCategory.PISTOL, session.activeTab());
        assertTrue(session.moveTab(-1));
        assertEquals(LoadoutCategory.SMG, session.activeTab());
        assertEquals("ump45", session.cursorItem().id());
    }

    @Test
    void singleTabCannotBeSwitched() {
        LoadoutSession session = new LoadoutSession();
        session.activate(List.of(item("ak47", LoadoutCategory.RIFLE)), "", 8);
        assertFalse(session.moveTab(1));
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
    }

    @Test
    void unknownTabIsIgnored() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        assertFalse(session.showTab(LoadoutCategory.SHOTGUN));
        assertFalse(session.showTab(null));
        assertEquals(LoadoutCategory.PISTOL, session.activeTab());
    }

    @Test
    void selectingOnTheServerKeepsTheCursorOnThePickedWeapon() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "ump45", 8);
        assertTrue(session.isSelected("ump45"));
        assertEquals(LoadoutCategory.SMG, session.activeTab());
        assertEquals("ump45", session.cursorItem().id());
    }

    @Test
    void reactivatingKeepsTheTabAndTracksTheSameWeapon() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        session.showTab(LoadoutCategory.RIFLE);
        session.moveCursor(1);
        session.activate(CATALOGUE, "", 8);
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals("m4a1", session.cursorItem().id());
    }

    @Test
    void countdownNeverClosesTheMenuByItself() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 2);
        session.tickSecond();
        assertTrue(session.active());
        assertEquals(1, session.secondsRemaining());
        session.tickSecond();
        session.tickSecond();
        session.tickSecond();
        // The server owns the window: a drifting wall-clock countdown may reach zero, but it must
        // never hide a menu the server still considers open.
        assertTrue(session.active());
        assertEquals(0, session.secondsRemaining());
    }

    @Test
    void serverCloseClosesTheMenuEvenWithAPick() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "ak47", 8);
        assertTrue(session.apply(session.window(), false, List.of(), "ak47", 0));
        assertFalse(session.active());
        assertEquals(0, session.secondsRemaining());
    }

    @Test
    void refreshingTheSameWindowKeepsTabAndCursor() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        session.showTab(LoadoutCategory.RIFLE);
        session.moveCursor(1);
        assertEquals("m4a1", session.cursorItem().id());

        // The periodic refresh carries no catalogue and must not move the player around.
        assertTrue(session.apply(session.window(), true, List.of(), "", 5));
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals("m4a1", session.cursorItem().id());
        assertEquals(5, session.secondsRemaining());
        assertEquals(CATALOGUE, session.items());
    }

    @Test
    void reactivatingWithTheSameStateKeepsTabAndCursor() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        session.showTab(LoadoutCategory.SMG);
        // Same catalogue and selection, but a new window id (a full re-sync, e.g. after a login).
        session.apply(session.window() + 1L, true, CATALOGUE, "", 8);
        assertEquals(LoadoutCategory.SMG, session.activeTab());
        assertEquals("ump45", session.cursorItem().id());
    }

    @Test
    void staleStateFromAnOlderWindowCannotShortenTheWindow() {
        LoadoutSession session = new LoadoutSession();
        session.apply(20L, true, CATALOGUE, "", 8);
        // A late state from the previous spawn (window 19, one second left) must be ignored.
        assertFalse(session.apply(19L, true, CATALOGUE, "", 1));
        assertTrue(session.active());
        assertEquals(8, session.secondsRemaining());
    }

    @Test
    void staleCloseFromAnOlderWindowCannotHideTheMenu() {
        LoadoutSession session = new LoadoutSession();
        session.apply(20L, true, CATALOGUE, "", 8);
        assertFalse(session.apply(19L, false, List.of(), "", 0));
        assertTrue(session.active());
    }

    @Test
    void aNewWindowRestartsTheCountdown() {
        LoadoutSession session = new LoadoutSession();
        session.apply(20L, true, CATALOGUE, "", 2);
        session.tickSecond();
        session.tickSecond();
        assertEquals(0, session.secondsRemaining());
        // Next spawn: a newer window with a full countdown is accepted again.
        assertTrue(session.apply(21L, true, CATALOGUE, "", 8));
        assertTrue(session.active());
        assertEquals(8, session.secondsRemaining());
    }

    @Test
    void aLateRefreshCannotReopenAClosedWindow() {
        LoadoutSession session = new LoadoutSession();
        session.apply(3L, true, CATALOGUE, "", 8);
        session.apply(4L, false, List.of(), "", 0);
        assertFalse(session.active());
        // A refresh for the closed window (3) is stale twice over; a refresh for the close (4) is too.
        assertFalse(session.apply(3L, true, List.of(), "", 6));
        assertFalse(session.apply(4L, true, List.of(), "", 6));
        assertFalse(session.active());
    }

    @Test
    void resetForgetsTheWindowSoTheNextServerWindowIsAccepted() {
        LoadoutSession session = new LoadoutSession();
        session.apply(7L, true, CATALOGUE, "", 8);
        session.reset();
        assertFalse(session.active());
        assertEquals(0L, session.window());
        assertTrue(session.apply(1L, true, CATALOGUE, "", 8));
        assertTrue(session.active());
    }

    @Test
    void emptyCatalogueHasNoCursor() {
        LoadoutSession session = new LoadoutSession();
        session.activate(List.of(), "", 8);
        assertNull(session.cursorItem());
        assertTrue(session.tabs().isEmpty());
        assertFalse(session.moveCursor(1));
    }

    @Test
    void digitQuickPickMapsToTheNthVisibleCard() {
        assertEquals(0, LoadoutSession.quickPickIndex(1));
        assertEquals(8, LoadoutSession.quickPickIndex(9));
        assertEquals(-1, LoadoutSession.quickPickIndex(0));
        assertEquals(-1, LoadoutSession.quickPickIndex(10));

        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        // Pistol tab holds glock_17, deagle - the digit counts cards of this tab only, 1-based.
        LoadoutSession.Item first = session.quickPick(1);
        assertEquals("glock_17", first.id());
        assertEquals(0, session.cursor());
        LoadoutSession.Item second = session.quickPick(2);
        assertEquals("deagle", second.id());
        assertEquals(1, session.cursor());
        // The digit names the same card whatever the cursor was on, and keeps the tab.
        assertEquals("glock_17", session.quickPick(1).id());
        assertEquals(LoadoutCategory.PISTOL, session.activeTab());
    }

    @Test
    void digitQuickPickBeyondTheTabChangesNothing() {
        LoadoutSession session = new LoadoutSession();
        session.activate(CATALOGUE, "", 8);
        assertTrue(session.moveCursor(1));
        assertEquals("deagle", session.cursorItem().id());
        // The pistol tab has two cards, so every digit from 3 up is out of range.
        assertNull(session.quickPick(3));
        assertNull(session.quickPick(9));
        assertEquals(1, session.cursor());
        assertEquals("deagle", session.cursorItem().id());
        assertEquals(LoadoutCategory.PISTOL, session.activeTab());
        assertNull(session.quickPick(0));
        assertEquals(1, session.cursor());
    }

    @Test
    void digitQuickPickOnAnEmptyTabIsANoOp() {
        LoadoutSession session = new LoadoutSession();
        session.activate(List.of(), "", 8);
        assertNull(session.quickPick(1));
        assertNull(session.cursorItem());
        assertTrue(session.tabs().isEmpty());

        // A picker that was never opened has no cards either.
        LoadoutSession closed = new LoadoutSession();
        assertNull(closed.quickPick(2));
        assertEquals(0, closed.cursor());
    }

    @Test
    void pageStepClampsAtBothEnds() {
        LoadoutSession session = new LoadoutSession();
        session.activate(rifles(25), "rifle_0", 8);
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals(0, session.cursor());
        assertTrue(session.pageCursor(1));
        assertEquals(LoadoutSession.PAGE_STEP, session.cursor());
        assertTrue(session.pageCursor(1));
        assertEquals(2 * LoadoutSession.PAGE_STEP, session.cursor());
        // A third page would land past the last card, so it clamps instead of wrapping.
        assertTrue(session.pageCursor(1));
        assertEquals(24, session.cursor());
        assertFalse(session.pageCursor(1));
        assertEquals(24, session.cursor());
        assertEquals("rifle_24", session.cursorItem().id());

        assertTrue(session.pageCursor(-1));
        assertEquals(24 - LoadoutSession.PAGE_STEP, session.cursor());
        assertTrue(session.pageCursor(-1));
        assertTrue(session.pageCursor(-1));
        assertEquals(0, session.cursor());
        assertEquals("rifle_0", session.cursorItem().id());
        // PageUp on the first card stays there instead of rolling over to the end.
        assertFalse(session.pageCursor(-1));
        assertEquals(0, session.cursor());
    }

    @Test
    void pageStepDoesNotChangeTheTab() {
        List<LoadoutSession.Item> catalogue = new java.util.ArrayList<>(rifles(25));
        catalogue.add(item("glock_17", LoadoutCategory.PISTOL));
        catalogue.add(item("ump45", LoadoutCategory.SMG));
        LoadoutSession session = new LoadoutSession();
        session.activate(catalogue, "rifle_0", 8);
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());

        session.pageCursor(1);
        session.pageCursor(1);
        session.pageCursor(1);
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals(24, session.cursor());
        // Neither end of the tab rolls over into a neighbouring category.
        assertFalse(session.pageCursor(1));
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals("rifle_24", session.cursorItem().id());
        while (session.pageCursor(-1)) {
            // Walk back a page at a time; the SMG and pistol tabs must stay out of reach.
        }
        assertEquals(0, session.cursor());
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
        assertEquals(25, session.visible().size());
    }

    @Test
    void pageStepOnASingleCardTabIsANoOp() {
        LoadoutSession session = new LoadoutSession();
        session.activate(List.of(item("ak47", LoadoutCategory.RIFLE)), "", 8);
        assertFalse(session.pageCursor(1));
        assertFalse(session.pageCursor(-1));
        assertEquals(0, session.cursor());
        assertEquals("ak47", session.cursorItem().id());
        assertEquals(LoadoutCategory.RIFLE, session.activeTab());
    }

    @Test
    void categoryNormalisationHandlesGunDataNames() {
        assertEquals(LoadoutCategory.RIFLE, LoadoutCategory.normalize("Assault Rifle"));
        assertEquals(LoadoutCategory.SMG, LoadoutCategory.normalize("submachine_gun"));
        assertEquals(LoadoutCategory.DMR, LoadoutCategory.normalize("DMR"));
        assertEquals(LoadoutCategory.SHOTGUN, LoadoutCategory.normalize("shotgun"));
        assertEquals(LoadoutCategory.MG, LoadoutCategory.normalize("MG"));
        assertEquals(LoadoutCategory.RPG, LoadoutCategory.normalize("grenade_launcher"));
        assertEquals(LoadoutCategory.PISTOL, LoadoutCategory.normalize("revolver"));
        assertEquals(LoadoutCategory.SNIPER, LoadoutCategory.normalize("bolt_action"));
        assertEquals(LoadoutCategory.OTHER, LoadoutCategory.normalize(null));
        assertEquals(LoadoutCategory.OTHER, LoadoutCategory.normalize("melee"));
        assertEquals(LoadoutCategory.RIFLE, LoadoutCategory.normalize("RIFLE"));
    }
}
