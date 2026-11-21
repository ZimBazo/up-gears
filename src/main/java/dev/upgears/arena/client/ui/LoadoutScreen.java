package dev.upgears.arena.client.ui;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import dev.upgears.arena.client.ArenaClient;
import dev.upgears.arena.client.LoadoutSession;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Loadout picker as a real screen.
 *
 * <p>A HUD overlay cannot have a pointer: while no screen is open the game grabs the mouse, so there is no
 * cursor to hover or scroll with - only the keyboard would work. A screen releases the mouse again, which
 * is what makes hover, wheel and clicks possible, and {@link ModularUIScreen} already routes those events
 * into LDLib2. The screen is not a pause screen, so gameplay keeps running underneath as before.</p>
 */
public final class LoadoutScreen extends ModularUIScreen {
    private final LoadoutPanel panel;

    private LoadoutScreen(LoadoutPanel panel, ModularUI modularUI) {
        super(modularUI, Component.translatable("upgearsarena.loadout.title"));
        this.panel = panel;
    }

    /** Builds a fresh screen; the panel tree and its icon cache are per screen. */
    public static LoadoutScreen open() {
        LoadoutPanel panel = new LoadoutPanel(ArenaClient::pickLoadout);
        ModularUI modularUI = ModularUI.of(UI.of(panel.root(), LoadoutPanel.STYLESHEET));
        return new LoadoutScreen(panel, modularUI);
    }

    @Override
    public void init() {
        super.init();
        // Explicit pixels: percent chains resolved against the wrong box inside a screen.
        panel.resize(width, height);
    }

    @Override
    public boolean isPauseScreen() {
        // The round must keep running while a loadout is chosen.
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // No vanilla dirt, blur or panorama: the panel draws its own dim backdrop and fits the whole screen.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        panel.sync(ArenaClient.loadoutSession());
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void tick() {
        super.tick();
        // Protection can end while the menu is open (timer, movement, damage); close with the window.
        if (!ArenaClient.loadoutSession().active() && minecraft != null && minecraft.screen == this) {
            minecraft.setScreen(null);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ArenaClient.handlePickerKey(keyCode, scanCode)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        // ESC means "stop showing the menu"; the server keeps the protection window, so remember this
        // window id and do not pop the screen back open on the next state refresh.
        ArenaClient.dismissLoadoutWindow(ArenaClient.loadoutSession().window());
        super.onClose();
    }

    /** Drops cached gun icons so a resource reload or reconnect cannot keep stale art. */
    public static void invalidateIcons() {
        GunIconElement.invalidate();
    }
}
