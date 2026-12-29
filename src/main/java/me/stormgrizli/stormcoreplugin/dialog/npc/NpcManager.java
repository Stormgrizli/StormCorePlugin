package me.stormgrizli.stormcoreplugin.dialog.npc;

import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.profile.PlayerTextures;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Owns NPC definitions and their live entity bindings.
 * <p>
 * {@code npcs} (the data registry) is populated at {@link #load()} regardless of
 * loaded chunks. {@code liveEntities} binds each NPC to its entity: an existing,
 * tagged entity in the chunk is adopted; a fresh one is spawned only when none
 * survives. NPC data is only ever deleted through {@link #removeNpc} — an entity
 * that dies or is removed some other way (e.g. {@code /kill @e}) is simply
 * respawned, never "purged" together with its save file.
 * <p>
 * NPCs are deliberately silent props: no nameplate, no mannequin description,
 * immovable. Their display name is used only as the speaker name in dialog.
 */
public final class NpcManager {

    /** Entity types that would break the world or the plugin when used as a frozen NPC. */
    private static final Set<EntityType> FORBIDDEN_TYPES = Set.of(EntityType.PLAYER, EntityType.ENDER_DRAGON, EntityType.WITHER);
    private static final int MAX_RESPAWNS_PER_MINUTE = 5;

    private final JavaPlugin plugin;
    private final NpcStorage storage;
    private final SkinService skinService;
    private final NamespacedKey npcKey;

    private final Map<UUID, NpcData> npcs = new LinkedHashMap<>();
    private final Map<UUID, Entity> liveEntities = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> respawnHistory = new ConcurrentHashMap<>();
    private final NpcWalker walker;
    /** NPCs of another plugin that walk too, null = none. */
    private NpcGuests guests;
    /** Draws animated bodies for the mannequins, null = nobody does. */
    private NpcBodies bodies;

    public NpcManager(final JavaPlugin plugin, final NpcStorage storage, final SkinService skinService) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.skinService = Objects.requireNonNull(skinService, "skinService must not be null");
        this.npcKey = new NamespacedKey(plugin, "npc_id");
        this.walker = new NpcWalker(plugin, this);
    }

    public SkinService getSkinService() {
        return skinService;
    }

    public NpcWalker getWalker() {
        return walker;
    }

    // ------------------------------------------------------------------ NPCs of another plugin

    public void setGuests(final NpcGuests newGuests) {
        guests = Objects.requireNonNull(newGuests, "guests must not be null");
        startGuestPatrols();
    }

    // ------------------------------------------------------------------ animated bodies

    public void setBodies(final NpcBodies newBodies) {
        bodies = Objects.requireNonNull(newBodies, "bodies must not be null");
        List.copyOf(liveEntities.keySet()).forEach(this::dress);
    }

    /** Null if no plugin draws animated bodies. */
    public NpcBodies getBodies() {
        return bodies;
    }

    public static boolean wantsBody(final NpcData npc) {
        return !"false".equals(String.valueOf(npc.metadata().get(NpcData.META_LIVE_BODY)));
    }

    public void setWantsBody(final UUID id, final boolean wanted) {
        get(id).ifPresent(npc -> {
            updateNpc(npc.withMetadata(NpcData.META_LIVE_BODY, wanted ? null : false));
            dress(id);
        });
    }

    private void dress(final UUID id) {
        final NpcData npc = npcs.get(id);
        if (bodies == null) {
            return;
        }
        if (npc != null && liveEntities.get(id) instanceof Mannequin mannequin && mannequin.isValid() && wantsBody(npc)) {
            bodies.dress(id, mannequin, npc.skin());
        } else {
            bodies.undress(id);
        }
    }

    // ------------------------------------------------------------------ guests

    /** Starts the patrols of guests that aren't walking yet. */
    public void startGuestPatrols() {
        if (guests != null) {
            guests.all().stream().filter(npc -> !walker.hasJob(npc.persistentNpcId())).forEach(walker::startPatrolIfConfigured);
        }
    }

    /** True if the NPC belongs to another plugin: it can walk, but has no look or entity here. */
    public boolean isGuest(final UUID id) {
        return !npcs.containsKey(id) && guests != null && guests.get(id).isPresent();
    }

    boolean isTalkingGuest(final UUID id) {
        return !npcs.containsKey(id) && guests != null && guests.isTalking(id);
    }

    /** What the walker moves, empty while the NPC isn't loaded. */
    Optional<WalkBody> body(final UUID id) {
        if (npcs.containsKey(id) || guests == null) {
            return Optional.ofNullable(liveEntities.get(id)).filter(Entity::isValid).map(WalkBody::of);
        }
        return guests.place(id).map(place -> WalkBody.of(guests, id, place));
    }

    /** Where the NPC stands right now, empty while it isn't loaded. */
    public Optional<Location> place(final UUID id) {
        return body(id).map(WalkBody::place);
    }

    /** Every NPC that can walk: StormCore's own, then those of other plugins. */
    public List<NpcData> getWalkers() {
        final List<NpcData> list = getAllSorted();
        if (guests != null) {
            list.addAll(guests.all());
        }
        return list;
    }

    /**
     * Populates the registry from disk, binds or spawns entities for NPCs in
     * already-loaded chunks, and resolves any skin that has a source but no stored
     * texture yet (e.g. files from older versions).
     */
    public void load() {
        npcs.clear();
        liveEntities.clear();

        for (final NpcData npc : storage.loadAll()) {
            npcs.put(npc.persistentNpcId(), npc);
        }
        for (final NpcData npc : List.copyOf(npcs.values())) {
            bindOrSpawnIfChunkLoaded(npc);
            if (npc.skin() != null && !npc.skin().isResolved()) {
                resolveSkin(npc.persistentNpcId(), npc.skin(), message -> plugin.getLogger().info("[NPC " + npc.internalId() + "] " + message));
            }
        }
    }

    public void shutdown() {
        walker.shutdown();
        for (final Entity entity : liveEntities.values()) {
            entity.remove();
        }
        liveEntities.clear();
    }

    // ------------------------------------------------------------------ create / edit / delete

    public NpcData createNpc(final Location location, final String internalId) {
        final String validated = validateInternalId(internalId);
        if (getByInternalId(validated).isPresent()) {
            throw new IllegalArgumentException("An NPC with internal id '" + validated + "' already exists");
        }
        final UUID id = UUID.randomUUID();
        final NpcData npc = new NpcData(id, null, validated, Component.text(validated), null, EntityType.MANNEQUIN,
                Objects.requireNonNull(location.getWorld(), "location has no world").getName(),
                location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch(),
                List.of(), 10.0, Map.of(), ConversationEndMode.RESET, Map.of());
        npcs.put(id, npc);
        storage.save(npc);
        spawnFreshEntity(npc);
        return npc;
    }

    private String validateInternalId(final String raw) {
        Objects.requireNonNull(raw, "internalId must not be null");
        final String trimmed = raw.trim().toLowerCase();
        if (!trimmed.matches("[a-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("Internal ID must be 1-32 characters: a-z, 0-9, underscore, hyphen");
        }
        return trimmed;
    }

    /** True if this type can be used for an NPC (spawnable, living, not a boss/player). */
    public static boolean isAllowedEntityType(final EntityType type) {
        return type != null && type.isSpawnable() && type.isAlive() && !FORBIDDEN_TYPES.contains(type)
                && type.getEntityClass() != null && LivingEntity.class.isAssignableFrom(type.getEntityClass());
    }

    public void updateDisplayName(final UUID id, final Component newName) {
        get(id).ifPresent(npc -> updateNpc(npc.withDisplayName(newName)));
    }

    /**
     * Changes the entity type in place: same persistent id (references from
     * dialog steps stay valid), entity swapped immediately.
     */
    public void updateEntityType(final UUID id, final EntityType type) {
        if (!isAllowedEntityType(type)) {
            throw new IllegalArgumentException(type + " cannot be used as an NPC (must be a spawnable, living, non-boss mob).");
        }
        final NpcData npc = get(id).orElseThrow(() -> new IllegalArgumentException("NPC no longer exists"));
        walker.cancel(id);
        final Entity old = liveEntities.remove(id);
        if (old != null) {
            old.remove();
        }
        final NpcData updated = npc.withEntityType(type);
        updateNpc(updated);
        bindOrSpawnIfChunkLoaded(updated);
    }

    /** Moves the NPC (and its entity) to a new location, e.g. Position › Move Here. False if it can't be moved now. */
    public boolean moveNpc(final UUID id, final Location location) {
        if (isGuest(id)) {
            if (guests.isTalking(id)) {
                return false;
            }
            walker.cancel(id);
            final boolean moved = guests.settle(id, location);
            get(id).ifPresent(this::startPatrolLater);
            return moved;
        }
        get(id).ifPresent(npc -> {
            final NpcData moved = npc.withHome(Objects.requireNonNull(location.getWorld()).getName(),
                    location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
            walker.cancel(id);
            final Entity old = liveEntities.remove(id);
            if (old != null) {
                old.remove();
            }
            updateNpc(moved);
            bindOrSpawnIfChunkLoaded(moved);
        });
        return true;
    }

    public void updateNpc(final NpcData npc) {
        if (isGuest(npc.persistentNpcId())) {
            guests.save(npc);
            return;
        }
        npcs.put(npc.persistentNpcId(), npc);
        storage.save(npc);
    }

    /** Player/admin-initiated removal — the only path that deletes NPC data. */
    public void removeNpc(final UUID id) {
        walker.cancel(id);
        final Entity entity = liveEntities.remove(id);
        if (entity != null) {
            entity.remove();
        }
        npcs.remove(id);
        dress(id);
        respawnHistory.remove(id);
        storage.delete(id);
    }

    // ------------------------------------------------------------------ skins

    /**
     * Sets (or clears, with null) the NPC's skin. PACK skins apply instantly; other
     * kinds are resolved asynchronously and {@code feedback} receives a
     * human-readable result on the main thread.
     */
    public void setSkin(final UUID id, final NpcSkin skin, final Consumer<String> feedback) {
        final Optional<NpcData> npc = get(id);
        if (npc.isEmpty()) {
            feedback.accept("NPC no longer exists.");
            return;
        }
        if (skin == null || skin.kind() == NpcSkin.Kind.PACK) {
            updateNpc(npc.get().withSkin(skin));
            applySkin(id);
            feedback.accept(skin == null ? "Skin removed." : "Resource-pack skin applied: " + skin.source());
            return;
        }
        SkinService.validateSource(skin.kind(), skin.source());
        updateNpc(npc.get().withSkin(skin));
        resolveSkin(id, skin, feedback);
    }

    private void resolveSkin(final UUID id, final NpcSkin skin, final Consumer<String> feedback) {
        skinService.resolve(skin).whenComplete((texture, error) -> plugin.getServer().getScheduler().runTask(plugin, () -> {
            final Optional<NpcData> current = get(id);
            // Ignore late results if the NPC was deleted or its skin changed again meanwhile.
            if (current.isEmpty() || current.get().skin() == null
                    || current.get().skin().kind() != skin.kind() || !current.get().skin().source().equals(skin.source())) {
                return;
            }
            if (error != null) {
                final Throwable cause = error.getCause() != null ? error.getCause() : error;
                if (!(cause instanceof SkinService.SkinException)) {
                    plugin.getLogger().log(Level.WARNING, "Skin resolution failed for NPC " + id, cause);
                }
                feedback.accept("Skin failed: " + cause.getMessage());
                return;
            }
            if (texture != null) {
                updateNpc(current.get().withSkin(current.get().skin().withTexture(texture.value(), texture.signature())));
            }
            applySkin(id);
            feedback.accept("Skin applied (" + skin.describe() + ").");
        }));
    }

    private void applySkin(final UUID npcId) {
        final Entity entity = liveEntities.get(npcId);
        final NpcData npc = npcs.get(npcId);
        if (!(entity instanceof Mannequin mannequin) || npc == null) {
            return;
        }
        final NpcSkin skin = npc.skin();
        try {
            if (skin == null) {
                mannequin.setProfile(Mannequin.defaultProfile());
            } else if (skin.kind() == NpcSkin.Kind.PACK) {
                final Key body = Key.key(skin.source());
                mannequin.setProfile(ResolvableProfile.resolvableProfile()
                        .skinPatch(patch -> patch.body(body)
                                .model(skin.slim() ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC))
                        .build());
            } else if (skin.isResolved()) {
                final ResolvableProfile.Builder builder = ResolvableProfile.resolvableProfile()
                        .addProperty(new ProfileProperty("textures", skin.value(), skin.signature()));
                if (skin.slim()) {
                    builder.skinPatch(patch -> patch.model(PlayerTextures.SkinModel.SLIM));
                }
                mannequin.setProfile(builder.build());
            }
        } catch (final RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not apply skin to NPC " + npc.internalId(), e);
        }
        dress(npcId);
    }

    // ------------------------------------------------------------------ lookup

    public Optional<NpcData> get(final UUID id) {
        final NpcData own = npcs.get(id);
        return own != null || guests == null ? Optional.ofNullable(own) : guests.get(id);
    }

    public List<NpcData> getAllSorted() {
        final List<NpcData> list = new ArrayList<>(npcs.values());
        list.sort(Comparator.comparing(NpcData::internalId));
        return list;
    }

    public Optional<NpcData> getByInternalId(final String internalId) {
        return getWalkers().stream().filter(n -> n.internalId().equalsIgnoreCase(internalId)).findFirst();
    }

    public Optional<UUID> resolveNpcId(final Entity entity) {
        final String raw = entity.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (final IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public Optional<Entity> getLiveEntity(final UUID npcId) {
        return Optional.ofNullable(liveEntities.get(npcId));
    }

    // ------------------------------------------------------------------ facing

    public boolean isLookAtPlayer(final NpcData npc, final boolean defaultValue) {
        final Object raw = npc.metadata().get(NpcData.META_LOOK_AT_PLAYER);
        return raw == null ? defaultValue : Boolean.parseBoolean(String.valueOf(raw));
    }

    public boolean isPauseOnLeave(final NpcData npc) {
        final Object raw = npc.metadata().get(NpcData.META_PAUSE_ON_LEAVE);
        return raw != null && Boolean.parseBoolean(String.valueOf(raw));
    }

    /** Turns the NPC's head/body towards the player's eyes (runtime only, not saved). */
    public void faceTowards(final UUID npcId, final Player player) {
        if (walker.isMoving(npcId)) {
            return; // a walking NPC looks where it's going
        }
        final Entity entity = liveEntities.get(npcId);
        if (entity == null || !entity.isValid() || !entity.getWorld().equals(player.getWorld())) {
            return;
        }
        final Location from = entity instanceof LivingEntity living ? living.getEyeLocation() : entity.getLocation();
        final Vector direction = player.getEyeLocation().toVector().subtract(from.toVector());
        if (direction.lengthSquared() < 1.0E-4) {
            return;
        }
        final Location look = from.clone().setDirection(direction);
        setRotation(entity, look.getYaw(), look.getPitch());
    }

    /** Restores the NPC's saved rotation. */
    public void resetFacing(final UUID npcId) {
        if (walker.isMoving(npcId)) {
            return;
        }
        if (isGuest(npcId)) {
            guests.get(npcId).ifPresent(npc -> guests.place(npcId).ifPresent(place -> {
                place.setYaw(npc.yaw());
                guests.move(npcId, place);
            }));
            return;
        }
        final Entity entity = liveEntities.get(npcId);
        final NpcData npc = npcs.get(npcId);
        if (entity != null && entity.isValid() && npc != null) {
            setRotation(entity, npc.yaw(), npc.pitch());
        }
    }

    private static void setRotation(final Entity entity, final float yaw, final float pitch) {
        entity.setRotation(yaw, pitch);
        if (entity instanceof LivingEntity living) {
            living.setBodyYaw(yaw);
        }
    }

    // ------------------------------------------------------------------ entity binding

    /**
     * Called for every chunk that finishes loading: adopts tagged entities,
     * removes duplicates/orphans, spawns only for NPCs that have no surviving entity.
     */
    public void onChunkEntitiesLoad(final Chunk chunk, final List<Entity> loadedEntities) {
        for (final Entity entity : loadedEntities) {
            resolveNpcId(entity).ifPresent(npcId -> {
                if (!npcs.containsKey(npcId)) {
                    entity.remove(); // orphan: tagged but no stored NpcData
                    return;
                }
                final NpcData data = npcs.get(npcId);
                if (!isInChunk(data, chunk) || entity.getType() != data.entityType()) {
                    entity.remove(); // stale copy left behind by a move or a type change while its chunk was unloaded
                    return;
                }
                final Entity currentlyBound = liveEntities.get(npcId);
                if (currentlyBound == null || !currentlyBound.isValid()) {
                    adopt(npcId, entity);
                } else if (!currentlyBound.getUniqueId().equals(entity.getUniqueId())) {
                    plugin.getLogger().warning("Removing duplicate NPC entity for " + npcId + " at " + entity.getLocation());
                    entity.remove();
                }
            });
        }
        for (final NpcData npc : List.copyOf(npcs.values())) {
            if (!liveEntities.containsKey(npc.persistentNpcId()) && isInChunk(npc, chunk)) {
                spawnFreshEntity(npc);
            }
        }
    }

    /**
     * Called by {@link NpcCleanupListener}. Chunk unloads just drop the binding.
     * Any other removal (death via /kill, another plugin...) never touches the
     * saved data: the NPC is respawned next tick, rate-limited so a plugin that
     * keeps killing it can't cause a spawn loop.
     */
    public void handleEntityRemoved(final UUID npcId, final Entity entity, final EntityRemoveEvent.Cause cause) {
        final Entity bound = liveEntities.get(npcId);
        if (bound == null || !bound.getUniqueId().equals(entity.getUniqueId())) {
            return; // not the bound entity (duplicate cleanup, our own removal, ...)
        }
        liveEntities.remove(npcId);
        walker.cancel(npcId);
        if (cause == EntityRemoveEvent.Cause.PLUGIN) {
            return;
        }
        if (cause == EntityRemoveEvent.Cause.UNLOAD) {
            // A walking NPC can end up in a chunk that unloads while its home chunk stays loaded —
            // then nothing would ever bring it back, so respawn it at home right away.
            final NpcData npc = npcs.get(npcId);
            final World world = npc == null ? null : plugin.getServer().getWorld(npc.worldName());
            if (world != null && world.isChunkLoaded(((int) Math.floor(npc.x())) >> 4, ((int) Math.floor(npc.z())) >> 4)
                    && !sameChunk(npc, entity.getLocation())) {
                plugin.getServer().getScheduler().runTask(plugin, () -> get(npcId).ifPresent(current -> {
                    if (!liveEntities.containsKey(npcId)) {
                        bindOrSpawnIfChunkLoaded(current);
                    }
                }));
            }
            return;
        }
        if (!allowRespawn(npcId)) {
            plugin.getLogger().warning("NPC " + npcId + " keeps getting removed (" + cause + ") — not respawning it again "
                    + "until the next chunk load or restart. Its data is kept.");
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> get(npcId).ifPresent(npc -> {
            if (!liveEntities.containsKey(npcId)) {
                bindOrSpawnIfChunkLoaded(npc);
            }
        }));
    }

    private boolean allowRespawn(final UUID npcId) {
        final long now = System.currentTimeMillis();
        final Deque<Long> history = respawnHistory.computeIfAbsent(npcId, id -> new ArrayDeque<>());
        while (!history.isEmpty() && now - history.peekFirst() > 60_000L) {
            history.pollFirst();
        }
        if (history.size() >= MAX_RESPAWNS_PER_MINUTE) {
            return false;
        }
        history.addLast(now);
        return true;
    }

    private void bindOrSpawnIfChunkLoaded(final NpcData npc) {
        final World world = plugin.getServer().getWorld(npc.worldName());
        if (world == null) {
            return;
        }
        final int chunkX = ((int) Math.floor(npc.x())) >> 4;
        final int chunkZ = ((int) Math.floor(npc.z())) >> 4;
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            return;
        }
        for (final Entity entity : world.getChunkAt(chunkX, chunkZ).getEntities()) {
            if (!entity.isValid() || entity.isDead()) {
                continue;
            }
            final Optional<UUID> taggedId = resolveNpcId(entity);
            if (taggedId.isPresent() && taggedId.get().equals(npc.persistentNpcId())) {
                if (entity.getType() == npc.entityType()) {
                    adopt(npc.persistentNpcId(), entity);
                    return;
                }
                entity.remove(); // stale entity of an old type
            }
        }
        spawnFreshEntity(npc);
    }

    /** Chunk comparison by coordinates only — never loads a chunk (unlike Location#getChunk). */
    private static boolean sameChunk(final NpcData npc, final Location location) {
        return location.getWorld() != null && location.getWorld().getName().equals(npc.worldName())
                && (((int) Math.floor(npc.x())) >> 4) == (location.getBlockX() >> 4)
                && (((int) Math.floor(npc.z())) >> 4) == (location.getBlockZ() >> 4);
    }

    private boolean isInChunk(final NpcData npc, final Chunk chunk) {
        if (!chunk.getWorld().getName().equals(npc.worldName())) {
            return false;
        }
        final int chunkX = ((int) Math.floor(npc.x())) >> 4;
        final int chunkZ = ((int) Math.floor(npc.z())) >> 4;
        return chunkX == chunk.getX() && chunkZ == chunk.getZ();
    }

    private void adopt(final UUID npcId, final Entity entity) {
        liveEntities.put(npcId, entity);
        applyPropSettings(entity);
        get(npcId).ifPresent(npc -> {
            if (!entity.getUniqueId().equals(npc.runtimeEntityUuid())) {
                updateNpc(npc.withRuntimeEntityUuid(entity.getUniqueId()));
            }
        });
        applySkin(npcId);
        get(npcId).ifPresent(this::startPatrolLater);
    }

    /** Patrols start a tick later so the entity is fully registered in the world first. */
    private void startPatrolLater(final NpcData npc) {
        if (!npc.metadata().containsKey(NpcData.META_PATROL_ROUTE)) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> get(npc.persistentNpcId()).ifPresent(current -> {
            if (!walker.hasJob(current.persistentNpcId())) {
                walker.startPatrolIfConfigured(current);
            }
        }));
    }

    /** Makes the entity's current position the NPC's saved home (used by walks ending in "sethome"). */
    public void setHomeToCurrentPosition(final UUID npcId) {
        if (isGuest(npcId)) {
            guests.place(npcId).ifPresent(place -> guests.settle(npcId, place));
            return;
        }
        final Entity entity = liveEntities.get(npcId);
        final NpcData npc = npcs.get(npcId);
        if (entity == null || npc == null) {
            return;
        }
        final Location l = entity.getLocation();
        updateNpc(npc.withHome(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()));
    }

    /** Adds, replaces or deletes a route and restarts the patrol if it uses that route. */
    public void updateRoute(final UUID npcId, final String routeName, final List<NpcWaypoint> points) {
        get(npcId).ifPresent(npc -> {
            NpcData updated = npc.withRoute(routeName, points);
            if ((points == null || points.isEmpty()) && routeName.equals(String.valueOf(npc.metadata().get(NpcData.META_PATROL_ROUTE)))) {
                updated = updated.withMetadata(NpcData.META_PATROL_ROUTE, null);
            }
            updateNpc(updated);
            if (routeName.equals(String.valueOf(npc.metadata().get(NpcData.META_PATROL_ROUTE)))) {
                walker.cancel(npcId);
                walker.startPatrolIfConfigured(updated);
            }
        });
    }

    /** Sets or (routeName null) clears the patrol. Clearing walks the NPC back home. */
    public void setPatrol(final UUID npcId, final String routeName, final NpcWalker.PatrolMode mode) {
        get(npcId).ifPresent(npc -> {
            final NpcData updated = npc.withMetadata(NpcData.META_PATROL_ROUTE, routeName)
                    .withMetadata(NpcData.META_PATROL_MODE, routeName == null ? null : mode.name());
            updateNpc(updated);
            walker.cancel(npcId);
            if (routeName == null) {
                if (body(npcId).isPresent()) {
                    walker.walkHome(updated, null);
                }
            } else {
                walker.startPatrolIfConfigured(updated);
            }
        });
    }

    public int purgeOrphanEntities() {
        int removed = 0;
        for (final World world : plugin.getServer().getWorlds()) {
            for (final Chunk chunk : world.getLoadedChunks()) {
                for (final Entity entity : chunk.getEntities()) {
                    final Optional<UUID> npcId = resolveNpcId(entity);
                    if (npcId.isPresent() && !npcs.containsKey(npcId.get())) {
                        entity.remove();
                        removed++;
                    }
                }
            }
        }
        return removed;
    }

    /** The only place a new entity is created. Never throws — a bad NPC must not take the plugin down. */
    private void spawnFreshEntity(final NpcData npc) {
        final World world = plugin.getServer().getWorld(npc.worldName());
        if (world == null) {
            return;
        }
        if (!isAllowedEntityType(npc.entityType())) {
            plugin.getLogger().severe("NPC '" + npc.internalId() + "' has unusable entity type " + npc.entityType()
                    + " — not spawning it. Change it in /storm › NPCs › " + npc.internalId() + " › Appearance.");
            return;
        }
        final Location location = new Location(world, npc.x(), npc.y(), npc.z(), npc.yaw(), npc.pitch());
        final Entity entity;
        try {
            entity = world.spawnEntity(location, npc.entityType());
        } catch (final RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not spawn NPC '" + npc.internalId() + "' (" + npc.entityType() + ")", e);
            return;
        }
        entity.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, npc.persistentNpcId().toString());
        applyPropSettings(entity);

        liveEntities.put(npc.persistentNpcId(), entity);
        updateNpc(npc.withRuntimeEntityUuid(entity.getUniqueId()));
        applySkin(npc.persistentNpcId());
        startPatrolLater(npc);
    }

    /** Makes the entity a silent, frozen prop: no nameplate, no mannequin "NPC" description, no AI, can't be pushed. */
    private static void applyPropSettings(final Entity entity) {
        entity.customName(null);
        entity.setCustomNameVisible(false);
        entity.setInvulnerable(true);
        entity.setSilent(true);
        entity.setGravity(false);
        entity.setPersistent(true);
        if (entity instanceof LivingEntity living) {
            living.setAI(false);
            living.setRemoveWhenFarAway(false);
            living.setCollidable(false);
        }
        if (entity instanceof Mannequin mannequin) {
            mannequin.setDescription(null);
            mannequin.setImmovable(true);
        }
    }
}
