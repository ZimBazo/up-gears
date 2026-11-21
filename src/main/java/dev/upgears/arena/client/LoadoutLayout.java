package dev.upgears.arena.client;

/**
 * Pixel geometry for the hand-drawn loadout menu.
 *
 * <p>This class owns every rectangle the renderer draws and the mouse hit-tests against: the panel, the
 * header row, the wrapped tab strip, the scrolling card grid, the footer and the scrollbar. It contains
 * no Minecraft types on purpose, so the layout maths can be exercised by plain JUnit tests. All
 * coordinates are GUI pixels with the origin at the top-left of the screen (or window), and every
 * rectangle is half-open: {@code [x, right) x [y, bottom)}.</p>
 *
 * <p>Instances are mutable only in the scroll offset. The card grid is laid out in content coordinates and
 * shifted by {@code -scroll()} when a card rectangle is requested, so a card that is scrolled out of the
 * viewport still reports its (possibly negative) position.</p>
 *
 * <p>Construction never throws: zero tabs, zero cards, absurdly narrow or huge screens all produce a
 * degenerate but consistent layout. Not thread safe; create it on the render thread and keep it for the
 * lifetime of one screen.</p>
 */
public final class LoadoutLayout {
    /** Space between the panel edge and its content. */
    public static final int PANEL_PADDING = 12;
    /** Smallest panel width, regardless of the screen. */
    public static final int MIN_PANEL_WIDTH = 320;
    /** Largest panel width, regardless of the screen. */
    public static final int MAX_PANEL_WIDTH = 720;
    /** Smallest panel height, regardless of the screen. */
    public static final int MIN_PANEL_HEIGHT = 240;
    /** Largest panel height, regardless of the screen. */
    public static final int MAX_PANEL_HEIGHT = 640;

    /** Height of the header row (title and countdown). */
    public static final int HEADER_HEIGHT = 20;
    /** Gap between the header and the tab strip. */
    public static final int HEADER_GAP = 6;

    /** Height of a single category tab. */
    public static final int TAB_HEIGHT = 18;
    /** Horizontal gap between two tabs on the same row. */
    public static final int TAB_GAP = 4;
    /** Gap between the tab strip and the top of the card grid. */
    public static final int STRIP_GAP = 8;
    /** Gap between the bottom of the card grid and the footer row. */
    public static final int GRID_FOOTER_GAP = 8;

    /** Height of the footer row. */
    public static final int FOOTER_HEIGHT = 14;

    /** Smallest card width that still shows a usable card; below {@code 2 * MIN_CARD_WIDTH + CARD_GAP} the
     * grid drops to a single column. */
    public static final int MIN_CARD_WIDTH = 110;
    /** Height of a loadout card. */
    public static final int CARD_HEIGHT = 58;
    /** Gap between cards, both horizontally and vertically. */
    public static final int CARD_GAP = 6;

    /** Width of the scrollbar gutter. */
    public static final int SCROLLBAR_WIDTH = 3;
    /** Width reserved on the right of the grid viewport while the scrollbar is shown. */
    public static final int SCROLLBAR_INSET = 6;
    /** Smallest scrollbar thumb, so a huge list still shows a grabable thumb. */
    public static final int MIN_THUMB_HEIGHT = 12;

    private static final int ROW_PITCH = CARD_HEIGHT + CARD_GAP;

    /**
     * An axis-aligned rectangle in GUI pixels. Half-open on the right and bottom edges, so neighbouring
     * rectangles do not share pixels and hit tests are unambiguous.
     */
    public record Rect(int x, int y, int width, int height) {
        /** A rectangle that contains no point and draws nothing. */
        public static final Rect EMPTY = new Rect(0, 0, 0, 0);

        /** Exclusive right edge. */
        public int right() {
            return x + width;
        }

        /** Exclusive bottom edge. */
        public int bottom() {
            return y + height;
        }

        /** True when the point lies inside the half-open area. Zero-sized rectangles contain nothing. */
        public boolean contains(double px, double py) {
            return width > 0 && height > 0
                    && px >= x && px < right()
                    && py >= y && py < bottom();
        }

        /** True when this rectangle has no area to draw. */
        public boolean isEmpty() {
            return width <= 0 || height <= 0;
        }
    }

    private final int cardCount;

    private final Rect panel;
    private final Rect header;
    private final Rect tabStrip;
    private final Rect grid;
    private final Rect footer;
    private final Rect[] tabs;

    private final int columns;
    private final int cardWidth;
    private final int columnPitch;
    private final int visibleRows;
    private final int contentHeight;
    private final int maxScroll;

    private int scroll;

