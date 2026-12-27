package me.stormgrizli.stormcoreplugin.dialog;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Owns {@code voices.yml}: loading, saving, and CRUD on voice profiles.
 * <p>
 * Profiles are entirely admin-defined at runtime — this class has no
 * concept of a fixed voice set. The starter profiles written on first boot
 * are just seed data, not a hardcoded limit.
 */
public final class VoiceManager {

    private static final String FILE_NAME = "voices.yml";
    private static final Pattern VALID_ID = Pattern.compile("[a-zA-Z0-9_]{1,32}");

    private final JavaPlugin plugin;
    private final File file;
    private final Map<String, VoiceProfile> voices = new LinkedHashMap<>();
    /** Unknown ids already reported — a missing voice is logged once, not on every typed character. */
    private final Set<String> warnedUnknown = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public VoiceManager(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.file = new File(plugin.getDataFolder(), FILE_NAME);
    }

    /**
     * Loads voices from disk, seeding a default {@code voices.yml} on first
     * run or if the file is missing/empty.
     */
    public void load() {
        warnedUnknown.clear();
        if (!file.exists()) {
            resetToDefaults();
            save();
            return;
        }

        final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        final ConfigurationSection root = yaml.getConfigurationSection("voices");
        voices.clear();

        if (root != null) {
            for (final String rawId : root.getKeys(false)) {
                final ConfigurationSection section = root.getConfigurationSection(rawId);
                if (section != null) {
                    final String id = rawId.toLowerCase();
                    voices.put(id, readProfile(id, section));
                }
            }
        }

        if (voices.isEmpty()) {
            resetToDefaults();
            save();
        }
    }

    /** Re-reads {@code voices.yml} from disk, replacing all in-memory voices. */
    public void reload() {
        load();
    }

    /** Persists all currently loaded voices to {@code voices.yml} immediately. */
    public void save() {
        final YamlConfiguration yaml = new YamlConfiguration();
        for (final VoiceProfile profile : voices.values()) {
            final String path = "voices." + profile.id();
            yaml.set(path + ".sound", profile.sound() == null ? "NONE" : soundToKeyString(profile.sound()));
            yaml.set(path + ".volume", profile.volume());
            yaml.set(path + ".pitch", profile.pitch());
            yaml.set(path + ".interval", profile.minimumIntervalMillis());
        }

        try {
            if (!plugin.getDataFolder().exists()) {
                plugin.getDataFolder().mkdirs();
            }
            yaml.save(file);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save voices.yml", e);
        }
    }

    /**
     * Resolves a voice by id. Never throws or returns null — an unknown id
     * resolves to silent with a logged warning.
     */
    public VoiceProfile getVoice(final String id) {
        if (id == null) {
            return silent("none");
        }
        final VoiceProfile profile = voices.get(id.toLowerCase());
        if (profile != null) {
            return profile;
        }
        if (warnedUnknown.add(id.toLowerCase())) {
            plugin.getLogger().warning("Unknown voice id '" + id + "' (used by a dialog message) — treating as silent. "
                    + "Create it in /storm › Voices or pick another voice in the message editor.");
        }
        return silent(id);
    }

    /**
     * Creates a new profile with generic default values (silent, volume 1,
     * pitch 1, interval 100ms) and saves immediately.
     *
     * @param rawName the desired profile name, must not be null
     * @return the created profile
     * @throws IllegalArgumentException if the name is invalid or already taken
     */
    public VoiceProfile createProfile(final String rawName) {
        final String id = validateId(rawName);
        if (voices.containsKey(id)) {
            throw new IllegalArgumentException("Profile '" + id + "' already exists");
        }
        final VoiceProfile profile = new VoiceProfile(id, null, 1f, 1f, 100L);
        voices.put(id, profile);
        warnedUnknown.remove(id);
        save();
        return profile;
    }

    /**
     * Deletes a profile from memory and disk.
     *
     * @param id the profile id, must not be null
     */
    public void deleteProfile(final String id) {
        Objects.requireNonNull(id, "id must not be null");
        voices.remove(id.toLowerCase());
        save();
    }

    /**
     * Renames a profile, preserving its sound/volume/pitch/interval.
     *
     * @param oldId   the current profile id
     * @param rawName the desired new name
     * @return the renamed profile
     * @throws IllegalArgumentException if oldId doesn't exist, or the new name is invalid/taken
     */
    public VoiceProfile renameProfile(final String oldId, final String rawName) {
        Objects.requireNonNull(oldId, "oldId must not be null");
        final String lowerOld = oldId.toLowerCase();
        final VoiceProfile existing = voices.get(lowerOld);
        if (existing == null) {
            throw new IllegalArgumentException("Profile '" + oldId + "' does not exist");
        }

        final String newId = validateId(rawName);
        if (voices.containsKey(newId)) {
            throw new IllegalArgumentException("Profile '" + newId + "' already exists");
        }

        voices.remove(lowerOld);
        final VoiceProfile renamed = new VoiceProfile(newId, existing.sound(), existing.volume(), existing.pitch(), existing.minimumIntervalMillis());
        voices.put(newId, renamed);
        save();
        return renamed;
    }

