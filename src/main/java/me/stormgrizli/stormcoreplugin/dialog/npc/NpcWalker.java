package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Moves NPC entities along waypoint routes in straight lines — no pathfinding,
 * so routes must be laid out around obstacles by whoever places the points.
 * <p>
 * Movement is a per-tick teleport towards the next point (the client animates
 * the legs from the position change), with simple ground following: the NPC
 * steps up at most ~1 block and down at most 3 blocks per point it walks over,
 * otherwise it keeps the straight line's height. If a point isn't reached in
 * time (blocked, player in the way...) the NPC is placed on it directly.
 * <p>
 * Two kinds of jobs: a one-shot walk (dialog step / command) with an end
 * behaviour, and a patrol that repeats forever and pauses while someone is
 * talking to the NPC.
 */
public final class NpcWalker {

    /** What a one-shot walk does once the last point is reached. */
    public enum EndMode {
        /** Stay where the route ended (until restart or the next walk). */
        STAY,
        /** Walk the route back and end at the home position. */
        RETURN,
        /** Stay, and make the end point the NPC's new saved home. */
        SET_HOME;

        public static EndMode parse(final String raw) {
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "stay" -> STAY;
                case "return", "back", "home" -> RETURN;
                case "sethome", "set_home", "set-home" -> SET_HOME;
                default -> throw new IllegalArgumentException("End mode must be stay, return or sethome.");
            };
        }
    }

    public enum PatrolMode {
        /** After the last point, walk straight to the first one again. */
        LOOP,
        /** Walk the route forwards, then backwards, and so on. */
        PINGPONG;

        public static PatrolMode parse(final String raw) {
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "loop", "circle" -> LOOP;
                case "pingpong", "ping-pong", "back-and-forth" -> PINGPONG;
                default -> throw new IllegalArgumentException("Patrol mode must be loop or pingpong.");
            };
        }
    }

    public static final double DEFAULT_SPEED_BPS = 3.0;
    public static final double MIN_SPEED_BPS = 0.5;
    public static final double MAX_SPEED_BPS = 10.0;
    private static final double REACHED_DISTANCE = 0.12;
    private static final double MAX_STEP_UP = 1.1;
    private static final double MAX_STEP_DOWN = 3.0;
    private static final double MAX_VERTICAL_PER_TICK = 0.5;

    private final class Job {
        final UUID npcId;
        final List<Location> points;
        final double speedPerTick;
        final boolean patrol;
        final PatrolMode patrolMode;
        final EndMode endMode;
        final Runnable onFinish;
        final List<Runnable> waiters = new ArrayList<>();
        int index;
        int direction = 1;
        boolean returning;
        long pointDeadlineTick;

        Job(final UUID npcId, final List<Location> points, final double speedPerTick, final boolean patrol,
            final PatrolMode patrolMode, final EndMode endMode, final Runnable onFinish) {
            this.npcId = npcId;
            this.points = new ArrayList<>(points);
            this.speedPerTick = speedPerTick;
            this.patrol = patrol;
            this.patrolMode = patrolMode;
            this.endMode = endMode;
            this.onFinish = onFinish;
        }
    }

    private final JavaPlugin plugin;
    private final NpcManager npcManager;
    private final Map<UUID, Job> jobs = new ConcurrentHashMap<>();
    private Predicate<UUID> busy = id -> false;
    private BukkitTask task;
    private long tick;

    NpcWalker(final JavaPlugin plugin, final NpcManager npcManager) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
    }

    /** Tells the walker which NPCs are in a conversation right now (patrols pause for those). */
    public void setBusyCheck(final Predicate<UUID> busyCheck) {
        this.busy = Objects.requireNonNull(busyCheck, "busyCheck must not be null");
    }

    void start() {
        if (task == null) {
            task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickAll, 1L, 1L);
        }
    }

    void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        jobs.clear();
    }

    /** True if the NPC is currently being moved (a paused patrol doesn't count). */
    public boolean isMoving(final UUID npcId) {
        final Job job = jobs.get(npcId);
        return job != null && !(job.patrol && busy.test(npcId));
    }

    public boolean hasJob(final UUID npcId) {
        return jobs.containsKey(npcId);
    }

    /**
     * Walks a named route once.
     *
     * @param onFinish run on the main thread when the walk ends for any reason
     *                 (arrived, cancelled, NPC unloaded or removed); may be null
     * @throws IllegalArgumentException if the NPC, its entity or the route doesn't exist
     */
    public void walkRoute(final NpcData npc, final String routeName, final EndMode endMode, final Runnable onFinish) {
        final List<NpcWaypoint> route = npc.routes().get(routeName.toLowerCase(Locale.ROOT));
        if (route == null || route.isEmpty()) {
            throw new IllegalArgumentException("NPC '" + npc.internalId() + "' has no route '" + routeName + "'.");
        }
        final World world = requireWorld(npc);
        final List<Location> points = new ArrayList<>(route.stream().map(p -> p.toLocation(world)).toList());
        startJob(new Job(npc.persistentNpcId(), points, speedPerTick(npc), false, null, endMode, onFinish));
    }

    /** Walks straight back to the saved home position (no-op if already there). */
    public void walkHome(final NpcData npc, final Runnable onFinish) {
        final World world = requireWorld(npc);
        startJob(new Job(npc.persistentNpcId(), List.of(npc.home().toLocation(world)), speedPerTick(npc), false, null, EndMode.STAY, () -> {
            npcManager.resetFacing(npc.persistentNpcId());
            if (onFinish != null) {
                onFinish.run();
            }
        }));
    }

    /** Starts (or restarts) the NPC's configured patrol, if it has one and its entity is live. */
    public void startPatrolIfConfigured(final NpcData npc) {
        final Object route = npc.metadata().get(NpcData.META_PATROL_ROUTE);
        if (route == null) {
            return;
        }
        final List<NpcWaypoint> points = npc.routes().get(String.valueOf(route));
        final World world = plugin.getServer().getWorld(npc.worldName());
        if (points == null || points.isEmpty() || world == null || npcManager.getLiveEntity(npc.persistentNpcId()).isEmpty()) {
            return;
        }
        PatrolMode mode;
        try {
            mode = PatrolMode.parse(String.valueOf(npc.metadata().getOrDefault(NpcData.META_PATROL_MODE, "loop")));
        } catch (final IllegalArgumentException e) {
            mode = PatrolMode.LOOP;
        }
        startJob(new Job(npc.persistentNpcId(), points.stream().map(p -> p.toLocation(world)).toList(),
                speedPerTick(npc), true, mode, EndMode.STAY, null));
    }

    /** Stops whatever the NPC is doing; its onFinish (if any) still runs so waiting dialogs continue. */
    public void cancel(final UUID npcId) {
        final Job job = jobs.remove(npcId);
        if (job != null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> finished(job));
        }
    }

    /**
     * Runs {@code callback} once the NPC's current one-shot walk ends (arrived, cancelled,
     * unloaded). Returns false — and doesn't keep the callback — if it isn't walking one.
     */
    public boolean whenFinished(final UUID npcId, final Runnable callback) {
        final Job job = jobs.get(npcId);
        if (job == null || job.patrol) {
            return false;
        }
        job.waiters.add(callback);
        return true;
    }

    private static void finished(final Job job) {
        if (job.onFinish != null) {
            job.onFinish.run();
        }
        for (final Runnable waiter : List.copyOf(job.waiters)) {
            waiter.run();
        }
    }

    private void startJob(final Job job) {
        if (npcManager.getLiveEntity(job.npcId).isEmpty()) {
            throw new IllegalArgumentException("The NPC isn't loaded right now (its chunk is unloaded).");
        }
        cancel(job.npcId);
        job.pointDeadlineTick = tick + deadlineTicks(job, npcManager.getLiveEntity(job.npcId).get().getLocation(), job.points.getFirst());
        jobs.put(job.npcId, job);
        start();
    }

    private World requireWorld(final NpcData npc) {
        final World world = plugin.getServer().getWorld(npc.worldName());
        if (world == null) {
            throw new IllegalArgumentException("World '" + npc.worldName() + "' is not loaded.");
        }
        return world;
    }

    private static double speedPerTick(final NpcData npc) {
        double bps = DEFAULT_SPEED_BPS;
        final Object raw = npc.metadata().get(NpcData.META_WALK_SPEED);
        if (raw != null) {
            try {
                bps = Double.parseDouble(String.valueOf(raw));
            } catch (final NumberFormatException ignored) {
                // keep default
            }
        }
        return Math.max(MIN_SPEED_BPS, Math.min(MAX_SPEED_BPS, bps)) / 20.0;
    }

    /** Twice the expected walking time to the point, plus 3 seconds of slack. */
    private static long deadlineTicks(final Job job, final Location from, final Location to) {
        final double distance = from.getWorld().equals(to.getWorld()) ? from.distance(to) : 0;
        return (long) Math.ceil(distance / job.speedPerTick * 2.0) + 60L;
    }

    // ------------------------------------------------------------------ per tick

    private void tickAll() {
        tick++;
        for (final Job job : List.copyOf(jobs.values())) {
            if (jobs.get(job.npcId) != job) {
                continue;
            }
            final Entity entity = npcManager.getLiveEntity(job.npcId).orElse(null);
            if (entity == null || !entity.isValid()) {
                cancel(job.npcId);
                continue;
            }
            if (job.patrol && busy.test(job.npcId)) {
                continue; // someone is talking to it — stand still (ConversationManager turns it to the player)
            }
            step(job, entity);
        }
    }

    private void step(final Job job, final Entity entity) {
        final Location current = entity.getLocation();
        final Location target = job.points.get(job.index);
        if (!Objects.equals(current.getWorld(), target.getWorld())) {
            cancel(job.npcId);
            return;
        }

        final double dx = target.getX() - current.getX();
        final double dz = target.getZ() - current.getZ();
        final double horizontal = Math.sqrt(dx * dx + dz * dz);

        if (horizontal <= REACHED_DISTANCE || tick > job.pointDeadlineTick) {
            // Arrived (or stuck too long): snap exactly onto the point and move on.
            final float yaw = horizontal > 1.0E-3 ? yawTowards(dx, dz) : current.getYaw();
            final boolean nearlyLevel = Math.abs(target.getY() - current.getY()) <= MAX_STEP_UP;
            move(entity, target.getX(), horizontal <= REACHED_DISTANCE && nearlyLevel ? current.getY() : target.getY(), target.getZ(), yaw);
            advance(job, entity);
            return;
        }

        final double stepLength = Math.min(job.speedPerTick, horizontal);
        final double nx = current.getX() + dx / horizontal * stepLength;
        final double nz = current.getZ() + dz / horizontal * stepLength;
        final double lineY = current.getY() + (target.getY() - current.getY()) * (stepLength / horizontal);
        final Double ground = findGround(current.getWorld(), nx, current.getY(), nz);
        final double wantedY = ground != null ? ground : lineY;
        final double ny = current.getY() + clamp(wantedY - current.getY(), -MAX_VERTICAL_PER_TICK, MAX_VERTICAL_PER_TICK);

        move(entity, nx, ny, nz, yawTowards(dx, dz));
    }

    private void advance(final Job job, final Entity entity) {
        final int next = job.index + job.direction;
        if (next >= 0 && next < job.points.size()) {
            job.index = next;
            job.pointDeadlineTick = tick + deadlineTicks(job, entity.getLocation(), job.points.get(job.index));
            return;
        }

        if (job.patrol) {
            if (job.points.size() == 1) {
                return; // a one-point patrol just stands there
            }
            if (job.patrolMode == PatrolMode.PINGPONG) {
                job.direction = -job.direction;
                job.index += job.direction;
            } else {
                job.index = 0;
            }
            job.pointDeadlineTick = tick + deadlineTicks(job, entity.getLocation(), job.points.get(job.index));
            return;
        }

        // One-shot walk reached its last point.
        if (job.endMode == EndMode.RETURN && !job.returning) {
            final List<Location> back = new ArrayList<>(job.points);
            Collections.reverse(back);
            back.removeFirst(); // we're standing on it
            npcManager.get(job.npcId).ifPresent(npc -> back.add(npc.home().toLocation(entity.getWorld())));
            job.points.clear();
            job.points.addAll(back);
            job.index = 0;
            job.returning = true;
            if (!job.points.isEmpty()) {
                job.pointDeadlineTick = tick + deadlineTicks(job, entity.getLocation(), job.points.getFirst());
                return;
            }
        }

        jobs.remove(job.npcId, job);
        if (job.endMode == EndMode.SET_HOME) {
            npcManager.setHomeToCurrentPosition(job.npcId);
        } else if (job.returning) {
            npcManager.resetFacing(job.npcId);
        }
        finished(job);
        // A patrolling NPC that was sent on a one-shot walk goes back to patrolling afterwards.
        npcManager.get(job.npcId).ifPresent(npc -> {
            if (!jobs.containsKey(job.npcId)) {
                startPatrolIfConfigured(npc);
            }
        });
    }

    private static void move(final Entity entity, final double x, final double y, final double z, final float yaw) {
        final Location location = new Location(entity.getWorld(), x, y, z, yaw, 0f);
        entity.teleport(location);
        if (entity instanceof LivingEntity living) {
            living.setBodyYaw(yaw);
        }
    }

    private static float yawTowards(final double dx, final double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Height of the walkable surface under (x, z) near {@code fromY}: the top of the
     * first solid block (slabs, carpets, stairs included) with two passable blocks
     * above it, searching from a step up down to a few blocks below. Null if none.
     */
    private static Double findGround(final World world, final double x, final double fromY, final double z) {
        final int bx = (int) Math.floor(x);
        final int bz = (int) Math.floor(z);
        final int top = (int) Math.floor(fromY + MAX_STEP_UP);
        final int bottom = (int) Math.floor(fromY - MAX_STEP_DOWN);
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return null;
        }
        for (int by = top; by >= bottom && by >= world.getMinHeight(); by--) {
            final Block block = world.getBlockAt(bx, by, bz);
            if (block.isPassable()) {
                continue;
            }
            final BoundingBox box = block.getBoundingBox();
            final double surface = box.getVolume() > 0 ? box.getMaxY() : by + 1.0;
            if (surface > fromY + MAX_STEP_UP) {
                return null; // a wall: don't climb it, keep the straight line
            }
            final Block feet = world.getBlockAt(bx, (int) Math.floor(surface + 0.01), bz);
            final Block head = feet.getRelative(0, 1, 0);
            if ((feet.isPassable() || feet.equals(block)) && head.isPassable()) {
                return surface;
            }
            return null;
        }
        return null;
    }
}
