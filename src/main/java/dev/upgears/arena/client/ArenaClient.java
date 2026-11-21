package dev.upgears.arena.client;

import dev.upgears.arena.UpGearsArena;
import dev.upgears.arena.client.ui.HudPalette;
import dev.upgears.arena.client.ui.HudPanel;
import dev.upgears.arena.network.ArenaPayloads;
import dev.upgears.arena.network.LoadoutOption;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

import java.util.List;

@Mod(value = UpGearsArena.MOD_ID, dist = Dist.CLIENT)
public final class ArenaClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation HUD_LAYER = ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "loadout_hud");
    private static final ResourceLocation KILL_FEED_LAYER = ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "kill_feed_hud");
    /** Kill feed is anchored to the top-right corner, CS-style. */
    private static final int FEED_MARGIN_RIGHT = 5;
    private static final int FEED_MARGIN_TOP = 5;
    /** One row must fit a 16x16 item icon, which is why it is taller than a text line. */
    private static final int FEED_ROW_HEIGHT = 18;
    /** Symmetric plate padding of one kill feed row: 8 px left and 8 px right of the content. */
    private static final int FEED_PLATE_PADDING = 8;
    /** Gap between two kill feed segments; wider than a space so wide silhouettes do not merge with names. */
    private static final int FEED_WORD_GAP = 6;
    /**
     * Height of the pixels the font actually paints for a line: glyphs are an 8 px cell inside the
     * 9 px {@code font.lineHeight}. Centring on lineHeight instead shifts the text 1 px above the
     * icons, which is why icons used to look low next to the names.
     */
    private static final int TEXT_GLYPH_HEIGHT = 8;
    /**
     * Score strip geometry. A single row of content - two team blocks and the clock - on a plain dark fill
     * with no frame, no dividers, no team bars and no labels; the numbers themselves carry the team colour.
     * Every other coordinate in {@link #renderMatchHudPanel} is derived from these numbers.
     */
    private static final int SCORE_PANEL_WIDTH = 120;
    private static final int SCORE_PANEL_HEIGHT = 20;
    private static final int SCORE_PANEL_TOP = 6;
    private static final int SCORE_PANEL_PADDING = 4;
    private static final int SCORE_BLOCK_WIDTH = 24;
    /** One shared type scale for the kill counts and the clock, so the row reads as a single line. */
    private static final float SCORE_TYPE_SCALE = 1.25F;
    /** Vertical centring inside the strip: (20 - 10) / 2 = 5, so the glyph occupies rows 5..14. */
    private static final int SCORE_TYPE_TOP = (SCORE_PANEL_HEIGHT - Math.round(8 * SCORE_TYPE_SCALE)) / 2;
    private static final int SCOREBOARD_MAX_WIDTH = 560;
    private static final int SCOREBOARD_TOP = 44;
    private static final int SCOREBOARD_ROW_HEIGHT = 12;
    /** Side padding of the board and of every column inside it. */
    private static final int SCOREBOARD_PADDING = 12;
    /** Top and bottom padding are the same, so the content block sits optically centred. */
    private static final int SCOREBOARD_TOP_PADDING = 10;
    private static final int SCOREBOARD_BOTTOM_PADDING = 10;
    /** Gap between two header lines (column header -> rule, rule -> first row). */
    private static final int SCOREBOARD_GAP = 4;
    /** The team title needs more air than the rest: 8 px instead of 4 before the column header. */
    private static final int SCOREBOARD_TITLE_GAP = 8;
    /** Highlight bleed of a row past its column, so the strip does not touch the text. */
    private static final int SCOREBOARD_ROW_BLEED = 6;
    /**
     * Distance from the panel's top edge to the first row highlight: top padding + title line + gap +
     * column header line + gap + rule + gap.
     */
    private static final int SCOREBOARD_HEADER_HEIGHT = SCOREBOARD_TOP_PADDING + TEXT_GLYPH_HEIGHT
            + SCOREBOARD_TITLE_GAP + TEXT_GLYPH_HEIGHT + SCOREBOARD_GAP + 1 + SCOREBOARD_GAP;
    private static final int SCOREBOARD_COLUMN_GAP = 16;
    /** Clearance between the scaled HUD strip above and the Tab board or its results banner. */
    private static final int SCOREBOARD_HUD_GAP = 6;
    /** Height of the "MATCH OVER" line drawn above the board: one 8 px glyph row. */
    private static final int RESULTS_HEADER_HEIGHT = 8;
    private static final int WEAPON_ICON_SIZE = 16;
    /** Target height of a wide weapon silhouette; the row stays 18 px tall either way. */
    private static final int TEXTURE_ICON_HEIGHT = 10;
    /** Silhouettes keep their aspect ratio, but never get wider than this. */
    private static final int TEXTURE_ICON_MAX_WIDTH = 42;
    /**
     * Side of the headshot marker, drawn 1:1 so nearest-neighbour blitting keeps it crisp at GUI scale
     * 2 and 3. 8 px matches the vanilla skeleton head face used as the icon.
     */
    private static final int HEADSHOT_MARKER_WIDTH = 8;
    /** TaCZ reports a missing HUD texture through this resource; treat it as "no icon". */
    private static final ResourceLocation MISSING_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("minecraft", "missingno");
    private static final java.util.Map<String, WeaponIcon> weaponIconCache = new java.util.HashMap<>();
    /** One cached GUI render type per icon texture, created on first use. */
    private static final java.util.Map<ResourceLocation, net.minecraft.client.renderer.RenderType> ICON_RENDER_TYPES =
            new java.util.HashMap<>();
    /** Superb Warfare gun item class and its per-gun icon accessor, resolved lazily via reflection. */
    private static final String SBW_GUN_ITEM = "com.atsuishio.superbwarfare.item.gun.GunItem";
    private static java.lang.reflect.Method sbwGunIconMethod;
    private static boolean sbwIconLookupDone;
    /**
     * The marker is the vanilla skeleton's face, sampled straight from its entity texture (a 64x32
     * sheet, head front at 8,8..16,16). Reading the vanilla texture instead of shipping a copy keeps
     * the mod free of Mojang art and lets resource packs restyle the icon for free.
     */
    private static final ResourceLocation SKELETON_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("minecraft", "textures/entity/skeleton/skeleton.png");
    private static final float SKELETON_FACE_U = 8.0F;
    private static final float SKELETON_FACE_V = 8.0F;
    private static final int SKELETON_TEXTURE_WIDTH = 64;
    private static final int SKELETON_TEXTURE_HEIGHT = 32;
    private static final int KILLER_FALLBACK_COLOR = 0xFFE8EEF6;
    private static final int BLUE_NAME_COLOR = HudPalette.BLUE;
    private static final int RED_NAME_COLOR = HudPalette.RED;
    private static final int WEAPON_COLOR = 0xFFC4CDD8;
    private static final KeyMapping PREVIOUS = new KeyMapping("key.upgearsarena.loadout_previous", 263, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping NEXT = new KeyMapping("key.upgearsarena.loadout_next", 262, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping SELECT = new KeyMapping("key.upgearsarena.loadout_select", 257, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping TAB_PREVIOUS = new KeyMapping("key.upgearsarena.loadout_tab_previous", 265, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping TAB_NEXT = new KeyMapping("key.upgearsarena.loadout_tab_next", 264, KeyMapping.CATEGORY_GAMEPLAY);
    /** PageUp / PageDown: jump a whole page of cards inside the open tab, never across tabs. */
    private static final KeyMapping PAGE_PREVIOUS = new KeyMapping("key.upgearsarena.loadout_page_previous", 266, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping PAGE_NEXT = new KeyMapping("key.upgearsarena.loadout_page_next", 267, KeyMapping.CATEGORY_GAMEPLAY);
    /**
     * Digit quick-pick: element 0 is the {@code 1} key, element 8 the {@code 9} key. Every digit keeps
     * its own mapping so a player can rebind one without losing the other eight. Defaults sit on the
     * number row, which also drives the vanilla hotbar; that is intentional, and the vanilla keys are
     * untouched - while the picker is closed ours are only drained, never acted on.
     */
    private static final KeyMapping[] QUICK_PICK = {
            new KeyMapping("key.upgearsarena.loadout_quick_1", 49, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_2", 50, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_3", 51, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_4", 52, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_5", 53, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_6", 54, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_7", 55, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_8", 56, KeyMapping.CATEGORY_GAMEPLAY),
            new KeyMapping("key.upgearsarena.loadout_quick_9", 57, KeyMapping.CATEGORY_GAMEPLAY)};
    /** Every picker mapping: drained each tick, and acted on only while the picker is open. */
    private static final List<KeyMapping> PICKER_KEYS = pickerKeys();
    private static volatile ArenaPayloads.MatchHudState matchHud =
            new ArenaPayloads.MatchHudState(false, 0, 0, 0);
    private static volatile ArenaPayloads.ScoreboardState scoreboard =
            new ArenaPayloads.ScoreboardState(false, false, List.of(), List.of());
    private static volatile String markerDimension = "";
    private static volatile List<BlockPos> blueMarkerPositions = List.of();
    private static volatile List<BlockPos> redMarkerPositions = List.of();
    private static final KillFeedState killFeed = new KillFeedState();
    private static final LoadoutSession loadoutSession = new LoadoutSession();
    /** Wall-clock second of the last {@link LoadoutSession#tickSecond()} call while the menu is open. */
    private static long lastLoadoutSecond;
    /** Set while {@code /arena debug hud} keeps a previewed match HUD on screen; 0 = no preview. */
    private static volatile long matchHudPreviewUntil;
    /** True once the current feed has been logged as drawn, so the log stays at one line per feed. */
    private static boolean killFeedFrameLogged;
    /** Window id the player closed with ESC, so a state refresh cannot reopen the picker right away. */
    private static long dismissedLoadoutWindow = -1L;

    public ArenaClient(IEventBus modEventBus, ModContainer container) {
        modEventBus.addListener(this::registerKeys);
        modEventBus.addListener(this::registerGuiLayer);
        NeoForge.EVENT_BUS.register(ArenaClientEvents.class);
    }

    /** All picker mappings in one list, so registration and draining stay in step with each other. */
    private static List<KeyMapping> pickerKeys() {
        List<KeyMapping> keys = new java.util.ArrayList<>(List.of(PREVIOUS, NEXT, SELECT, TAB_PREVIOUS, TAB_NEXT,
                PAGE_PREVIOUS, PAGE_NEXT));
        keys.addAll(List.of(QUICK_PICK));
        return List.copyOf(keys);
    }

    private void registerKeys(RegisterKeyMappingsEvent event) {
        for (KeyMapping key : PICKER_KEYS) event.register(key);
    }

    private void registerGuiLayer(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR, HUD_LAYER, ArenaClient::renderHud);
        event.registerAbove(VanillaGuiLayers.HOTBAR, KILL_FEED_LAYER, ArenaClient::renderKillFeed);
        event.wrapLayer(VanillaGuiLayers.TAB_LIST, original -> (graphics, deltaTracker) -> {
            Minecraft minecraft = Minecraft.getInstance();
            // Once the round is over the board stays up on its own; during the match it is a Tab view.
            if (scoreboard.resultsVisible()
                    || (minecraft.options.keyPlayerList.isDown() && scoreboard.matchActive())) {
                renderScoreboard(graphics, minecraft);
            } else {
                original.render(graphics, deltaTracker);
            }
        });
        LOGGER.info("Arena HUD layers registered above {}: {}, {} (loadout picker is a screen)",
                VanillaGuiLayers.HOTBAR, HUD_LAYER, KILL_FEED_LAYER);
    }

    public static void setLoadoutState(ArenaPayloads.LoadoutState state) {
        boolean wasActive = loadoutSession.active();
        long previousWindow = loadoutSession.window();
        boolean applied = loadoutSession.apply(state.windowId(), state.active(), sessionItems(state),
                state.selectedId(), state.secondsRemaining());
        if (!applied) {
            // A state for an older window arrived late (for example the close of the previous spawn).
            LOGGER.info("Loadout state ignored as stale: window={} currentWindow={} active={} seconds={}",
                    state.windowId(), previousWindow, state.active(), state.secondsRemaining());
            return;
        }
        if (state.active() && !wasActive) {
            // The advisory countdown starts on a full wall-clock second, so the number shown never
            // jumps down one immediately after the menu opens.
            lastLoadoutSecond = System.currentTimeMillis() / 1000L;
        }
        if (state.windowId() != previousWindow || wasActive != state.active()) {
            LOGGER.info("Loadout state applied: active={} window={} options={} catalogue={} selected={} seconds={}",
                    state.active(), state.windowId(), state.options().size(), loadoutSession.items().size(),
                    state.selectedId(), state.secondsRemaining());
        } else {
            LOGGER.debug("Loadout state refreshed: active={} window={} selected={} seconds={}",
                    state.active(), state.windowId(), state.selectedId(), state.secondsRemaining());
        }
    }

    /**
     * Forgets the menu locally. Only the "there is no world any more" path uses this: every regular
     * open/close arrives from the server, because the server owns whether the picker may be shown.
     */
    public static void resetLoadoutState() {
        loadoutSession.reset();
        lastLoadoutSecond = 0L;
        dismissedLoadoutWindow = -1L;
    }

    /** Client-side menu model, shared by the HUD panel and the key handling. */
    public static LoadoutSession loadoutSession() {
        return loadoutSession;
    }

    /**
     * Converts the network catalogue into the menu model. Categories and weapon stats are resolved on
     * the client from the TaCZ data, so the payload only carries what the server already knows.
     */
    private static List<LoadoutSession.Item> sessionItems(ArenaPayloads.LoadoutState state) {
        List<LoadoutSession.Item> items = new java.util.ArrayList<>(state.options().size());
        for (LoadoutOption option : state.options()) {
            items.add(new LoadoutSession.Item(option.id().toString(), option.nameKey(), option.category(),
                    option.ammoKey(), option.magazine(), option.fireModes()));
        }
        return items;
    }

    public static void setMatchHudState(ArenaPayloads.MatchHudState state) {
        matchHud = state;
        matchHudPreviewUntil = 0L;
    }

    /** Operator HUD preview from {@code /arena debug hud}; expires on its own. */
    public static void setMatchHudPreview(ArenaPayloads.MatchHudState state, long durationMillis) {
        matchHud = state;
        matchHudPreviewUntil = durationMillis <= 0L ? 0L : System.currentTimeMillis() + durationMillis;
    }

    /** True while the match HUD should be drawn: a live match, or an unexpired preview of one. */
    private static boolean matchHudVisible(long now) {
        if (!matchHud.active()) return false;
        if (matchHudPreviewUntil == 0L || now < matchHudPreviewUntil) return true;
        matchHudPreviewUntil = 0L;
        matchHud = new ArenaPayloads.MatchHudState(false, 0, 0, 0);
        return false;
    }

    public static void setScoreboardState(ArenaPayloads.ScoreboardState state) {
        scoreboard = state;
    }

    public static void setKillFeed(ArenaPayloads.KillFeedUpdate update) {
        killFeed.apply(update, System.currentTimeMillis());
    }

    public static void clearKillFeed() {
        killFeed.clear();
        killFeedFrameLogged = false;
        HitFeedback.clear();
        // Icon stacks are rebuilt from the registry afterwards, so a reload or reconnect cannot
        // leave stale items behind.
        weaponIconCache.clear();
    }

    public static void setMarkerPositions(ArenaPayloads.MarkerPositions payload) {
        markerDimension = payload.dimension();
        blueMarkerPositions = payload.bluePositions();
        redMarkerPositions = payload.redPositions();
    }

    public static String getMarkerDimension() { return markerDimension; }

    public static List<BlockPos> getBlueMarkerPositions() { return blueMarkerPositions; }

    public static List<BlockPos> getRedMarkerPositions() { return redMarkerPositions; }

    static void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            lastLoadoutSecond = 0L;
            drainPickerKeys();
            closePicker(minecraft);
            return;
        }
        if (loadoutSession.active()) {
            long second = System.currentTimeMillis() / 1000L;
            if (second != lastLoadoutSecond) {
                lastLoadoutSecond = second;
                loadoutSession.tickSecond();
            }
        }
        if (!loadoutSession.active()) {
            // The picker is closed: our mappings are still drained, because Minecraft queues a click on
            // every press whether or not anyone consumes it. Without this a digit or arrow pressed in
            // gameplay would fire as soon as a picker opened. Draining touches only our own mappings,
            // so vanilla gameplay keys (the hotbar numbers included) behave exactly as before.
            drainPickerKeys();
            closePicker(minecraft);
            return;
        }
        syncPickerScreen(minecraft);
    }

    /**
     * Opens the picker as a screen and closes it again when the server window ends.
     *
     * <p>The picker has to be a screen: with no screen open the game grabs the mouse, so there is no
     * pointer to hover or scroll the list with. The screen is not a pause screen, so the round keeps
     * running, and it closes itself the moment protection ends.</p>
     */
    private static void syncPickerScreen(Minecraft minecraft) {
        if (minecraft.screen instanceof dev.upgears.arena.client.LoadoutScreen) return;
        if (loadoutSession.window() == dismissedLoadoutWindow) return;
        // Never yank the player out of another screen (inventory, chat, pause); try again next tick.
        if (minecraft.screen != null) return;
        minecraft.setScreen(new dev.upgears.arena.client.LoadoutScreen());
    }

    private static void closePicker(Minecraft minecraft) {
        if (minecraft.screen instanceof dev.upgears.arena.client.LoadoutScreen) minecraft.setScreen(null);
    }

    /** Remembers that the player closed this window, so a one-second state refresh cannot reopen it. */
    public static void dismissLoadoutWindow(long window) {
        dismissedLoadoutWindow = window;
    }

    /** Sends one pick by gun id; the server stays authoritative and answers with a fresh state. */
    public static void pickLoadout(String gunId) {
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        Minecraft minecraft = Minecraft.getInstance();
        if (id == null || minecraft.getConnection() == null) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new ArenaPayloads.SelectLoadout(id));
    }

    /**
     * Runs the picker's own controls for a key event received by the picker screen.
     *
     * <p>Key mappings do not fire while a screen is open - the screen gets the raw key instead - so the
     * screen forwards the event here and the bindings stay in one place.</p>
     */
    public static boolean handlePickerKey(int keyCode, int scanCode) {
        if (!loadoutSession.active()) return false;
        if (TAB_PREVIOUS.matches(keyCode, scanCode)) { loadoutSession.moveTab(-1); return true; }
        if (TAB_NEXT.matches(keyCode, scanCode)) { loadoutSession.moveTab(1); return true; }
        if (PREVIOUS.matches(keyCode, scanCode)) { loadoutSession.moveCursor(-1); return true; }
        if (NEXT.matches(keyCode, scanCode)) { loadoutSession.moveCursor(1); return true; }
        if (PAGE_PREVIOUS.matches(keyCode, scanCode)) { loadoutSession.pageCursor(-1); return true; }
        if (PAGE_NEXT.matches(keyCode, scanCode)) { loadoutSession.pageCursor(1); return true; }
        for (int index = 0; index < QUICK_PICK.length; index++) {
            if (!QUICK_PICK[index].matches(keyCode, scanCode)) continue;
            // A digit past the end of the tab (or an empty tab) returns null and changes nothing.
            LoadoutSession.Item quick = loadoutSession.quickPick(index + 1);
            if (quick != null) pickLoadout(quick.id());
            return true;
        }
        if (SELECT.matches(keyCode, scanCode)) {
            LoadoutSession.Item item = loadoutSession.cursorItem();
            if (item != null) pickLoadout(item.id());
            return true;
        }
        return false;
    }

    /** Discards queued clicks on the picker mappings, so nothing pressed while closed can replay. */
    private static void drainPickerKeys() {
        for (KeyMapping key : PICKER_KEYS) {
            while (key.consumeClick()) {
                // Discarded on purpose: the picker is not open.
            }
        }
    }

    private static void renderHud(net.minecraft.client.gui.GuiGraphics graphics, net.minecraft.client.DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        if (matchHudVisible(System.currentTimeMillis())) renderMatchHud(graphics, minecraft);
        // The hit marker sits on the crosshair, so it is drawn last and is never scaled with the HUD.
        HitFeedback.render(graphics, minecraft);
    }

    private static void renderMatchHud(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft) {
        if (!dev.upgears.arena.ArenaClientConfig.flag(dev.upgears.arena.ArenaClientConfig.MATCH_HUD_ENABLED, true)) {
            return;
        }
        // Scaled about the top centre so the panel stays anchored to the middle of the screen.
        float scale = dev.upgears.arena.ArenaClientConfig.hudScale();
        HudScale.beginAt(graphics, scale, graphics.guiWidth() / 2.0F, 0.0F);
        try {
            renderMatchHudPanel(graphics, minecraft);
        } finally {
            HudScale.end(graphics);
        }
    }

    private static void renderMatchHudPanel(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft) {
        int center = graphics.guiWidth() / 2;
        int x = center - SCORE_PANEL_WIDTH / 2;
        int y = SCORE_PANEL_TOP;
        int rightBlockX = x + SCORE_PANEL_WIDTH - SCORE_PANEL_PADDING - SCORE_BLOCK_WIDTH;
        int seconds = Math.max(0, matchHud.secondsRemaining());
        String time = String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);

        // Dense fill so the TaCZ ammo counter cannot bleed through the score. No frame, no dividers and no
        // team bars: the strip is a single row of numbers, and the spacing alone separates the blocks.
        HudPanel.fill(graphics, x, y, SCORE_PANEL_WIDTH, SCORE_PANEL_HEIGHT, HudPalette.PANEL);

        drawTeamScore(graphics, minecraft, x + SCORE_PANEL_PADDING, y, true, matchHud.blueKills());
        drawTeamScore(graphics, minecraft, rightBlockX, y, false, matchHud.redKills());

        // Under a minute the clock turns amber, under ten seconds it blinks.
        int timerColor = seconds <= 10 ? blinkColor() : seconds <= 30 ? HudPalette.WARN : HudPalette.TEXT;
        drawScaledCentered(graphics, minecraft.font, time, x + SCORE_PANEL_WIDTH / 2, y + SCORE_TYPE_TOP,
                SCORE_TYPE_SCALE, timerColor);
        HudPanel.resetShaderColor();
    }

    /**
     * One team's block inside the score panel: the kill count centred in its block at the shared type scale.
     * There is no "Blue"/"Red" label - the coloured number and the coloured bar under it carry the team.
     */
    private static void drawTeamScore(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft,
                                      int blockX, int panelY, boolean blue, int kills) {
        int color = blue ? HudPalette.BLUE : HudPalette.RED;
        drawScaledCentered(graphics, minecraft.font, Integer.toString(kills),
                blockX + SCORE_BLOCK_WIDTH / 2, panelY + SCORE_TYPE_TOP, SCORE_TYPE_SCALE, color);
    }

    /** Alternate amber/transparent so the last ten seconds read as a warning without a flashing block. */
    private static int blinkColor() {
        return (System.currentTimeMillis() / 300L) % 2L == 0L ? HudPalette.WARN : HudPalette.alpha(HudPalette.WARN, 0.4F);
    }

    private static void drawScaled(net.minecraft.client.gui.GuiGraphics graphics,
                                   net.minecraft.client.gui.Font font, String text, int x, int y,
                                   float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, true);
        graphics.pose().popPose();
    }

    private static void drawScaledCentered(net.minecraft.client.gui.GuiGraphics graphics,
                                           net.minecraft.client.gui.Font font, String text, int centerX, int y,
                                           float scale, int color) {
        drawScaled(graphics, font, text, centerX - Math.round(font.width(text) * scale / 2.0F), y, scale, color);
    }

    /**
     * CS-style shared kill feed in the top-right corner: one line per arena kill of any player,
     * newest on top, older lines fading out and sliding down. Rendering only - no input is touched.
     *
     * <p>The feed is drawn whenever it holds unexpired lines; it is not gated on the match HUD flag.
     * In normal play that is equivalent (only a running match publishes kills, and the server clears
     * the feed on match start/finish and on world leave), but it keeps the feed testable on its own
     * through {@code /arena debug killfeed} and lets the last lines fade out naturally.</p>
     */
    private static void renderKillFeed(net.minecraft.client.gui.GuiGraphics graphics,
                                       net.minecraft.client.DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        if (!dev.upgears.arena.ArenaClientConfig.flag(dev.upgears.arena.ArenaClientConfig.KILL_FEED_ENABLED, true)) {
            return;
        }
        long now = System.currentTimeMillis();
        killFeed.prune(now);
        List<KillFeedState.Line> lines = killFeed.lines();
        if (lines.isEmpty()) {
            killFeedFrameLogged = false;
            return;
        }
        // Scaled about the top-right corner, so the feed grows towards the middle and stays flush.
        float scale = dev.upgears.arena.ArenaClientConfig.hudScale();
        HudScale.beginAt(graphics, scale, graphics.guiWidth(), 0.0F);
        try {
            renderKillFeedLines(graphics, minecraft, lines, now);
        } finally {
            HudScale.end(graphics);
        }
    }

    private static void renderKillFeedLines(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft,
                                            List<KillFeedState.Line> lines, long now) {
        if (!killFeedFrameLogged) {
            killFeedFrameLogged = true;
            LOGGER.info("Kill feed HUD drawing {} line(s) at {}x{} (matchHudActive={}): {}", lines.size(),
                    graphics.guiWidth(), graphics.guiHeight(), matchHud.active(),
                    lines.get(0).entry().describe());
        }
        int right = graphics.guiWidth() - dev.upgears.arena.ArenaClientConfig.intValue(
                dev.upgears.arena.ArenaClientConfig.KILL_FEED_RIGHT_MARGIN, FEED_MARGIN_RIGHT);
        int y = dev.upgears.arena.ArenaClientConfig.intValue(
                dev.upgears.arena.ArenaClientConfig.KILL_FEED_TOP_MARGIN, FEED_MARGIN_TOP);
        for (KillFeedState.Line line : lines) {
            float alpha = KillFeedState.alpha(line, now);
            if (alpha > 0.02F) renderKillFeedLine(graphics, minecraft, line, right, y, alpha);
            y += FEED_ROW_HEIGHT;
        }
    }

    private static void renderKillFeedLine(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft,
                                           KillFeedState.Line line, int right, int y, float alpha) {
        ArenaPayloads.KillFeedEntry entry = line.entry();
        List<KillFeedState.Segment> segments = KillFeedState.segments(entry);
        if (segments.isEmpty()) return;
        int alphaBits = alphaBits(alpha);
        WeaponIcon icon = entry.hasWeaponIcon() ? weaponIcon(entry) : WeaponIcon.NONE;
        boolean drawIcon = icon.present();
        int headshotWidth = HEADSHOT_MARKER_WIDTH;
        int gap = FEED_WORD_GAP;
        int textY = y + (FEED_ROW_HEIGHT - TEXT_GLYPH_HEIGHT) / 2;
        int total = (segments.size() - 1) * gap;
        if (entry.headshot()) total += headshotWidth + gap;
        for (KillFeedState.Segment segment : segments) {
            total += segment.kind() == KillFeedState.SegmentKind.WEAPON && drawIcon
                    ? icon.width() : minecraft.font.width(feedLabel(segment, drawIcon));
        }
        // A translucent plate keeps the line readable over bright terrain. Its padding is symmetric and its
        // right edge lands exactly on the configured margin, so the feed never touches the screen edge.
        int plateX = right - FEED_PLATE_PADDING - total - FEED_PLATE_PADDING;
        int x = plateX + FEED_PLATE_PADDING;
        int plateWidth = total + 2 * FEED_PLATE_PADDING;
        HudPanel.fill(graphics, plateX, y + 1, plateWidth, FEED_ROW_HEIGHT - 2,
                HudPalette.alpha(HudPalette.PANEL, alpha * 0.82F));
        for (int index = 0; index < segments.size(); index++) {
            KillFeedState.Segment segment = segments.get(index);
            if (index > 0) x += gap;
            if (entry.headshot() && index == segments.size() - 1) {
                renderHeadshotMarker(graphics, x, y + (FEED_ROW_HEIGHT - HEADSHOT_MARKER_WIDTH) / 2, alpha);
                x += headshotWidth + gap;
            }
            if (segment.kind() == KillFeedState.SegmentKind.WEAPON && drawIcon) {
                // CS shows the weapon itself here, vertically centred in the row.
                int iconX = x;
                int iconY = y + (FEED_ROW_HEIGHT - icon.height()) / 2;
                icon.draw(graphics, iconX, iconY, alpha);
                x += icon.width();
            } else {
                String text = feedLabel(segment, drawIcon);
                graphics.drawString(minecraft.font, text, x, textY,
                        withAlpha(feedColor(segment.kind(), entry), alphaBits), true);
                x += minecraft.font.width(text);
            }
        }
    }

    /** Weapon names are bracketed only when no icon could be drawn for them. */
    private static String feedLabel(KillFeedState.Segment segment, boolean drawIcon) {
        return segment.kind() == KillFeedState.SegmentKind.WEAPON && !drawIcon
                ? "[" + segment.text() + "]" : segment.text();
    }

    /**
     * A kill-feed weapon icon in one of three flavours, in the order the mods themselves use them:
     * Superb Warfare gun icons, TaCZ per-gun HUD silhouettes, then the plain item icon.
     */
    private record WeaponIcon(ItemStack stack, ResourceLocation texture, int textureWidth, int textureHeight,
                              int width, int height, float u0, float v0, float u1, float v1) {
        static final WeaponIcon NONE = new WeaponIcon(ItemStack.EMPTY, null, 0, 0, 0, 0, 0.0F, 0.0F, 1.0F, 1.0F);

        boolean present() {
            return texture != null || (stack != null && !stack.isEmpty());
        }

        static WeaponIcon ofItem(ItemStack stack) {
            return new WeaponIcon(stack, null, 0, 0, WEAPON_ICON_SIZE, WEAPON_ICON_SIZE,
                    0.0F, 0.0F, 1.0F, 1.0F);
        }

        static WeaponIcon ofTexture(ResourceLocation texture, int textureWidth, int textureHeight) {
            return ofTexture(texture, textureWidth, textureHeight, TEXTURE_ICON_HEIGHT,
                    0.0F, 0.0F, 1.0F, 1.0F);
        }

        static WeaponIcon ofTexture(ResourceLocation texture, int textureWidth, int textureHeight, int targetHeight) {
            return ofTexture(texture, textureWidth, textureHeight, targetHeight, 0.0F, 0.0F, 1.0F, 1.0F);
        }

        static WeaponIcon ofTexture(ResourceLocation texture, int textureWidth, int textureHeight, int targetHeight,
                                    float u0, float v0, float u1, float v1) {
            int height = targetHeight;
            int width = Math.max(1, Math.round(textureWidth * (float) height / textureHeight));
            if (width > TEXTURE_ICON_MAX_WIDTH) {
                width = TEXTURE_ICON_MAX_WIDTH;
                height = Math.max(1, Math.round(textureHeight * (float) width / textureWidth));
            }
            return new WeaponIcon(ItemStack.EMPTY, texture, textureWidth, textureHeight, width, height,
                    u0, v0, u1, v1);
        }

        void draw(net.minecraft.client.gui.GuiGraphics graphics, int x, int y, float alpha) {
            if (texture == null) {
                graphics.renderItem(stack, x, y);
                return;
            }
            // Drawn as a quad with per-vertex alpha so the silhouette fades exactly like the text. A
            // plain blit plus shader colour does not work here: GUI blits batch their vertices and the
            // colour modulator is applied at flush time, after we already reset it.
            drawIconQuad(graphics, texture, x, y, width, height, u0, v0, u1, v1, alpha);
        }
    }

    private static WeaponIcon weaponIcon(ArenaPayloads.KillFeedEntry entry) {
        String key = entry.weaponGunId() + '|' + entry.weaponItemId();
        WeaponIcon cached = weaponIconCache.get(key);
        if (cached != null) return cached;
        WeaponIcon resolved = resolveWeaponIcon(entry);
        if (weaponIconCache.size() > 64) weaponIconCache.clear();
        weaponIconCache.put(key, resolved);
        return resolved;
    }

    private static WeaponIcon resolveWeaponIcon(ArenaPayloads.KillFeedEntry entry) {
        ItemStack stack = itemStack(entry.weaponItemId());
        // 1. Superb Warfare ships a dedicated icon per gun for exactly this purpose.
        WeaponIcon superb = superbWarfareIcon(stack);
        if (superb != null) return superb;
        // 2. TaCZ gun packs carry a wide HUD silhouette per gun (also used by its ammo HUD).
        WeaponIcon tacz = taczHudIcon(entry.weaponGunId());
        if (tacz != null) return tacz;
        // 3. Anything else: the item's own icon.
        return stack.isEmpty() ? WeaponIcon.NONE : WeaponIcon.ofItem(stack);
    }

    private static ItemStack itemStack(String itemId) {
        if (itemId == null || itemId.isBlank()) return ItemStack.EMPTY;
        try {
            ResourceLocation id = ResourceLocation.tryParse(itemId);
            if (id == null) return ItemStack.EMPTY;
            var item = BuiltInRegistries.ITEM.getOptional(id);
            return item.map(ItemStack::new).orElse(ItemStack.EMPTY);
        } catch (RuntimeException ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static WeaponIcon superbWarfareIcon(ItemStack stack) {
        if (stack.isEmpty()) return null;
        // Reflective on purpose: Superb Warfare is optional, so the mod must not require it at build time.
        try {
            Class<?> gunClass = Class.forName(SBW_GUN_ITEM);
            if (!gunClass.isInstance(stack.getItem())) return null;
            if (!sbwIconLookupDone) {
                sbwIconLookupDone = true;
                try {
                    sbwGunIconMethod = gunClass.getMethod("getGunIcon", ItemStack.class);
                } catch (NoSuchMethodException ignored) {
                    sbwGunIconMethod = null;
                }
            }
            if (sbwGunIconMethod == null) return null;
            Object icon = sbwGunIconMethod.invoke(stack.getItem(), stack);
            return icon instanceof ResourceLocation location ? textureIcon(location) : null;
        } catch (Throwable ignored) {
            // Missing mod, missing data or a half-initialised client: just fall through.
        }
        return null;
    }

    private static WeaponIcon taczHudIcon(String gunIdValue) {
        if (gunIdValue == null || gunIdValue.isBlank()) return null;
        try {
            ResourceLocation gunId = ResourceLocation.tryParse(gunIdValue);
            if (gunId == null) return null;
            var display = com.tacz.guns.api.TimelessAPI.getClientGunIndex(gunId)
                    .map(com.tacz.guns.client.resource.index.ClientGunIndex::getDefaultDisplay)
                    .orElse(null);
            if (display == null) return null;
            ResourceLocation hud = display.getHUDTexture();
            if (hud != null && !hud.equals(MISSING_TEXTURE)) return textureIcon(hud);
            ResourceLocation slot = display.getSlotTexture();
            if (slot != null && !slot.equals(MISSING_TEXTURE)) return textureIcon(slot);
        } catch (RuntimeException ignored) {
            // Fall through to the item icon.
        }
        return null;
    }

    /** Measures a standalone GUI texture so it can be drawn with the correct aspect ratio. */
    private static WeaponIcon textureIcon(ResourceLocation texture) {
        return textureIcon(texture, TEXTURE_ICON_HEIGHT);
    }
    private static WeaponIcon textureIcon(ResourceLocation texture, int targetHeight) {
        try {
            var resource = Minecraft.getInstance().getResourceManager().getResource(texture);
            if (resource.isEmpty()) return null;
            try (var stream = resource.get().open()) {
                var image = com.mojang.blaze3d.platform.NativeImage.read(stream);
                try {
                    if (image.getWidth() <= 0 || image.getHeight() <= 0) return null;
                    IconCrop crop = cropOf(image);
                    float imageWidth = image.getWidth();
                    float imageHeight = image.getHeight();
                    return WeaponIcon.ofTexture(texture, crop.width(), crop.height(), targetHeight,
                            crop.x() / imageWidth, crop.y() / imageHeight,
                            (crop.x() + crop.width()) / imageWidth,
                            (crop.y() + crop.height()) / imageHeight);
                } finally {
                    image.close();
                }
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Bounds of the pixels that actually paint something. TaCZ and Superb Warfare gun PNGs are padded with
     * a wide transparent margin, so fitting the whole image left a visible gap before the silhouette; the
     * quad now samples only the opaque part and the laid-out width matches what the player sees.
     */
    private static IconCrop cropOf(com.mojang.blaze3d.platform.NativeImage image) {
        int minX = image.getWidth();
        int minY = image.getHeight();
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (((image.getPixelRGBA(x, y) >>> 24) & 0xFF) > 8) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) {
            // Fully transparent or unreadable: fall back to the whole image instead of a zero-size quad.
            return new IconCrop(0, 0, image.getWidth(), image.getHeight());
        }
        return new IconCrop(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    /** Opaque region of an icon texture, in image pixels. */
    private record IconCrop(int x, int y, int width, int height) {
    }

    /** Skeleton face marker drawn before the victim name for headshot kills. */
    private static void renderHeadshotMarker(net.minecraft.client.gui.GuiGraphics graphics, int x, int y, float alpha) {
        drawIconQuad(graphics, SKELETON_TEXTURE, x, y, HEADSHOT_MARKER_WIDTH, HEADSHOT_MARKER_WIDTH,
                SKELETON_FACE_U / SKELETON_TEXTURE_WIDTH,
                SKELETON_FACE_V / SKELETON_TEXTURE_HEIGHT,
                (SKELETON_FACE_U + HEADSHOT_MARKER_WIDTH) / SKELETON_TEXTURE_WIDTH,
                (SKELETON_FACE_V + HEADSHOT_MARKER_WIDTH) / SKELETON_TEXTURE_HEIGHT,
                alpha);
    }

    /**
     * Draws a textured GUI quad with per-vertex alpha, so an icon fades in lockstep with the text.
     *
     * <p>{@code GuiGraphics.blit} cannot do this: it writes batched vertices that are flushed later, and
     * the shader colour modulator is applied at flush time, after any alpha we set has been reset. Text
     * fades because {@code drawString} bakes alpha into the vertices, and this quad does the same.</p>
     */
    private static void drawIconQuad(net.minecraft.client.gui.GuiGraphics graphics, ResourceLocation texture,
                                     int x, int y, int width, int height,
                                     float u0, float v0, float u1, float v1, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        if (a == 0) return;
        org.joml.Matrix4f matrix = graphics.pose().last().pose();
        com.mojang.blaze3d.vertex.VertexConsumer consumer = graphics.bufferSource().getBuffer(iconRenderType(texture));
        consumer.addVertex(matrix, x, y + height, 0.0F).setUv(u0, v1).setColor(255, 255, 255, a);
        consumer.addVertex(matrix, x + width, y + height, 0.0F).setUv(u1, v1).setColor(255, 255, 255, a);
        consumer.addVertex(matrix, x + width, y, 0.0F).setUv(u1, v0).setColor(255, 255, 255, a);
        consumer.addVertex(matrix, x, y, 0.0F).setUv(u0, v0).setColor(255, 255, 255, a);
    }

    /** GUI render type for the kill feed icons: textured, blended, no depth test, per-vertex colour. */
    private static net.minecraft.client.renderer.RenderType iconRenderType(ResourceLocation texture) {
        return ICON_RENDER_TYPES.computeIfAbsent(texture, location -> net.minecraft.client.renderer.RenderType.create(
                "upgearsarena_killfeed_icon",
                com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR,
                com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                1536,
                net.minecraft.client.renderer.RenderType.CompositeState.builder()
                        .setShaderState(new net.minecraft.client.renderer.RenderStateShard.ShaderStateShard(
                                net.minecraft.client.renderer.GameRenderer::getPositionTexColorShader))
                        .setTextureState(new net.minecraft.client.renderer.RenderStateShard.TextureStateShard(
                                location, false, false))
                        .setTransparencyState(net.minecraft.client.renderer.RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(net.minecraft.client.renderer.RenderStateShard.NO_DEPTH_TEST)
                        .setWriteMaskState(net.minecraft.client.renderer.RenderStateShard.COLOR_WRITE)
                        .setCullState(net.minecraft.client.renderer.RenderStateShard.NO_CULL)
                        .createCompositeState(false)));
    }

    private static int feedColor(KillFeedState.SegmentKind kind, ArenaPayloads.KillFeedEntry entry) {
        return switch (kind) {
            case KILLER -> teamNameColor(entry.killerTeam());
            case WEAPON -> WEAPON_COLOR;
            case VICTIM -> teamNameColor(entry.victimTeam());
        };
    }

    private static int teamNameColor(int teamCode) {
        return switch (teamCode) {
            case ArenaPayloads.KillFeedEntry.TEAM_BLUE -> BLUE_NAME_COLOR;
            case ArenaPayloads.KillFeedEntry.TEAM_RED -> RED_NAME_COLOR;
            default -> KILLER_FALLBACK_COLOR;
        };
    }

    private static int alphaBits(float alpha) {
        int value = Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * 255.0F);
        return value << 24;
    }

    private static int withAlpha(int color, int alphaBits) {
        return (color & 0x00FFFFFF) | alphaBits;
    }

    private static void renderScoreboard(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft) {
        int guiWidth = graphics.guiWidth();
        int width = Math.min(SCOREBOARD_MAX_WIDTH, guiWidth - 32);
        int columnWidth = (width - 2 * SCOREBOARD_PADDING - SCOREBOARD_COLUMN_GAP) / 2;
        int left = (guiWidth - width) / 2;
        // The score strip above is scaled about the top centre, so the board must clear it at every HUD
        // scale; a fixed offset would be covered by the strip at scale 2.0. After the round the board also
        // carries a "MATCH OVER" line above it, which needs the same room.
        int headerSpace = scoreboard.resultsVisible() ? RESULTS_HEADER_HEIGHT + SCOREBOARD_HUD_GAP : 0;
        int top = Math.max(SCOREBOARD_TOP, HudScale.height(dev.upgears.arena.ArenaClientConfig.hudScale(),
                SCORE_PANEL_TOP + SCORE_PANEL_HEIGHT) + SCOREBOARD_HUD_GAP) + headerSpace;
        int rows = Math.max(1, Math.max(scoreboard.blue().size(), scoreboard.red().size()));
        int height = Math.min(
                SCOREBOARD_HEADER_HEIGHT + rows * SCOREBOARD_ROW_HEIGHT + SCOREBOARD_BOTTOM_PADDING,
                graphics.guiHeight() - top - 16);
        // On a short screen the panel height is clamped, so only the rows that actually fit are drawn.
        int visibleRows = Math.max(1,
                (height - SCOREBOARD_HEADER_HEIGHT) / SCOREBOARD_ROW_HEIGHT);

        if (scoreboard.resultsVisible()) {
            renderResultsHeader(graphics, minecraft, left, top - RESULTS_HEADER_HEIGHT - SCOREBOARD_HUD_GAP,
                    width);
        }

        // Plain fill: the board is a HUD table, so it carries no outline and no corner brackets. The dense
        // fill alone separates it from the world, and the internal rules do the structural work.
        HudPanel.fill(graphics, left, top, width, height, HudPalette.PANEL);

        int blueX = left + SCOREBOARD_PADDING;
        int redX = left + width - SCOREBOARD_PADDING - columnWidth;
        ArenaPayloads.TeamPlayer mvp = mvp();
        renderTeamColumn(graphics, minecraft, true, scoreboard.blue(), blueX, top, columnWidth, visibleRows, mvp);
        renderTeamColumn(graphics, minecraft, false, scoreboard.red(), redX, top, columnWidth, visibleRows, mvp);

        HudPanel.fill(graphics, left + width / 2, top + SCOREBOARD_TOP_PADDING, 1,
                height - SCOREBOARD_TOP_PADDING - SCOREBOARD_BOTTOM_PADDING, HudPalette.SEPARATOR);

        HudPanel.resetShaderColor();
    }

    /** Team title, column headers and the player rows; the local player is highlighted. */
    private static void renderTeamColumn(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft,
                                         boolean blue, List<ArenaPayloads.TeamPlayer> players, int x, int boardTop,
                                         int width, int visibleRows, ArenaPayloads.TeamPlayer mvp) {
        int color = blue ? HudPalette.BLUE : HudPalette.RED;
        int titleY = boardTop + SCOREBOARD_TOP_PADDING;
        String title = Component.translatable(
                blue ? "upgearsarena.hud.scoreboard.blue" : "upgearsarena.hud.scoreboard.red").getString();
        // No accent bar: the title colour already identifies the team, and the bar only ate into the text box.
        graphics.drawString(minecraft.font, title, x, titleY, color, true);

        String playersHeader = Component.translatable("upgearsarena.hud.scoreboard.players").getString();
        String statsHeader = Component.translatable("upgearsarena.hud.scoreboard.stats").getString();
        int headerY = titleY + TEXT_GLYPH_HEIGHT + SCOREBOARD_TITLE_GAP;
        graphics.drawString(minecraft.font, playersHeader, x, headerY, HudPalette.DIM, false);
        graphics.drawString(minecraft.font, statsHeader, x + width - minecraft.font.width(statsHeader), headerY,
                HudPalette.DIM, false);

        int separatorY = headerY + TEXT_GLYPH_HEIGHT + SCOREBOARD_GAP;
        HudPanel.separator(graphics, x, separatorY, width, HudPalette.SEPARATOR);

        // The highlight is 12 px tall, so an 8 px glyph sits with 2 px of air above and below.
        int highlightY = separatorY + 1 + SCOREBOARD_GAP;
        boolean alternate = false;
        for (int index = 0; index < Math.min(players.size(), visibleRows); index++) {
            ArenaPayloads.TeamPlayer player = players.get(index);
            boolean local = minecraft.player != null && minecraft.player.getUUID().equals(player.id());
            // Only the alternating stripe, and never behind the local row: it is marked by "(You)" instead.
            if (alternate && !local) {
                HudPanel.fill(graphics, x - SCOREBOARD_ROW_BLEED, highlightY, width + 2 * SCOREBOARD_ROW_BLEED,
                        SCOREBOARD_ROW_HEIGHT, HudPalette.alpha(0xFFFFFF, 0.035F));
            }
            int rowY = highlightY + 2;
            String stats = player.kills() + " / " + player.deaths() + " / " + player.assists();
            boolean isMvp = mvp != null && mvp.id().equals(player.id());
            String badge = isMvp ? Component.translatable("upgearsarena.hud.scoreboard.mvp").getString() : "";
            // The local player is marked by a muted "(You)" prefix instead of a highlighted row.
            String you = local
                    ? Component.translatable("upgearsarena.hud.scoreboard.you").getString() : "";
            int youWidth = you.isEmpty() ? 0 : minecraft.font.width(you) + 4;
            if (!you.isEmpty()) {
                graphics.drawString(minecraft.font, you, x, rowY, HudPalette.DIM, false);
            }
            // Names are truncated to the space the stats, the MVP badge and the prefix leave.
            int nameWidth = width - minecraft.font.width(stats) - 6
                    - (isMvp ? minecraft.font.width(badge) + 6 : 0) - youWidth;
            graphics.drawString(minecraft.font, fitText(minecraft.font, player.name(), nameWidth),
                    x + youWidth, rowY, color, true);
            int statsX = x + width - minecraft.font.width(stats);
            if (isMvp) {
                // Badge sits in the free middle of the row, so the K/D/A column stays aligned for everyone.
                graphics.drawString(minecraft.font, badge, statsX - 6 - minecraft.font.width(badge), rowY,
                        HudPalette.GOOD, false);
            }
            graphics.drawString(minecraft.font, stats, statsX, rowY, HudPalette.TEXT, false);
            highlightY += SCOREBOARD_ROW_HEIGHT;
            alternate = !alternate;
        }
    }

    /**
     * "MATCH OVER  2 : 0" above the board, replacing the old separate summary screen: one line, a muted
     * label aligned with the board's content padding on the left, the score tinted per team on the right.
     */
    private static void renderResultsHeader(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft,
                                            int left, int y, int width) {
        String title = Component.translatable("upgearsarena.hud.results.title").getString();
        graphics.drawString(minecraft.font, title, left + SCOREBOARD_PADDING, y, HudPalette.MUTED, false);

        String blue = Integer.toString(matchHud.blueKills());
        String red = Integer.toString(matchHud.redKills());
        String colon = ":";
        int gap = 4;
        int scoreWidth = minecraft.font.width(blue) + gap + minecraft.font.width(colon) + gap
                + minecraft.font.width(red);
        int x = left + width - SCOREBOARD_PADDING - scoreWidth;
        graphics.drawString(minecraft.font, blue, x, y, HudPalette.BLUE, true);
        x += minecraft.font.width(blue) + gap;
        graphics.drawString(minecraft.font, colon, x, y, HudPalette.MUTED, false);
        x += minecraft.font.width(colon) + gap;
        graphics.drawString(minecraft.font, red, x, y, HudPalette.RED, true);
    }

    /** Truncates with an ellipsis so a long name cannot run into the stats column. */
    private static String fitText(net.minecraft.client.gui.Font font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "...";
        int limit = Math.max(0, maxWidth - font.width(ellipsis));
        return font.plainSubstrByWidth(text, limit) + ellipsis;
    }

    /** Player with the most kills, or null when nobody scored yet. */
    private static ArenaPayloads.TeamPlayer mvp() {
        ArenaPayloads.TeamPlayer best = null;
        for (ArenaPayloads.TeamPlayer player : scoreboard.blue()) {
            if (best == null || player.kills() > best.kills()) best = player;
        }
        for (ArenaPayloads.TeamPlayer player : scoreboard.red()) {
            if (best == null || player.kills() > best.kills()) best = player;
        }
        return best != null && best.kills() > 0 ? best : null;
    }

    private ArenaClient() { throw new IllegalStateException("Client mod entrypoint"); }
}
