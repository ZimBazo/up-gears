package dev.upgears.arena.game;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public enum TeamSide {
    BLUE("blue", "Синяя", ChatFormatting.BLUE),
    RED("red", "Красная", ChatFormatting.RED);

    private final String id;
    private final String displayName;
    private final ChatFormatting color;

    TeamSide(String id, String displayName, ChatFormatting color) {
        this.id = id;
        this.displayName = displayName;
        this.color = color;
    }

    public String id() { return id; }
    public String displayName() { return displayName; }
    public ChatFormatting color() { return color; }
    public Component component() { return Component.literal(displayName).withStyle(color); }

    public TeamSide opponent() { return this == BLUE ? RED : BLUE; }
}
