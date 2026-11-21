package dev.upgears.arena.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Geometry tests for the hand-drawn loadout menu.
 *
 * <p>The reference screen is 800x600, which produces a 720x528 panel at (40, 36), an inner content box at
 * (52, 48) sized 696x504, a 20 px header, a single 18 px tab row, a 430 px tall grid viewport, an 8 px gap
 * above the footer and the footer at y=538.</p>
 */
class LoadoutLayoutTest {
    private static final int SCREEN_WIDTH = 800;
    private static final int SCREEN_HEIGHT = 600;

    private static final int INNER_X = 52;
    private static final int INNER_WIDTH = 696;
    private static final int STRIP_Y = 74;
    private static final int VIEWPORT_Y = 100;
    private static final int VIEWPORT_HEIGHT = 430;

    private static LoadoutLayout layout(int cardCount) {
        return new LoadoutLayout(SCREEN_WIDTH, SCREEN_HEIGHT, new int[] {60}, cardCount);
    }

    private static LoadoutLayout layout(int screenWidth, int screenHeight, int cardCount) {
        return new LoadoutLayout(screenWidth, screenHeight, new int[] {60}, cardCount);
    }

    @Test
    void panelIsCentredAndInsideTheScreen() {
        LoadoutLayout layout = layout(0);
        LoadoutLayout.Rect panel = layout.panel();

        assertEquals(720, panel.width(), "0.92 * 800 clamped to the 720 px maximum");
        assertEquals(528, panel.height(), "0.88 * 600 clamped to the 640 px maximum");
        assertEquals(40, panel.x(), "panel is horizontally centred");
        assertEquals(36, panel.y(), "panel is vertically centred");
        assertEquals(SCREEN_WIDTH - panel.right(), panel.x(), "left and right margins match");
        assertEquals(SCREEN_HEIGHT - panel.bottom(), panel.y(), "top and bottom margins match");
        assertTrue(panel.contains(panel.x(), panel.y()), "panel contains its own top-left corner");
        assertFalse(panel.contains(panel.right(), panel.y()), "the right edge is exclusive");
    }

    @Test
    void headerTabsGridAndFooterStackInsideThePanel() {
        LoadoutLayout layout = layout(0);

        assertEquals(INNER_X, layout.header().x(), "header starts inside the padding");
        assertEquals(48, layout.header().y());
        assertEquals(20, layout.header().height(), "the header hugs its title");
        assertEquals(68, layout.header().bottom());
        assertEquals(LoadoutLayout.HEADER_HEIGHT, layout.header().height());
        assertEquals(layout.header().bottom() + LoadoutLayout.HEADER_GAP, layout.tabStrip().y(),
                "the tab strip starts one gap below the header");
        assertEquals(layout.tabStrip().bottom() + LoadoutLayout.STRIP_GAP, layout.gridViewport().y(),
                "the grid starts one gap below the tab strip");
        assertEquals(layout.panel().bottom() - LoadoutLayout.PANEL_PADDING - LoadoutLayout.FOOTER_HEIGHT,
                layout.footer().y(), "the footer is the last row inside the panel padding");
        assertEquals(14, layout.footer().height());
        assertEquals(layout.gridViewport().y(),
                layout.footer().y() - LoadoutLayout.GRID_FOOTER_GAP - layout.gridViewport().height(),
                "the grid viewport ends one gap above the footer");
        assertEquals(VIEWPORT_Y, layout.gridViewport().y());
        assertEquals(VIEWPORT_HEIGHT, layout.gridViewport().height());
        // The panel padding is the only space around the content.
        assertEquals(layout.panel().x() + LoadoutLayout.PANEL_PADDING, layout.header().x());
        assertEquals(layout.panel().right() - LoadoutLayout.PANEL_PADDING, layout.footer().right());
        assertTrue(layout.panel().contains(layout.header().x(), layout.header().y()));
        assertTrue(layout.panel().contains(layout.footer().right() - 1, layout.footer().bottom() - 1));
    }

