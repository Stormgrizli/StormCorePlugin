package me.stormgrizli.stormcoreplugin.dialog.npc;

import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Reads/writes {@code npc/<uuid>.yml}.
 * <p>
 * Explicitly uses UTF-8 for every read/write via {@link Files} +
 * {@link StandardCharsets#UTF_8} rather than relying on
 * {@code YamlConfiguration.save(File)}/{@code load(File)}'s internal
 * charset handling — makes Unicode round-tripping independent of JVM
 * launch flags or hosting-panel defaults.
 */
public final class NpcStorage {

    private final JavaPlugin plugin;
    private final File directory;

    public NpcStorage(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.directory = new File(plugin.getDataFolder(), "npc");
    }

    public List<NpcData> loadAll() {
        final List<NpcData> result = new ArrayList<>();
        if (!directory.exists()) {
            directory.mkdirs();
            return result;
        }
        final File[] files = directory.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            return result;
        }
        for (final File file : files) {
            try {
                result.add(read(file));
            } catch (final Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed to load NPC file " + file.getName(), e);
            }
        }
        return result;
    }

    public void save(final NpcData npc) {
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("persistentNpcId", npc.persistentNpcId().toString());
        yaml.set("runtimeEntityUuid", npc.runtimeEntityUuid() == null ? null : npc.runtimeEntityUuid().toString());
        yaml.set("internalId", npc.internalId());
        yaml.set("displayName", GsonComponentSerializer.gson().serialize(npc.displayName()));
        if (npc.skin() != null) {
            yaml.set("skin.kind", npc.skin().kind().name());
            yaml.set("skin.source", npc.skin().source());
            yaml.set("skin.slim", npc.skin().slim());
            yaml.set("skin.value", npc.skin().value());
            yaml.set("skin.signature", npc.skin().signature());
        }
        yaml.set("entityType", npc.entityType().name());
        yaml.set("world", npc.worldName());
        yaml.set("x", npc.x());
        yaml.set("y", npc.y());
        yaml.set("z", npc.z());
        yaml.set("yaw", npc.yaw());
        yaml.set("pitch", npc.pitch());
        yaml.set("dialogSequence", npc.dialogSequenceIds());
        yaml.set("interactionRadius", npc.interactionRadius());
        yaml.set("metadata", new LinkedHashMap<>(npc.metadata()));
        yaml.set("conversationEndMode", npc.conversationEndMode().name());
        for (final Map.Entry<String, List<NpcWaypoint>> route : npc.routes().entrySet()) {
            yaml.set("routes." + route.getKey(), route.getValue().stream().map(NpcWaypoint::serialize).toList());
        }

        try {
            if (!directory.exists()) {
                directory.mkdirs();
            }
            final File file = new File(directory, npc.persistentNpcId() + ".yml");
            final File temp = new File(directory, npc.persistentNpcId() + ".yml.tmp");
            Files.writeString(temp.toPath(), yaml.saveToString(), StandardCharsets.UTF_8);
            Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save NPC " + npc.persistentNpcId(), e);
        }
    }

    public void delete(final UUID id) {
        final File file = new File(directory, id + ".yml");
        if (file.exists()) {
            file.delete();
        }
    }

    @SuppressWarnings("unchecked")
    private NpcData read(final File file) throws IOException {
        final String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        final YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(content);
        } catch (final org.bukkit.configuration.InvalidConfigurationException e) {
            throw new IOException("Malformed YAML in " + file.getName(), e);
        }

        final UUID id = UUID.fromString(yaml.getString("persistentNpcId"));
        final String runtimeRaw = yaml.getString("runtimeEntityUuid");
        final UUID runtimeUuid = runtimeRaw == null ? null : UUID.fromString(runtimeRaw);
        final String internalId = yaml.getString("internalId", id.toString().substring(0, 8));
        final String rawDisplayJson = yaml.getString("displayName");
        final Component displayName = rawDisplayJson != null
                ? GsonComponentSerializer.gson().deserialize(rawDisplayJson)
                : Component.text(yaml.getString("displayName_legacy", internalId)); // pre-Task-3 files: no displayName key at all here
        final NpcSkin skin = readSkin(yaml);
        EntityType entityType;
        try {
            entityType = EntityType.valueOf(yaml.getString("entityType", "MANNEQUIN").toUpperCase());
        } catch (final IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown entity type in " + file.getName() + ", using MANNEQUIN.");
            entityType = EntityType.MANNEQUIN;
        }
        final String world = Objects.requireNonNull(yaml.getString("world"), "world missing");
        final double x = yaml.getDouble("x");
        final double y = yaml.getDouble("y");
        final double z = yaml.getDouble("z");
        final float yawVal = (float) yaml.getDouble("yaw");
        final float pitchVal = (float) yaml.getDouble("pitch");
        final List<String> sequence = yaml.getStringList("dialogSequence");
        final double radius = yaml.getDouble("interactionRadius", 10.0);
        final Map<String, Object> metadata = yaml.isConfigurationSection("metadata")
                ? yaml.getConfigurationSection("metadata").getValues(false)
                : Map.of();
        final ConversationEndMode endMode = parseEndMode(yaml.getString("conversationEndMode", "RESET"));

        final Map<String, List<NpcWaypoint>> routes = new LinkedHashMap<>();
        if (yaml.isConfigurationSection("routes")) {
            for (final String name : yaml.getConfigurationSection("routes").getKeys(false)) {
                try {
                    final List<NpcWaypoint> points = yaml.getStringList("routes." + name).stream().map(NpcWaypoint::parse).toList();
                    if (!points.isEmpty()) {
                        routes.put(name.toLowerCase(), points);
                    }
                } catch (final IllegalArgumentException e) {
                    plugin.getLogger().warning("Skipping broken route '" + name + "' in " + file.getName() + ": " + e.getMessage());
                }
            }
        }

        return new NpcData(id, runtimeUuid, internalId, displayName, skin, entityType, world, x, y, z, yawVal, pitchVal, sequence, radius, metadata, endMode, routes);
    }

    private NpcSkin readSkin(final YamlConfiguration yaml) {
        if (yaml.isConfigurationSection("skin")) {
            try {
                return new NpcSkin(NpcSkin.Kind.parse(yaml.getString("skin.kind", "PLAYER")),
                        yaml.getString("skin.source", ""), yaml.getBoolean("skin.slim", false),
                        yaml.getString("skin.value"), yaml.getString("skin.signature"));
            } catch (final IllegalArgumentException e) {
                plugin.getLogger().warning("Invalid skin entry in NPC file, ignoring: " + e.getMessage());
                return null;
            }
        }
        // Files written by older versions only stored a username ("skinOwner").
        final String legacyOwner = yaml.getString("skinOwner");
        return legacyOwner == null || legacyOwner.isBlank() ? null
                : new NpcSkin(NpcSkin.Kind.PLAYER, legacyOwner, false, null, null);
    }

    private ConversationEndMode parseEndMode(final String raw) {
        try {
            return ConversationEndMode.valueOf(raw.toUpperCase());
        } catch (final IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown conversationEndMode '" + raw + "', defaulting to RESET.");
            return ConversationEndMode.RESET;
        }
    }
}