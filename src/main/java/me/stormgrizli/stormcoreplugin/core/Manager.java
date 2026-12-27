package me.stormgrizli.stormcoreplugin.core;

/**
 * Represents a lifecycle-aware component owned by the plugin core.
 * <p>
 * Each implementation is responsible for a single, well-defined concern
 * (SRP) and exposes a uniform enable/disable lifecycle so that
 * {@link me.stormgrizli.stormcoreplugin.StormCorePlugin} can drive all
 * managers uniformly without knowing their concrete type.
 */
public interface Manager {

    /**
     * Returns the unique, human-readable name of this manager.
     *
     * @return the manager name, never {@code null}
     */
    String getName();

    /**
     * Acquires resources and brings the manager into an operational state.
     * Must be idempotent.
     */
    void enable();

    /**
     * Releases resources held by the manager. Must be safe to call even if
     * {@link #enable()} was never invoked.
     */
    void disable();
}