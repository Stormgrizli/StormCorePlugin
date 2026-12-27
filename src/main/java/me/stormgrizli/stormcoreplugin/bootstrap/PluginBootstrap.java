package me.stormgrizli.stormcoreplugin.bootstrap;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginProviderContext;
import me.stormgrizli.stormcoreplugin.StormCorePlugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Paper plugin bootstrapper responsible for constructing the
 * {@link StormCorePlugin} main class instance.
 * <p>
 * Invoked by Paper before regular plugin classes are initialized, as
 * declared by the {@code bootstrapper} entry in {@code paper-plugin.yml}.
 */
public final class PluginBootstrap implements io.papermc.paper.plugin.bootstrap.PluginBootstrap {

    @Override
    public void bootstrap(final BootstrapContext context) {
        // Intentionally empty: the foundation performs no bootstrap-time registrations.
    }

    @Override
    public JavaPlugin createPlugin(final PluginProviderContext context) {
        return new StormCorePlugin();
    }
}