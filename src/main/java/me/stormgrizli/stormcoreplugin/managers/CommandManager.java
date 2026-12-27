package me.stormgrizli.stormcoreplugin.managers;

import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import me.stormgrizli.stormcoreplugin.core.Manager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Central registration point for Brigadier-based commands, built on Paper's
 * lifecycle event API (no deprecated {@code CommandMap} access).
 * <p>
 * Command nodes may be registered through {@link #registerCommand(LiteralCommandNode)}
 * at any time. Nodes registered before the underlying registrar becomes
 * available are queued and flushed automatically once it is ready.
 */
public final class CommandManager implements Manager {

    private final JavaPlugin plugin;
    private final List<LiteralCommandNode<CommandSourceStack>> pendingNodes = new ArrayList<>();
    private Commands registrar;
    private boolean enabled;

    /**
     * Creates a new command manager bound to the given plugin instance.
     *
     * @param plugin the owning plugin, never {@code null}
     */
    public CommandManager(final JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getName() {
        return "CommandManager";
    }

    @Override
    public void enable() {
        if (enabled) {
            return;
        }
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            registrar = event.registrar();
            for (final LiteralCommandNode<CommandSourceStack> node : pendingNodes) {
                registrar.register(node);
            }
            pendingNodes.clear();
        });
        enabled = true;
    }

    @Override
    public void disable() {
        registrar = null;
        pendingNodes.clear();
        enabled = false;
    }

    /**
     * Registers a Brigadier command node, either immediately or once the
     * Paper command registrar becomes available.
     *
     * @param node the command node to register, never {@code null}
     */
    public void registerCommand(final LiteralCommandNode<CommandSourceStack> node) {
        if (registrar != null) {
            registrar.register(node);
        } else {
            pendingNodes.add(node);
        }
    }

    /**
     * Returns an unmodifiable snapshot of the commands still awaiting
     * registration.
     *
     * @return the list of pending command nodes
     */
    public List<LiteralCommandNode<CommandSourceStack>> getPendingNodes() {
        return Collections.unmodifiableList(pendingNodes);
    }
}