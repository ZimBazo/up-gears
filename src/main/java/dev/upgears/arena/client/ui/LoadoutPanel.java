package dev.upgears.arena.client.ui;

import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import dev.upgears.arena.client.LoadoutSession;
import dev.upgears.arena.game.LoadoutCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Loadout menu drawn by LDLib2 as a HUD overlay: no Minecraft screen is opened, and outside its own
 * rectangle the game keeps full control of the mouse.
 *
 * <p>The tree is built once; {@link #sync(LoadoutSession)} pushes state into it every frame and only
 * rebuilds the tab bar or the card grid when the catalogue or the open tab actually changes. All
 * appearance comes from {@code assets/upgearsarena/lss/loadout.lss} through class names, so palette
 * changes never touch Java; only state-dependent values (the picked-card border, the open animation)
 * are set from code.</p>
 */
public final class LoadoutPanel {
    /** Stylesheet attached by {@link LoadoutScreen}; kept here so the path lives with the tree. */
    public static final ResourceLocation STYLESHEET =
            ResourceLocation.fromNamespaceAndPath("upgearsarena", "lss/loadout");

    /** Same sentinel TaCZ uses when a gun pack ships no HUD texture. */
    private static final ResourceLocation MISSING_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("minecraft", "missingno");

    private static final int ICON_WIDTH = 116;
    private static final int ICON_HEIGHT = 24;
    private static final int CARD_WIDTH = 124;
    private static final int CARD_HEIGHT = 56;
    private static final float PANEL_WIDTH_RATIO = 0.96F;
    private static final float PANEL_HEIGHT_RATIO = 0.70F;
    /** Line heights, given explicitly: without them the two text lines draw on top of each other. */
    private static final int NAME_HEIGHT = 10;
    private static final int META_HEIGHT = 9;

    /** Fade-in duration of the whole panel, in milliseconds. Short enough to never delay a pick. */
    private static final long FADE_IN_MS = 180L;
    /** How far the panel slides down towards its final position while fading in, in GUI pixels. */
    private static final float SLIDE_DISTANCE = 10.0F;

    private static final int BACKDROP_RGB = 0x080C14;
    private static final int BACKDROP_ALPHA = 0xD8;
    private static final int PANEL_RGB = 0x0E1622;
    private static final int PANEL_ALPHA = 0xF0;
    private static final int TEXT_COLOR = 0xFFF2F6FC;
    private static final int MUTED_COLOR = 0xFF9FB2C8;
    private static final int PICKED_BORDER = 0xFF4FD48A;
    private static final int PICKED_BORDER_FILL = 0x004FD48A;

    private final Consumer<String> onPick;
    private final UIElement root;
    private final UIElement backdrop;
    private final UIElement panel;
    private final TextElement countdown;
    private final UIElement tabBar;
    private final ScrollerView scroller;
    private final UIElement cardGrid;
    private final TextElement footer;

    private final IGuiTexture backdropTexture = new ColorRectTexture(alpha(BACKDROP_ALPHA, BACKDROP_RGB));
    private final IGuiTexture panelTexture = new ColorRectTexture(alpha(PANEL_ALPHA, PANEL_RGB));

    private String renderedTabs = "";
    private String renderedTab = "";
    private String renderedCardState = "";
    private String hoveredId = "";
    private final Map<String, Button> tabButtons = new HashMap<>();
    private final List<UIElement> cardElements = new ArrayList<>();
    private final Map<String, UIElement> cardById = new HashMap<>();
    private final Map<String, GunIconElement> iconElements = new HashMap<>();
    private final Map<String, ResourceLocation> iconCache = new HashMap<>();
    private int lastCursor = -1;
    private boolean openFlag;
    private boolean resizeLogged;
    private long openedAt;
    private boolean animating;
    private float panelLeft;
    private float panelTop;
    private float panelWidth;
    private float panelHeight;

    public LoadoutPanel(Consumer<String> onPick) {
        this.onPick = onPick;

        TextElement title = new TextElement();
        title.setText(Component.translatable("upgearsarena.loadout.title"));
        title.addClass("arena-title");
        title.textStyle(style -> style.textColor(TEXT_COLOR).fontSize(14.0F).textShadow(true));
        title.layout(layout -> layout.flexGrow(1.0F).height(16.0F));

        countdown = new TextElement();
        countdown.addClass("arena-timer");
        countdown.textStyle(style -> style.textColor(MUTED_COLOR).fontSize(10.0F));
        countdown.layout(layout -> layout.height(16.0F));

        UIElement header = new UIElement();
        header.addClass("arena-header");
        header.layout(layout -> layout.widthPercent(100.0F).height(16.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).gapColumn(8.0F));
        header.addChildren(title, countdown);

        tabBar = new UIElement();
        tabBar.addClass("arena-tabbar");
        tabBar.layout(layout -> layout.widthPercent(100.0F).height(18.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).gapColumn(4.0F));

        cardGrid = new UIElement();
        cardGrid.addClass("arena-grid");
        cardGrid.layout(layout -> layout.widthPercent(100.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW)
                .flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP).gapAll(4.0F));

        scroller = new ScrollerView();
        scroller.addClass("arena-scroller");
        scroller.layout(layout -> layout.widthPercent(100.0F).flexGrow(1.0F));
        // The framework's theme paints scroller containers (.__scroller_scroll_container__), which showed
        // up as a grey slab behind the cards. The panel behind it must show through instead.
        scroller.style(style -> style.background(IGuiTexture.EMPTY));
        scroller.viewPort(view -> view.style(style -> style.background(IGuiTexture.EMPTY)));
        scroller.viewContainer(view -> view.style(style -> style.background(IGuiTexture.EMPTY)));
        scroller.addScrollViewChild(cardGrid);

        footer = new TextElement();
        footer.addClass("arena-footer");
        footer.textStyle(style -> style.textColor(MUTED_COLOR).fontSize(9.0F));
        footer.layout(layout -> layout.widthPercent(100.0F).height(12.0F));

        panel = new UIElement();
        panel.addClass("arena-panel");
        panel.layout(layout -> layout.widthPercent(96.0F).heightPercent(70.0F).paddingAll(8.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.COLUMN).gapRow(6.0F));
        panel.style(style -> style.background(panelTexture));
        panel.addChildren(header, tabBar, scroller, footer);

        backdrop = new UIElement();
        backdrop.addClass("arena-backdrop");
        backdrop.layout(layout -> layout.positionType(dev.vfyjxf.taffy.style.TaffyPosition.ABSOLUTE)
                .left(0.0F).top(0.0F).widthPercent(100.0F).heightPercent(100.0F));
        backdrop.style(style -> style.background(backdropTexture));

        root = new UIElement();
        root.layout(layout -> layout.widthPercent(100.0F).heightPercent(100.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.COLUMN)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)
                .justifyContent(dev.vfyjxf.taffy.style.AlignContent.CENTER));
        root.addChildren(backdrop, panel);
        root.setDisplay(false);
    }

    /** Tree root registered with LDLib2. */
    public UIElement root() {
        return root;
    }

    /** True while the menu is on screen. */
    public boolean isOpen() {
        return openFlag;
    }

    /** True when the GUI-scaled point lies inside the panel, so the click belongs to the UI. */
    public boolean panelContains(double guiX, double guiY) {
        if (!openFlag) return false;
        return guiX >= panelLeft && guiX <= panelLeft + panelWidth
                && guiY >= panelTop && guiY <= panelTop + panelHeight;
    }

    /**
     * Sizes the tree in real GUI pixels.
     *
     * <p>Percent sizes chained through root and panel resolved against different boxes in a screen (the
     * card grid and the header ended up wider than the panel background), so the panel gets explicit pixel
     * dimensions derived from the screen and only its children use percentages.</p>
     */
    public void resize(int screenWidth, int screenHeight) {
        int panelWidth = Math.round(screenWidth * PANEL_WIDTH_RATIO);
        int panelHeight = Math.round(screenHeight * PANEL_HEIGHT_RATIO);
        root.layout(layout -> layout.width(screenWidth).height(screenHeight));
        panel.layout(layout -> layout.width(panelWidth).height(panelHeight));
        resizeLogged = true;
    }

    /** True once {@link #resize(int, int)} ran, so a missing call is visible in the log. */
    public boolean isResized() {
        return resizeLogged;
    }

    /** Pushes session state into the widgets; safe to call every frame. */
    public void sync(LoadoutSession session) {
        boolean active = session.active();
        if (active != openFlag) {
            openFlag = active;
            root.setDisplay(active);
            if (active) {
                openedAt = System.currentTimeMillis();
                animating = true;
            } else {
                animating = false;
            }
        }
        if (!active) {
            renderedTabs = "";
            renderedTab = "";
            renderedCardState = "";
            hoveredId = "";
            lastCursor = -1;
            clearCards();
            return;
        }
        if (animating) animate();
        panelLeft = panel.getPositionX();
        panelTop = panel.getPositionY();
        panelWidth = panel.getSizeWidth();
        panelHeight = panel.getSizeHeight();

        countdown.setText(Component.translatable("upgearsarena.loadout.timer", session.secondsRemaining()));
        footer.setText(footerText(session));

        String tabs = String.join(",", session.tabs());
        if (!tabs.equals(renderedTabs)) {
            renderedTabs = tabs;
            rebuildTabs(session);
        }
        styleTabs(session);
        if (!session.activeTab().equals(renderedTab)) {
            renderedTab = session.activeTab();
            rebuildCards(session);
        }
        updateCardStates(session);
    }

    /**
     * Fade and slide the panel in. The window is the same one the server keeps open for the whole
     * spawn protection, so this animation only ever runs on the frame the state opens - it can never
     * shorten the picker or close it on its own.
     */
    private void animate() {
        long elapsed = System.currentTimeMillis() - openedAt;
        float progress = elapsed >= FADE_IN_MS ? 1.0F : (float) elapsed / FADE_IN_MS;
        if (progress >= 1.0F) {
            animating = false;
            backdrop.style(style -> style.background(backdropTexture));
            panel.style(style -> style.background(panelTexture));
            panel.layout(layout -> layout.marginTop(0.0F));
            return;
        }
        // Quadratic ease-out keeps the motion calm while the alpha catches up quickly.
        float eased = 1.0F - (1.0F - progress) * (1.0F - progress);
        int backdropAlpha = (int) (BACKDROP_ALPHA * eased);
        int panelAlpha = (int) (PANEL_ALPHA * eased);
        backdrop.style(style -> style.background(new ColorRectTexture(alpha(backdropAlpha, BACKDROP_RGB))));
        panel.style(style -> style.background(new ColorRectTexture(alpha(panelAlpha, PANEL_RGB))));
        panel.layout(layout -> layout.marginTop(SLIDE_DISTANCE * (1.0F - eased)));
    }

    private static int alpha(int alpha, int rgb) {
        return (alpha & 0xFF) << 24 | (rgb & 0xFFFFFF);
    }

    /** Footer states the current pick by name, so a player coming back from a respawn sees the gun. */
    private static Component footerText(LoadoutSession session) {
        String selected = session.selectedId();
        if (selected.isEmpty()) return Component.translatable("upgearsarena.loadout.hint");
        Component name = null;
        for (LoadoutSession.Item item : session.items()) {
            if (item.id().equals(selected)) {
                name = Component.translatable(item.nameKey());
                break;
            }
        }
        // The pick can be a gun that is no longer in the catalogue after a pack change; still report it.
        Component label = Component.translatable("upgearsarena.loadout.selected",
                name == null ? Component.literal(shortId(selected)) : name);
        return label.copy().append(Component.literal("  ·  ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.translatable("upgearsarena.loadout.selected.hint"));
    }

    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    /**
     * Tab label: TaCZ's own {@code tacz.type.*.name} when the gun pack localised it, otherwise our own
     * {@code upgearsarena.loadout.category.*} label - a pack without a locale must not show raw keys.
     */
    private static Component tabLabel(String category) {
        String tacz = LoadoutCategory.translationKey(category);
        if (net.minecraft.locale.Language.getInstance().has(tacz)) return Component.translatable(tacz);
        return Component.translatable("upgearsarena.loadout.category." + category);
    }

    private void rebuildTabs(LoadoutSession session) {
        tabBar.clearAllChildren();
        tabButtons.clear();
        for (String tab : session.tabs()) {
            Button button = new Button();
            button.setText(tabLabel(tab));
            button.addClass("arena-tab");
            button.textStyle(style -> style.textColor(TEXT_COLOR).fontSize(10.0F));
            button.layout(layout -> layout.height(16.0F));
            button.setOnClick(event -> session.showTab(tab));
            tabButtons.put(tab, button);
            tabBar.addChild(button);
        }
    }

    private void styleTabs(LoadoutSession session) {
        for (Map.Entry<String, Button> entry : tabButtons.entrySet()) {
            boolean activeTab = entry.getKey().equals(session.activeTab());
            entry.getValue().setClasses(activeTab
                    ? new String[]{"arena-tab", "arena-tab-selected"}
                    : new String[]{"arena-tab"});
        }
    }

    private void rebuildCards(LoadoutSession session) {
        clearCards();
        for (LoadoutSession.Item item : session.visible()) {
            UIElement card = buildCard(item);
            cardById.put(item.id(), card);
            cardElements.add(card);
            cardGrid.addChild(card);
        }
        if (cardElements.isEmpty()) {
            // An empty pack must explain itself instead of showing a blank panel.
            TextElement empty = new TextElement();
            empty.setText(Component.translatable("upgearsarena.loadout.empty"));
            empty.addClass("arena-empty");
            empty.layout(layout -> layout.paddingAll(4.0F));
            cardGrid.addChild(empty);
        }
    }

    private void clearCards() {
        cardGrid.clearAllChildren();
        cardElements.clear();
        cardById.clear();
        iconElements.clear();
        hoveredId = "";
        lastCursor = -1;
        renderedCardState = "";
    }

    private UIElement buildCard(LoadoutSession.Item item) {
        ResourceLocation iconTexture = iconTexture(item.id());
        GunIconElement icon = new GunIconElement(iconTexture);
        icon.layout(layout -> layout.width(ICON_WIDTH).height(ICON_HEIGHT));
        iconElements.put(item.id(), icon);

        TextElement name = new TextElement();
        name.setText(fit(Component.translatable(item.nameKey()), CARD_WIDTH - 8));
        name.addClass("arena-card-name");
        name.textStyle(style -> style.textColor(TEXT_COLOR).fontSize(9.0F));
        name.layout(layout -> layout.widthPercent(100.0F).height(NAME_HEIGHT));

        TextElement meta = new TextElement();
        meta.setText(fit(metaText(item), CARD_WIDTH - 8));
        meta.addClass("arena-card-meta");
        meta.textStyle(style -> style.textColor(MUTED_COLOR).fontSize(8.0F));
        meta.layout(layout -> layout.widthPercent(100.0F).height(META_HEIGHT));

        // Vertical card: silhouette on top, name and calibre under it. Long gun names stay readable
        // because the text gets the full card width instead of the strip left over next to the sprite.
        UIElement details = new UIElement();
        details.layout(layout -> layout.widthPercent(100.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.COLUMN).gapRow(1.0F));
        details.addChildren(name, meta);

        UIElement card = new UIElement();
        card.addClass("arena-card");
        card.layout(layout -> layout.width(CARD_WIDTH).height(CARD_HEIGHT).paddingAll(4.0F)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.COLUMN)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).gapRow(2.0F));
        card.addChildren(icon, details);
        card.addEventListener(UIEvents.CLICK, event -> onPick.accept(item.id()));
        // Hover is a class, not an inline colour, so the picked/cursor rules keep winning.
        card.addEventListener(UIEvents.MOUSE_ENTER, event -> hoveredId = item.id());
        card.addEventListener(UIEvents.MOUSE_LEAVE, event -> {
            if (hoveredId.equals(item.id())) hoveredId = "";
        });
        return card;
    }

    private static Component metaText(LoadoutSession.Item item) {
        List<Component> parts = new ArrayList<>(2);
        if (!item.ammoKey().isEmpty()) parts.add(Component.translatable(item.ammoKey()));
        if (item.magazine() > 0) {
            String modes = item.fireModes().isEmpty() ? "" : " · " + item.fireModes().toUpperCase(java.util.Locale.ROOT);
            parts.add(Component.literal(item.magazine() + modes));
        }
        if (parts.isEmpty()) return Component.empty();
        Component result = parts.get(0);
        for (int index = 1; index < parts.size(); index++) {
            result = result.copy().append(Component.literal("  ·  ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(parts.get(index));
        }
        return result;
    }

    /**
     * Shortens a label to the card width. Without this a long gun or calibre name runs past the card and
     * over its neighbour, which is what made the grid unreadable.
     */
    private static Component fit(Component component, int maxWidth) {
        net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
        if (font == null || font.width(component) <= maxWidth) return component;
        String text = component.getString();
        int limit = Math.max(0, maxWidth - font.width(ELLIPSIS));
        return Component.literal(font.plainSubstrByWidth(text, limit) + ELLIPSIS);
    }

    private static final String ELLIPSIS = "...";

    private void updateCardStates(LoadoutSession session) {
        String state = session.selectedId() + '|' + session.cursor() + '|' + hoveredId;
        if (state.equals(renderedCardState)) return;
        renderedCardState = state;
        String cursorId = visibleId(session, session.cursor());
        for (Map.Entry<String, UIElement> entry : cardById.entrySet()) {
            String id = entry.getKey();
            List<String> classes = new ArrayList<>(4);
            classes.add("arena-card");
            if (id.equals(hoveredId)) classes.add("arena-card-hover");
            if (id.equals(cursorId)) classes.add("arena-card-cursor");
            boolean picked = session.isSelected(id);
            if (picked) classes.add("arena-card-picked");
            entry.getValue().setClasses(classes.toArray(String[]::new));
            // The accent border is the one state-dependent look with no LSS border syntax we trust.
            entry.getValue().style(style -> style.overlay(picked
                    ? new ColorBorderTexture(PICKED_BORDER, PICKED_BORDER_FILL) : IGuiTexture.EMPTY));
        }
        int cursor = session.cursor();
        if (cursor >= 0 && cursor < cardElements.size()) {
            UIElement card = cardElements.get(cursor);
            if (cursor != lastCursor) {
                lastCursor = cursor;
                scroller.scrollToChildDelayed(card);
            }
        }
    }

    private static String visibleId(LoadoutSession session, int index) {
        List<LoadoutSession.Item> visible = session.visible();
        return index >= 0 && index < visible.size() ? visible.get(index).id() : "";
    }

    /** TaCZ HUD silhouette for a gun, cached per gun id; falls back to its slot texture. */
    /** TaCZ HUD silhouette for a gun, cached per gun id; falls back to its slot texture. */
    private ResourceLocation iconTexture(String gunId) {
        if (iconCache.containsKey(gunId)) return iconCache.get(gunId);
        ResourceLocation texture = null;
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        GunDisplayInstance display = id == null ? null
                : TimelessAPI.getClientGunIndex(id).map(ClientGunIndex::getDefaultDisplay).orElse(null);
        if (display != null) {
            ResourceLocation hud = display.getHUDTexture();
            if (hud != null && !MISSING_TEXTURE.equals(hud)) {
                texture = hud;
            } else if (display.getSlotTexture() != null && !MISSING_TEXTURE.equals(display.getSlotTexture())) {
                texture = display.getSlotTexture();
            }
        }
        iconCache.put(gunId, texture);
        return texture;
    }

    /** Clears caches that must not survive a resource reload or reconnect. */
    public void invalidate() {
        iconCache.clear();
        iconElements.clear();
        GunIconElement.invalidate();
        renderedTab = "";
        renderedTabs = "";
        renderedCardState = "";
        hoveredId = "";
        lastCursor = -1;
        animating = false;
    }
}
