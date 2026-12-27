package me.stormgrizli.stormcoreplugin.command;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import me.stormgrizli.stormcoreplugin.StormCorePlugin;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.menu.StormMenus;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Optional;

/**
 * {@code /storm} — opens the main menu (everything is managed there). The few text
 * sub-commands left are for the console and command blocks:
 * {@code /storm reload | progress reset <player> [npc] | flag <player> list|clear|set|unset [flag]}.
 * Plus the hidden {@code /stormdialog choose} behind clickable chat answers.
 */
public final class StormCoreCommand {

    public static final String ADMIN_PERMISSION = "stormcore.admin";
    private static final java.util.function.Predicate<CommandSourceStack> ADMIN =
            source -> source.getSender().hasPermission(ADMIN_PERMISSION);

    private StormCoreCommand() {
    }

    public static LiteralCommandNode<CommandSourceStack> create(final StormCorePlugin plugin) {
        return Commands.literal("storm")
                .requires(source -> StormMenus.canUseAny(source.getSender()))
                .executes(ctx -> {
                    if (ctx.getSource().getSender() instanceof Player player) {
                        plugin.getMenus().openLast(player);
                    } else {
                        ctx.getSource().getSender().sendMessage(Lang.text(
                                "StormCore is managed in-game with /storm. Console: /storm reload | progress reset <player> [npc] | "
                                        + "flag <player> list|clear|set|unset <flag> | unlock <key> [players]").color(NamedTextColor.GOLD));
                    }
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.literal("reload").requires(ADMIN).executes(ctx -> {
                    plugin.reloadContent();
                    ctx.getSource().getSender().sendMessage(Lang.text("StormCore reloaded: config.yml, dialogs, voices. "
                            + "Running conversations were stopped.").color(NamedTextColor.GREEN));
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("unlock").requires(ADMIN)
                        .then(Commands.argument("key", StringArgumentType.word())
                                .executes(ctx -> unlock(plugin, ctx, false))
                                .then(Commands.argument("players", ArgumentTypes.players())
                                        .executes(ctx -> unlock(plugin, ctx, true)))))
                .then(Commands.literal("progress").requires(ADMIN)
                        .then(Commands.literal("reset")
                                .then(Commands.argument("player", ArgumentTypes.player())
                                        .executes(ctx -> resetProgress(plugin, ctx, null))
                                        .then(Commands.argument("npc", StringArgumentType.word())
                                                .suggests((ctx, b) -> {
                                                    plugin.getNpcManager().getAllSorted().stream().map(NpcData::internalId)
                                                            .filter(id -> id.startsWith(b.getRemainingLowerCase())).forEach(b::suggest);
                                                    return b.buildFuture();
                                                })
                                                .executes(ctx -> resetProgress(plugin, ctx, StringArgumentType.getString(ctx, "npc")))))))
                .then(Commands.literal("flag").requires(ADMIN)
                        .then(Commands.argument("player", ArgumentTypes.player())
                                .then(Commands.literal("list").executes(ctx -> listFlags(plugin, ctx)))
                                .then(Commands.literal("clear").executes(ctx -> {
                                    final Player target = player(ctx);
                                    plugin.getProgressStore().clearFlags(target);
                                    ctx.getSource().getSender().sendMessage(Lang.text("Cleared all flags of " + target.getName() + ".").color(NamedTextColor.GREEN));
                                    return Command.SINGLE_SUCCESS;
                                }))
                                .then(Commands.literal("set").then(Commands.argument("flag", StringArgumentType.word())
                                        .executes(ctx -> setFlag(plugin, ctx, true))))
                                .then(Commands.literal("unset").then(Commands.argument("flag", StringArgumentType.word())
                                        .executes(ctx -> setFlag(plugin, ctx, false))))))
                .build();
    }

    /** Target of the clickable answers sent by a Choice step. No permission: the random per-menu token is the guard. */
    public static LiteralCommandNode<CommandSourceStack> createChoiceCommand(final StormCorePlugin plugin) {
        return Commands.literal("stormdialog")
                .then(Commands.literal("choose")
                        .then(Commands.argument("token", StringArgumentType.word())
                                .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                                        .executes(ctx -> {
                                            if (ctx.getSource().getSender() instanceof Player player) {
                                                plugin.getConversationManager().choose(player,
                                                        StringArgumentType.getString(ctx, "token"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"));
                                            }
                                            return Command.SINGLE_SUCCESS;
                                        }))))
                .build();
    }

    /** /storm unlock <key> [players] — what a command block runs to open a dialog Lock step. */
    private static int unlock(final StormCorePlugin plugin, final CommandContext<CommandSourceStack> ctx, final boolean withPlayers)
            throws CommandSyntaxException {
        final String key = StringArgumentType.getString(ctx, "key").toLowerCase();
        if (!me.stormgrizli.stormcoreplugin.dialog.step.LockStep.VALID_KEY.matcher(key).matches()) {
            ctx.getSource().getSender().sendMessage(Lang.text("Lock keys use a-z, 0-9, '_' or '-'.").color(NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }
        final List<Player> targets = withPlayers
                ? ctx.getArgument("players", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()) : null;
        final int count = plugin.getConversationManager().unlock(key, targets);
        ctx.getSource().getSender().sendMessage(Lang.text("Unlocked '" + key + "' for " + count + " player(s).").color(NamedTextColor.GREEN));
        return count;
    }

    private static Player player(final CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        final List<Player> players = ctx.getArgument("player", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource());
        return players.getFirst();
    }

    private static int resetProgress(final StormCorePlugin plugin, final CommandContext<CommandSourceStack> ctx, final String npcId)
            throws CommandSyntaxException {
        final Player target = player(ctx);
        final PlayerProgressStore store = plugin.getProgressStore();
        plugin.getConversationManager().stopConversation(target);
        if (npcId == null) {
            final int removed = store.resetAllProgress(target);
            ctx.getSource().getSender().sendMessage(Lang.text("Reset dialog progress of " + target.getName()
                    + " for " + removed + " NPC(s).").color(NamedTextColor.GREEN));
            return Command.SINGLE_SUCCESS;
        }
        final Optional<NpcData> npc = plugin.getNpcManager().getByInternalId(npcId);
        if (npc.isEmpty()) {
            ctx.getSource().getSender().sendMessage(Lang.text("No NPC with id '" + npcId + "'").color(NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }
        store.resetProgress(target, npc.get().persistentNpcId());
        ctx.getSource().getSender().sendMessage(Lang.text("Reset " + target.getName() + "'s progress with "
                + npc.get().internalId() + ".").color(NamedTextColor.GREEN));
        return Command.SINGLE_SUCCESS;
    }

    private static int listFlags(final StormCorePlugin plugin, final CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        final Player target = player(ctx);
        final var flags = plugin.getProgressStore().getFlags(target);
        ctx.getSource().getSender().sendMessage(Lang.text(target.getName() + " flags: "
                + (flags.isEmpty() ? "(none)" : String.join(", ", flags))).color(NamedTextColor.GOLD));
        return Command.SINGLE_SUCCESS;
    }

    private static int setFlag(final StormCorePlugin plugin, final CommandContext<CommandSourceStack> ctx, final boolean value)
            throws CommandSyntaxException {
        final Player target = player(ctx);
        final String flag = StringArgumentType.getString(ctx, "flag").toLowerCase();
        if (!PlayerProgressStore.VALID_FLAG.matcher(flag).matches()) {
            ctx.getSource().getSender().sendMessage(Lang.text("Flag names use a-z, 0-9, '_', '.', '-'.").color(NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }
        plugin.getProgressStore().setFlag(target, flag, value);
        ctx.getSource().getSender().sendMessage(Lang.text((value ? "Set" : "Cleared") + " flag '" + flag + "' for "
                + target.getName() + ".").color(NamedTextColor.GREEN));
        return Command.SINGLE_SUCCESS;
    }
}
