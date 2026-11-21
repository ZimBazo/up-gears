package dev.upgears.arena.client;

import dev.upgears.arena.ArenaClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/**
 * Combat feedback for the attacker: hit marker and cues, driven by the server's {@code HitFeedback} packet.
 *
 * <p>The marker is the CS-style four ticks around the crosshair; the cues are short vanilla sounds whose
 * pitch tells a hit, a headshot and a kill apart. Both are individually switchable in the client config and
 * the volume is the player's own setting.</p>
 */
public final class HitFeedback {
    private static final HitFeedbackState STATE = new HitFeedbackState();

    private static final int HIT_COLOR = 0xFFFFFFFF;
    private static final int HEADSHOT_COLOR = 0xFFFF6A5A;

    /** Distance from the crosshair centre to the first tick pixel: leaves the crosshair itself visible. */
    private static final int TICK_START = 4;
    private static final int TICK_LENGTH = 3;
    private static final int TICK_LENGTH_KILL = 4;
    private static final int TICK_THICKNESS_HIT = 1;
    private static final int TICK_THICKNESS_KILL = 2;

    /** Records a hit and plays the matching cue. */
    public static void push(boolean headshot, boolean killed) {
        long now = System.currentTimeMillis();
        STATE.push(headshot, killed, now);
        if (ArenaClientConfig.flag(ArenaClientConfig.COMBAT_SOUNDS_ENABLED, true)
                && STATE.shouldPlaySound(killed, now)) {
            playCue(Minecraft.getInstance(), STATE.headshot(), STATE.killed());
        }
    }

    /** Draws the marker for the newest hit; called every frame from the HUD layer. */
    public static void render(GuiGraphics graphics, Minecraft minecraft) {
        if (!ArenaClientConfig.flag(ArenaClientConfig.HIT_MARKER_ENABLED, true)) return;
        long now = System.currentTimeMillis();
        if (!STATE.visible(now)) return;

        int alpha = Math.round(STATE.alpha(now) * 255.0F);
        if (alpha <= 0) return;

        int color = STATE.headshot() ? HEADSHOT_COLOR : HIT_COLOR;
        if (STATE.killed()) color = brighten(color);
        color = (alpha << 24) | (color & 0x00FFFFFF);

        int centerX = graphics.guiWidth() / 2;
        int centerY = graphics.guiHeight() / 2;
        int length = STATE.killed() ? TICK_LENGTH_KILL : TICK_LENGTH;
        int thickness = STATE.killed() ? TICK_THICKNESS_KILL : TICK_THICKNESS_HIT;

        drawTick(graphics, centerX, centerY, 1, 1, length, thickness, color);
        drawTick(graphics, centerX, centerY, 1, -1, length, thickness, color);
        drawTick(graphics, centerX, centerY, -1, 1, length, thickness, color);
        drawTick(graphics, centerX, centerY, -1, -1, length, thickness, color);
    }

    public static void clear() {
        STATE.clear();
    }

    /** One diagonal tick in a quadrant, drawn as a 1 px (or 2 px when killed) staircase. */
    private static void drawTick(GuiGraphics graphics, int centerX, int centerY, int dirX, int dirY,
                                 int length, int thickness, int color) {
        for (int step = 0; step < length; step++) {
            int x = centerX + dirX * (TICK_START + step);
            int y = centerY + dirY * (TICK_START + step);
            int left = dirX < 0 ? x - thickness + 1 : x;
            int top = dirY < 0 ? y - thickness + 1 : y;
            graphics.fill(left, top, left + thickness, top + thickness, color);
        }
    }

    /** Pulls the colour towards white so a kill reads brighter than a plain hit. */
    private static int brighten(int argb) {
        int red = (argb >> 16) & 0xFF;
        int green = (argb >> 8) & 0xFF;
        int blue = argb & 0xFF;
        red = red + (255 - red) / 3;
        green = green + (255 - green) / 3;
        blue = blue + (255 - blue) / 3;
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }

    private static void playCue(Minecraft minecraft, boolean headshot, boolean killed) {
        if (minecraft == null || minecraft.player == null) return;
        float volume = (float) ArenaClientConfig.combatSoundVolume();
        if (volume <= 0.0F) return;

        SoundEvent sound;
        float cueVolume;
        float pitch;
        if (killed && headshot) {
            sound = SoundEvents.PLAYER_ATTACK_CRIT;
            cueVolume = 0.9F * volume;
            pitch = 1.2F;
        } else if (killed) {
            sound = SoundEvents.EXPERIENCE_ORB_PICKUP;
            cueVolume = 0.8F * volume;
            pitch = 1.4F;
        } else if (headshot) {
            sound = SoundEvents.PLAYER_ATTACK_CRIT;
            cueVolume = 0.5F * volume;
            pitch = 1.8F;
        } else {
            sound = SoundEvents.ARROW_HIT_PLAYER;
            cueVolume = 0.5F * volume;
            pitch = 1.6F;
        }
        minecraft.player.playSound(sound, cueVolume, pitch);
    }

    private HitFeedback() {}
}
