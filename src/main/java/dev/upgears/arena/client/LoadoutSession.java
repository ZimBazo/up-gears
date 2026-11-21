package dev.upgears.arena.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Client-side state of the spawn loadout menu: which weapons are offered, which tab is open, which
 * card the cursor is on and what the player already picked.
 *
 * <p>Deliberately free of Minecraft and of the UI library, so all of the navigation quirks (tab
 * changes, wrapping, shrinking lists, a selection arriving from the server) are unit-testable.</p>
 *
 * <p>The session is a mirror, never a decision maker: only {@link #apply} changes whether the menu is
 * on screen, and the server owns that flag. The local countdown is advisory and can never close the
 * menu on its own, so a lost or early packet cannot hide a menu the server still considers open.</p>
 */
public final class LoadoutSession {
    /**
     * Cards a PageUp/PageDown jumps over: one screenful of the grid, so a full tab is reachable in a
     * few presses. A page never wraps; it only ever moves the cursor inside the open tab.
     */
    public static final int PAGE_STEP = 10;

    /** One offered loadout as the menu needs it; the server sends the same data over the network. */
    /**
     * One offered loadout. {@code nameKey} and {@code ammoKey} are translation keys from the gun packs, so
     * the display strings are resolved at render time on the client.
     */
    public record Item(String id, String nameKey, String category, String ammoKey, int magazine,
                       String fireModes) {}

    private boolean active;
    /** Id of the server window this session mirrors; states for older windows are ignored. */
    private long window;
    private List<Item> items = List.of();
    private String selectedId = "";
    private int secondsRemaining;
    private String activeTab = "";
    private int cursor;

    public boolean active() { return active; }

    /** Id of the menu window currently mirrored, or the last one that was shown. */
    public long window() { return window; }

    /** Advisory countdown; the server's close is the only thing that actually hides the menu. */
    public int secondsRemaining() { return secondsRemaining; }

    public String selectedId() { return selectedId; }

    public boolean isSelected(String id) { return id != null && !id.isEmpty() && id.equals(selectedId); }

    public List<Item> items() { return items; }

    /** Tabs that actually contain weapons, in {@link dev.upgears.arena.game.LoadoutCategory#ORDER}. */
    public List<String> tabs() {
        Map<String, Boolean> present = new LinkedHashMap<>();
        for (Item item : items) present.putIfAbsent(item.category(), Boolean.TRUE);
        List<String> tabs = new ArrayList<>(present.keySet());
        tabs.sort(java.util.Comparator.comparingInt(dev.upgears.arena.game.LoadoutCategory::sortIndex));
        return tabs;
    }

    public String activeTab() { return activeTab; }

    /** Opens a tab and puts the cursor on its first card; ignored if the tab holds no weapons. */
    public boolean showTab(String tab) {
        if (tab == null || tab.equals(activeTab)) return false;
        if (!tabs().contains(tab)) return false;
        activeTab = tab;
        cursor = 0;
        return true;
    }

    /** Switches to the next/previous tab and puts the cursor on its first card. */
    public boolean moveTab(int delta) {
        List<String> tabs = tabs();
        if (tabs.size() < 2) return false;
        int index = tabs.indexOf(activeTab);
        if (index < 0) index = 0;
        String next = tabs.get(Math.floorMod(index + delta, tabs.size()));
        if (next.equals(activeTab)) return false;
        activeTab = next;
        cursor = 0;
        return true;
    }

    /** Cards of the open tab, in the order the server sent them. */
    public List<Item> visible() {
        if (activeTab.isEmpty()) return items;
        List<Item> visible = new ArrayList<>();
        for (Item item : items) {
            if (item.category().equals(activeTab)) visible.add(item);
        }
        return visible;
    }

    public int cursor() { return cursor; }

    public Item cursorItem() {
        List<Item> visible = visible();
        if (visible.isEmpty()) return null;
        return visible.get(Math.max(0, Math.min(cursor, visible.size() - 1)));
    }

    /** Moves the cursor inside the open tab, wrapping at both ends. */
    public boolean moveCursor(int delta) {
        int size = visible().size();
        if (size == 0) return false;
        int next = Math.floorMod(cursor + delta, size);
        if (next == cursor) return false;
        cursor = next;
        return true;
    }

    /** Moves the cursor to an absolute card index, clamped to the open tab. */
    public boolean setCursor(int index) {
        int size = visible().size();
        if (size == 0) return false;
        int next = Math.max(0, Math.min(index, size - 1));
        if (next == cursor) return false;
        cursor = next;
        return true;
    }

    /**
     * Jumps the cursor by one {@link #PAGE_STEP} page inside the open tab, clamped at both ends.
     *
     * <p>Clamping rather than wrapping is deliberate: the ends of a tab are the places the player
     * wants to reach quickly, so a page press there must not throw the cursor back to the other end.
     * The tab is never touched, so paging is a pure cursor move.</p>
     */
    public boolean pageCursor(int direction) {
        if (direction == 0) return false;
        if (visible().isEmpty()) return false;
        return setCursor(cursor + direction * PAGE_STEP);
    }

    /**
     * Zero-based cursor index a digit quick-pick digit refers to, or -1 when the digit picks nothing.
     * Digits outside 1..9 (including 0, which is not a slot on the grid) have no card.
     */
    public static int quickPickIndex(int digit) {
        return digit >= 1 && digit <= 9 ? digit - 1 : -1;
    }

    /**
     * Digit quick-pick: puts the cursor on the Nth visible card of the open tab and returns that card,
     * so the caller confirms exactly the pick Enter would send from there.
     *
     * <p>A digit past the end of the tab, a digit outside 1..9 and an empty tab return {@code null} and
     * leave the cursor, the tab and the selection untouched.</p>
     */
    public Item quickPick(int digit) {
        int index = quickPickIndex(digit);
        if (index < 0) return null;
        List<Item> visible = visible();
        if (index >= visible.size()) return null;
        cursor = index;
        return visible.get(index);
    }

    /** Index of a card id inside the open tab, or -1 when it is not there. */
    public int indexOf(String id) {
        List<Item> visible = visible();
        for (int index = 0; index < visible.size(); index++) {
            if (visible.get(index).id().equals(id)) return index;
        }
        return -1;
    }

    /**
     * Applies one authoritative state from the server and returns whether anything changed.
     *
     * <p>{@code windowId} orders the states of a single menu: the server hands out strictly
     * increasing ids, so a state that arrives late for an older window (a countdown from the previous
     * spawn, or its close) is dropped instead of shortening or hiding the current window.</p>
     *
     * <p>Within one window the same state is re-sent every second, which only refreshes the countdown
     * and the selection: the tab and the cursor stay exactly where the player left them. An empty
     * catalogue means "the offered guns did not change" and keeps the current list.</p>
     */
    public boolean apply(long windowId, boolean active, List<Item> offered, String selected, int seconds) {
        if (windowId < window) return false;
        if (!active) {
            boolean wasOpen = this.active;
            deactivate();
            window = windowId;
            return wasOpen;
        }
        if (this.active && windowId == window) {
            refresh(offered, selected, seconds);
            return true;
        }
        if (windowId == window) {
            // This window was already closed; a late refresh must not bring the menu back.
            return false;
        }
        open(windowId, offered, selected, seconds);
        return true;
    }

    /**
     * Opens a fresh window with this state. Convenience for callers that do not track window ids;
     * the id is advanced past the current one so an older state can still not override it.
     */
    public boolean activate(List<Item> offered, String selected, int seconds) {
        return apply(window + 1L, true, offered, selected, seconds);
    }

    /** Refreshes the countdown and selection of the open window without touching tab and cursor. */
    public void update(String selected, int seconds) {
        refresh(List.of(), selected, seconds);
    }

    private void open(long windowId, List<Item> offered, String selected, int seconds) {
        Item previous = cursorItem();
        String previousId = previous == null ? "" : previous.id();
        List<Item> next = List.copyOf(offered);
        String nextSelected = selected == null ? "" : selected;
        // A plain re-sync of the very same menu must not move the player's tab or cursor.
        boolean sameMenu = active && next.equals(items) && nextSelected.equals(selectedId);
        window = windowId;
        items = next;
        selectedId = nextSelected;
        secondsRemaining = Math.max(0, seconds);
        active = true;
        if (sameMenu) return;
        List<String> available = tabs();
        if (!available.contains(activeTab)) activeTab = available.isEmpty() ? "" : available.get(0);
        // A pick that already exists opens on its own tab, so the player sees what they carry.
        String focusId = selectedId.isEmpty() ? previousId : selectedId;
        if (!focusId.isEmpty()) {
            for (Item item : items) {
                if (item.id().equals(focusId)) {
                    activeTab = item.category();
                    break;
                }
            }
        }
        // Keep the cursor on the same weapon if it is still offered, otherwise on the first card.
        int restored = focusId.isEmpty() ? -1 : indexOf(focusId);
        cursor = restored >= 0 ? restored : 0;
    }

    private void refresh(List<Item> offered, String selected, int seconds) {
        if (offered != null && !offered.isEmpty()) {
            List<Item> next = List.copyOf(offered);
            if (!next.equals(items)) {
                items = next;
                List<String> available = tabs();
                if (!available.contains(activeTab)) activeTab = available.isEmpty() ? "" : available.get(0);
                cursor = Math.max(0, Math.min(cursor, Math.max(0, visible().size() - 1)));
            }
        }
        selectedId = selected == null ? "" : selected;
        secondsRemaining = Math.max(0, seconds);
    }

    /** Closes the menu; only the server's closed state (or leaving the world) does this. */
    public void deactivate() {
        active = false;
        secondsRemaining = 0;
        cursor = 0;
    }

    /** Forgets everything, including the window id; used when the client leaves the world. */
    public void reset() {
        deactivate();
        window = 0L;
        items = List.of();
        selectedId = "";
        activeTab = "";
    }

    /**
     * One advisory countdown tick. It never closes the menu: the server ends the window and says so,
     * so wall-clock drift or a stale countdown can only make the number a little wrong, never hide a
     * menu that is still open server-side.
     */
    public void tickSecond() {
        if (!active) return;
        if (secondsRemaining > 0) secondsRemaining--;
    }
}
