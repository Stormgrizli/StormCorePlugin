package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stops the dialog until it is unlocked. The player may walk away meanwhile — the spot
 * is saved and the talk continues with the next step once it is unlocked and they
 * talk to the NPC again (right away if they are still in the conversation).
 *
 * @param key      lock name; {@code /storm unlock <key> [players]} opens it (also a BLOCK lock)
 * @param trigger  COMMAND = only by the command; BLOCK = when the block at world/x/y/z
 *                 becomes {@code material} (blank = changes in any way)
 * @param hint     optional line the NPC says while it is locked (MiniMessage / &-colors), blank = none
 */
public record LockStep(String key, Trigger trigger, String world, int x, int y, int z, String material, String hint)
        implements SequenceStep {

    public enum Trigger { COMMAND, BLOCK }

    public static final Pattern VALID_KEY = Pattern.compile("[a-z0-9_-]{1,40}");
    /** Story flag set on a player when their lock opens — usable in Condition steps too. */
    public static final String FLAG_PREFIX = "unlock.";

    public LockStep {
        key = Objects.requireNonNull(key, "key must not be null").trim().toLowerCase(Locale.ROOT);
        Objects.requireNonNull(trigger, "trigger must not be null");
        world = world == null ? "" : world;
        material = material == null ? "" : material.trim().toUpperCase(Locale.ROOT);
        hint = hint == null ? "" : hint;
    }

    public static LockStep createDefault(final String key) {
        return new LockStep(key, Trigger.COMMAND, "", 0, 0, 0, "", "");
    }

    public String flag() {
        return FLAG_PREFIX + key;
    }

    public boolean hasBlock() {
        return !world.isEmpty();
    }

    public LockStep withKey(final String newKey) {
        return new LockStep(newKey, trigger, world, x, y, z, material, hint);
    }

    public LockStep withTrigger(final Trigger newTrigger) {
        return new LockStep(key, newTrigger, world, x, y, z, material, hint);
    }

    public LockStep withBlock(final String newWorld, final int nx, final int ny, final int nz) {
        return new LockStep(key, trigger, newWorld, nx, ny, nz, material, hint);
    }

    public LockStep withMaterial(final String newMaterial) {
        return new LockStep(key, trigger, world, x, y, z, newMaterial, hint);
    }

    public LockStep withHint(final String newHint) {
        return new LockStep(key, trigger, world, x, y, z, material, newHint);
    }

    @Override
    public String type() {
        return "lock";
    }

    @Override
    public String summary() {
        return trigger == Trigger.COMMAND
                ? "Lock " + key + " (command)"
                : "Lock " + key + " (block " + (material.isEmpty() ? "changes" : "= " + material) + ")";
    }

    @Override
    public Map<String, Object> serializeParams() {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("key", key);
        params.put("trigger", trigger.name());
        if (hasBlock()) {
            params.put("world", world);
            params.put("x", x);
            params.put("y", y);
            params.put("z", z);
        }
        params.put("material", material);
        params.put("hint", hint);
        return params;
    }
}
