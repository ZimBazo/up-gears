package dev.upgears.arena.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Drawing primitives shared by every arena HUD element.
 *
 * <p>Modelled on the Modern Hud mod's {@code HudPanel} (ideas only, the code is LGPL and was not copied): a
 * flat fill with an optional thin outline, plus helpers for separators and accent bars. The arena UI is
 * deliberately frameless - the board and the picker are plain dense fills - so there are no bracket helpers
 * here to tempt anyone into adding a border back.</p>
 *
 * <p>Every flat fill first forces the shader colour to opaque white: another mod can leave it tinted, and then
 * a "0xF5…" fill renders at the wrong opacity or seems to vanish entirely. The colour is restored afterwards
 * so we do not leak our own state to the next renderer.</p>
 */
public final class HudPanel {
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

    /** Horizontal hairline, e.g. under a header. */
    public static void separator(GuiGraphics graphics, int x, int y, int width, int color) {
        fill(graphics, x, y, width, 1, color);
    }

    /** Vertical accent bar, used on team blocks and on rows that belong to the local player. */
    public static void accentBar(GuiGraphics graphics, int x, int y, int height, int thickness, int color) {
        fill(graphics, x, y, Math.max(1, thickness), height, color);
    }

    /** Restores the shader colour to opaque white; call once when a HUD element finished drawing. */
    public static void resetShaderColor() {
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
