package dev.upgears.arena.client.ui;

/**
 * One place for every colour the arena UI draws with.
 *
 * <p>The palette is deliberately small: a flat dark panel, one accent, two team colours and three text
 * weights. The previous code kept its own copies of these constants in the kill feed, the scoreboard and the
 * picker, which is how the same "panel" ended up three slightly different shades of blue-black.</p>
 *
 * <p>Colours are ARGB. Use {@link #alpha(int, float)} to scale a base colour for fades instead of inventing a
 * second constant for every opacity.</p>
 */
public final class HudPalette {
    /** Dense panel fill: the HUD behind it must not show through. */
    public static final int PANEL = 0xF50E1622;
    /** Lighter fill for rows and inner blocks sitting on {@link #PANEL}. */
    public static final int PANEL_RAISED = 0xFF141B27;
    /** Hover/pressed state of an interactive row or card. */
    public static final int HOVER = 0xFF1B2431;
    /** Thin hairlines: panel edges, separators. */
    public static final int HAIRLINE = 0x2AFFFFFF;
    public static final int SEPARATOR = 0x22FFFFFF;

    public static final int TEXT = 0xFFF2F6FC;
    public static final int MUTED = 0xFF9FB2C8;
    public static final int DIM = 0xFF6C7F94;

    public static final int ACCENT = 0xFF57B8FF;
    public static final int GOOD = 0xFF4FD48A;
    public static final int WARN = 0xFFFFC24D;

    public static final int BLUE = 0xFF5AA9FF;
    public static final int RED = 0xFFFF6B6B;
    /** Translucent team-coloured row highlight for "this is you". */
    public static final int SELF_ROW = 0x3D57B8FF;

    public static final int BACKDROP = 0xD8080C14;

    private HudPalette() {
    }

    /** Scales the alpha channel of an ARGB colour; the RGB part is untouched. */
    public static int alpha(int argb, float factor) {
        float clamped = Math.max(0.0F, Math.min(1.0F, factor));
        int alphaBits = Math.round(((argb >>> 24) & 0xFF) * clamped);
        return (alphaBits << 24) | (argb & 0x00FFFFFF);
    }
}
