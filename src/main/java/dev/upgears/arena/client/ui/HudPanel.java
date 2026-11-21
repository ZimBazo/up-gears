package dev.upgears.arena.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Drawing primitives shared by every arena HUD element.
 *
 * <p>Modelled on the Modern Hud mod's {@code HudPanel} (ideas only, the code is LGPL and was not copied): a
 * flat fill with an optional thin outline and open L-shaped corner brackets, plus a handful of helpers for
 * separators and team accent bars. Keeping them here means the score panel, the scoreboard, the kill feed and
 * the picker cannot drift apart visually.</p>
 *
 * <p>Every flat fill first forces the shader colour to opaque white: another mod can leave it tinted, and then
 * a "0xF5…" fill renders at the wrong opacity or seems to vanish entirely. The colour is restored afterwards
 * so we do not leak our own state to the next renderer.</p>
 */
public final class HudPanel {
    /** Corner bracket arm length in GUI pixels. */
    public static final int BRACKET_ARM = 12;
    /** Corner bracket thickness in GUI pixels. */
    public static final int BRACKET_THICKNESS = 2;

    private HudPanel() {
    }

    /** Flat filled rectangle with a clean shader colour. */
    public static void fill(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        if (width <= 0 || height <= 0) return;
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.fill(x, y, x + width, y + height, color);
    }

    /** One-pixel outline around a rectangle. */
    public static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        if (width <= 0 || height <= 0) return;
        fill(graphics, x, y, width, 1, color);
        fill(graphics, x, y + height - 1, width, 1, color);
        fill(graphics, x, y, 1, height, color);
        fill(graphics, x + width - 1, y, 1, height, color);
    }

    /** Four open "L" brackets, the panel accent used across the arena UI. */
    public static void cornerBrackets(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        if (width <= 0 || height <= 0) return;
        int arm = Math.min(BRACKET_ARM, Math.min(width, height) / 3);
        int thickness = Math.min(BRACKET_THICKNESS, arm);
        if (arm <= 0) return;
        // top-left
        fill(graphics, x, y, arm, thickness, color);
        fill(graphics, x, y, thickness, arm, color);
        // top-right
        fill(graphics, x + width - arm, y, arm, thickness, color);
        fill(graphics, x + width - thickness, y, thickness, arm, color);
        // bottom-left
        fill(graphics, x, y + height - thickness, arm, thickness, color);
        fill(graphics, x, y + height - arm, thickness, arm, color);
        // bottom-right
        fill(graphics, x + width - arm, y + height - thickness, arm, thickness, color);
        fill(graphics, x + width - thickness, y + height - arm, thickness, arm, color);
    }

    /** Horizontal hairline, e.g. under a header. */
    public static void separator(GuiGraphics graphics, int x, int y, int width, int color) {
        fill(graphics, x, y, width, 1, color);
    }

    /** Vertical accent bar, used on team blocks and on rows that belong to the local player. */
    public static void accentBar(GuiGraphics graphics, int x, int y, int height, int thickness, int color) {
        fill(graphics, x, y, Math.max(1, thickness), height, color);
    }

    /** Standard panel: fill, hairline outline and corner brackets. */
    public static void panel(GuiGraphics graphics, int x, int y, int width, int height, int fill, int bracketColor) {
        fill(graphics, x, y, width, height, fill);
        outline(graphics, x, y, width, height, HudPalette.HAIRLINE);
        cornerBrackets(graphics, x, y, width, height, bracketColor);
    }

    /** Restores the shader colour to opaque white; call once when a HUD element finished drawing. */
    public static void resetShaderColor() {
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
