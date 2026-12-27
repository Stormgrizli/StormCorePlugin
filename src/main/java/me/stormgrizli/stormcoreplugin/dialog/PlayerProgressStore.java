package me.stormgrizli.stormcoreplugin.dialog;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Per-player dialog progress and story flags, stored in the player's own
 * PersistentDataContainer — survives restarts, travels with the player data,
 * needs no database.
 */
public final class PlayerProgressStore {

    public static final Pattern VALID_FLAG = Pattern.compile("[a-z0-9_.\\-]{1,48}");
    private static final String PROGRESS_PREFIX = "progress/";
    private static final String LOCK_PREFIX = "lock/";

    /**
     * Where a player stopped at a closed Lock step of an NPC's dialog.
     *
     * @param snapshot block type when the lock was reached (for "any change" block locks)
     */
    public record PendingLock(String key, String sequenceId, int stepIndex, int sequenceIndex, UUID speakerId,
                              boolean diverted, String snapshot) {

        String encode() {
            return String.join("|", key, sequenceId, String.valueOf(stepIndex), String.valueOf(sequenceIndex),
                    speakerId.toString(), String.valueOf(diverted), snapshot);
        }

        static PendingLock decode(final String raw) {
            final String[] p = raw.split("\\|", -1);
            if (p.length != 7) {
                return null;
            }
            try {
                return new PendingLock(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), UUID.fromString(p[4]),
                        Boolean.parseBoolean(p[5]), p[6]);
            } catch (final IllegalArgumentException e) {
                return null;
            }
        }
    }

    private final JavaPlugin plugin;
    private final NamespacedKey flagsKey;

    public PlayerProgressStore(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.flagsKey = new NamespacedKey(plugin, "flags");
    }

    /** Index of the NPC's next top-level sequence for this player (0 if never talked). */
    public int getProgress(final Player player, final UUID npcId) {
        final Integer value = player.getPersistentDataContainer().get(progressKey(npcId), PersistentDataType.INTEGER);
        return value == null ? 0 : Math.max(0, value);
    }

    public void setProgress(final Player player, final UUID npcId, final int sequenceIndex) {
        player.getPersistentDataContainer().set(progressKey(npcId), PersistentDataType.INTEGER, Math.max(0, sequenceIndex));
    }

    public void resetProgress(final Player player, final UUID npcId) {
        player.getPersistentDataContainer().remove(progressKey(npcId));
        clearPendingLock(player, npcId);
    }

    public PendingLock getPendingLock(final Player player, final UUID npcId) {
        final String raw = player.getPersistentDataContainer().get(lockKey(npcId), PersistentDataType.STRING);
        return raw == null ? null : PendingLock.decode(raw);
    }

    public void setPendingLock(final Player player, final UUID npcId, final PendingLock lock) {
        player.getPersistentDataContainer().set(lockKey(npcId), PersistentDataType.STRING, lock.encode());
    }

    public void clearPendingLock(final Player player, final UUID npcId) {
        player.getPersistentDataContainer().remove(lockKey(npcId));
    }

    /** Lock keys this player is currently stuck at (any NPC). */
    public Set<String> getPendingLockKeys(final Player player) {
        final PersistentDataContainer pdc = player.getPersistentDataContainer();
        final Set<String> keys = new LinkedHashSet<>();
        for (final NamespacedKey key : pdc.getKeys()) {
            if (key.getNamespace().equals(flagsKey.getNamespace()) && key.getKey().startsWith(LOCK_PREFIX)) {
                final String raw = pdc.get(key, PersistentDataType.STRING);
                final PendingLock lock = raw == null ? null : PendingLock.decode(raw);
                if (lock != null) {
                    keys.add(lock.key());
                }
            }
        }
        return keys;
    }

    /** Clears progress for every NPC; returns how many entries were removed. */
    public int resetAllProgress(final Player player) {
        final PersistentDataContainer pdc = player.getPersistentDataContainer();
        int removed = 0;
        for (final NamespacedKey key : new ArrayList<>(pdc.getKeys())) {
            if (key.getNamespace().equals(flagsKey.getNamespace())
                    && (key.getKey().startsWith(PROGRESS_PREFIX) || key.getKey().startsWith(LOCK_PREFIX))) {
                pdc.remove(key);
                removed++;
            }
        }
        return removed;
    }

    public boolean hasFlag(final Player player, final String flag) {
        return getFlags(player).contains(flag.toLowerCase());
    }

    public Set<String> getFlags(final Player player) {
        final List<String> raw = player.getPersistentDataContainer().get(flagsKey, PersistentDataType.LIST.strings());
        return raw == null ? new LinkedHashSet<>() : new LinkedHashSet<>(raw);
    }

    public void setFlag(final Player player, final String flag, final boolean value) {
        final String normalized = flag.trim().toLowerCase();
        if (!VALID_FLAG.matcher(normalized).matches()) {
            plugin.getLogger().warning("Ignoring invalid story flag name '" + flag + "'.");
            return;
        }
        final Set<String> flags = getFlags(player);
        final boolean changed = value ? flags.add(normalized) : flags.remove(normalized);
        if (changed) {
            player.getPersistentDataContainer().set(flagsKey, PersistentDataType.LIST.strings(), new ArrayList<>(flags));
        }
    }

    public void clearFlags(final Player player) {
        player.getPersistentDataContainer().remove(flagsKey);
    }

    private NamespacedKey lockKey(final UUID npcId) {
        return new NamespacedKey(plugin, LOCK_PREFIX + npcId);
    }

    private NamespacedKey progressKey(final UUID npcId) {
        return new NamespacedKey(plugin, PROGRESS_PREFIX + npcId);
    }
}