    /**
     * Duplicates a profile under an auto-generated unique id
     * ({@code <id>_copy}, {@code <id>_2}, {@code <id>_3}, ...).
     *
     * @param id the profile id to duplicate
     * @return the newly created copy
     * @throws IllegalArgumentException if id doesn't exist
     */
    public VoiceProfile duplicateProfile(final String id) {
        final VoiceProfile existing = voices.get(id.toLowerCase());
        if (existing == null) {
            throw new IllegalArgumentException("Profile '" + id + "' does not exist");
        }
        final String newId = generateUniqueId(id.toLowerCase());
        final VoiceProfile copy = new VoiceProfile(newId, existing.sound(), existing.volume(), existing.pitch(), existing.minimumIntervalMillis());
        voices.put(newId, copy);
        save();
        return copy;
    }

    /**
     * Returns a generic reset target for "Reset To Default" — silent,
     * volume/pitch 1, interval 100ms. Profiles are admin-created, so there
     * is no per-name default to fall back to.
     */
    public VoiceProfile getDefault(final String id) {
        return new VoiceProfile(id.toLowerCase(), null, 1f, 1f, 100L);
    }

    public boolean hasVoice(final String id) {
        return id != null && voices.containsKey(id.toLowerCase());
    }

    /** Returns loaded voice ids sorted alphabetically, for stable GUI pagination. */
    public List<String> getSortedVoiceIds() {
        final List<String> ids = new ArrayList<>(voices.keySet());
        Collections.sort(ids);
        return ids;
    }

    public Set<String> getVoiceIds() {
        return Collections.unmodifiableSet(voices.keySet());
    }

    public Map<String, VoiceProfile> getVoices() {
        return Collections.unmodifiableMap(voices);
    }

    public void updateVoice(final VoiceProfile profile) {
        Objects.requireNonNull(profile, "profile must not be null");
        voices.put(profile.id().toLowerCase(), profile);
        save();
    }

    private String validateId(final String rawName) {
        Objects.requireNonNull(rawName, "name must not be null");
        final String id = rawName.trim().toLowerCase().replace(' ', '_');
        if (!VALID_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Name must be 1-32 alphanumeric/underscore characters");
        }
        return id;
    }

    private String generateUniqueId(final String baseId) {
        String candidate = baseId + "_copy";
        int suffix = 2;
        while (voices.containsKey(candidate)) {
            candidate = baseId + "_" + suffix;
            suffix++;
        }
        return candidate;
    }

    private VoiceProfile readProfile(final String id, final ConfigurationSection section) {
        final Sound sound = parseSound(section.getString("sound"));
        final float volume = (float) section.getDouble("volume", 1.0);
        final float pitch = (float) section.getDouble("pitch", 1.0);
        final long interval = section.getLong("interval", 100L);
        return new VoiceProfile(id, sound, volume, pitch, interval);
    }

    private String soundToKeyString(final Sound sound) {
        return soundKey(sound);
    }

    /** Registry key of a sound, e.g. "minecraft:entity.villager.ambient" (replaces the removed Sound#name()/key()). */
    public static String soundKey(final Sound sound) {
        return sound == null ? "none" : Registry.SOUNDS.getKeyOrThrow(sound).asString();
    }

    /** Parses a namespaced key ("minecraft:entity.villager.ambient") or legacy enum-style name; null if unknown. */
    public Sound parseSoundInput(final String raw) {
        return parseSound(raw);
    }

    private Sound parseSound(final String raw) {
        if (raw == null || raw.equalsIgnoreCase("none")) {
            return null;
        }
        final NamespacedKey key = NamespacedKey.fromString(raw.toLowerCase());
        if (key != null) {
            final Sound sound = Registry.SOUNDS.get(key);
            if (sound != null) {
                return sound;
            }
        }
        // Legacy fallback for voices.yml written by older plugin versions that
        // stored Sound.name() (e.g. "ENTITY_VILLAGER_AMBIENT") instead of a
        // namespaced key.
        final String guessed = "minecraft:" + raw.toLowerCase().replace('_', '.');
        final NamespacedKey legacyKey = NamespacedKey.fromString(guessed);
        final Sound legacy = legacyKey == null ? null : Registry.SOUNDS.get(legacyKey);
        if (legacy != null) {
            return legacy;
        }
        plugin.getLogger().warning("Unknown sound '" + raw + "' in voices.yml, treating as silent.");
        return null;
    }

    private void resetToDefaults() {
        voices.clear();
        voices.put("villager", new VoiceProfile("villager", Sound.ENTITY_VILLAGER_AMBIENT, 0.8f, 1.0f, 120L));
        voices.put("zombie", new VoiceProfile("zombie", Sound.ENTITY_ZOMBIE_AMBIENT, 1.0f, 0.8f, 180L));
        voices.put("female", safeSound("female", "minecraft:entity.allay.ambient_with_item", 0.6f, 1.8f, 90L));
        voices.put("robot", new VoiceProfile("robot", Sound.BLOCK_NOTE_BLOCK_BIT, 1.0f, 1.25f, 70L));
        voices.put("none", silent("none"));
    }

    private VoiceProfile safeSound(final String id, final String soundName, final float volume, final float pitch, final long interval) {
        final NamespacedKey key = NamespacedKey.fromString(soundName);
        final Sound sound = key == null ? null : Registry.SOUNDS.get(key);
        if (sound == null) {
            plugin.getLogger().warning("Default sound '" + soundName + "' unavailable; '" + id + "' will be silent.");
            return silent(id);
        }
        return new VoiceProfile(id, sound, volume, pitch, interval);
    }

    private VoiceProfile silent(final String id) {
        return new VoiceProfile(id, null, 0f, 1f, 0L);
    }

    public JavaPlugin getPlugin() {
        return plugin;
    }
}