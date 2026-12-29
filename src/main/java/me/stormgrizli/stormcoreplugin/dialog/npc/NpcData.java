package me.stormgrizli.stormcoreplugin.dialog.npc;

import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.EntityType;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent NPC definition.
 * <p>
 * {@code internalId} is the stable, human-chosen identifier used for
 * storage/commands/search/references. {@code displayName} is the speaker
 * name used in dialog lines only — it is never rendered above the entity.
 * {@code x/y/z/yaw/pitch} is the NPC's "home": where it spawns after a restart
 * and where it returns to. {@code routes} are named waypoint lists it can walk.
 */
public record NpcData(UUID persistentNpcId, UUID runtimeEntityUuid, String internalId, Component displayName,
                      NpcSkin skin, EntityType entityType, String worldName, double x, double y, double z,
                      float yaw, float pitch, List<String> dialogSequenceIds, double interactionRadius,
                      Map<String, Object> metadata, ConversationEndMode conversationEndMode,
                      Map<String, List<NpcWaypoint>> routes) {

    public static final String META_LOOK_AT_PLAYER = "lookAtPlayer";
    /** Route name the NPC patrols constantly, absent = no patrol. */
    public static final String META_PATROL_ROUTE = "patrolRoute";
    /** LOOP (last point -> first point) or PINGPONG (walk the route back and forth). */
    public static final String META_PATROL_MODE = "patrolMode";
    /** Walking speed in blocks per second. */
    public static final String META_WALK_SPEED = "walkSpeed";
    /** true = walking out of the talk radius pauses the talk (go on by clicking the NPC) instead of resetting it. */
    public static final String META_PAUSE_ON_LEAVE = "pauseOnLeave";

    /** false = a plain mannequin even if another plugin could draw an animated body. */
    public static final String META_LIVE_BODY = "liveBody";

    public NpcData {
        Objects.requireNonNull(persistentNpcId, "persistentNpcId must not be null");
        Objects.requireNonNull(internalId, "internalId must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        Objects.requireNonNull(entityType, "entityType must not be null");
        Objects.requireNonNull(worldName, "worldName must not be null");
        Objects.requireNonNull(conversationEndMode, "conversationEndMode must not be null");
        dialogSequenceIds = List.copyOf(Objects.requireNonNull(dialogSequenceIds, "dialogSequenceIds must not be null"));
        metadata = Map.copyOf(Objects.requireNonNull(metadata, "metadata must not be null"));
        final Map<String, List<NpcWaypoint>> routeCopy = new LinkedHashMap<>();
        if (routes != null) {
            routes.forEach((name, points) -> routeCopy.put(name, List.copyOf(points)));
        }
        routes = java.util.Collections.unmodifiableMap(routeCopy);
    }

    /** Plain-text rendering of the display Component. */
    public String displayNamePlain() {
        return PlainTextComponentSerializer.plainText().serialize(displayName);
    }

    public NpcWaypoint home() {
        return new NpcWaypoint(x, y, z);
    }

    public NpcData withDisplayName(final Component newName) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, newName, skin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withSkin(final NpcSkin newSkin) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, newSkin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withRuntimeEntityUuid(final UUID newRuntimeUuid) {
        return new NpcData(persistentNpcId, newRuntimeUuid, internalId, displayName, skin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withDialogSequenceIds(final List<String> newIds) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, entityType, worldName, x, y, z, yaw, pitch, newIds, interactionRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withInteractionRadius(final double newRadius) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, newRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withEntityType(final EntityType newType) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, newType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withConversationEndMode(final ConversationEndMode newMode) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, metadata, newMode, routes);
    }

    public NpcData withHome(final String newWorld, final double newX, final double newY, final double newZ, final float newYaw, final float newPitch) {
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, entityType, newWorld, newX, newY, newZ, newYaw, newPitch, dialogSequenceIds, interactionRadius, metadata, conversationEndMode, routes);
    }

    public NpcData withMetadata(final String key, final Object value) {
        final Map<String, Object> copy = new HashMap<>(metadata);
        if (value == null) {
            copy.remove(key);
        } else {
            copy.put(key, value);
        }
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, copy, conversationEndMode, routes);
    }

    /** Replaces (or with null/empty points, deletes) one route. */
    public NpcData withRoute(final String name, final List<NpcWaypoint> points) {
        final Map<String, List<NpcWaypoint>> copy = new LinkedHashMap<>(routes);
        if (points == null || points.isEmpty()) {
            copy.remove(name);
        } else {
            copy.put(name, points);
        }
        return new NpcData(persistentNpcId, runtimeEntityUuid, internalId, displayName, skin, entityType, worldName, x, y, z, yaw, pitch, dialogSequenceIds, interactionRadius, metadata, conversationEndMode, copy);
    }
}
