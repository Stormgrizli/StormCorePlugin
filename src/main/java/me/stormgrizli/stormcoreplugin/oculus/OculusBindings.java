package me.stormgrizli.stormcoreplugin.oculus;

import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcWaypoint;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Level;

/** Which dialogs each Oculus NPC plays and where it walks: {@code oculus.yml}. */
public final class OculusBindings {

    /**
     * @param routes   named point lists it can walk
     * @param settings patrol and speed, with the keys of {@link NpcData#metadata()}
     */
    public record Binding(List<String> dialogs, ConversationEndMode endMode, Map<String, List<NpcWaypoint>> routes,
                          Map<String, Object> settings) {
        public static final Binding EMPTY = new Binding(List.of(), ConversationEndMode.RESET, Map.of(), Map.of());

        public Binding {
            dialogs = List.copyOf(dialogs);
            routes = Map.copyOf(routes);
            settings = Map.copyOf(settings);
        }

        public Binding withDialogs(final List<String> newDialogs) {
            return new Binding(newDialogs, endMode, routes, settings);
        }

        public Binding withEndMode(final ConversationEndMode newMode) {
            return new Binding(dialogs, newMode, routes, settings);
        }
    }

    private final JavaPlugin plugin;
    private final File file;
    private final Map<String, Binding> bindings = new LinkedHashMap<>();

    public OculusBindings(final JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "oculus.yml");
    }

    /** Key of an Oculus NPC in the player's saved progress (NPCs of StormCore use their own UUID there). */
    public static UUID progressId(final String npcId) {
        return UUID.nameUUIDFromBytes(("oculus:" + npcId).getBytes(StandardCharsets.UTF_8));
    }

    /** Never null; an NPC without dialogs is left to Oculus. */
    public Binding get(final String npcId) {
        return bindings.getOrDefault(npcId, Binding.EMPTY);
    }

    public List<String> boundNpcs() {
        return List.copyOf(bindings.keySet());
    }

    public void set(final String npcId, final Binding binding) {
        if (binding.equals(Binding.EMPTY)) {
            bindings.remove(npcId);
        } else {
            bindings.put(npcId, binding);
        }
        save();
    }

    public void load() {
        bindings.clear();
        if (!file.exists()) {
            return;
        }
        final YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } catch (final IOException | InvalidConfigurationException e) {
            // Keep the broken file: the next save would otherwise overwrite it with nothing.
            final File broken = new File(file.getParentFile(), "oculus.yml.broken");
            plugin.getLogger().log(Level.SEVERE, "Could not read oculus.yml, it was moved to " + broken.getName(), e);
            try {
                Files.move(file.toPath(), broken.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (final IOException moveFailed) {
                plugin.getLogger().log(Level.SEVERE, "Could not move oculus.yml", moveFailed);
            }
            return;
        }
        // A list, not a section: an NPC id may contain dots, which YAML paths would split.
        for (final Map<?, ?> entry : yaml.getMapList("npcs")) {
            if (entry.get("id") == null) {
                continue;
            }
            final List<String> dialogs = new ArrayList<>();
            if (entry.get("dialogs") instanceof List<?> raw) {
                raw.forEach(id -> dialogs.add(String.valueOf(id)));
            }
            ConversationEndMode mode = ConversationEndMode.RESET;
            if (entry.get("end") != null) {
                try {
                    mode = ConversationEndMode.valueOf(String.valueOf(entry.get("end")).toUpperCase(Locale.ROOT));
                } catch (final IllegalArgumentException e) {
                    plugin.getLogger().warning("oculus.yml: unknown end mode '" + entry.get("end") + "', using RESET.");
                }
            }
            final Map<String, List<NpcWaypoint>> routes = new LinkedHashMap<>();
            if (entry.get("routes") instanceof Map<?, ?> raw) {
                raw.forEach((name, points) -> routes.put(String.valueOf(name), readPoints(points)));
                routes.values().removeIf(List::isEmpty);
            }
            final Map<String, Object> settings = new LinkedHashMap<>();
            if (entry.get("walking") instanceof Map<?, ?> raw) {
                raw.forEach((key, value) -> settings.put(String.valueOf(key), value));
            }
            bindings.put(String.valueOf(entry.get("id")), new Binding(dialogs, mode, routes, settings));
        }
    }

    private List<NpcWaypoint> readPoints(final Object raw) {
        final List<NpcWaypoint> points = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (final Object point : list) {
                try {
                    points.add(NpcWaypoint.parse(String.valueOf(point)));
                } catch (final IllegalArgumentException e) {
                    plugin.getLogger().warning("oculus.yml: skipped the route point '" + point + "'.");
                }
            }
        }
        return points;
    }

    private void save() {
        final List<Map<String, Object>> entries = new ArrayList<>();
        bindings.forEach((id, binding) -> {
            final Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", id);
            entry.put("dialogs", binding.dialogs());
            entry.put("end", binding.endMode().name());
            if (!binding.routes().isEmpty()) {
                final Map<String, Object> routes = new TreeMap<>();
                binding.routes().forEach((name, points) -> routes.put(name, points.stream().map(NpcWaypoint::serialize).toList()));
                entry.put("routes", routes);
            }
            if (!binding.settings().isEmpty()) {
                entry.put("walking", new TreeMap<>(binding.settings()));
            }
            entries.add(entry);
        });
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("npcs", entries);
        final File temp = new File(file.getParentFile(), "oculus.yml.tmp");
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Files.writeString(temp.toPath(), yaml.saveToString(), StandardCharsets.UTF_8);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save oculus.yml", e);
        }
    }
}
