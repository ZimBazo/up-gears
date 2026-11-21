package dev.upgears.arena.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.upgears.arena.ArenaClientConfig;
import dev.upgears.arena.game.LoadoutCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Loadout picker drawn by hand, one rectangle at a time.
 *
 * <p>The previous version used a GUI library and kept fighting its layout: percentage sizes resolved against
 * different boxes, cards painted outside the panel, text overflowed its card and the MouseHandler never had a
 * pointer to work with. This screen owns every pixel: geometry comes from {@link LoadoutLayout}, silhouettes from
 * {@link GunIcons}, and the only state it reads is the server-synchronised {@link LoadoutSession}.</p>
 *
 * <p>Visual language borrowed from the Modern HUD mod: flat dark panel, open L-shaped corner brackets instead of a
 * full border, a thin separator under the header, one accent colour and no gradients. Nothing here is animated
 * except a short fade-in, so the screen cannot disagree with what the player picked.</p>
 */
public final class LoadoutScreen extends Screen {
    private static final int BACKDROP = 0xD8080C14;
    private static final int PANEL_FILL = 0xF50E1622;
    private static final int PANEL_OUTLINE = 0x2AFFFFFF;
    private static final int BRACKET = 0xB357B8FF;
    private static final int SEPARATOR = 0x22FFFFFF;
    private static final int TAB_FILL = 0xFF141B27;
    private static final int TAB_HOVER = 0xFF1E2836;
    private static final int TAB_ACTIVE = 0xFF3C6E9E;
    private static final int CARD_FILL = 0xFF141B27;
    private static final int CARD_HOVER = 0xFF1B2431;
    private static final int CARD_PICKED = 0xFF17301F;
    private static final int CARD_CURSOR = 0xFF57B8FF;
    private static final int PICKED_ACCENT = 0xFF4FD48A;
    private static final int TEXT = 0xFFF2F6FC;
    private static final int MUTED = 0xFF9FB2C8;
    private static final int ACCENT = 0xFF57B8FF;

    private static final int BRACKET_ARM = 12;
    private static final int BRACKET_THICKNESS = 2;
    private static final long FADE_IN_MS = 160L;

    private final LoadoutSession session = ArenaClient.loadoutSession();
    private LoadoutLayout layout;
    private String layoutKey = "";
    private final long openedAt = System.currentTimeMillis();
    private int lastCursor = -1;

    public LoadoutScreen() {
        super(Component.translatable("upgearsarena.loadout.title"));
    }

    @Override
    protected void init() {
        rebuildLayout();
    }

    /** Layout depends on the screen size, the tab label widths and the number of cards in the open tab. */
    private void rebuildLayout() {
        List<String> tabs = session.tabs();
        int[] widths = new int[tabs.size()];
        for (int index = 0; index < tabs.size(); index++) {
            widths[index] = font.width(tabLabel(tabs.get(index))) + 12;
        }
        layout = new LoadoutLayout(width, height, widths, session.visible().size());
        layout.ensureVisible(session.cursor());
        layoutKey = layoutKey();
    }

    /** Any of these changes the geometry, so the layout has to be rebuilt. */
    private String layoutKey() {
        return session.activeTab() + '|' + session.tabs().size() + '|' + session.visible().size()
                + '|' + width + 'x' + height;
    }

    private void ensureLayout() {
        if (layout == null || !layoutKey().equals(layoutKey)) rebuildLayout();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The panel draws its own dim layer; vanilla would blur and tint the world behind it.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ensureLayout();
        // Other mods can leave the GUI shader tinted; every fill here must be drawn with a clean colour state.
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        try {
            draw(graphics, mouseX, mouseY);
        } finally {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        float fade = fade();
        graphics.fill(0, 0, width, height, withAlpha(BACKDROP, fade));

        LoadoutLayout.Rect panel = layout.panel();
        graphics.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), withAlpha(PANEL_FILL, fade));
        outline(graphics, panel, withAlpha(PANEL_OUTLINE, fade));
        drawCornerBrackets(graphics, panel, withAlpha(BRACKET, fade));

