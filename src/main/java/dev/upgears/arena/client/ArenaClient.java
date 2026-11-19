package dev.upgears.arena.client;

import dev.upgears.arena.UpGearsArena;
import dev.upgears.arena.network.ArenaPayloads;
import dev.upgears.arena.network.LoadoutOption;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;

@Mod(value = UpGearsArena.MOD_ID, dist = Dist.CLIENT)
public final class ArenaClient {
    private static final ResourceLocation HUD_LAYER = ResourceLocation.fromNamespaceAndPath(UpGearsArena.MOD_ID, "loadout_hud");
    private static final KeyMapping PREVIOUS = new KeyMapping("key.upgearsarena.loadout_previous", 263, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping NEXT = new KeyMapping("key.upgearsarena.loadout_next", 262, KeyMapping.CATEGORY_GAMEPLAY);
    private static final KeyMapping SELECT = new KeyMapping("key.upgearsarena.loadout_select", 257, KeyMapping.CATEGORY_GAMEPLAY);
    private static volatile boolean protectionActive;
    private static volatile List<LoadoutOption> options = List.of();
    private static volatile ArenaPayloads.MatchHudState matchHud =
            new ArenaPayloads.MatchHudState(false, 0, 0, 0, List.of());
    private static volatile ArenaPayloads.ScoreboardState scoreboard =
            new ArenaPayloads.ScoreboardState(false, false, List.of(), List.of());
    private static volatile String markerDimension = "";
    private static volatile List<BlockPos> blueMarkerPositions = List.of();
    private static volatile List<BlockPos> redMarkerPositions = List.of();
    private static int selectedIndex;

    public ArenaClient(IEventBus modEventBus, ModContainer container) {
        modEventBus.addListener(this::registerKeys);
        modEventBus.addListener(this::registerGuiLayer);
        NeoForge.EVENT_BUS.register(ArenaClientEvents.class);
    }

    private void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(PREVIOUS);
        event.register(NEXT);
        event.register(SELECT);
    }