    @Test
    void columnsAndRowsForAKnownScreen() {
        // 690 px viewport (696 minus the 6 px scrollbar inset), 2 cards per row, 40 cards => 20 rows.
        LoadoutLayout layout = layout(40);

        assertEquals(2, layout.columns(), "the grid is always two columns wide");
        assertEquals((INNER_WIDTH - LoadoutLayout.SCROLLBAR_INSET - LoadoutLayout.CARD_GAP) / 2,
                layout.cardWidth(),
                "the two cards share the viewport width");
        assertEquals(6, layout.rows(), "430 px of viewport fits 6 rows of 58 + 6");
        assertEquals(20 * 58 + 19 * 6, layout.contentHeight(), "20 rows plus 19 vertical gaps");
        assertEquals(layout.contentHeight() - layout.gridViewport().height(), layout.maxScroll());
        assertEquals(844, layout.maxScroll());
        assertEquals(INNER_WIDTH - LoadoutLayout.SCROLLBAR_INSET, layout.gridViewport().width(),
                "the scrollbar inset only exists while something scrolls");
    }

    @Test
    void twoColumnsFillTheViewport() {
        // 570x392 produces a 524 px panel with a 500 px inner width, 494 px once the scrollbar is shown.
        LoadoutLayout layout = layout(570, 392, 100);

        assertEquals(2, layout.columns(), "two columns on a wide screen");
        assertEquals(500 - LoadoutLayout.SCROLLBAR_INSET, layout.gridViewport().width());
        assertEquals((layout.gridViewport().width() - LoadoutLayout.CARD_GAP) / 2, layout.cardWidth(),
                "cardWidth == (viewportWidth - CARD_GAP) / 2");
        assertEquals(244, layout.cardWidth());
        assertTrue(layout.cardWidth() <= layout.gridViewport().width(), "a card never overflows the viewport");
        assertTrue(2 * layout.cardWidth() + LoadoutLayout.CARD_GAP <= layout.gridViewport().width(),
                "both cards plus the gap fit the viewport");
        assertTrue(layout.gridViewport().width() - (2 * layout.cardWidth() + LoadoutLayout.CARD_GAP)
                < LoadoutLayout.CARD_GAP, "the leftover space is narrower than one gap");
        assertEquals(layout.cardWidth() + LoadoutLayout.CARD_GAP, layout.card(1).x() - layout.card(0).x(),
                "neighbouring cards are one card plus one gap apart");

        // Without a scrollbar the viewport is wider, so the two cards are wider as well.
        LoadoutLayout fitting = layout(570, 392, 0);
        assertEquals(2, fitting.columns());
        assertEquals(500, fitting.gridViewport().width(), "no inset without a scrollbar");
        assertEquals((500 - LoadoutLayout.CARD_GAP) / 2, fitting.cardWidth());
        assertEquals(247, fitting.cardWidth());
    }

    @Test
    void firstAndLastCardPositions() {
        LoadoutLayout layout = layout(40);

        LoadoutLayout.Rect first = layout.card(0);
        assertEquals(INNER_X, first.x());
        assertEquals(VIEWPORT_Y, first.y());
        assertEquals(layout.cardWidth(), first.width());
        assertEquals(LoadoutLayout.CARD_HEIGHT, first.height());

        LoadoutLayout.Rect second = layout.card(1);
        assertEquals(first.right() + LoadoutLayout.CARD_GAP, second.x());
        assertEquals(first.y(), second.y(), "cards 0 and 1 share a row");
        assertEquals(layout.gridViewport().right(), second.right(),
                "the second card ends at the right edge of the viewport");

        // Card 39 is the last one: row 19, column 1.
        LoadoutLayout.Rect last = layout.card(39);
        assertEquals(INNER_X + layout.cardWidth() + LoadoutLayout.CARD_GAP, last.x());
        assertEquals(VIEWPORT_Y + 19 * (LoadoutLayout.CARD_HEIGHT + LoadoutLayout.CARD_GAP), last.y());
        assertFalse(last.contains(last.right(), last.y()), "card edges are half-open");
        // Unscrolled, the last row hangs below the viewport; scrolled to the end it lands on the footer.
        assertEquals(layout.gridViewport().y() + layout.contentHeight(), last.bottom());
        layout.setScroll(layout.maxScroll());
        assertEquals(layout.footer().y() - LoadoutLayout.GRID_FOOTER_GAP, layout.card(39).bottom(),
                "the last row ends one gap above the footer at maxScroll");
    }

