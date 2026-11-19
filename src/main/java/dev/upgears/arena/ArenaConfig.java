package dev.upgears.arena;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ArenaConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue ROUND_SECONDS;
    public static final ModConfigSpec.IntValue SPAWN_PROTECTION_SECONDS;
    public static final ModConfigSpec.IntValue ASSIST_WINDOW_SECONDS;
    public static final ModConfigSpec.DoubleValue MOVEMENT_THRESHOLD;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("match");
        ROUND_SECONDS = builder.comment("Round duration in seconds.").defineInRange("roundSeconds", 240, 30, 3600);
        SPAWN_PROTECTION_SECONDS = builder.comment("Maximum spawn protection duration.").defineInRange("spawnProtectionSeconds", 8, 1, 60);
        ASSIST_WINDOW_SECONDS = builder.comment("Damage window in which contributors receive an assist.").defineInRange("assistWindowSeconds", 10, 1, 120);
        MOVEMENT_THRESHOLD = builder.comment("Minimum squared displacement from spawn that ends protection.")
                .defineInRange("movementThreshold", 0.00390625D, 0.0D, 1.0D);
        builder.pop();
        SPEC = builder.build();
    }

    private ArenaConfig() {}
}
