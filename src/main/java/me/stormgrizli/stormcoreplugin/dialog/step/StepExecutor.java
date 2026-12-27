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
        switch (step) {
            // Console commands only ever receive sanitized placeholder values — a
            // player-controlled PlaceholderAPI value (nickname, etc.) must never be
            // able to inject extra arguments or a second command into a console call.
            case RunConsoleCommandStep console -> plugin.getServer().dispatchCommand(
                    plugin.getServer().getConsoleSender(), Placeholders.applyForConsole(console.command(), player, npc));
            case RunPlayerCommandStep playerCmd -> player.performCommand(
                    stripSlash(Placeholders.apply(playerCmd.command(), player, npc)));
            default -> { }
        }
    }

    private static String stripSlash(final String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }
}