    @Test
    void cardAtFindsCardsAndRejectsGapsAndJunk() {
        LoadoutLayout layout = layout(40);

        assertEquals(0, layout.cardAt(INNER_X + 1, VIEWPORT_Y + 1));
        assertEquals(1, layout.cardAt(layout.card(1).x() + 10, layout.card(1).y() + 10));

        // Between card 0 and card 1 horizontally.
        int gapX = INNER_X + layout.cardWidth() + 2;
        assertEquals(-1, layout.cardAt(gapX, VIEWPORT_Y + 10), "the 6 px horizontal gap belongs to no card");
        // Between row 0 and row 1 vertically.
        int gapY = VIEWPORT_Y + LoadoutLayout.CARD_HEIGHT + 2;
        assertEquals(-1, layout.cardAt(INNER_X + 10, gapY), "the 6 px vertical gap belongs to no card");

        assertEquals(-1, layout.cardAt(INNER_X - 1, VIEWPORT_Y + 10), "left of the viewport");
        assertEquals(-1, layout.cardAt(INNER_X + 10, VIEWPORT_Y - 1), "above the viewport");
        assertEquals(-1, layout.cardAt(INNER_X + 10, layout.footer().y()), "below the viewport");
        // The bottom-right corner of the grid is inside the viewport: for 40 cards it lands on row 6,
        // column 1, and on a short grid it is past the last row.
        assertEquals(13, layout.cardAt(layout.gridViewport().right() - 1,
                layout.gridViewport().bottom() - 1));
        LoadoutLayout shortGrid = layout(4);
        assertEquals(-1, shortGrid.cardAt(shortGrid.gridViewport().right() - 1,
                shortGrid.gridViewport().bottom() - 1), "past the last card row");
        // Far outside the screen.
        assertEquals(-1, layout.cardAt(-500, -500));
    }

    @Test
    void scrollClampsAtBothEnds() {
        LoadoutLayout layout = layout(40);
        assertEquals(844, layout.maxScroll());

        layout.setScroll(1000);
        assertEquals(844, layout.scroll(), "scrolling too far is clamped to maxScroll");
        layout.setScroll(-20);
        assertEquals(0, layout.scroll(), "scrolling above the top is clamped to 0");

        layout.setScroll(30);
        assertEquals(30, layout.scroll());
        layout.scrollBy(1000);
        assertEquals(844, layout.scroll());
        layout.scrollBy(-1000);
        assertEquals(0, layout.scroll());
    }

    @Test
    void scrollByNegativeDeltaNeverUnderflows() {
        LoadoutLayout layout = layout(40);
        layout.setScroll(5);
        layout.scrollBy(-10);
        assertEquals(0, layout.scroll());

        layout.setScroll(Integer.MAX_VALUE);
        layout.scrollBy(Integer.MAX_VALUE);
        assertEquals(844, layout.scroll(), "integer overflow must not wrap the offset");

        layout.setScroll(Integer.MIN_VALUE);
        assertEquals(0, layout.scroll(), "Integer.MIN_VALUE scrolls to the top, not past it");
        layout.setScroll(40);
        layout.scrollBy(-Integer.MAX_VALUE);
        assertEquals(0, layout.scroll());
    }

    @Test
    void scrollOffsetShiftsCardsAndMovesTheHitTest() {
        LoadoutLayout layout = layout(40);
        int maxScroll = layout.maxScroll();

        // Card 0 sits at the very top of the viewport, so only its lower part is reachable.
        layout.setScroll(maxScroll);
        assertEquals(VIEWPORT_Y - maxScroll, layout.card(0).y(), "card rects move by -scroll");
        assertEquals(-1, layout.cardAt(INNER_X + 10, VIEWPORT_Y - 20), "and can be fully above it");
        // 4 px into the viewport is maxScroll + 4 px into the content, which is a later row.
        int rowIntoContent = (maxScroll + 4) / (LoadoutLayout.CARD_HEIGHT + LoadoutLayout.CARD_GAP);
        assertEquals(2 * rowIntoContent, layout.cardAt(INNER_X + 10, VIEWPORT_Y + 4));
        LoadoutLayout.Rect last = layout.card(39);
        assertEquals(39, layout.cardAt(last.x() + 10, last.y() + 10));
        assertEquals(layout.footer().y() - LoadoutLayout.GRID_FOOTER_GAP, layout.card(39).bottom(),
                "after scrolling to the end the last row sits one gap above the footer");
    }

