package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Single global chat-input system backing every text prompt in the plugin
 * (display name, skin owner, sequence id, voice name, JSON paste, etc).
 * One listener, one pending-map — no per-feature duplication.
 */
public final class ChatInputManager implements Listener {

    private record PendingInput(BiConsumer<Player, String> onSubmit, Runnable onCancel) {
    }

    private final JavaPlugin plugin;
    private final Map<UUID, PendingInput> pending = new ConcurrentHashMap<>();

    public ChatInputManager(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
    }

    /**
     * Closes the player's inventory and starts a chat prompt. Only one
     * active prompt per player — starting a new one overwrites the old.
     *
     * @param onSubmit called with (player, input) on the main thread for any non-"cancel" input
     * @param onCancel called if the player types "cancel"; may be null
     */
    public void prompt(final Player player, final Component prompt, final BiConsumer<Player, String> onSubmit, final Runnable onCancel) {
        pending.put(player.getUniqueId(), new PendingInput(
                Objects.requireNonNull(onSubmit, "onSubmit must not be null"), onCancel));
        player.closeInventory();
        player.sendMessage(prompt);
        player.sendMessage(Lang.text("Type 'cancel' to abort.").color(NamedTextColor.GRAY));
    }

    @EventHandler
    public void onChat(final AsyncChatEvent event) {
        final Player player = event.getPlayer();
        final PendingInput input = pending.remove(player.getUniqueId());
        if (input == null) {
            return;
        }

        event.setCancelled(true);
        final String text = PlainTextComponentSerializer.plainText().serialize(event.message());

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (text.equalsIgnoreCase("cancel")) {
                player.sendMessage(Lang.text("Cancelled.").color(NamedTextColor.YELLOW));
                if (input.onCancel() != null) {
                    input.onCancel().run();
                }
                return;
            }
            input.onSubmit().accept(player, text);
        });
    }

    /** Prevents leaked prompt entries if the player disconnects mid-input. */
    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }
}