    /**
     * Computes the whole layout.
     *
     * @param screenWidth  available width in GUI pixels
     * @param screenHeight available height in GUI pixels
     * @param tabWidths    measured label widths in GUI pixels, one per tab, in display order
     * @param cardCount    number of cards in the current category (negative counts as 0)
     */
    public LoadoutLayout(int screenWidth, int screenHeight, int[] tabWidths, int cardCount) {
        int[] widths = tabWidths == null ? new int[0] : tabWidths.clone();
        this.cardCount = Math.max(0, cardCount);

        int panelWidth = clamp(round(screenWidth * 0.92), MIN_PANEL_WIDTH, MAX_PANEL_WIDTH);
        int panelHeight = clamp(round(screenHeight * 0.88), MIN_PANEL_HEIGHT, MAX_PANEL_HEIGHT);
        int panelX = (screenWidth - panelWidth) / 2;
        int panelY = (screenHeight - panelHeight) / 2;
        this.panel = new Rect(panelX, panelY, panelWidth, panelHeight);

        int innerX = panelX + PANEL_PADDING;
        int innerY = panelY + PANEL_PADDING;
        int innerWidth = Math.max(0, panelWidth - 2 * PANEL_PADDING);

        this.header = new Rect(innerX, innerY, innerWidth, HEADER_HEIGHT);
        // The footer is the last row inside the panel padding; the grid stops one gap above the footer.
        this.footer = new Rect(innerX, panel.bottom() - PANEL_PADDING - FOOTER_HEIGHT,
                innerWidth, FOOTER_HEIGHT);

        int stripY = header.bottom() + HEADER_GAP;
        this.tabs = new Rect[widths.length];
        int tabRows = layoutTabs(widths, innerX, stripY, innerWidth, tabs);
        int stripHeight = tabRows == 0 ? 0 : tabRows * TAB_HEIGHT + (tabRows - 1) * TAB_GAP;
        this.tabStrip = new Rect(innerX, stripY, innerWidth, stripHeight);

        int viewportY = tabStrip.bottom() + STRIP_GAP;
        int viewportHeight = Math.max(0, footer.y() - GRID_FOOTER_GAP - viewportY);

        // The scrollbar changes the viewport width, which can change the column count and the card width,
        // which can change whether anything scrolls at all. Decide in one pass: first lay the grid out at
        // full width; if it overflows, reserve the inset and lay out again from the narrowed width. Narrowing
        // can only reduce columns, which can only increase the content height, so the second layout still
        // overflows and the decision is stable (no oscillation).
        int viewportWidth = innerWidth;
        int cols = columnsFor(viewportWidth);
        int height = contentHeightFor(this.cardCount, cols);
        if (height > viewportHeight) {
            viewportWidth = Math.max(0, innerWidth - SCROLLBAR_INSET);
            cols = columnsFor(viewportWidth);
            height = contentHeightFor(this.cardCount, cols);
        }

        this.columns = cols;
        this.cardWidth = cardWidthFor(viewportWidth, cols);
        this.columnPitch = this.cardWidth + CARD_GAP;
        this.contentHeight = height;
        this.grid = new Rect(innerX, viewportY, viewportWidth, viewportHeight);
        this.visibleRows = viewportHeight / ROW_PITCH;
        this.maxScroll = Math.max(0, height - viewportHeight);
    }

    /** The outer panel, centred on the screen. */
    public Rect panel() {
        return panel;
    }

    /** Title and countdown row, inside the panel padding. */
    public Rect header() {
        return header;
    }

    /** Full tab strip area; its height grows when tabs wrap onto extra rows. */
    public Rect tabStrip() {
        return tabStrip;
    }

    /** Rectangle of one tab, or an empty rectangle for an index out of range. */
    public Rect tab(int index) {
        if (index < 0 || index >= tabs.length) {
            return Rect.EMPTY;
        }
        return tabs[index];
    }

    /** Number of tabs laid out. */
    public int tabCount() {
        return tabs.length;
    }

    /** Clipping rectangle for the card grid (the scrollbar inset is subtracted when it is shown). */
    public Rect gridViewport() {
        return grid;
    }

    /** Footer row, the last row inside the panel padding. */
    public Rect footer() {
        return footer;
    }

    /** Scrollbar gutter, flush with the panel's right inner edge; empty when nothing scrolls. */
    public Rect scrollbarTrack() {
        if (maxScroll <= 0) {
            return Rect.EMPTY;
        }
        return new Rect(panel.right() - PANEL_PADDING - SCROLLBAR_WIDTH,
                grid.y(), SCROLLBAR_WIDTH, grid.height());
    }

    /** Proportional scrollbar thumb, never shorter than {@link #MIN_THUMB_HEIGHT}; empty when nothing scrolls. */
    public Rect scrollbarThumb() {
        Rect track = scrollbarTrack();
        if (track.isEmpty()) {
            return Rect.EMPTY;
        }
        int trackHeight = track.height();
        int thumbHeight = Math.min(trackHeight,
                Math.max(MIN_THUMB_HEIGHT, round((double) trackHeight * grid.height() / contentHeight)));
        int travel = trackHeight - thumbHeight;
        int thumbY = track.y() + (int) Math.round((double) scroll / maxScroll * travel);
        return new Rect(track.x(), thumbY, track.width(), thumbHeight);
    }

    /** Cards per row, always at least 1. */
    public int columns() {
        return columns;
    }

    /**
     * Width of one card. The grid divides the viewport evenly, so this is never wider than the viewport and
     * every column but the last is followed by exactly one {@link #CARD_GAP}.
     */
    public int cardWidth() {
        return cardWidth;
    }

