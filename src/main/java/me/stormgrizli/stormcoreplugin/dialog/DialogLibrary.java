package me.stormgrizli.stormcoreplugin.dialog;

import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.StepSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Owns {@code dialogs/<id>.yml}. Sequence ids double as file names, so they are
 * restricted to {@link #VALID_ID} and every file path is checked to stay inside
 * the dialogs folder — an id like {@code ../../../bukkit} can never read, write
 * or delete anything outside it.
 */
public final class DialogLibrary {

    /** Allowed sequence ids: lowercase letters, digits, '_' and '-', 1-48 chars. */
    public static final Pattern VALID_ID = Pattern.compile("[a-z0-9_-]{1,48}");

    private final JavaPlugin plugin;
    private final File directory;
    private final Map<String, DialogSequence> sequences = new LinkedHashMap<>();

    public DialogLibrary(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.directory = new File(plugin.getDataFolder(), "dialogs");
    }

    public void load() {
        sequences.clear();
        if (!directory.exists()) {
            directory.mkdirs();
            return;
        }
        final File[] files = directory.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (final File file : files) {
            String stem = file.getName().substring(0, file.getName().length() - ".yml".length()).toLowerCase();
            File source = file;
            if (!VALID_ID.matcher(stem).matches()) {
                // Older versions accepted any id (e.g. "gitler hi"): migrate to a safe file name.
                final String migrated = stem.trim().replace(' ', '_');
                final File target = new File(directory, migrated + ".yml");
                if (VALID_ID.matcher(migrated).matches() && !target.exists() && file.renameTo(target)) {
                    plugin.getLogger().info("Renamed dialog file '" + file.getName() + "' to '" + target.getName() + "' (ids can't contain spaces).");
                    stem = migrated;
                    source = target;
                } else {
                    plugin.getLogger().warning("Skipping dialog file '" + file.getName() + "': name must match " + VALID_ID.pattern());
                    continue;
                }
            }
            try {
                final DialogSequence sequence = readFile(source, stem);
                sequences.put(sequence.id(), sequence);
            } catch (final Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed to load dialog file " + file.getName(), e);
            }
        }
    }

    public void reload() {
        load();
    }

    public Optional<DialogSequence> get(final String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(sequences.get(lookupKey(id)));
    }

    public boolean has(final String id) {
        return id != null && sequences.containsKey(lookupKey(id));
    }

    /** Old references may still say "gitler hi" — they resolve to the migrated "gitler_hi". */
    private static String lookupKey(final String id) {
        return id.trim().toLowerCase().replace(' ', '_');
    }

    /**
     * Normalizes and validates a sequence id.
     *
     * @throws IllegalArgumentException if the id is not allowed
     */
    public static String normalizeId(final String raw) {
        Objects.requireNonNull(raw, "id must not be null");
        final String id = raw.trim().toLowerCase().replace(' ', '_');
        if (!VALID_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Sequence id must be 1-48 characters: a-z, 0-9, '_' or '-'");
        }
        return id;
    }

    private File fileFor(final String id) {
        final File file = new File(directory, id + ".yml");
        try {
            if (!file.getCanonicalFile().toPath().startsWith(directory.getCanonicalFile().toPath())) {
                throw new IllegalArgumentException("Sequence id escapes the dialogs folder");
            }
        } catch (final IOException e) {
            throw new IllegalArgumentException("Cannot resolve dialog file for '" + id + "'", e);
        }
        return file;
    }

    public List<String> getSortedIds() {
        final List<String> ids = new ArrayList<>(sequences.keySet());
        Collections.sort(ids);
        return ids;
    }

    public Collection<DialogSequence> getAll() {
        return Collections.unmodifiableCollection(sequences.values());
    }

    public DialogSequence create(final String id, final String displayName) {
        final String lowerId = normalizeId(id);
        if (sequences.containsKey(lowerId)) {
            throw new IllegalArgumentException("Dialog '" + lowerId + "' already exists");
        }
        final DialogSequence sequence = new DialogSequence(lowerId, displayName == null || displayName.isBlank() ? lowerId : displayName, List.of());
        save(sequence);
        return sequence;
    }

    public void save(final DialogSequence sequence) {
        final String id = normalizeId(sequence.id());
        final File file = fileFor(id);
        sequences.put(id, sequence);
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("id", id);
        yaml.set("displayName", sequence.displayName());

        final List<Map<String, Object>> stepMaps = new ArrayList<>();
        for (final SequenceStep step : sequence.steps()) {
            stepMaps.add(StepSerializer.serialize(step));
        }
        yaml.set("steps", stepMaps);

        try {
            if (!directory.exists()) {
                directory.mkdirs();
            }
            yaml.save(file);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save dialog " + sequence.id(), e);
        }
    }

    public void delete(final String rawId) {
        final String id = normalizeId(rawId);
        sequences.remove(id);
        final File file = fileFor(id);
        if (file.exists()) {
            file.delete();
        }
    }

    @SuppressWarnings("unchecked")
    private DialogSequence readFile(final File file, final String id) {
        final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        final String displayName = yaml.getString("displayName", id);

        final List<SequenceStep> steps = new ArrayList<>();
        final List<?> rawSteps = yaml.getList("steps");
        if (rawSteps != null) {
            for (final Object raw : rawSteps) {
                if (raw instanceof Map<?, ?> rawMap) {
                    try {
                        steps.add(StepSerializer.deserialize((Map<String, Object>) rawMap));
                    } catch (final Exception e) {
                        plugin.getLogger().warning("Skipping invalid step in '" + id + "': " + e.getMessage());
                    }
                }
            }
        }
        return new DialogSequence(id, displayName, steps);
    }
}