    @Test
    void ensureVisibleScrollsDownThenUp() {
        LoadoutLayout layout = layout(40);
        assertEquals(0, layout.scroll());

        // Card 39 is far below: align its bottom with the viewport bottom.
        layout.ensureVisible(39);
        assertEquals(844, layout.scroll());
        assertEquals(layout.gridViewport().bottom(), layout.card(39).bottom());
        assertEquals(layout.maxScroll(), layout.scroll(), "the last card is exactly at maxScroll");

        // Back up to the first card: align its top with the viewport top.
        layout.ensureVisible(0);
        assertEquals(0, layout.scroll());
        assertEquals(layout.gridViewport().y(), layout.card(0).y());

        // A card that is already fully visible does not move the grid.
        layout.setScroll(20);
        layout.ensureVisible(5);
        assertEquals(20, layout.scroll(), "no scroll when the card is already visible");
    }

    @Test
    void nothingScrollsWhenEverythingFits() {
        LoadoutLayout layout = layout(12);
        assertEquals(6 * 58 + 5 * 6, layout.contentHeight(), "12 cards at 2 per row are 6 rows");
        assertEquals(0, layout.maxScroll(), "6 rows fit the viewport");
        assertEquals((INNER_WIDTH - LoadoutLayout.CARD_GAP) / 2, layout.cardWidth(),
                "the widest viewport gives the widest cards");
        assertTrue(layout.scrollbarTrack().isEmpty(), "no scrollbar when nothing scrolls");
        assertTrue(layout.scrollbarThumb().isEmpty(), "no thumb when nothing scrolls");
        assertEquals(INNER_X, layout.gridViewport().x());
        assertEquals(INNER_WIDTH, layout.gridViewport().width(), "no inset reserved without a scrollbar");
        assertEquals(layout.panel().right() - LoadoutLayout.PANEL_PADDING, layout.gridViewport().right(),
                "the viewport reaches the panel's right inner edge when nothing scrolls");

        layout.setScroll(50);
        assertEquals(0, layout.scroll(), "a fitting grid cannot be scrolled");
        layout.ensureVisible(11);
        assertEquals(0, layout.scroll());
    }

    @Test
    void scrollbarFollowsTheViewport() {
        LoadoutLayout layout = layout(40);
        LoadoutLayout.Rect track = layout.scrollbarTrack();

        assertEquals(LoadoutLayout.SCROLLBAR_WIDTH, track.width());
        assertEquals(layout.panel().right() - LoadoutLayout.PANEL_PADDING, track.right(),
                "the track is flush with the panel's right inner edge");
        assertEquals(layout.gridViewport().y(), track.y());
        assertEquals(layout.gridViewport().height(), track.height());
        assertTrue(track.right() <= layout.gridViewport().x() || track.x() >= layout.gridViewport().right(),
                "the track never overlaps the grid");

        LoadoutLayout.Rect thumbAtTop = layout.scrollbarThumb();
        assertEquals(track.x(), thumbAtTop.x());
        assertEquals(track.width(), thumbAtTop.width());
        assertEquals(track.y(), thumbAtTop.y());
        assertTrue(thumbAtTop.height() >= LoadoutLayout.MIN_THUMB_HEIGHT);
        assertTrue(thumbAtTop.height() < track.height(), "a scrolling list leaves travel room");

        layout.setScroll(layout.maxScroll());
        LoadoutLayout.Rect thumbAtBottom = layout.scrollbarThumb();
        assertEquals(track.bottom(), thumbAtBottom.bottom(), "at maxScroll the thumb rests on the bottom");
        assertTrue(thumbAtBottom.y() > thumbAtTop.y());
    }

    @Test
    void thumbKeepsItsMinimumHeightOnVeryLongLists() {
        LoadoutLayout layout = layout(4000);
        LoadoutLayout.Rect track = layout.scrollbarTrack();
        LoadoutLayout.Rect thumb = layout.scrollbarThumb();

        assertTrue(layout.maxScroll() > 0);
        assertEquals(LoadoutLayout.MIN_THUMB_HEIGHT, thumb.height(),
                "a huge list still gets a grabable 12 px thumb");
        assertTrue(thumb.height() <= track.height());
        layout.setScroll(layout.maxScroll());
        assertEquals(track.bottom(), layout.scrollbarThumb().bottom());
    }

