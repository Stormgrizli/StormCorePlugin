package me.stormgrizli.stormcoreplugin.dialog;

import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

/**
 * Reads {@code conversation.*} from config.yml on every access (not cached),
 * so {@code /storm reload} takes effect without a restart.
 */
public final class ConversationConfig {

    private final JavaPlugin plugin;

    public ConversationConfig(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
    }

    /** Clicks during typing that arrive sooner than this after typing started are ignored. */
    public long getSkipDelayMillis() {
        return Math.max(0L, plugin.getConfig().getLong("conversation.typing.skip-delay", 500L));
    }

    /** Minimum time between two processed right-clicks on an NPC by the same player. */
    public long getClickCooldownMillis() {
        return Math.max(0L, plugin.getConfig().getLong("conversation.click-cooldown", 250L));
    }

    /** Default for NPCs that don't override "look at player" in their own settings. */
    public boolean isLookAtPlayerDefault() {
        return plugin.getConfig().getBoolean("conversation.look-at-player", true);
    }
}
