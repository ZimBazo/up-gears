package dev.upgears.arena.client.ui;

import com.google.common.base.Suppliers;
import com.lowdragmc.lowdraglib2.gui.hud.ModularHudLayer;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import dev.upgears.arena.client.ArenaClient;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.function.Supplier;

/**
 * HUD layer that hosts the loadout menu.
 *
 * <p>Everything is created lazily on the first frame: fonts, stylesheets and sprites are not available
 * when {@code RegisterGuiLayersEvent} fires. State is pushed right before drawing, so the panel can never
 * show a stale catalogue.</p>
 *
 * <p>The stock {@link ModularHudLayer#render} passes {@code Integer.MAX_VALUE} as the mouse position, which
 * leaves hover, tooltips and clicks dead, so it is overridden here with the real cursor. Clicks and the
 * wheel arrive from {@link LoadoutInput}; nothing is taken away from the game outside the panel.</p>
 */
public final class LoadoutHudLayer implements ModularHudLayer {
    private static LoadoutHudLayer registered;

    private LoadoutPanel panel;
    private final Supplier<ModularUI> ui = Suppliers.memoize(() -> {
        panel = new LoadoutPanel(LoadoutHudLayer::pick);
        return ModularUI.of(UI.of(panel.root(), LoadoutPanel.STYLESHEET));
    });

    /** The registered layer, or {@code null} before client setup finished. */
    static LoadoutHudLayer registered() {
        return registered;
    }

    /** Called once from GUI layer registration; keeps a handle for input forwarding. */
    public LoadoutHudLayer register() {
        registered = this;
        return this;
    }

    @Override
    public ModularUI getModularUI() {
        return ui.get();
    }

    /** Live widget, or {@code null} while the UI has not been built yet. */
    ModularUI.ModularUIWidget widget() {
        return ui.get().getWidget();
    }

    /** True while the menu is on screen and the cursor is over the panel. */
    boolean covers(double guiX, double guiY) {
        if (panel == null || !panel.isOpen()) return false;
        return panel.panelContains(guiX, guiY);
    }

    boolean isOpen() {
        return panel != null && panel.isOpen();
    }

    @Override
    public void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        ModularUI modularUI = ui.get();
        panel.sync(ArenaClient.loadoutSession());
        if (!panel.isOpen()) return;
        if (!validModularUI(modularUI)) return;
        Minecraft minecraft = Minecraft.getInstance();
        modularUI.getWidget().render(graphics, Mth.floor(mouseGuiX(minecraft)), Mth.floor(mouseGuiY(minecraft)),
                deltaTracker.getGameTimeDeltaPartialTick(true));
    }

    /** Cursor position in GUI-scaled pixels, which is what LDLib2 lays out in. */
    static double mouseGuiX(Minecraft minecraft) {
        return minecraft.mouseHandler.xpos() * minecraft.getWindow().getGuiScaledWidth()
                / (double) minecraft.getWindow().getScreenWidth();
    }

    static double mouseGuiY(Minecraft minecraft) {
        return minecraft.mouseHandler.ypos() * minecraft.getWindow().getGuiScaledHeight()
                / (double) minecraft.getWindow().getScreenHeight();
    }

    /** Drops cached gun icons so a resource reload or reconnect cannot keep stale art. */
    public static void invalidateIcons() {
        if (registered != null && registered.panel != null) registered.panel.invalidate();
    }

    /** Sends the pick to the server; the server echoes it back so the panel can show it as chosen. */
    private static void pick(String gunId) {
        Minecraft minecraft = Minecraft.getInstance();
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        if (minecraft.getConnection() == null || id == null) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new dev.upgears.arena.network.ArenaPayloads.SelectLoadout(id));
    }
}
