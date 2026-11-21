package dev.upgears.arena.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.upgears.arena.client.ui.HudPalette;
import dev.upgears.arena.client.ui.HudPanel;
import dev.upgears.arena.network.ArenaPayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * End-of-round summary, opened by the server when it publishes the results state.
 *
 * <p>It replaces the old behaviour where the winner existed only as a chat line plus a banner inside the Tab
 * board. The screen is read-only: the server has already decided everything, so there is nothing to confirm -
 * it only shows the score, the winner, both team tables and the most valuable player, and closes on ESC,
 * Enter or a click. Like the picker it does not pause the game, so the world keeps ticking behind it.</p>
 *
 * <p>Drawing goes through the shared {@link HudPanel} primitives, which is what keeps it looking like the
 * picker instead of a fourth private style.</p>
 */
public final class ResultsScreen extends Screen {
    private static final int PANEL_MAX_WIDTH = 460;
    private static final int PANEL_MIN_WIDTH = 300;
    private static final int PADDING = 14;
    private static final int ROW_HEIGHT = 13;
    private static final int COLUMN_GAP = 12;
    /** Fixed part of the panel: title, score, winner, MVP, separator, table header and the footer row. */
    private static final int PANEL_CHROME_HEIGHT = 112;
    /** Top of the two team tables, below the separator at {@link #SEPARATOR_TOP}. */
    private static final int TEAMS_TOP = 80;
    private static final int SEPARATOR_TOP = 74;
    private static final long FADE_IN_MS = 200L;

    private final ArenaPayloads.ScoreboardState state;
    private final ArenaPayloads.MatchHudState score;
    private final long openedAt = System.currentTimeMillis();

