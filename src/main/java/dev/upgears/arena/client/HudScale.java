package dev.upgears.arena.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Renders a block of HUD drawing at an arbitrary scale, independent of Minecraft's "GUI Scale" setting.
 *
 * <p>This mod draws its own HUD (kill feed, score) in GUI-scaled pixels. The GUI scale is a global
 * player setting, so the same HUD becomes tiny on a 4K screen locked to GUI scale 2. Callers wrap their
 * drawing in {@link #begin} / {@link #beginAt} and {@link #end}; inside that block all coordinates and
 * sizes are in unscaled HUD units, which {@link #width} and {@link #height} convert back to reserved
 * screen space.</p>
 *
 * <p>Supported scale range is {@code [0.5, 2.0]}; values coming from a config file are folded into that
 * range by {@link #clamp}. Render-thread only, no state is kept between calls.</p>
 */
public final class HudScale {
    /** Smallest scale this HUD supports. */
    public static final float MIN_SCALE = 0.5F;
    /** Largest scale this HUD supports. */
    public static final float MAX_SCALE = 2.0F;

    /** Clamps an arbitrary config value into the supported range. */
    public static float clamp(float scale) {
        if (!Float.isFinite(scale)) {
            return 1.0F;
        }
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
    }

    /**
     * Pushes a pose scaled about the TOP-LEFT corner of the screen.
     * All drawing inside begin(...)/end(...) is then in unscaled HUD units.
     */
    public static void begin(GuiGraphics graphics, float scale) {
        beginAt(graphics, scale, 0.0F, 0.0F);
    }

    /**
     * Pushes a pose scaled about an explicit anchor, in screen pixels.
     * beginAt(g, 1.5, right, top) keeps the point (right, top) fixed while everything
     * inside grows, which is what a right-aligned, top-anchored kill feed needs.
     */
    public static void beginAt(GuiGraphics graphics, float scale, float anchorX, float anchorY) {
        float safeScale = clamp(scale);
        PoseStack pose = graphics.pose();
        pose.pushPose();
        // Order matters: the anchor is moved to the origin first, then scaled about it, then moved back.
        // Equivalently pose = T(anchor) * S(scale) * T(-anchor), so the anchor point maps onto itself and
        // everything else grows away from it. PoseStack composes each call on the right, so the calls run
        // in that same order.
        pose.translate(anchorX, anchorY, 0.0F);
        pose.scale(safeScale, safeScale, 1.0F);
        pose.translate(-anchorX, -anchorY, 0.0F);
    }

    /** Pops the pose pushed by begin/beginAt. Must be safe to call in a finally block. */
    public static void end(GuiGraphics graphics) {
        graphics.pose().popPose();
    }

    /** Rounded scaled width, so callers can reserve space for scaled text/icons. */
    public static int width(float scale, int pixels) {
        return Math.round(clamp(scale) * (float) pixels);
    }

    /** Rounded scaled height, so callers can reserve space for scaled text/icons. */
    public static int height(float scale, int pixels) {
        return Math.round(clamp(scale) * (float) pixels);
    }

    private HudScale() {}
}
