package dev.upgears.arena.client.ui;

import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Forwards mouse clicks and the wheel to the loadout menu and swallows them, but only while the cursor is
 * inside the panel. The rest of the screen keeps behaving exactly like vanilla, so the player can still
 * aim, shoot and look around with the menu open.
 */
public final class LoadoutInput {
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        LoadoutHudLayer layer = LoadoutHudLayer.registered();
        Minecraft minecraft = Minecraft.getInstance();
        if (layer == null || minecraft.player == null || !layer.isOpen()) return;
        double guiX = LoadoutHudLayer.mouseGuiX(minecraft);
        double guiY = LoadoutHudLayer.mouseGuiY(minecraft);
        if (!layer.covers(guiX, guiY)) return;
        if (event.getButton() == 0 || event.getButton() == 1) {
            if (layer.widget().mouseClicked(guiX, guiY, event.getButton())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        LoadoutHudLayer layer = LoadoutHudLayer.registered();
        Minecraft minecraft = Minecraft.getInstance();
        if (layer == null || minecraft.player == null || !layer.isOpen()) return;
        double guiX = LoadoutHudLayer.mouseGuiX(minecraft);
        double guiY = LoadoutHudLayer.mouseGuiY(minecraft);
        if (!layer.covers(guiX, guiY)) return;
        if (layer.widget().mouseScrolled(guiX, guiY, event.getScrollDeltaX(), event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    private LoadoutInput() {}
}