    /** Rows fully visible inside the viewport. */
    public int rows() {
        return visibleRows;
    }

    /** Total height of all card rows, including the gaps between them. */
    public int contentHeight() {
        return contentHeight;
    }

    /** Largest legal scroll offset; 0 when every card fits. */
    public int maxScroll() {
        return maxScroll;
    }

    /** Current scroll offset in pixels, always within {@code [0, maxScroll()]}. */
    public int scroll() {
        return scroll;
    }

    /** Scrolls to an absolute offset, clamped to {@code [0, maxScroll()]}. */
    public void setScroll(int pixels) {
        this.scroll = clamp(pixels, 0, maxScroll);
    }

    /** Scrolls by a delta, clamped to {@code [0, maxScroll()]} without under- or overflowing. */
    public void scrollBy(int delta) {
        long target = (long) scroll + (long) delta;
        if (target < 0L) {
            target = 0L;
        } else if (target > maxScroll) {
            target = maxScroll;
        }
        this.scroll = (int) target;
    }

    /** Scrolls the minimum amount that makes this card fully visible, if it is a real card. */
    public void ensureVisible(int index) {
        if (index < 0 || index >= cardCount) {
            return;
        }
        int row = index / columns;
        int cardTop = row * ROW_PITCH;
        int cardBottom = cardTop + CARD_HEIGHT;
        if (cardTop < scroll) {
            setScroll(cardTop);
        } else if (cardBottom > scroll + grid.height()) {
            setScroll(cardBottom - grid.height());
        }
    }

    /** Card index under a point, or -1 when the point is outside the viewport or in a gap. */
    public int cardAt(double x, double y) {
        if (cardCount <= 0 || !gridContains(x, y)) {
            return -1;
        }
        double localX = x - grid.x();
        double localY = y - grid.y() + scroll;
        if (localX < 0.0D || localY < 0.0D) {
            return -1;
        }
        if (cardWidth <= 0 || columnPitch <= 0) {
            return -1;
        }
        int column = (int) (localX / columnPitch);
        int row = (int) (localY / ROW_PITCH);
        if (column >= columns) {
            return -1;
        }
        // Points inside the inter-card gaps (and any leftover space at the right edge) belong to no card.
        if (localX % columnPitch >= cardWidth || localY % ROW_PITCH >= CARD_HEIGHT) {
            return -1;
        }
        long index = (long) row * columns + column;
        if (index < 0L || index >= cardCount) {
            return -1;
        }
        return (int) index;
    }

    /** Rectangle of one card, already shifted by the current scroll offset. */
    public Rect card(int index) {
        if (index < 0 || index >= cardCount) {
            return Rect.EMPTY;
        }
        int row = index / columns;
        int column = index % columns;
        int x = grid.x() + column * columnPitch;
        int y = grid.y() + row * ROW_PITCH - scroll;
        return new Rect(x, y, cardWidth, CARD_HEIGHT);
    }

    /** Tab index under a point, or -1 when the point is not on a tab. */
    public int tabAt(double x, double y) {
        for (int index = 0; index < tabs.length; index++) {
            if (tabs[index].contains(x, y)) {
                return index;
            }
        }
        return -1;
    }

    /** True when the point is inside the card grid viewport. */
    public boolean gridContains(double x, double y) {
        return grid.contains(x, y);
    }

    private int layoutTabs(int[] widths, int stripX, int stripY, int stripWidth, Rect[] out) {
        int usable = Math.max(0, stripWidth);
        int row = 0;
        int cursor = 0;
        int rows = 0;
        for (int index = 0; index < widths.length; index++) {
            // A tab wider than the strip is clamped instead of overflowing it.
            int width = clamp(widths[index], 0, usable);
            if (cursor > 0 && cursor + width > usable) {
                row++;
                cursor = 0;
            }
            out[index] = new Rect(stripX + cursor, stripY + row * (TAB_HEIGHT + TAB_GAP),
                    width, TAB_HEIGHT);
            cursor += width + TAB_GAP;
            rows = row + 1;
        }
        return rows;
    }

    /**
     * Columns for a viewport width: two when both minimum-width cards and the gap fit, otherwise one.
     */
    static int columnsFor(int viewportWidth) {
        return viewportWidth >= 2 * MIN_CARD_WIDTH + CARD_GAP ? 2 : 1;
    }

    /** Card width for a column count, splitting the viewport evenly and flooring any leftover pixels. */
    static int cardWidthFor(int viewportWidth, int columns) {
        int available = viewportWidth - CARD_GAP * (columns - 1);
        if (available <= 0) {
            return 0;
        }
        return available / columns;
    }

    private static int contentHeightFor(int cardCount, int columns) {
        if (cardCount <= 0) {
            return 0;
        }
        int rowCount = (cardCount + columns - 1) / columns;
        return rowCount * CARD_HEIGHT + (rowCount - 1) * CARD_GAP;
    }

    private static int round(double value) {
        return (int) Math.round(value);
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
