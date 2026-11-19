package dev.upgears.arena.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.upgears.arena.game.MatchState;
import dev.upgears.arena.game.TeamSide;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class ArenaCommands {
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
                .then(Commands.literal("status").executes(context -> status(context.getSource().getPlayerOrException()))));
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
            player.sendSystemMessage(Component.literal("Нужен хотя бы один игрок в каждой команде и хотя бы одна точка спавна для каждой команды."));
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
        return 1;
    }

    private ArenaCommands() {}
}
