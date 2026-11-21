package dev.upgears.arena;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client-side HUD options.
 *
 * <p>Everything here changes only what the player sees: the kill feed and match HUD are drawn by this mod,
 * so their scale, position and the combat feedback cues are the player's choice, not the server's. The
 * server never reads these values.</p>
 */
public final class ArenaClientConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.DoubleValue HUD_SCALE;
    public static final ModConfigSpec.BooleanValue KILL_FEED_ENABLED;
    public static final ModConfigSpec.IntValue KILL_FEED_TOP_MARGIN;
    public static final ModConfigSpec.IntValue KILL_FEED_RIGHT_MARGIN;
    public static final ModConfigSpec.BooleanValue MATCH_HUD_ENABLED;
    public static final ModConfigSpec.BooleanValue HIT_MARKER_ENABLED;
    public static final ModConfigSpec.BooleanValue COMBAT_SOUNDS_ENABLED;
    public static final ModConfigSpec.DoubleValue COMBAT_SOUND_VOLUME;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("hud");
        HUD_SCALE = builder.comment("Scale of this mod's HUD (kill feed and score), independent of the game GUI scale.")
                .defineInRange("hudScale", 1.0D, 0.5D, 2.0D);
        MATCH_HUD_ENABLED = builder.comment("Show the score and round timer at the top of the screen.")
                .define("matchHudEnabled", true);
        builder.pop();

        builder.push("killFeed");
        KILL_FEED_ENABLED = builder.comment("Show the CS-style kill feed.").define("enabled", true);
        KILL_FEED_TOP_MARGIN = builder.comment("Distance from the top of the screen, in GUI pixels.")
                .defineInRange("topMargin", 5, 0, 200);
        KILL_FEED_RIGHT_MARGIN = builder.comment("Distance from the right edge, in GUI pixels.")
                .defineInRange("rightMargin", 5, 0, 200);
        builder.pop();

        builder.push("combatFeedback");
        HIT_MARKER_ENABLED = builder.comment("Draw a hit marker when your shot connects.")
                .define("hitMarker", true);
        COMBAT_SOUNDS_ENABLED = builder.comment("Play the hit, headshot and kill cues.")
                .define("sounds", true);
        COMBAT_SOUND_VOLUME = builder.comment("Volume of the combat cues.")
                .defineInRange("volume", 0.8D, 0.0D, 2.0D);
        builder.pop();

        SPEC = builder.build();
    }

    private ArenaClientConfig() {}

    /** Safe read for the HUD thread: the config spec can be unloaded before the client stops rendering. */
    public static float hudScale() {
        return safeDouble(HUD_SCALE, 1.0D);
    }

    public static double combatSoundVolume() {
        return safeDouble(COMBAT_SOUND_VOLUME, 0.8D);
    }

    public static boolean flag(ModConfigSpec.BooleanValue value, boolean fallback) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return fallback;
        }
    }

    public static int intValue(ModConfigSpec.IntValue value, int fallback) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return fallback;
        }
    }

    private static float safeDouble(ModConfigSpec.DoubleValue value, double fallback) {
        try {
            return value.get().floatValue();
        } catch (IllegalStateException notLoadedYet) {
            return (float) fallback;
        }
    }
}