    @Test
    void tabsWrapOntoASecondRow() {
        LoadoutLayout layout = new LoadoutLayout(SCREEN_WIDTH, SCREEN_HEIGHT,
                new int[] {300, 300, 300}, 0);

        assertEquals(STRIP_Y, layout.tab(0).y());
        assertEquals(INNER_X, layout.tab(0).x());
        assertEquals(INNER_X + 300 + LoadoutLayout.TAB_GAP, layout.tab(1).x());
        assertEquals(STRIP_Y, layout.tab(1).y(), "tab 1 still fits the first row");

        assertEquals(INNER_X, layout.tab(2).x(), "tab 2 wraps back to the left edge");
        assertEquals(STRIP_Y + LoadoutLayout.TAB_HEIGHT + LoadoutLayout.TAB_GAP, layout.tab(2).y(),
                "tab 2 starts one tab row lower");
        assertEquals(2 * LoadoutLayout.TAB_HEIGHT + LoadoutLayout.TAB_GAP, layout.tabStrip().height(),
                "the strip grows with its rows");
        assertEquals(layout.tabStrip().bottom() + LoadoutLayout.STRIP_GAP, layout.gridViewport().y(),
                "the grid moves down with the strip");
        assertEquals(LoadoutLayout.TAB_HEIGHT, layout.tab(0).height());
        assertEquals(3, layout.tabCount());
    }

    @Test
    void tabAtMapsPointsToTabs() {
        LoadoutLayout layout = new LoadoutLayout(SCREEN_WIDTH, SCREEN_HEIGHT,
                new int[] {300, 300, 300}, 0);

        assertEquals(0, layout.tabAt(INNER_X + 10, STRIP_Y + 9));
        assertEquals(1, layout.tabAt(INNER_X + 300 + LoadoutLayout.TAB_GAP + 10, STRIP_Y + 9));
        assertEquals(2, layout.tabAt(INNER_X + 10, STRIP_Y + 22 + 9));
        // The 4 px gap between the first two tabs is nobody's.
        assertEquals(-1, layout.tabAt(INNER_X + 300 + 1, STRIP_Y + 9));
        // Above, below and beside the strip.
        assertEquals(-1, layout.tabAt(INNER_X + 10, STRIP_Y - 1));
        assertEquals(-1, layout.tabAt(INNER_X + 10, layout.tabStrip().bottom()));
        assertEquals(-1, layout.tabAt(INNER_X - 1, STRIP_Y + 9));
        assertEquals(-1, layout.tabAt(INNER_X + 500, STRIP_Y + 30));
        // Out-of-range tab rects are empty rather than an exception.
        assertTrue(layout.tab(3).isEmpty());
        assertTrue(layout.tab(-1).isEmpty());
        assertTrue(layout.tab(3).x() == 0 && layout.tab(3).width() == 0);
    }

    @Test
    void overwideTabIsClampedToTheStripWidth() {
        LoadoutLayout layout = new LoadoutLayout(SCREEN_WIDTH, SCREEN_HEIGHT,
                new int[] {10_000, 60}, 0);

        assertEquals(INNER_WIDTH, layout.tab(0).width(), "a tab never overflows the strip");
        assertEquals(INNER_X, layout.tab(0).x());
        assertEquals(INNER_X, layout.tab(1).x(), "the next tab starts on a fresh row");
        assertEquals(STRIP_Y + LoadoutLayout.TAB_HEIGHT + LoadoutLayout.TAB_GAP, layout.tab(1).y());
        assertEquals(INNER_WIDTH, layout.tabStrip().width());
    }

    @Test
    void tinyScreenStaysUsable() {
        LoadoutLayout layout = new LoadoutLayout(100, 80, new int[] {40, 40, 40}, 100);

        assertEquals(LoadoutLayout.MIN_PANEL_WIDTH, layout.panel().width());
        assertEquals(LoadoutLayout.MIN_PANEL_HEIGHT, layout.panel().height());
        assertTrue(layout.panel().x() < 0, "the minimum panel is wider than the screen");
        assertTrue(layout.columns() >= 1, "at least one column always exists");
        // The minimum panel is 320 px wide, so its 296 px content box still fits two minimum-width cards.
        assertEquals(2, layout.columns());
        assertTrue(layout.cardWidth() > 0, "cards keep a positive width");
        assertTrue(layout.cardWidth() <= layout.gridViewport().width());
        assertTrue(2 * layout.cardWidth() + LoadoutLayout.CARD_GAP <= layout.gridViewport().width(),
                "the cards fit the narrow viewport");
        assertTrue(layout.contentHeight() > 0);
        assertTrue(layout.maxScroll() > 0);
        assertEquals(LoadoutLayout.SCROLLBAR_WIDTH, layout.scrollbarTrack().width());
        assertEquals(0, layout.tabAt(layout.tab(0).x() + 1, layout.tab(0).y() + 1));

        layout.ensureVisible(99);
        assertEquals(layout.maxScroll(), layout.scroll());
        assertEquals(-1, layout.cardAt(-1000, -1000));
        assertEquals(99, layout.cardAt(layout.card(99).x() + 1, layout.card(99).y() + 1));
    }