    private void registerGuiLayer(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR, HUD_LAYER, ArenaClient::renderHud);
        event.wrapLayer(VanillaGuiLayers.TAB_LIST, original -> (graphics, deltaTracker) -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.options.keyPlayerList.isDown() && scoreboard.matchActive()) {
                renderScoreboard(graphics, minecraft);
            } else {
                original.render(graphics, deltaTracker);
            }
        });
    }

    public static void setLoadoutState(ArenaPayloads.LoadoutState state) {
        protectionActive = state.active();
        options = List.copyOf(state.options());
        selectedIndex = Math.min(selectedIndex, Math.max(0, options.size() - 1));
    }

    public static void setMatchHudState(ArenaPayloads.MatchHudState state) {
        matchHud = state;
    }

    public static void setScoreboardState(ArenaPayloads.ScoreboardState state) {
        scoreboard = state;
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
        if (minecraft.player == null || !protectionActive) return;
        if (PREVIOUS.consumeClick() && !options.isEmpty()) selectedIndex = Math.floorMod(selectedIndex - 1, options.size());
        if (NEXT.consumeClick() && !options.isEmpty()) selectedIndex = (selectedIndex + 1) % options.size();
        if (SELECT.consumeClick() && !options.isEmpty() && minecraft.getConnection() != null) {
            var option = options.get(selectedIndex);
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new ArenaPayloads.SelectLoadout(option.id()));
        }
    }

    private static void renderHud(net.minecraft.client.gui.GuiGraphics graphics, net.minecraft.client.DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        if (matchHud.active()) renderMatchHud(graphics, minecraft);
        if (scoreboard.resultsVisible()) renderScoreboard(graphics, minecraft);
        if (!protectionActive || options.isEmpty()) return;
        int width = 230;
        int height = 104;
        int left = (graphics.guiWidth() - width) / 2;
        int top = (graphics.guiHeight() - height) / 2;
        graphics.fill(left, top, left + width, top + height, 0xD0101722);
        graphics.renderOutline(left, top, width, height, 0xFF57B8FF);
        graphics.drawCenteredString(minecraft.font, "ВЫБОР КОМПЛЕКТА", left + width / 2, top + 8, 0xFFFFFFFF);
        int visible = Math.min(5, options.size());
        int start = Math.max(0, Math.min(selectedIndex - 2, options.size() - visible));
        for (int row = 0; row < visible; row++) {
            int index = start + row;
            int y = top + 25 + row * 12;
            if (index == selectedIndex) graphics.fill(left + 8, y - 2, left + width - 8, y + 10, 0xA04486B7);
            graphics.drawString(minecraft.font, options.get(index).name(), left + 13, y, index == selectedIndex ? 0xFFFFFF55 : 0xFFE5EAF0);
        }
        graphics.drawCenteredString(minecraft.font, "← / → выбрать     Enter подтвердить", left + width / 2, top + height - 13, 0xFFB9C7D8);
    }

    private static void renderMatchHud(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft) {
        int center = graphics.guiWidth() / 2;
        int seconds = matchHud.secondsRemaining();
        String time = String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        graphics.fill(center - 95, 8, center + 95, 38, 0xB0101722);
        graphics.drawCenteredString(minecraft.font, "СИНИЕ " + matchHud.blueKills(), center - 58, 13, 0xFF55AAFF);
        graphics.drawCenteredString(minecraft.font, time, center, 13, 0xFFFFFFFF);
        graphics.drawCenteredString(minecraft.font, "КРАСНЫЕ " + matchHud.redKills(), center + 65, 13, 0xFFFF6666);
        List<String> feed = matchHud.killFeed();
        for (int index = 0; index < Math.min(5, feed.size()); index++) {
            graphics.drawString(minecraft.font, feed.get(index), 8, 12 + index * 12, 0xFFFFFFFF, true);
        }
    }

    private static void renderScoreboard(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft) {
        int width = Math.min(520, graphics.guiWidth() - 32);
        int gap = 12;
        int columnWidth = (width - gap - 24) / 2;
        int left = (graphics.guiWidth() - width) / 2;
        int top = 42;
        int maxRows = Math.max(scoreboard.blue().size(), scoreboard.red().size());
        int height = Math.min(graphics.guiHeight() - 64, 38 + maxRows * 12);
        graphics.fill(left, top, left + width, top + height, 0xD0101722);
        graphics.renderOutline(left, top, width, height, 0xFF8FA9C0);
        renderTeamColumn(graphics, minecraft, "СИНЯЯ КОМАНДА", scoreboard.blue(), left + 8, top + 8,
                columnWidth, 0xFF64A9FF);
        renderTeamColumn(graphics, minecraft, "КРАСНАЯ КОМАНДА", scoreboard.red(),
                left + 16 + columnWidth + gap, top + 8, columnWidth, 0xFFFF6B6B);
        if (scoreboard.resultsVisible()) {
            int center = graphics.guiWidth() / 2;
            graphics.fill(center - 125, top - 28, center + 125, top - 8, 0xD0101722);
            graphics.drawCenteredString(minecraft.font,
                    matchHud.blueKills() == matchHud.redKills() ? "НИЧЬЯ"
                            : matchHud.blueKills() > matchHud.redKills() ? "ПОБЕДИЛА СИНЯЯ КОМАНДА" : "ПОБЕДИЛА КРАСНАЯ КОМАНДА",
                    center, top - 23, 0xFFFFFFFF);
        }
    }

    private static void renderTeamColumn(net.minecraft.client.gui.GuiGraphics graphics, Minecraft minecraft,
                                         String title, List<ArenaPayloads.TeamPlayer> players, int x, int y,
                                         int width, int color) {
        graphics.drawString(minecraft.font, title, x, y, color, true);
        graphics.drawString(minecraft.font, "Игрок       У / С / А", x, y + 14, 0xFFB9C7D8, true);
        int row = 0;
        for (ArenaPayloads.TeamPlayer player : players) {
            int rowY = y + 26 + row++ * 12;
            boolean local = minecraft.player != null && minecraft.player.getUUID().equals(player.id());
            if (local) graphics.fill(x - 3, rowY - 2, x + width, rowY + 10, 0x804F6880);
            graphics.drawString(minecraft.font, player.name(), x, rowY, color, true);
            String stats = player.kills() + " / " + player.deaths() + " / " + player.assists();
            graphics.drawString(minecraft.font, stats, x + width - minecraft.font.width(stats), rowY, 0xFFFFFFFF, true);
        }
    }

    private ArenaClient() { throw new IllegalStateException("Client mod entrypoint"); }
}
