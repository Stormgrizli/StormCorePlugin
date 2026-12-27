package me.stormgrizli.stormcoreplugin.managers;

import me.stormgrizli.stormcoreplugin.core.Manager;
import me.stormgrizli.stormcoreplugin.core.Module;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Registers and drives the lifecycle of {@link Module} instances.
 * <p>
 * Modules are stored in insertion order and enabled/disabled in that same
 * order, guaranteeing predictable startup and shutdown behaviour.
 */
public final class ModuleManager implements Manager {

    private final Map<String, Module> modules = new LinkedHashMap<>();
    private boolean enabled;

    @Override
    public String getName() {
        return "ModuleManager";
    }

    /**
     * Registers a module. {@link Module#onLoad()} is invoked immediately;
     * {@link Module#onEnable()} is invoked only if this manager is already
     * enabled.
     *
     * @param module the module to register, never {@code null}
     * @throws IllegalArgumentException if a module with the same id is
     *                                   already registered
     */
    public void registerModule(final Module module) {
        if (modules.containsKey(module.getId())) {
            throw new IllegalArgumentException("Module already registered: " + module.getId());
        }
        modules.put(module.getId(), module);
        module.onLoad();
        if (enabled) {
            module.onEnable();
        }
    }

    /**
     * Unregisters a module by id, disabling it first if it was registered.
     *
     * @param id the module identifier
     */
    public void unregisterModule(final String id) {
        final Module module = modules.remove(id);
        if (module != null) {
            module.onDisable();
        }
    }

    /**
     * Retrieves a registered module by its identifier.
     *
     * @param id the module identifier
     * @return the module, or {@code null} if none is registered under that id
     */
    public Module getModule(final String id) {
        return modules.get(id);
    }

    /**
     * Returns an unmodifiable view of all registered modules.
     *
     * @return the registered modules
     */
    public Collection<Module> getModules() {
        return Collections.unmodifiableCollection(modules.values());
    }

    @Override
    public void enable() {
        if (enabled) {
            return;
        }
        for (final Module module : modules.values()) {
            module.onEnable();
        }
        enabled = true;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }
        for (final Module module : modules.values()) {
            module.onDisable();
        }
        enabled = false;
    }
}