    @Test
    void narrowViewportFallsBackToOneColumn() {
        int twoColumnThreshold = 2 * LoadoutLayout.MIN_CARD_WIDTH + LoadoutLayout.CARD_GAP;

        assertEquals(2, LoadoutLayout.columnsFor(twoColumnThreshold), "exactly enough for two cards");
        assertEquals(2, LoadoutLayout.columnsFor(INNER_WIDTH));
        assertEquals(1, LoadoutLayout.columnsFor(twoColumnThreshold - 1), "one pixel short of two cards");
        assertEquals(1, LoadoutLayout.columnsFor(200));
        assertEquals(1, LoadoutLayout.columnsFor(0));

        // A single column uses the whole viewport, and no width is ever negative.
        assertEquals(200, LoadoutLayout.cardWidthFor(200, 1));
        assertEquals(0, LoadoutLayout.cardWidthFor(0, 1), "a zero-width viewport has a zero-width card");
        assertEquals(0, LoadoutLayout.cardWidthFor(-50, 1), "a negative viewport is floored at zero");
        assertEquals(0, LoadoutLayout.cardWidthFor(5, 2), "no gap fits, so the width is floored at zero");
        assertEquals(0, LoadoutLayout.cardWidthFor(0, 2));
    }

    @Test
    void emptyInputsProduceASafeLayout() {
        LoadoutLayout layout = new LoadoutLayout(SCREEN_WIDTH, SCREEN_HEIGHT, new int[0], 0);

        assertEquals(0, layout.tabCount());
        assertEquals(0, layout.tabStrip().height(), "no tabs means no strip to draw");
        assertEquals(0, layout.contentHeight());
        assertEquals(0, layout.maxScroll());
        assertEquals(0, layout.scroll());
        assertTrue(layout.scrollbarTrack().isEmpty());
        assertTrue(layout.scrollbarThumb().isEmpty());
        assertTrue(layout.card(0).isEmpty(), "there are no cards");
        assertTrue(layout.card(-1).isEmpty());
        assertEquals(-1, layout.cardAt(layout.gridViewport().x() + 1, layout.gridViewport().y() + 1));
        assertEquals(-1, layout.tabAt(layout.tabStrip().x() + 1, layout.tabStrip().y() + 1));
        assertEquals(-1, layout.tabAt(0, 0));

        // None of these may throw or move the grid.
        layout.setScroll(100);
        layout.scrollBy(-100);
        layout.ensureVisible(0);
        layout.ensureVisible(-5);
        assertEquals(0, layout.scroll());
        // Zero cards still leave a usable, positive-sized grid viewport.
        assertTrue(layout.gridViewport().height() > 0);
        assertTrue(layout.gridViewport().width() > 0);
    }

    @Test
    void hugeScreenIsClampedToTheMaximumPanel() {
        LoadoutLayout layout = new LoadoutLayout(3840, 2160, new int[] {40}, 500);

        assertEquals(LoadoutLayout.MAX_PANEL_WIDTH, layout.panel().width());
        assertEquals(LoadoutLayout.MAX_PANEL_HEIGHT, layout.panel().height());
        assertEquals((3840 - 720) / 2, layout.panel().x());
        assertEquals((2160 - 640) / 2, layout.panel().y());
        assertTrue(layout.gridViewport().height() > 0);
        assertTrue(layout.columns() >= 1);
        assertEquals(-1, layout.cardAt(-5, -5));
        layout.ensureVisible(499);
        assertEquals(layout.maxScroll(), layout.scroll());
    }
}
