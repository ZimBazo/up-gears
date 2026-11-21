package dev.upgears.arena.command;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import dev.upgears.arena.game.MatchState;
import dev.upgears.arena.game.TeamSide;
import dev.upgears.arena.network.ArenaPayloads;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

public final class ArenaCommands {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** How long {@code /arena debug hud} keeps the previewed match HUD on screen. */
    private static final int HUD_PREVIEW_SECONDS = 20;
    private static final String DEFAULT_DEBUG_KILLER = "DEBUG_KILLER";
    private static final String DEFAULT_DEBUG_WEAPON = "AK-47";

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("arena")
                .then(Commands.literal("join")
                        .then(Commands.literal("blue").executes(context -> join(context.getSource().getPlayerOrException(), TeamSide.BLUE)))
                        .then(Commands.literal("red").executes(context -> join(context.getSource().getPlayerOrException(), TeamSide.RED))))
                .then(Commands.literal("leave").executes(context -> leave(context.getSource().getPlayerOrException())))
                .then(Commands.literal("spawn")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("team", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    builder.suggest("blue"); builder.suggest("red"); return builder.buildFuture();
                                })
                                .executes(context -> addSpawn(context.getSource().getPlayerOrException(),
                                        parseTeam(StringArgumentType.getString(context, "team")), context.getSource().getPlayerOrException().blockPosition()))
                                .then(Commands.argument("position", BlockPosArgument.blockPos())
                                        .executes(context -> addSpawn(context.getSource().getPlayerOrException(),
                                                parseTeam(StringArgumentType.getString(context, "team")), BlockPosArgument.getLoadedBlockPos(context, "position"))))))
                .then(Commands.literal("start").requires(source -> source.hasPermission(2)).executes(context -> start(context.getSource().getPlayerOrException())))
                .then(Commands.literal("stop").requires(source -> source.hasPermission(2)).executes(context -> stop(context.getSource().getPlayerOrException())))
                .then(Commands.literal("status").executes(context -> status(context.getSource().getPlayerOrException())))
                .then(Commands.literal("debug")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("killfeed")
                                .executes(context -> debugKillFeed(context.getSource(),
                                        DEFAULT_DEBUG_KILLER, null, DEFAULT_DEBUG_WEAPON, false))
                                .then(Commands.argument("killer", StringArgumentType.word())
                                        .executes(context -> debugKillFeed(context.getSource(),
                                                StringArgumentType.getString(context, "killer"), null, DEFAULT_DEBUG_WEAPON, false))
                                        .then(Commands.argument("victim", StringArgumentType.word())
                                                .executes(context -> debugKillFeed(context.getSource(),
                                                        StringArgumentType.getString(context, "killer"),
                                                        StringArgumentType.getString(context, "victim"),
                                                        DEFAULT_DEBUG_WEAPON, false))
                                                .then(Commands.argument("weapon", StringArgumentType.string())
                                                        .executes(context -> debugKillFeed(context.getSource(),
                                                                StringArgumentType.getString(context, "killer"),
                                                                StringArgumentType.getString(context, "victim"),
                                                                StringArgumentType.getString(context, "weapon"), false))
                                                        .then(Commands.argument("headshot", BoolArgumentType.bool())
                                                                .executes(context -> debugKillFeed(context.getSource(),
                                                                        StringArgumentType.getString(context, "killer"),
                                                                        StringArgumentType.getString(context, "victim"),
                                                                        StringArgumentType.getString(context, "weapon"),
                                                                        BoolArgumentType.getBool(context, "headshot"))))))))
                        .then(Commands.literal("loadout")
                                .executes(context -> debugLoadout(context.getSource(), HUD_PREVIEW_SECONDS))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600))
                                        .executes(context -> debugLoadout(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "seconds")))))
                        .then(Commands.literal("hit")
                                .executes(context -> debugHit(context.getSource().getPlayerOrException(), false, false))
                                .then(Commands.argument("headshot", BoolArgumentType.bool())
                                        .executes(context -> debugHit(context.getSource().getPlayerOrException(),
                                                BoolArgumentType.getBool(context, "headshot"), false))
                                        .then(Commands.argument("killed", BoolArgumentType.bool())
                                                .executes(context -> debugHit(context.getSource().getPlayerOrException(),
                                                        BoolArgumentType.getBool(context, "headshot"),
                                                        BoolArgumentType.getBool(context, "killed"))))))
                        .then(Commands.literal("hud")
                                .executes(context -> debugHud(context.getSource(), HUD_PREVIEW_SECONDS))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600))
                                        .executes(context -> debugHud(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "seconds")))))));
    }

    /**
     * Operator-only combat cue: plays the hit marker and its sound without needing a second player, so the
     * whole server -> client path can be checked in game with {@code /arena debug hit true true}.
     */
    private static int debugHit(ServerPlayer player, boolean headshot, boolean killed) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new dev.upgears.arena.network.ArenaPayloads.HitFeedback(headshot, killed));
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                "Hit feedback: headshot=" + headshot + " killed=" + killed), false);
        return 1;
    }

    static TeamSide parseTeam(String name) {
        return switch (name.toLowerCase()) {
            case "blue", "синяя", "синий" -> TeamSide.BLUE;
            case "red", "красная", "красный" -> TeamSide.RED;
            default -> throw new IllegalArgumentException("Команда должна быть blue или red");
        };
    }

    private static int join(ServerPlayer player, TeamSide side) {
        MatchState match = MatchState.get(player.getServer());
        if (!match.join(player, side)) {
            player.sendSystemMessage(Component.literal("Нельзя вступить в команду во время матча."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("Ты вступил в команду ").append(side.component()));
        return 1;
    }

    private static int leave(ServerPlayer player) {
        if (!MatchState.get(player.getServer()).leave(player)) {
            player.sendSystemMessage(Component.literal("Нельзя покинуть матч во время раунда."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("Ты вышел из матча."));
        return 1;
    }

    private static int addSpawn(ServerPlayer player, TeamSide side, BlockPos pos) {
        MatchState.get(player.getServer()).addSpawn(side, player.serverLevel(), pos);
        player.sendSystemMessage(Component.literal("Точка спавна " + side.displayName() + " установлена: " + pos.toShortString()));
        return 1;
    }

    private static int start(ServerPlayer player) {
        MatchState match = MatchState.get(player.getServer());
        if (!match.start()) {
            // The single most common silent failure: teams are in-memory only, so a world restart
            // leaves them empty and /arena start rejects without saying what is missing.
            player.sendSystemMessage(Component.literal("Матч не запущен: " + match.readiness() + "."));
            player.sendSystemMessage(Component.literal("Нужен хотя бы один игрок в каждой команде (/arena join blue|red) "
                    + "и хотя бы одна точка спавна для каждой команды (/arena spawn blue|red). "
                    + "После перезапуска мира команды нужно набрать заново."));
            LOGGER.warn("Arena match start rejected for {}: {}", player.getGameProfile().getName(), match.readiness());
            return 0;
        }
        return 1;
    }

    private static int stop(ServerPlayer player) {
        MatchState.get(player.getServer()).stop();
        return 1;
    }

    private static int status(ServerPlayer player) {
        MatchState match = MatchState.get(player.getServer());
        player.sendSystemMessage(Component.literal("Матч: " + match.phase() + ", осталось " + (match.ticksRemaining() / 20) + " сек."));
        player.sendSystemMessage(Component.literal("Синий " + match.kills(TeamSide.BLUE) + " — Красный " + match.kills(TeamSide.RED)));
        player.sendSystemMessage(Component.literal("Готовность: " + match.readiness() + "."));
        return 1;
    }

    /**
     * Operator-only kill feed test: builds one line on the server and ships it through the real
     * payload path, so the HUD can be verified without a match and without a second player.
     */
    private static int debugKillFeed(CommandSourceStack source, String killer, String victim, String weapon,
                                     boolean headshot) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MatchState match = MatchState.get(player.getServer());
        String victimName = victim == null || victim.isBlank() ? player.getGameProfile().getName() : victim;
        ArenaPayloads.KillFeedEntry entry = match.publishDebugKillFeed(player, killer, victimName,
                weapon == null ? "" : weapon, headshot);
        player.sendSystemMessage(Component.literal("Отладка киллфида: " + entry.describe())
                .withStyle(net.minecraft.ChatFormatting.AQUA));
        player.sendSystemMessage(Component.literal(match.isRunning()
                        ? "Строка отправлена всем участникам матча и тебе."
                        : "Матч не запущен — это только проверка рендера, статистика не изменилась.")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        return 1;
    }

    /** Operator-only match HUD preview so the timer/score can be checked without a running match. */
    private static int debugLoadout(CommandSourceStack source, int seconds) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MatchState.get(player.getServer()).debugLoadout(player, seconds);
        player.sendSystemMessage(Component.literal("Предпросмотр меню комплекта на " + seconds + " сек.")
                .withStyle(net.minecraft.ChatFormatting.AQUA));
        return 1;
    }

    private static int debugHud(CommandSourceStack source, int seconds) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MatchState match = MatchState.get(player.getServer());
        ArenaPayloads.sendHudPreview(player, match.kills(TeamSide.BLUE), match.kills(TeamSide.RED),
                seconds, HUD_PREVIEW_SECONDS * 1000);
        player.sendSystemMessage(Component.literal("Предпросмотр HUD на " + HUD_PREVIEW_SECONDS + " сек. ("
                + (seconds / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", seconds % 60) + ")")
                .withStyle(net.minecraft.ChatFormatting.AQUA));
        return 1;
    }

    private ArenaCommands() {}
}
