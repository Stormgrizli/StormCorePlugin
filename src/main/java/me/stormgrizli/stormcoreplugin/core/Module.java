package me.stormgrizli.stormcoreplugin.core;

import me.stormgrizli.stormcoreplugin.managers.ModuleManager;

/**
 * Represents a pluggable feature unit registered with the
 * {@link ModuleManager}.
 * <p>
 * A module groups related functionality (commands, listeners, tasks) behind
 * a single lifecycle contract, allowing new features to be added without
 * modifying core plugin code (Open/Closed Principle).
 */
public interface Module {

    /**
     * Returns the unique identifier of this module.
     *
     * @return the module identifier, never {@code null}
     */
    String getId();

    /**
     * Invoked once when the module is registered, before {@link #onEnable()}.
     * Implementations should perform lightweight initialization only.
     */
    void onLoad();

    /**
     * Invoked when the module should start its functionality.
     */
    void onEnable();

    /**
     * Invoked when the module should stop its functionality and release any
     * held resources.
     */
    void onDisable();
}