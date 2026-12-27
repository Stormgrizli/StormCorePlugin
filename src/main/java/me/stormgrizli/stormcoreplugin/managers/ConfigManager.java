package me.stormgrizli.stormcoreplugin.managers;

import me.stormgrizli.stormcoreplugin.core.Manager;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Owns the plugin's primary {@code config.yml} lifecycle: creation, loading
 * and reloading.
 */
public final class ConfigManager implements Manager {

    private final JavaPlugin plugin;
    private FileConfiguration configuration;

    /**
     * Creates a new config manager bound to the given plugin instance.
     *
     * @param plugin the owning plugin, never {@code null}
     */
    public ConfigManager(final JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getName() {
        return "ConfigManager";
    }

    @Override
    public void enable() {
        plugin.saveDefaultConfig();
        configuration = plugin.getConfig();
    }

    @Override
    public void disable() {
        configuration = null;
    }

    /**
     * Reloads the configuration from disk, replacing the cached instance.
     */
    public void reload() {
        plugin.reloadConfig();
        configuration = plugin.getConfig();
    }

    /**
     * Returns the currently loaded configuration.
     *
     * @return the active {@link FileConfiguration}
     */
    public FileConfiguration getConfiguration() {
        return configuration;
    }
}