        drawHeader(graphics, fade);
        drawTabs(graphics, mouseX, mouseY, fade);

        LoadoutLayout.Rect viewport = layout.gridViewport();
        graphics.enableScissor(viewport.x(), viewport.y(), viewport.right(), viewport.bottom());
        try {
            drawCards(graphics, mouseX, mouseY, fade);
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(graphics, fade);
        drawFooter(graphics, fade);
    }

    private void drawHeader(GuiGraphics graphics, float fade) {
        LoadoutLayout.Rect header = layout.header();
        String title = Component.translatable("upgearsarena.loadout.title").getString();
        graphics.pose().pushPose();
        graphics.pose().translate(header.x(), header.y() + 2.0F, 0.0F);
        graphics.pose().scale(1.4F, 1.4F, 1.0F);
        graphics.drawString(font, title, 0, 0, withAlpha(TEXT, fade), true);
        graphics.pose().popPose();

        String timer = Component.translatable("upgearsarena.loadout.timer", session.secondsRemaining()).getString();
        graphics.drawString(font, timer, header.right() - font.width(timer), header.y() + 6,
                withAlpha(MUTED, fade), false);

        int lineY = header.bottom() + 2;
        graphics.fill(header.x(), lineY, header.right(), lineY + 1, withAlpha(SEPARATOR, fade));
    }

