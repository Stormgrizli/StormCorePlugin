package me.stormgrizli.stormcoreplugin.dialog.step;

import me.stormgrizli.stormcoreplugin.dialog.Placeholders;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Fires the immediate side effect of a command step, with placeholders resolved. */
public final class StepExecutor {

    private StepExecutor() {
    }

    public static void execute(final SequenceStep step, final Player player, final NpcData npc, final JavaPlugin plugin) {
        execute(step, player, npc == null ? null : npc.displayNamePlain(), npc == null ? null : npc.internalId(), plugin);
    }

    /** For NPCs that aren't StormCore's own. */
    public static void execute(final SequenceStep step, final Player player, final String npcName, final String npcId,
                               final JavaPlugin plugin) {
        switch (step) {
            // Console commands only ever receive sanitized placeholder values — a
            // player-controlled PlaceholderAPI value (nickname, etc.) must never be
            // able to inject extra arguments or a second command into a console call.
            case RunConsoleCommandStep console -> plugin.getServer().dispatchCommand(
                    plugin.getServer().getConsoleSender(), Placeholders.applyForConsole(console.command(), player, npcName, npcId));
            case RunPlayerCommandStep playerCmd -> player.performCommand(
                    stripSlash(Placeholders.apply(playerCmd.command(), player, npcName, npcId, value -> value)));
            default -> { }
        }
    }

    private static String stripSlash(final String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }
}