    public ResultsScreen(ArenaPayloads.ScoreboardState state, ArenaPayloads.MatchHudState score) {
        super(Component.translatable("upgearsarena.results.title"));
        this.state = state;
        this.score = score;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The backdrop is drawn in render(); vanilla would blur and tint the world instead.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        try {
            draw(graphics);
        } finally {
            HudPanel.resetShaderColor();
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void draw(GuiGraphics graphics) {
        float fade = fade();
        graphics.fill(0, 0, width, height, HudPalette.alpha(HudPalette.BACKDROP, fade));

        List<ArenaPayloads.TeamPlayer> blue = sorted(state.blue());
        List<ArenaPayloads.TeamPlayer> red = sorted(state.red());
        int rows = Math.max(1, Math.max(blue.size(), red.size()));
        // Long rosters must not push the panel off a short screen: the panel is sized for the rows that fit.
        int maxRows = Math.max(1, (height - PANEL_CHROME_HEIGHT - 48) / ROW_HEIGHT);
        int shown = Math.min(maxRows, rows);

        int panelWidth = Math.min(PANEL_MAX_WIDTH, Math.max(PANEL_MIN_WIDTH, width - 80));
        int columnWidth = (panelWidth - 2 * PADDING - COLUMN_GAP) / 2;
        int panelHeight = PANEL_CHROME_HEIGHT + shown * ROW_HEIGHT;
        int x = (width - panelWidth) / 2;
        int y = (height - panelHeight) / 2;

        HudPanel.panel(graphics, x, y, panelWidth, panelHeight, HudPalette.alpha(HudPalette.PANEL, fade),
                HudPalette.alpha(HudPalette.ACCENT, 0.7F * fade));

        drawHeader(graphics, x, y, panelWidth, fade);
        drawTeams(graphics, x, y + TEAMS_TOP, panelWidth, columnWidth, blue, red, shown, fade);
        drawFooter(graphics, x, y, panelWidth, panelHeight, fade);
    }

    private void drawHeader(GuiGraphics graphics, int x, int y, int panelWidth, float fade) {
        String title = Component.translatable("upgearsarena.results.title").getString();
        graphics.drawString(font, title, x + (panelWidth - font.width(title)) / 2, y + 10,
                HudPalette.alpha(HudPalette.MUTED, fade), false);

        String blueScore = Integer.toString(score.blueKills());
        String redScore = Integer.toString(score.redKills());
        int center = x + panelWidth / 2;
        int scoreY = y + 22;
        float scale = 2.0F;
        int colonWidth = Math.round(font.width(":") * scale);
        int blueWidth = Math.round(font.width(blueScore) * scale);
        drawScaled(graphics, blueScore, center - colonWidth / 2 - blueWidth - 6, scoreY, scale,
                HudPalette.alpha(HudPalette.BLUE, fade));
        drawScaled(graphics, ":", center - colonWidth / 2, scoreY, scale, HudPalette.alpha(HudPalette.MUTED, fade));
        drawScaled(graphics, redScore, center + colonWidth / 2 + 6, scoreY, scale,
                HudPalette.alpha(HudPalette.RED, fade));

        boolean draw = score.blueKills() == score.redKills();
        String winnerKey = draw ? "upgearsarena.hud.results.draw"
                : score.blueKills() > score.redKills() ? "upgearsarena.hud.results.blue"
                : "upgearsarena.hud.results.red";
        int winnerColor = draw ? HudPalette.WARN
                : score.blueKills() > score.redKills() ? HudPalette.BLUE : HudPalette.RED;
        String winner = Component.translatable(winnerKey).getString();
        graphics.drawString(font, winner, x + (panelWidth - font.width(winner)) / 2, y + 46,
                HudPalette.alpha(winnerColor, fade), true);

        String mvp = mvpLine();
        if (!mvp.isEmpty()) {
            graphics.drawString(font, mvp, x + (panelWidth - font.width(mvp)) / 2, y + 57,
                    HudPalette.alpha(HudPalette.GOOD, fade), false);
        }
        // 9 px under the MVP line, so the header no longer ends in a cramped double line.
        HudPanel.separator(graphics, x + PADDING, y + SEPARATOR_TOP, panelWidth - 2 * PADDING,
                HudPalette.alpha(HudPalette.SEPARATOR, fade));
    }

    private void drawTeams(GuiGraphics graphics, int x, int y, int panelWidth, int columnWidth,
                           List<ArenaPayloads.TeamPlayer> blue, List<ArenaPayloads.TeamPlayer> red,
                           int rows, float fade) {
        int blueX = x + PADDING;
        int redX = x + panelWidth - PADDING - columnWidth;
        drawTeam(graphics, blueX, y, columnWidth, true, blue, rows, fade);
        drawTeam(graphics, redX, y, columnWidth, false, red, rows, fade);
        // Runs from just under the separator down to 4 px below the last row, so it never hangs in the air.
        HudPanel.fill(graphics, x + panelWidth / 2, y - 4, 1, ROW_HEIGHT * rows + 16,
                HudPalette.alpha(HudPalette.SEPARATOR, fade));
    }

    private void drawTeam(GuiGraphics graphics, int x, int y, int width, boolean isBlue,
                          List<ArenaPayloads.TeamPlayer> players, int maxRows, float fade) {
        int color = isBlue ? HudPalette.BLUE : HudPalette.RED;
        String title = Component.translatable(
                isBlue ? "upgearsarena.hud.scoreboard.blue" : "upgearsarena.hud.scoreboard.red").getString();
        HudPanel.accentBar(graphics, x, y - 1, 10, 2, HudPalette.alpha(color, fade));
        graphics.drawString(font, title, x + 5, y, HudPalette.alpha(color, fade), true);

        String statsHeader = Component.translatable("upgearsarena.hud.scoreboard.stats").getString();
        graphics.drawString(font, statsHeader, x + width - font.width(statsHeader), y,
                HudPalette.alpha(HudPalette.DIM, fade), false);

        int rowY = y + 13;
        // Only the rows the panel was sized for are drawn, so a long roster cannot paint past the panel.
        for (int index = 0; index < Math.min(players.size(), maxRows); index++) {
            ArenaPayloads.TeamPlayer player = players.get(index);
            graphics.drawString(font, fit(player.name(), width - font.width("000 / 00 / 00") - 6), x, rowY,
                    HudPalette.alpha(HudPalette.TEXT, fade), false);
            String stats = player.kills() + " / " + player.deaths() + " / " + player.assists();
            graphics.drawString(font, stats, x + width - font.width(stats), rowY,
                    HudPalette.alpha(HudPalette.MUTED, fade), false);
            rowY += ROW_HEIGHT;
        }
    }

    private void drawFooter(GuiGraphics graphics, int x, int y, int panelWidth, int panelHeight, float fade) {
        String hint = Component.translatable("upgearsarena.results.close").getString();
        // 18 px from the panel bottom: 6 px under the last row, 10 px of padding under an 8 px glyph.
        graphics.drawString(font, hint, x + (panelWidth - font.width(hint)) / 2,
                y + panelHeight - 18, HudPalette.alpha(HudPalette.DIM, fade), false);
    }

    /** "MVP: name - 12 kills", or empty when nobody scored. */
    private String mvpLine() {
        ArenaPayloads.TeamPlayer best = null;
        for (ArenaPayloads.TeamPlayer player : all()) {
            if (best == null || player.kills() > best.kills()) best = player;
        }
        if (best == null || best.kills() <= 0) return "";
        String name = best.name();
        return Component.translatable("upgearsarena.results.mvp", name, best.kills()).getString();
    }

    private List<ArenaPayloads.TeamPlayer> all() {
        List<ArenaPayloads.TeamPlayer> players = new ArrayList<>(state.blue());
        players.addAll(state.red());
        return players;
    }

    private static List<ArenaPayloads.TeamPlayer> sorted(List<ArenaPayloads.TeamPlayer> players) {
        List<ArenaPayloads.TeamPlayer> copy = new ArrayList<>(players);
        copy.sort(Comparator.comparingInt(ArenaPayloads.TeamPlayer::kills).reversed()
                .thenComparingInt(ArenaPayloads.TeamPlayer::deaths)
                .thenComparing(ArenaPayloads.TeamPlayer::name, String.CASE_INSENSITIVE_ORDER));
        return copy;
    }

    private void drawScaled(GuiGraphics graphics, String text, int x, int y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, true);
        graphics.pose().popPose();
    }

    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("..."))) + "...";
    }

    private float fade() {
        long elapsed = System.currentTimeMillis() - openedAt;
        if (elapsed >= FADE_IN_MS) return 1.0F;
        float progress = (float) elapsed / FADE_IN_MS;
        return 1.0F - (1.0F - progress) * (1.0F - progress);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Enter or ESC both just close; the result is already final on the server.
        if (keyCode == 256 || keyCode == 257 || keyCode == 335) { // ESC, ENTER, KP_ENTER
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        // dismissResults() already clears the screen; calling super would set it to null a second time.
        ArenaClient.dismissResults();
    }
}