    private void drawTabs(GuiGraphics graphics, int mouseX, int mouseY, float fade) {
        List<String> tabs = session.tabs();
        for (int index = 0; index < tabs.size(); index++) {
            LoadoutLayout.Rect rect = layout.tab(index);
            boolean activeTab = tabs.get(index).equals(session.activeTab());
            boolean hovered = rect.contains(mouseX, mouseY);
            int fill = activeTab ? TAB_ACTIVE : hovered ? TAB_HOVER : TAB_FILL;
            graphics.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), withAlpha(fill, fade));
            if (hovered && !activeTab) outline(graphics, rect, withAlpha(0x40FFFFFF, fade));
            String label = tabLabel(tabs.get(index));
            graphics.drawString(font, label, rect.x() + (rect.width() - font.width(label)) / 2,
                    rect.y() + (rect.height() - 8) / 2, withAlpha(activeTab ? TEXT : MUTED, fade), false);
            if (activeTab) {
                graphics.fill(rect.x(), rect.bottom() - 2, rect.right(), rect.bottom(), withAlpha(ACCENT, fade));
            }
        }
    }

    private void drawCards(GuiGraphics graphics, int mouseX, int mouseY, float fade) {
        List<LoadoutSession.Item> items = session.visible();
        if (items.isEmpty()) {
            String empty = Component.translatable("upgearsarena.loadout.empty").getString();
            LoadoutLayout.Rect viewport = layout.gridViewport();
            graphics.drawString(font, empty, viewport.x() + 4,
                    viewport.y() + (viewport.height() - 8) / 2, withAlpha(MUTED, fade), false);
            return;
        }
        for (int index = 0; index < items.size(); index++) {
            LoadoutLayout.Rect rect = layout.card(index);
            if (rect.bottom() < layout.gridViewport().y()
                    || rect.y() > layout.gridViewport().bottom()) {
                continue; // fully outside the viewport
            }
            drawCard(graphics, items.get(index), index, rect, mouseX, mouseY, fade);
        }
    }

    private void drawCard(GuiGraphics graphics, LoadoutSession.Item item, int index, LoadoutLayout.Rect rect,
                          int mouseX, int mouseY, float fade) {
        boolean picked = session.isSelected(item.id());
        boolean cursor = index == session.cursor();
        boolean hovered = rect.contains(mouseX, mouseY);
        int fill = picked ? CARD_PICKED : hovered ? CARD_HOVER : CARD_FILL;
        graphics.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), withAlpha(fill, fade));
        if (picked) {
            graphics.fill(rect.x(), rect.y(), rect.x() + 3, rect.bottom(), withAlpha(PICKED_ACCENT, fade));
        }
        if (cursor) {
            outline(graphics, rect, withAlpha(CARD_CURSOR, fade));
        } else if (hovered && !picked) {
            outline(graphics, rect, withAlpha(0x33FFFFFF, fade));
        }

        // Wide cards read better as "silhouette on the left, text on the right" than as a tall stack.
        int pad = 6;
        int iconWidth = Math.min(112, Math.max(0, rect.width() - 2 * pad - 84));
        int iconHeight = Math.max(0, rect.height() - 2 * pad);
        GunIcons.draw(graphics, GunIcons.textureFor(item.id()),
                rect.x() + pad, rect.y() + pad, iconWidth, iconHeight);

        int textX = rect.x() + pad + iconWidth + 8;
        int textWidth = Math.max(0, rect.right() - pad - textX);
        if (picked) textWidth = Math.max(0, textWidth - 14); // leave room for the tick
        int nameY = rect.y() + (rect.height() - 22) / 2;
        graphics.drawString(font, fit(Component.translatable(item.nameKey()).getString(), textWidth),
                textX, nameY, withAlpha(TEXT, fade), false);
        graphics.drawString(font, fit(metaLine(item), textWidth), textX, nameY + 13,
                withAlpha(MUTED, fade), false);

        if (picked) {
            String mark = "\u2713";
            graphics.drawString(font, mark, rect.right() - pad - font.width(mark), nameY,
                    withAlpha(PICKED_ACCENT, fade), true);
        }
    }

    private void drawScrollbar(GuiGraphics graphics, float fade) {
        LoadoutLayout.Rect track = layout.scrollbarTrack();
        if (track.width() <= 0 || layout.maxScroll() <= 0) return;
        graphics.fill(track.x(), track.y(), track.right(), track.bottom(), withAlpha(0x22FFFFFF, fade));
        LoadoutLayout.Rect thumb = layout.scrollbarThumb();
        graphics.fill(thumb.x(), thumb.y(), thumb.right(), thumb.bottom(), withAlpha(ACCENT, fade));
    }

    private void drawFooter(GuiGraphics graphics, float fade) {
        LoadoutLayout.Rect footer = layout.footer();
        String hints = Component.translatable(session.selectedId().isEmpty()
                ? "upgearsarena.loadout.hint" : "upgearsarena.loadout.selected.hint").getString();
        graphics.drawString(font, fit(hints, footer.width() - 4), footer.x(), footer.y(),
                withAlpha(MUTED, fade), false);
    }

    /** Short calibre label plus magazine size and fire modes; the ammo name is stripped of its colours. */
    private static String metaLine(LoadoutSession.Item item) {
        StringBuilder builder = new StringBuilder();
        String ammo = calibre(item.ammoKey());
        if (!ammo.isEmpty()) builder.append(ammo);
        if (item.magazine() > 0) {
            if (builder.length() > 0) builder.append("  ·  ");
            builder.append(item.magazine());
            if (!item.fireModes().isEmpty()) {
                builder.append("  ·  ").append(item.fireModes().toUpperCase(java.util.Locale.ROOT));
            }
        }
        return builder.toString();
    }

    /** "7.62x39mm Bullet" -> "7.62x39mm": the word for bullet is noise on a card that already shows the gun. */
    private static String calibre(String ammoKey) {
        if (ammoKey == null || ammoKey.isEmpty()) return "";
        String plain = ChatFormatting.stripFormatting(Component.translatable(ammoKey).getString()).trim();
        for (String suffix : new String[]{" Bullet", " Cartridge", " Ammo", " bullet", " cartridge"}) {
            if (plain.endsWith(suffix)) return plain.substring(0, plain.length() - suffix.length()).trim();
        }
        return plain;
    }

    private String tabLabel(String category) {
        String tacz = LoadoutCategory.translationKey(category);
        if (net.minecraft.locale.Language.getInstance().has(tacz)) {
            return Component.translatable(tacz).getString();
        }
        return Component.translatable("upgearsarena.loadout.category." + category).getString();
    }

    /** Truncates to the available width with an ellipsis instead of running over the neighbouring card. */
    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "...";
        int limit = Math.max(0, maxWidth - font.width(ellipsis));
        return font.plainSubstrByWidth(text, limit) + ellipsis;
    }

    private void outline(GuiGraphics graphics, LoadoutLayout.Rect rect, int color) {
        graphics.fill(rect.x(), rect.y(), rect.right(), rect.y() + 1, color);
        graphics.fill(rect.x(), rect.bottom() - 1, rect.right(), rect.bottom(), color);
        graphics.fill(rect.x(), rect.y(), rect.x() + 1, rect.bottom(), color);
        graphics.fill(rect.right() - 1, rect.y(), rect.right(), rect.bottom(), color);
    }

    /** Four open "L" brackets, the Modern HUD panel accent, so the panel is framed without a heavy border. */
    private void drawCornerBrackets(GuiGraphics graphics, LoadoutLayout.Rect rect, int color) {
        int arm = Math.min(BRACKET_ARM, Math.min(rect.width(), rect.height()) / 3);
        int thickness = BRACKET_THICKNESS;
        // top-left, top-right, bottom-left, bottom-right
        graphics.fill(rect.x(), rect.y(), rect.x() + arm, rect.y() + thickness, color);
        graphics.fill(rect.x(), rect.y(), rect.x() + thickness, rect.y() + arm, color);
        graphics.fill(rect.right() - arm, rect.y(), rect.right(), rect.y() + thickness, color);
        graphics.fill(rect.right() - thickness, rect.y(), rect.right(), rect.y() + arm, color);
        graphics.fill(rect.x(), rect.bottom() - thickness, rect.x() + arm, rect.bottom(), color);
        graphics.fill(rect.x(), rect.bottom() - arm, rect.x() + thickness, rect.bottom(), color);
        graphics.fill(rect.right() - arm, rect.bottom() - thickness, rect.right(), rect.bottom(), color);
        graphics.fill(rect.right() - thickness, rect.bottom() - arm, rect.right(), rect.bottom(), color);
    }

    private float fade() {
        long elapsed = System.currentTimeMillis() - openedAt;
        if (elapsed >= FADE_IN_MS) return 1.0F;
        float progress = (float) elapsed / FADE_IN_MS;
        return 1.0F - (1.0F - progress) * (1.0F - progress);
    }

    private static int withAlpha(int argb, float factor) {
        int alpha = Math.round(((argb >>> 24) & 0xFF) * Math.max(0.0F, Math.min(1.0F, factor)));
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        ensureLayout();
        int tab = layout.tabAt(mouseX, mouseY);
        if (tab >= 0) {
            session.showTab(session.tabs().get(tab));
            rebuildLayout();
            layout.setScroll(0);
            return true;
        }
        int card = layout.cardAt(mouseX, mouseY);
        if (card >= 0) {
            session.setCursor(card);
            LoadoutSession.Item item = session.visible().get(card);
            ArenaClient.pickLoadout(item.id());
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        ensureLayout();
        if (!layout.gridContains(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        layout.scrollBy((int) Math.round(-scrollY * 24));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ArenaClient.handlePickerKey(keyCode, scanCode)) {
            ensureLayout();
            layout.ensureVisible(session.cursor());
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        super.tick();
        if (!session.active() && minecraft != null && minecraft.screen == this) minecraft.setScreen(null);
        ensureLayout();
        // Only follow the cursor when it actually moved, so a manual scroll is not snapped back every tick.
        if (session.cursor() != lastCursor) {
            lastCursor = session.cursor();
            layout.ensureVisible(session.cursor());
        }
    }

    @Override
    public void onClose() {
        ArenaClient.dismissLoadoutWindow(session.window());
        super.onClose();
    }

    /** Drops cached gun art so a resource reload cannot keep stale textures. */
    public static void invalidateIcons() {
        GunIcons.clearCaches();
    }

}
