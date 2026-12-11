package com.shardsofvoid.bunker.bunker;

import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.shardsofvoid.bunker.bunker.BunkerManager.Located;
import com.shardsofvoid.bunker.registry.ModAttachments;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * /bunker give|resetcore|tree|info|revalidate — операторы (уровень 2).
 * /bunker trust|untrust — владелец, для опции bunkerMetal.ownerOnlyBreak.
 */
public final class BunkerCommands {
    private BunkerCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("bunker")
                .then(Commands.literal("give").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).executes(BunkerCommands::give)))
                .then(Commands.literal("resetcore").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).executes(BunkerCommands::resetCore)))
                .then(Commands.literal("tree").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("node", StringArgumentType.word())
                                        .suggests((ctx, sb) -> SharedSuggestionProvider.suggest(
                                                BunkerTree.nodes().stream().map(BunkerTree.Node::id), sb))
                                        .then(Commands.argument("rank", IntegerArgumentType.integer(0, 64))
                                                .executes(BunkerCommands::setRank)))))
                .then(Commands.literal("info").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).executes(BunkerCommands::info)))
                .then(Commands.literal("revalidate").requires(s -> s.hasPermission(2)).executes(BunkerCommands::revalidate))
                .then(Commands.literal("trust")
                        .then(Commands.argument("player", EntityArgument.player()).executes(ctx -> trust(ctx, true))))
                .then(Commands.literal("untrust")
                        .then(Commands.argument("player", EntityArgument.player()).executes(ctx -> trust(ctx, false)))));
    }

    private static int give(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        BunkerEvents.giveCore(player);
        player.setData(ModAttachments.CORE_GIVEN, true);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.bunker.give", player.getDisplayName()), true);
        return 1;
    }

    private static int resetCore(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        player.setData(ModAttachments.CORE_GIVEN, false);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.bunker.resetcore", player.getDisplayName()), true);
        return 1;
    }

    /** Ранг узла древа без оплаты (администрирование). Области, уже вышедшие за новые пределы, не урезаются. */
    private static int setRank(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        String id = StringArgumentType.getString(ctx, "node");
        BunkerTree.Node node = BunkerTree.node(id);
        if (node == null) {
            ctx.getSource().sendFailure(Component.translatable("command.bunker.tree.unknown", id));
            return 0;
        }
        int rank = Math.min(node.maxRank(), IntegerArgumentType.getInteger(ctx, "rank"));
        List<Located> list = BunkerManager.bunkersOf(ctx.getSource().getServer(), player.getUUID());
        if (list.isEmpty()) {
            ctx.getSource().sendFailure(Component.translatable("command.bunker.no_bunker", player.getDisplayName()));
            return 0;
        }
        Located loc = list.get(0);
        BunkerManager.get(loc.level()).setTreeRank(loc.bunker(), id, rank);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.bunker.tree", player.getDisplayName(), node.title(), rank,
                node.maxRank()), true);
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        List<Located> list = BunkerManager.bunkersOf(ctx.getSource().getServer(), player.getUUID());
        if (list.isEmpty()) {
            ctx.getSource().sendFailure(Component.translatable("command.bunker.no_bunker", player.getDisplayName()));
            return 0;
        }
        for (Located l : list) {
            Component line = Component.literal("[" + l.level().dimension().location() + "] ").withStyle(ChatFormatting.GRAY)
                    .append(BunkerActions.describe(l.bunker()));
            ctx.getSource().sendSuccess(() -> line, false);
        }
        return list.size();
    }

    private static int revalidate(CommandContext<CommandSourceStack> ctx) {
        int n = 0;
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            BunkerManager m = BunkerManager.get(level);
            for (Bunker b : m.all()) {
                m.schedule(b);
                n++;
            }
        }
        int total = n;
        ctx.getSource().sendSuccess(() -> Component.translatable("command.bunker.revalidate", total), true);
        return total;
    }

    private static int trust(CommandContext<CommandSourceStack> ctx, boolean add) throws CommandSyntaxException {
        ServerPlayer self = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        List<Located> list = BunkerManager.bunkersOf(ctx.getSource().getServer(), self.getUUID());
        if (list.isEmpty()) {
            ctx.getSource().sendFailure(Component.translatable("command.bunker.no_own_bunker"));
            return 0;
        }
        for (Located l : list) {
            if (add) l.bunker().trusted.add(target.getUUID());
            else l.bunker().trusted.remove(target.getUUID());
            BunkerManager.get(l.level()).markDirty();
        }
        ctx.getSource().sendSuccess(() -> Component.translatable(add ? "command.bunker.trusted" : "command.bunker.untrusted",
                target.getDisplayName()), false);
        return 1;
    }
}
