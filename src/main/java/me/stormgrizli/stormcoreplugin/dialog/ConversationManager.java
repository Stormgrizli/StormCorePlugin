package me.stormgrizli.stormcoreplugin.dialog;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.npc.ConversationSession;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcBodies;
import me.stormgrizli.stormcoreplugin.dialog.npc.ConversationSession.ConversationState;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.ClickBehavior;
import me.stormgrizli.stormcoreplugin.dialog.step.ConditionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import me.stormgrizli.stormcoreplugin.oculus.TagText;
import me.stormgrizli.stormcoreplugin.dialog.step.JumpStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SpokenStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusActionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusLineStep;
import me.stormgrizli.stormcoreplugin.dialog.step.RunConsoleCommandStep;
import me.stormgrizli.stormcoreplugin.dialog.step.RunPlayerCommandStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SetFlagStep;
import me.stormgrizli.stormcoreplugin.dialog.step.StartSequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.StepExecutor;
import me.stormgrizli.stormcoreplugin.dialog.step.TargetNpcSequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WaitStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WaitForWalkStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkLineStep;
import me.stormgrizli.stormcoreplugin.dialog.step.LockStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the complete conversation state machine. {@link TypewriterTask} only
 * renders and reports completion; every decision — reveal, skip, wait,
 * advance, branch, finish, cancel — is made here.
 * <p>
 * Sequence progression: the NPC the player clicked is the session's "home".
 * Its {@code dialogSequenceIds()} list is the top-level storyline. Any
 * diversion (Start Sequence, NPC Sequence, a choice answer, a condition
 * branch) is part of playing the current top-level entry: when the walk runs
 * out of steps — diverted or not — that top-level entry counts as finished
 * and progress advances (and is saved in the player's data).
 * <p>
 * Previews are fully separate from real conversations: they have their own
 * task bookkeeping and a per-player generation counter, so a stale preview
 * callback can never touch a real conversation.
 */
public final class ConversationManager {

    private static final Duration EXPIRY = Duration.ofMinutes(5);
    private static final long WATCHDOG_PERIOD_TICKS = 20L * 15L;
    private static final long RADIUS_CHECK_PERIOD_TICKS = 5L;
    private static final long MILLIS_PER_TICK = 50L;
    private static final int MAX_STEPS_PER_WALK = 64;
    /** The gesture of a line that has none of its own. */
    private static final String TALK_GESTURE = "talk";
    private static final long TYPING_MILLIS = 45L;
    private static final long MIN_TYPING_MILLIS = 400L;
    private static final Duration PLAYER_LINE_SHOWN = Duration.ofMillis(1200);
    /** Id of {@link ConversationSession#getAside()}; a library id can't contain a space. */
    private static final String ASIDE = "after answer";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JavaPlugin plugin;
    private final NpcManager npcManager;
    private final DialogLibrary dialogLibrary;
    private final VoiceManager voiceManager;
    private final PlayerProgressStore progressStore;
    private final ConversationConfig conversationConfig;

    private final Map<UUID, ConversationSession> sessions = new ConcurrentHashMap<>();
    /**
     * Talks paused because the player walked away from an NPC with "pause on leave":
     * player → home NPC → session. Kept (memory only) until a restart or /storm reload,
     * however many other NPCs the player talks to meanwhile.
     */
    private final Map<UUID, Map<UUID, ConversationSession>> parked = new ConcurrentHashMap<>();
    private final Map<UUID, TypewriterTask> activeTypewriters = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> scheduledTasks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastClick = new ConcurrentHashMap<>();

    private final Map<UUID, TypewriterTask> previewTypewriters = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> previewTasks = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> previewGeneration = new ConcurrentHashMap<>();

    private final Set<Listener> listeners = new HashSet<>();

    private final List<BukkitTask> timers = new ArrayList<>();

    public ConversationManager(final JavaPlugin plugin, final NpcManager npcManager, final DialogLibrary dialogLibrary,
                               final VoiceManager voiceManager, final PlayerProgressStore progressStore) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
        this.dialogLibrary = Objects.requireNonNull(dialogLibrary, "dialogLibrary must not be null");
        this.voiceManager = Objects.requireNonNull(voiceManager, "voiceManager must not be null");
        this.progressStore = Objects.requireNonNull(progressStore, "progressStore must not be null");
        this.conversationConfig = new ConversationConfig(plugin);

        timers.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::expireStaleSessions, WATCHDOG_PERIOD_TICKS, WATCHDOG_PERIOD_TICKS));
        timers.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickActiveSessions, RADIUS_CHECK_PERIOD_TICKS, RADIUS_CHECK_PERIOD_TICKS));
    }

    public PlayerProgressStore getProgressStore() {
        return progressStore;
    }

    // ------------------------------------------------------------------ interaction

    /**
     * Right-click on an NPC. No session (or an unrelated NPC) starts fresh at the
     * player's saved progress; otherwise dispatches on the current state.
     */
    public void interact(final Player player, final NpcData npc) {
        if (!passesClickCooldown(player)) {
            return;
        }
        final ConversationSession existing = sessions.get(player.getUniqueId());

        if (existing == null || !existing.involves(npc.persistentNpcId())) {
            if (resumeParked(player, npc)) {
                return;
            }
            final ConversationSession shared = findSharedSession(player, npc.persistentNpcId());
            if (shared != null) {
                interactShared(player, shared);
                return;
            }
            final PlayerProgressStore.PendingLock pending = progressStore.getPendingLock(player, npc.persistentNpcId());
            if (pending != null && resumeAtLock(player, npc, pending)) {
                return;
            }
            final List<String> ids = npc.dialogSequenceIds();
            if (ids.isEmpty()) {
                return;
            }
            int start = progressStore.getProgress(player, npc.persistentNpcId());
            if (start >= ids.size()) {
                start = 0;
            }
            beginNewSession(player, npc, start);
            return;
        }

        existing.touch();
        faceIfEnabled(existing.getNpcId(), player);
        if (!existing.passesClickCooldown(conversationConfig.getClickCooldownMillis())) {
            return;
        }
        dispatchClick(player, existing, player);
    }

    /**
     * Acts on a click for {@code session}. {@code owner} drives the conversation (timers,
     * flags, progress); {@code clicker} is who clicked — the owner or, in a shared talk, someone else.
     */
    private void dispatchClick(final Player owner, final ConversationSession session, final Player clicker) {
        switch (session.getState()) {
            case TYPING -> handleClickDuringTyping(owner, session);
            case WAITING_FOR_CLICK -> advanceToNextStep(owner, session);
            case SEQUENCE_COMPLETE -> beginNextSequence(owner, session);
            case WAITING_FOR_CHOICE -> sendChoiceMenu(clicker, session);
            case WAITING_FOR_UNLOCK -> {
                if (!tryUnlock(owner, session)) {
                    currentStep(session).ifPresent(step -> {
                        if (step instanceof LockStep lock) {
                            sendLockHint(clicker, session, lock);
                        }
                    });
                }
            }
            case AUTO_WAITING, IDLE -> { /* only manager-owned timers advance these */ }
        }
    }

    /** Another player's public (RADIUS / GLOBAL) conversation with this NPC that {@code player} may join. */
    private ConversationSession findSharedSession(final Player player, final UUID npcId) {
        for (final ConversationSession session : sessions.values()) {
            if (session.isShared() && !session.isPaused() && session.involves(npcId)
                    && !session.getPlayerId().equals(player.getUniqueId())
                    && plugin.getServer().getPlayer(session.getPlayerId()) != null) {
                return session;
            }
        }
        return null;
    }

    /** A click by someone who isn't the owner: continues the shared conversation as if the owner clicked. */
    private void interactShared(final Player clicker, final ConversationSession session) {
        final Player owner = plugin.getServer().getPlayer(session.getPlayerId());
        if (owner == null) {
            return;
        }
        session.addParticipant(clicker.getUniqueId());
        session.touch();
        faceIfEnabled(session.getNpcId(), clicker);
        if (!session.passesClickCooldown(conversationConfig.getClickCooldownMillis())) {
            return;
        }
        dispatchClick(owner, session, clicker);
    }

    /**
     * The owner leaves a shared conversation (walked off, quit, started another talk):
     * hands it to a participant still near the NPC. False if it isn't shared or nobody can take it.
     */
    private boolean handOver(final Player from, final ConversationSession session) {
        if (!session.isShared() || sessions.get(from.getUniqueId()) != session) {
            return false;
        }
        Player to = null;
        for (final UUID id : session.getParticipants()) {
            final Player candidate = plugin.getServer().getPlayer(id);
            if (candidate != null && !id.equals(from.getUniqueId()) && !sessions.containsKey(id)
                    && (isWithinRange(candidate, session.getHomeNpcId()) || isWithinRange(candidate, session.getNpcId()))) {
                to = candidate;
                break;
            }
        }
        if (to == null) {
            return false;
        }
        sessions.remove(from.getUniqueId());
        cancelTypewriter(from.getUniqueId());
        cancelScheduledTask(from.getUniqueId());
        progressStore.clearPendingLock(from, session.getHomeNpcId());
        session.setPlayerId(to.getUniqueId());
        session.setPaused(false);
        session.touch();
        sessions.put(to.getUniqueId(), session);
        resumeFor(to, session);
        return true;
    }

    /** Picks a conversation up again (handed over, or after a rejoin) at the step it was on. */
    private void resumeFor(final Player player, final ConversationSession session) {
        switch (session.getState()) {
            case SEQUENCE_COMPLETE -> { }
            case WAITING_FOR_CHOICE -> sendChoiceMenu(player, session);
            default -> {
                final String seqId = session.getSequenceId();
                final int idx = session.getMessageIndex();
                session.setState(ConversationState.IDLE);
                // Don't restart a walk that is already under way — just wait for it again.
                if (currentStep(session).orElse(null) instanceof WalkStep walk && walk.waitForArrival()) {
                    final NpcData speaker = speakerOf(session);
                    final NpcData walker = walk.npc().isEmpty() ? speaker : npcManager.getByInternalId(walk.npc()).orElse(null);
                    final Runnable onArrive = continueAfter(player, session, seqId, idx, walk.clickAfterArrival(), walk.waitForPlayer());
                    if (walker == null || !npcManager.getWalker().whenFinished(walker.persistentNpcId(), onArrive)) {
                        onArrive.run(); // already arrived
                    }
                    return;
                }
                runFrom(player, session, seqId, idx);
            }
        }
    }

    /**
     * Callback for when the NPC arrives (only acts if the session is still this player's and idle).
     *
     * @param click         true = wait for the player's next click; false = go on by itself (the old way)
     * @param waitForPlayer true = a player who fell behind keeps the talk: it isn't ended by distance,
     *                      and without click it goes on once they're back in range
     */
    private Runnable continueAfter(final Player player, final ConversationSession session, final String seqId, final int idx,
                                   final boolean click, final boolean waitForPlayer) {
        return () -> {
            if (sessions.get(player.getUniqueId()) != session || session.isPaused() || !player.isOnline()
                    || session.getState() != ConversationState.IDLE) {
                return;
            }
            final boolean inRange = isWithinRange(player, session.getHomeNpcId()) || isWithinRange(player, session.getNpcId());
            if (click) {
                waitForClickAt(session, seqId, idx);
                if (waitForPlayer) {
                    session.holdForPlayer(false);
                }
            } else if (!waitForPlayer || inRange) {
                runFrom(player, session, seqId, idx + 1);
            } else {
                session.setSequenceId(seqId);
                session.setMessageIndex(idx);
                session.holdForPlayer(true); // tickActiveSessions goes on once the player is close
            }
        };
    }

    /** Parks the dialog on step {@code idx}: the next click goes on with the step after it. */
    private void waitForClickAt(final ConversationSession session, final String seqId, final int idx) {
        session.setSequenceId(seqId);
        session.setMessageIndex(idx);
        session.setState(ConversationState.WAITING_FOR_CLICK);
    }

    /**
     * The player starts something else: a talk with a "pause on leave" NPC is parked,
     * a shared talk goes on with someone else, otherwise it ends.
     */
    private void leaveConversation(final Player player) {
        final ConversationSession current = sessions.get(player.getUniqueId());
        if (current != null && park(player, current)) {
            return;
        }
        if (current == null || !handOver(player, current)) {
            stopConversation(player);
        }
    }

    /** The player starts a talk StormCore doesn't show itself (an Oculus NPC). */
    public void leaveForOther(final Player player) {
        leaveConversation(player);
        cancelPreview(player.getUniqueId());
    }

    /**
     * Puts the player's active talk aside if its home NPC has "pause on leave". A talk between
     * sequences isn't parked — its progress is already saved, the next click starts the next one.
     */
    private boolean park(final Player player, final ConversationSession session) {
        if (sessions.get(player.getUniqueId()) != session || session.getState() == ConversationState.SEQUENCE_COMPLETE) {
            return false;
        }
        final NpcData home = npcManager.get(session.getHomeNpcId()).orElse(null);
        if (home == null || !npcManager.isPauseOnLeave(home)) {
            return false;
        }
        sessions.remove(player.getUniqueId());
        cancelTypewriter(player.getUniqueId());
        cancelScheduledTask(player.getUniqueId());
        player.sendActionBar(Component.empty());
        releaseFacing(session);
        session.setPaused(false);
        parked.computeIfAbsent(player.getUniqueId(), id -> new ConcurrentHashMap<>()).put(home.persistentNpcId(), session);
        return true;
    }

    /** A click on an NPC the player has a parked talk with: picks it up at the line it stopped on. */
    private boolean resumeParked(final Player player, final NpcData npc) {
        final Map<UUID, ConversationSession> mine = parked.get(player.getUniqueId());
        if (mine == null) {
            return false;
        }
        ConversationSession session = mine.get(npc.persistentNpcId());
        if (session == null) {
            // e.g. clicked the NPC a TargetNpcSequence step handed the talk to
            session = mine.values().stream().filter(s -> s.involves(npc.persistentNpcId())).findFirst().orElse(null);
        }
        if (session == null) {
            return false;
        }
        mine.remove(session.getHomeNpcId());
        if (mine.isEmpty()) {
            parked.remove(player.getUniqueId());
        }
        if (npcManager.get(session.getHomeNpcId()).isEmpty()) {
            return false; // the NPC was deleted meanwhile
        }
        leaveConversation(player);
        cancelPreview(player.getUniqueId());
        session.touch();
        sessions.put(player.getUniqueId(), session);
        faceIfEnabled(session.getNpcId(), player);
        resumeFor(player, session);
        return true;
    }

    private boolean passesClickCooldown(final Player player) {
        final long cooldown = conversationConfig.getClickCooldownMillis();
        final long now = System.currentTimeMillis();
        final Long previous = lastClick.get(player.getUniqueId());
        if (previous != null && now - previous < cooldown) {
            return false;
        }
        lastClick.put(player.getUniqueId(), now);
        return true;
    }

    private void beginNewSession(final Player player, final NpcData npc, final int sequenceIndex) {
        leaveConversation(player);
        cancelPreview(player.getUniqueId());
        final List<String> ids = npc.dialogSequenceIds();
        if (sequenceIndex < 0 || sequenceIndex >= ids.size()) {
            return;
        }
        final ConversationSession session = new ConversationSession(
                player.getUniqueId(), npc.persistentNpcId(), ids.get(sequenceIndex), sequenceIndex);
        sessions.put(player.getUniqueId(), session);
        faceIfEnabled(npc.persistentNpcId(), player);
        runFrom(player, session, ids.get(sequenceIndex), 0);
    }

    private void beginNextSequence(final Player player, final ConversationSession session) {
        final Optional<NpcData> home = npcManager.get(session.getHomeNpcId());
        if (home.isEmpty()) {
            stopConversation(player);
            return;
        }
        final List<String> ids = home.get().dialogSequenceIds();
        final int index = session.getSequenceIndex();
        if (index < 0 || index >= ids.size()) {
            stopConversation(player);
            return;
        }
        session.setSequenceId(ids.get(index));
        session.setMessageIndex(0);
        session.setDiverted(false);
        session.setNpcId(session.getHomeNpcId());
        session.setState(ConversationState.IDLE);
        runFrom(player, session, ids.get(index), 0);
    }

    /**
     * Handles a click that lands during TYPING, using the typing message's own
     * {@link ClickBehavior}. Clicks before {@code skip-delay} are discarded, which
     * also guarantees the click that STARTS a conversation never reveals/skips it.
     */
    private void handleClickDuringTyping(final Player player, final ConversationSession session) {
        if (session.getTypingStartedAt() == null) {
            return;
        }
        final long elapsed = Duration.between(session.getTypingStartedAt(), Instant.now()).toMillis();
        if (elapsed < conversationConfig.getSkipDelayMillis()) {
            return;
        }
        final TypewriterTask task = activeTypewriters.get(player.getUniqueId());
        if (task == null) {
            return;
        }

        final ClickBehavior behavior = currentStep(session)
                .filter(MessageStep.class::isInstance)
                .map(MessageStep.class::cast)
                .map(MessageStep::clickBehavior)
                .orElse(ClickBehavior.REVEAL);

        switch (behavior) {
            case IGNORE -> { /* discard */ }
            case REVEAL -> {
                session.setManualReveal(true);
                task.forceReveal();
            }
            case SKIP -> {
                cancelTypewriter(player.getUniqueId());
                cancelScheduledTask(player.getUniqueId());
                player.sendActionBar(Component.empty());
                session.setState(ConversationState.IDLE);
                runFrom(player, session, session.getSequenceId(), session.getMessageIndex() + 1);
            }
        }
    }

    private Optional<SequenceStep> currentStep(final ConversationSession session) {
        return sequence(session, session.getSequenceId())
                .map(DialogSequence::runtimeSteps)
                .filter(steps -> session.getMessageIndex() >= 0 && session.getMessageIndex() < steps.size())
                .map(steps -> steps.get(session.getMessageIndex()));
    }

    private Optional<DialogSequence> sequence(final ConversationSession session, final String id) {
        return id.equals(ASIDE) ? Optional.ofNullable(session.getAside()) : dialogLibrary.get(id);
    }

    private void advanceToNextStep(final Player player, final ConversationSession session) {
        cancelTypewriter(player.getUniqueId());
        cancelScheduledTask(player.getUniqueId());
        player.sendActionBar(Component.empty());
        session.setState(ConversationState.IDLE);
        runFrom(player, session, session.getSequenceId(), session.getMessageIndex() + 1);
    }

    // ------------------------------------------------------------------ lifecycle

    public void stopConversation(final Player player) {
        final ConversationSession session = sessions.remove(player.getUniqueId());
        cancelTypewriter(player.getUniqueId());
        cancelScheduledTask(player.getUniqueId());
        if (session != null) {
            player.sendActionBar(Component.empty());
            releaseFacing(session);
        }
    }

    /** Stops every running conversation and preview (used by /storm reload). */
    public void stopAll() {
        for (final UUID playerId : List.copyOf(sessions.keySet())) {
            final Player player = plugin.getServer().getPlayer(playerId);
            if (player != null) {
                stopConversation(player);
            } else {
                final ConversationSession removed = sessions.remove(playerId);
                cancelTypewriter(playerId);
                cancelScheduledTask(playerId);
                if (removed != null) {
                    releaseFacing(removed);
                }
            }
        }
        for (final UUID playerId : List.copyOf(previewGeneration.keySet())) {
            cancelPreview(playerId);
        }
        parked.clear(); // dialogs may have been edited — a parked step index could point anywhere
    }

    public void pauseOnQuit(final Player player) {
        lastClick.remove(player.getUniqueId());
        cancelPreview(player.getUniqueId());
        previewGeneration.remove(player.getUniqueId());
        final ConversationSession session = sessions.get(player.getUniqueId());
        if (session != null && (park(player, session) || handOver(player, session))) {
            return;
        }
        if (session != null) {
            session.setPaused(true);
            cancelTypewriter(player.getUniqueId());
            cancelScheduledTask(player.getUniqueId());
            releaseFacing(session);
        }
    }

    public void resumeOnJoin(final Player player) {
        final ConversationSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isPaused()) {
            return;
        }
        if (Duration.between(session.getLastInteractionTime(), Instant.now()).compareTo(EXPIRY) > 0) {
            sessions.remove(player.getUniqueId());
            return;
        }
        if (npcManager.get(session.getHomeNpcId()).isEmpty()) {
            stopConversation(player);
            return;
        }
        session.setPaused(false);
        session.touch();
        resumeFor(player, session);
    }

    public Optional<UUID> getActiveNpc(final UUID playerId) {
        final ConversationSession session = sessions.get(playerId);
        return session == null ? Optional.empty() : Optional.of(session.getHomeNpcId());
    }

    /** True while any (non-paused) conversation involves this NPC — patrols stand still meanwhile. */
    public boolean isNpcInConversation(final UUID npcId) {
        for (final ConversationSession session : sessions.values()) {
            if (!session.isPaused() && session.involves(npcId)) {
                return true;
            }
        }
        return false;
    }

    public Optional<ConversationSession> getSession(final Player player) {
        return Optional.ofNullable(sessions.get(player.getUniqueId()));
    }

    // ------------------------------------------------------------------ the walker

    /**
     * Walks steps starting at {@code startSequenceId[startIndex]} until something
     * has to wait (a message, a wait, a choice) or the conversation ends. All
     * instant steps — including sequence ends in LOOP mode — share one step
     * budget, so a loop with nothing that waits can never spin forever.
     */
    private void runFrom(final Player player, final ConversationSession session,
                         final String startSequenceId, final int startIndex) {
        String currentSequenceId = startSequenceId;
        int currentIndex = startIndex;
        session.clearHold();

        for (int guard = 0; guard < MAX_STEPS_PER_WALK; guard++) {
            if (!player.isOnline() || sessions.get(player.getUniqueId()) != session) {
                return;
            }
            final Optional<DialogSequence> sequence = sequence(session, currentSequenceId);
            if (sequence.isEmpty()) {
                plugin.getLogger().warning("Dialog sequence '" + currentSequenceId + "' does not exist — ending conversation for " + player.getName() + ".");
                stopConversation(player);
                return;
            }
            final List<SequenceStep> runSteps = sequence.get().runtimeSteps();
            if (currentIndex >= runSteps.size()) {
                final String next = finishSequence(player, session);
                if (next == null) {
                    return;
                }
                currentSequenceId = next;
                currentIndex = 0;
                continue;
            }

            session.setSequenceId(currentSequenceId);
            session.setMessageIndex(currentIndex);

            final SequenceStep step = runSteps.get(currentIndex);
            final NpcData speaker = speakerOf(session);

            switch (step) {
                case MessageStep message -> {
                    if (speaker == null) {
                        stopConversation(player);
                    } else {
                        playMessage(player, speaker, session, currentSequenceId, currentIndex, message, false, speaker.displayName());
                    }
                    return;
                }
                case OculusLineStep line -> {
                    if (TagText.strip(line.text()).isBlank()) {
                        currentIndex++;
                        continue;
                    }
                    if (speaker == null) {
                        stopConversation(player);
                    } else {
                        play(player, speaker, session, currentSequenceId, currentIndex,
                                spoken(line, player, styleBefore(session, currentSequenceId, currentIndex)));
                    }
                    return;
                }
                case SpokenStep line -> {
                    if (speaker == null) {
                        stopConversation(player);
                    } else {
                        play(player, speaker, session, currentSequenceId, currentIndex, line);
                    }
                    return;
                }
                case JumpStep jump -> {
                    session.setDiverted(session.isDiverted() || jump.diverts());
                    currentSequenceId = jump.sequenceId();
                    currentIndex = jump.index();
                }
                case WalkLineStep line -> {
                    if (speaker == null) {
                        stopConversation(player);
                    } else {
                        playMessage(player, speaker, session, currentSequenceId, currentIndex, line.line(), true, speaker.displayName());
                    }
                    return;
                }
                case WaitStep wait -> {
                    scheduleWait(player, session, currentSequenceId, currentIndex, wait);
                    return;
                }
                case ChoiceStep choice -> {
                    session.setPendingChoice(choice, newToken());
                    session.setState(ConversationState.WAITING_FOR_CHOICE);
                    cancelTypewriter(player.getUniqueId());
                    player.sendActionBar(Component.empty());
                    sendChoiceMenu(player, session);
                    if (session.isShared()) {
                        for (final UUID id : session.getParticipants()) {
                            final Player other = plugin.getServer().getPlayer(id);
                            if (other != null && other != player) {
                                sendChoiceMenu(other, session);
                            }
                        }
                    }
                    return;
                }
                case StartSequenceStep start -> {
                    session.setDiverted(true);
                    currentSequenceId = start.sequenceId();
                    currentIndex = 0;
                }
                case TargetNpcSequenceStep target -> {
                    if (npcManager.get(target.npcId()).isEmpty()) {
                        currentIndex++;
                    } else {
                        session.setDiverted(true);
                        session.setNpcId(target.npcId());
                        currentSequenceId = target.sequenceId();
                        currentIndex = 0;
                    }
                }
                case ConditionStep condition -> {
                    final String branch = evaluate(condition, player) ? condition.thenSequenceId() : condition.elseSequenceId();
                    if (branch.isEmpty()) {
                        currentIndex++;
                    } else {
                        session.setDiverted(true);
                        currentSequenceId = branch;
                        currentIndex = 0;
                    }
                }
                case WalkStep walk -> {
                    final NpcData walker = walk.npc().isEmpty() ? speaker : npcManager.getByInternalId(walk.npc()).orElse(null);
                    if (walker == null) {
                        plugin.getLogger().warning("Walk step in '" + currentSequenceId + "': NPC '" + walk.npc() + "' not found — skipping.");
                        currentIndex++;
                        continue;
                    }
                    final String seqId = currentSequenceId;
                    final int idx = currentIndex;
                    final Runnable continueDialog = walk.waitForArrival()
                            ? continueAfter(player, session, seqId, idx, walk.clickAfterArrival(), walk.waitForPlayer()) : null;
                    try {
                        npcManager.getWalker().walkRoute(walker, walk.route(), walk.endMode(), continueDialog);
                    } catch (final IllegalArgumentException e) {
                        plugin.getLogger().warning("Walk step in '" + currentSequenceId + "': " + e.getMessage() + " — skipping.");
                        currentIndex++;
                        continue;
                    }
                    if (walk.waitForArrival()) {
                        session.setState(ConversationState.IDLE);
                        cancelTypewriter(player.getUniqueId());
                        player.sendActionBar(Component.empty());
                        return;
                    }
                    currentIndex++;
                }
                case WaitForWalkStep waitWalk -> {
                    final NpcData walker = waitWalk.npc().isEmpty() ? speaker : npcManager.getByInternalId(waitWalk.npc()).orElse(null);
                    final String seqId = currentSequenceId;
                    final int idx = currentIndex;
                    final Runnable onArrive = continueAfter(player, session, seqId, idx, waitWalk.clickAfterArrival(), waitWalk.waitForPlayer());
                    final boolean waiting = walker != null && npcManager.getWalker().whenFinished(walker.persistentNpcId(), onArrive);
                    if (waiting) {
                        session.setState(ConversationState.IDLE);
                        cancelTypewriter(player.getUniqueId());
                        player.sendActionBar(Component.empty());
                        return;
                    }
                    // already arrived (the lines took longer than the walk)
                    session.setState(ConversationState.IDLE);
                    onArrive.run();
                    return;
                }
                case LockStep lock -> {
                    final UUID homeId = session.getHomeNpcId();
                    final PlayerProgressStore.PendingLock stored = progressStore.getPendingLock(player, homeId);
                    final boolean sameSpot = stored != null && stored.key().equals(lock.key())
                            && stored.sequenceId().equals(currentSequenceId) && stored.stepIndex() == currentIndex;
                    final String snapshot = sameSpot ? stored.snapshot() : blockType(lock);
                    if (isUnlocked(player, lock, snapshot)) {
                        markUnlocked(player, lock, homeId);
                        currentIndex++;
                        continue;
                    }
                    progressStore.setPendingLock(player, homeId, new PlayerProgressStore.PendingLock(lock.key(), currentSequenceId,
                            currentIndex, session.getSequenceIndex(), session.getNpcId(), session.isDiverted(), snapshot));
                    session.setState(ConversationState.WAITING_FOR_UNLOCK);
                    cancelTypewriter(player.getUniqueId());
                    player.sendActionBar(Component.empty());
                    if (!sameSpot) {
                        sendLockHint(player, session, lock);
                    }
                    return;
                }
                case OculusActionStep action -> {
                    // Only Oculus NPCs can do it: here it counts as "not possible".
                    if (action.failed().isEmpty()) {
                        currentIndex++;
                    } else {
                        session.setDiverted(true);
                        currentSequenceId = action.failed();
                        currentIndex = 0;
                    }
                }
                case SetFlagStep flag -> {
                    progressStore.setFlag(player, flag.flag(), flag.value());
                    currentIndex++;
                }
                case RunConsoleCommandStep ignored -> {
                    StepExecutor.execute(step, player, speaker, plugin);
                    currentIndex++;
                }
                case RunPlayerCommandStep ignored -> {
                    StepExecutor.execute(step, player, speaker, plugin);
                    currentIndex++;
                }
                default -> currentIndex++;
            }
        }

        plugin.getLogger().warning("Dialog walk for " + player.getName() + " ran " + MAX_STEPS_PER_WALK
                + " instant steps without anything to wait on (sequence loop without a message/wait?) — stopping.");
        stopConversation(player);
    }

    private NpcData speakerOf(final ConversationSession session) {
        return npcManager.get(session.getNpcId())
                .or(() -> npcManager.get(session.getHomeNpcId()))
                .orElse(null);
    }

    public boolean evaluate(final ConditionStep condition, final Player player) {
        return switch (condition.conditionType()) {
            case PERMISSION -> player.hasPermission(condition.value());
            case FLAG -> progressStore.hasFlag(player, condition.value());
            case ITEM -> {
                final Material material = Material.matchMaterial(condition.value());
                yield material != null && player.getInventory().contains(material, condition.amount());
            }
        };
    }

    /**
     * The current top-level entry of the home NPC finished. Saves progress and
     * either parks the session until the next click (returns null) or, for LOOP,
     * returns the sequence id the walker should continue with.
     */
    private String finishSequence(final Player player, final ConversationSession session) {
        final Optional<NpcData> maybeHome = npcManager.get(session.getHomeNpcId());
        if (maybeHome.isEmpty()) {
            stopConversation(player);
            return null;
        }
        final NpcData home = maybeHome.get();
        final List<String> ids = home.dialogSequenceIds();
        final int nextIndex = session.getSequenceIndex() + 1;

        player.sendActionBar(Component.empty());
        cancelTypewriter(player.getUniqueId());
        cancelScheduledTask(player.getUniqueId());
        session.setDiverted(false);
        session.clearPendingChoice();
        session.setNpcId(session.getHomeNpcId());
        session.setMessageIndex(0);

        if (ids.isEmpty()) {
            stopConversation(player);
            return null;
        }

        if (nextIndex < ids.size()) {
            parkAt(player, session, home, nextIndex);
            return null;
        }

        switch (home.conversationEndMode()) {
            case RESET -> parkAt(player, session, home, 0);
            case STAY_LAST -> parkAt(player, session, home, ids.size() - 1);
            case LOOP -> {
                session.setSequenceIndex(0);
                session.setState(ConversationState.IDLE);
                saveProgress(player, session, home, 0);
                return ids.get(0);
            }
        }
        return null;
    }

    private void parkAt(final Player player, final ConversationSession session, final NpcData home, final int index) {
        session.setSequenceIndex(index);
        session.setState(ConversationState.SEQUENCE_COMPLETE);
        saveProgress(player, session, home, index);
    }

    /** Saves the owner's progress — and, for a shared talk, that of every participant online. */
    private void saveProgress(final Player player, final ConversationSession session, final NpcData home, final int index) {
        progressStore.setProgress(player, home.persistentNpcId(), index);
        if (!session.isShared()) {
            return;
        }
        for (final UUID id : session.getParticipants()) {
            final Player other = plugin.getServer().getPlayer(id);
            if (other != null && other != player) {
                progressStore.setProgress(other, home.persistentNpcId(), index);
            }
        }
    }

    // ------------------------------------------------------------------ messages

    /** A line of the NPC waits for a click like its messages; one of the player goes on by itself. */
    private void play(final Player player, final NpcData speaker, final ConversationSession session, final String sequenceId,
                      final int index, final SpokenStep spoken) {
        final boolean byPlayer = !spoken.playerName().isEmpty();
        playMessage(player, speaker, session, sequenceId, index, spoken.line(), byPlayer,
                byPlayer ? Component.text(spoken.playerName()) : speaker.displayName());
    }

    /** The last message before a step: lines that aren't messages sound and are shown like it. */
    private MessageStep styleBefore(final ConversationSession session, final String sequenceId, final int index) {
        final List<SequenceStep> steps = sequence(session, sequenceId).map(DialogSequence::runtimeSteps).orElse(List.of());
        for (int i = Math.min(index, steps.size()) - 1; i >= 0; i--) {
            if (steps.get(i) instanceof MessageStep message) {
                return message;
            }
        }
        return MessageStep.createDefault(Component.empty());
    }

    private static SpokenStep spoken(final OculusLineStep line, final Player player, final MessageStep style) {
        final String text = TagText.strip(line.text());
        final Duration typing = Duration.ofMillis(Math.max(MIN_TYPING_MILLIS, text.length() * TYPING_MILLIS));
        final MessageStep message = new MessageStep(Component.text(text), line.player() ? "none" : style.voiceId(), typing,
                line.player() ? PLAYER_LINE_SHOWN : style.displayDuration(), style.visibility(), style.radius(), style.advanceMode(),
                line.player() ? Duration.ZERO : style.delayAfter(), style.clickBehavior(), line.gesture());
        return new SpokenStep(message, line.player() ? player.getName() : "");
    }

    private void playMessage(final Player player, final NpcData speaker, final ConversationSession session,
                             final String sequenceId, final int index, final MessageStep original, final boolean walkLine,
                             final Component speakerName) {
        session.setState(ConversationState.TYPING);
        session.setTypingStartedAt(Instant.now());
        session.setManualReveal(false);
        faceIfEnabled(speaker.persistentNpcId(), player);

        // Lines said while walking always run on by themselves — nobody has to chase the NPC to click it.
        final MessageStep message = walkLine
                ? new MessageStep(original.component(), original.voiceId(), original.typingDuration(), original.displayDuration(),
                        original.visibility(), original.radius(), AdvanceMode.AUTO, original.delayAfter(), original.clickBehavior(), original.gesture())
                : original;
        final boolean isSelf = message.visibility() == Visibility.SELF;
        if (!walkLine) {
            session.setShared(!isSelf); // a public line lets other players carry the talk on
        }
        final MessageStep resolved = message.withComponent(Placeholders.apply(message.component(), player, speaker));

        final Runnable onComplete = () -> {
            final ConversationSession current = sessions.get(player.getUniqueId());
            if (current != session || current.isPaused()) {
                return;
            }
            // The typewriter stays registered: it holds the finished line until cancelTypewriter hides it.
            if (original.gesture().isEmpty()) {
                perform(speaker.persistentNpcId(), "");
            }

            final boolean persistUntilClick = !walkLine && (isSelf || current.isManualReveal());
            current.setManualReveal(false);

            if (persistUntilClick) {
                current.setState(ConversationState.WAITING_FOR_CLICK);
                return;
            }
            current.setState(ConversationState.AUTO_WAITING);
            scheduleAutoAdvance(player, current, sequenceId, index, message);
        };

        // While the player speaks (a "walking line" by somebody else) the NPC listens.
        final boolean npcTalks = speakerName.equals(speaker.displayName());
        listenNow(speaker.persistentNpcId(), player);
        perform(speaker.persistentNpcId(), !original.gesture().isEmpty() ? original.gesture() : npcTalks ? TALK_GESTURE : "");

        final Location origin = locationOf(speaker);
        final TypewriterTask typewriterTask = new TypewriterTask(plugin, voiceManager, player, resolved,
                speakerName, origin, false, onComplete);
        cancelTypewriter(player.getUniqueId());
        activeTypewriters.put(player.getUniqueId(), typewriterTask);
        typewriterTask.start();
    }

    /**
     * Shows a line outside of a conversation of StormCore: types it, holds it for its display time, then its delay.
     *
     * @return stops it and hides the line; {@code onEnd} isn't called then
     */
    public Runnable playAside(final Player player, final Component speakerName, final Location origin, final MessageStep message,
                              final Runnable onEnd) {
        final BukkitTask[] pause = new BukkitTask[1];
        final TypewriterTask[] line = new TypewriterTask[1];
        line[0] = new TypewriterTask(plugin, voiceManager, player, message, speakerName, origin, false, () ->
                pause[0] = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    line[0].cancel();
                    pause[0] = plugin.getServer().getScheduler().runTaskLater(plugin, onEnd,
                            Math.max(1L, message.delayAfter().toMillis() / MILLIS_PER_TICK));
                }, Math.max(1L, message.displayDuration().toMillis() / MILLIS_PER_TICK)));
        line[0].start();
        return () -> {
            line[0].cancel();
            if (pause[0] != null) {
                pause[0].cancel();
            }
        };
    }

    private Location locationOf(final NpcData npc) {
        return npcManager.getLiveEntity(npc.persistentNpcId())
                .map(Entity::getLocation)
                .orElseGet(() -> new Location(plugin.getServer().getWorld(npc.worldName()), npc.x(), npc.y(), npc.z()));
    }

    private void scheduleAutoAdvance(final Player player, final ConversationSession session,
                                     final String sequenceId, final int index, final MessageStep message) {
        final long displayTicks = Math.max(1L, message.displayDuration().toMillis() / MILLIS_PER_TICK);
        final BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            scheduledTasks.remove(player.getUniqueId());
            if (sessions.get(player.getUniqueId()) != session || session.isPaused()
                    || session.getState() != ConversationState.AUTO_WAITING) {
                return;
            }
            // displayDuration elapsed for a non-SELF message — hide the text regardless of AdvanceMode.
            cancelTypewriter(player.getUniqueId());
            player.sendActionBar(Component.empty());
            if (message.advanceMode() == AdvanceMode.AUTO) {
                proceedAfterAuto(player, session, sequenceId, index, message);
            } else {
                session.setState(ConversationState.WAITING_FOR_CLICK);
            }
        }, displayTicks);
        scheduledTasks.put(player.getUniqueId(), task);
    }

    private void proceedAfterAuto(final Player player, final ConversationSession session,
                                  final String sequenceId, final int index, final MessageStep message) {
        if (message.delayAfter().isZero()) {
            session.setState(ConversationState.IDLE);
            runFrom(player, session, sequenceId, index + 1);
            return;
        }
        session.setState(ConversationState.IDLE);
        final long delayTicks = Math.max(1L, message.delayAfter().toMillis() / MILLIS_PER_TICK);
        final BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            scheduledTasks.remove(player.getUniqueId());
            if (sessions.get(player.getUniqueId()) != session || session.isPaused() || !player.isOnline()) {
                return;
            }
            runFrom(player, session, sequenceId, index + 1);
        }, delayTicks);
        scheduledTasks.put(player.getUniqueId(), task);
    }

    private void scheduleWait(final Player player, final ConversationSession session, final String sequenceId,
                              final int index, final WaitStep wait) {
        session.setState(ConversationState.IDLE);
        final long ticks = Math.max(1L, wait.millis() / MILLIS_PER_TICK);
        final BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            scheduledTasks.remove(player.getUniqueId());
            if (sessions.get(player.getUniqueId()) != session || session.isPaused() || !player.isOnline()) {
                return;
            }
            runFrom(player, session, sequenceId, index + 1);
        }, ticks);
        scheduledTasks.put(player.getUniqueId(), task);
    }

    // ------------------------------------------------------------------ choices

    private static String newToken() {
        final byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private void sendChoiceMenu(final Player player, final ConversationSession session) {
        final ChoiceStep choice = session.getPendingChoice();
        final String token = session.getChoiceToken();
        if (choice == null || token == null) {
            return;
        }
        final NpcData speaker = speakerOf(session);
        player.sendMessage(Component.empty());
        if (!choice.prompt().isBlank()) {
            final Component prompt = ColorUtil.colorize(Placeholders.apply(choice.prompt(), player, speaker));
            player.sendMessage(speaker == null ? prompt : speaker.displayName().append(Lang.text(": ")).append(prompt));
        }
        for (int i = 0; i < choice.options().size(); i++) {
            final ChoiceStep.Option option = choice.options().get(i);
            final Component label = ColorUtil.colorize(Placeholders.apply(option.label(), player, speaker));
            player.sendMessage(Lang.text(" [" + (i + 1) + "] ").color(NamedTextColor.GOLD)
                    .append(label)
                    .hoverEvent(HoverEvent.showText(Lang.text("Click to answer").color(NamedTextColor.GRAY)))
                    .clickEvent(ClickEvent.runCommand("/stormdialog choose " + token + " " + (i + 1))));
        }
    }

    /**
     * Called by {@code /stormdialog choose <token> <n>} (the clickable chat answers).
     * The token is random per shown menu, so stale or forged clicks do nothing.
     */
    public void choose(final Player chooser, final String token, final int oneBasedIndex) {
        ConversationSession session = sessions.get(chooser.getUniqueId());
        Player player = chooser;
        if (session == null || !token.equals(session.getChoiceToken())) {
            // A participant answering a shared conversation: it goes on for its owner.
            session = sessions.values().stream()
                    .filter(s -> s.isShared() && token.equals(s.getChoiceToken()) && s.hasParticipant(chooser.getUniqueId()))
                    .findFirst().orElse(null);
            player = session == null ? null : plugin.getServer().getPlayer(session.getPlayerId());
            if (player == null) {
                return;
            }
        }
        if (session.isPaused() || session.getState() != ConversationState.WAITING_FOR_CHOICE
                || session.getPendingChoice() == null || !token.equals(session.getChoiceToken())) {
            return;
        }
        final ChoiceStep choice = session.getPendingChoice();
        final int index = oneBasedIndex - 1;
        if (index < 0 || index >= choice.options().size()) {
            return;
        }
        final ChoiceStep.Option option = choice.options().get(index);
        session.clearPendingChoice();
        session.touch();
        session.setState(ConversationState.IDLE);
        final Component label = ColorUtil.colorize(Placeholders.apply(option.label(), chooser, speakerOf(session)));
        final Component answer = Lang.text("» ").color(NamedTextColor.DARK_GRAY).append(label.color(NamedTextColor.GRAY));
        player.sendMessage(answer);
        if (chooser != player) {
            chooser.sendMessage(answer);
        }

        // An Oculus action can't be done by this NPC, so the answer leads where a failed action does.
        final String target = option.action().isEmpty() ? option.sequenceId() : option.failed();
        final int next = option.back() ? session.getMessageIndex() : session.getMessageIndex() + 1;
        final JumpStep jump = target.isEmpty() ? new JumpStep(session.getSequenceId(), next, false) : new JumpStep(target, 0, true);

        final MessageStep style = styleBefore(session, session.getSequenceId(), session.getMessageIndex());
        final List<SequenceStep> aside = new ArrayList<>();
        final String words = !option.says().isEmpty() ? option.says()
                : PlainTextComponentSerializer.plainText().serialize(label).replace("[", "[[");
        if (!option.silent() && !TagText.strip(words).isBlank()) {
            aside.add(spoken(new OculusLineStep(words, "", "", true), chooser, style));
        }
        option.reply().stream().filter(line -> !TagText.strip(line.text()).isBlank())
                .forEach(line -> aside.add(spoken(line, chooser, style)));
        aside.add(jump);
        session.setAside(new DialogSequence(ASIDE, ASIDE, aside));
        runFrom(player, session, ASIDE, 0);
    }

    // ------------------------------------------------------------------ animated bodies

    /** Who talks to an NPC, as its animated body knows it. */
    private record Listener(UUID npcId, UUID playerId) {
    }

    private void perform(final UUID npcId, final String gesture) {
        if (npcManager.getBodies() != null) {
            npcManager.getBodies().perform(npcId, gesture);
        }
    }

    private void listenNow(final UUID npcId, final Player player) {
        if (npcManager.getBodies() != null) {
            listeners.add(new Listener(npcId, player.getUniqueId()));
            npcManager.getBodies().listen(npcId, player);
        }
    }

    /** Tells the bodies who began and who stopped talking; a talk can end in many ways. */
    private void updateListeners() {
        final NpcBodies bodies = npcManager.getBodies();
        if (bodies == null) {
            return;
        }
        final Set<Listener> now = new HashSet<>();
        for (final ConversationSession session : sessions.values()) {
            final Player player = plugin.getServer().getPlayer(session.getPlayerId());
            if (player != null && !session.isPaused() && session.getState() != ConversationState.SEQUENCE_COMPLETE) {
                now.add(new Listener(session.getNpcId(), session.getPlayerId()));
                bodies.listen(session.getNpcId(), player); // also a body that was made a moment ago
            }
        }
        for (final Listener old : listeners) {
            final Player player = plugin.getServer().getPlayer(old.playerId());
            if (!now.contains(old) && player != null) {
                bodies.dismiss(old.npcId(), player);
            }
        }
        listeners.clear();
        listeners.addAll(now);
    }

    // ------------------------------------------------------------------ facing

    private void faceIfEnabled(final UUID npcId, final Player player) {
        npcManager.get(npcId).ifPresent(npc -> {
            if (npcManager.isLookAtPlayer(npc, conversationConfig.isLookAtPlayerDefault())) {
                npcManager.faceTowards(npcId, player);
            }
        });
    }

    /** Puts NPCs back to their stored rotation once nobody is talking to them anymore. */
    private void releaseFacing(final ConversationSession ended) {
        for (final UUID npcId : List.of(ended.getHomeNpcId(), ended.getNpcId())) {
            final boolean stillTalking = sessions.values().stream()
                    .anyMatch(s -> s != ended && !s.isPaused() && s.involves(npcId));
            if (!stillTalking) {
                npcManager.resetFacing(npcId);
            }
        }
    }

    // ------------------------------------------------------------------ housekeeping

    private void cancelTypewriter(final UUID playerId) {
        final TypewriterTask task = activeTypewriters.remove(playerId);
        if (task != null) {
            task.cancel();
        }
    }

    private void cancelScheduledTask(final UUID playerId) {
        final BukkitTask task = scheduledTasks.remove(playerId);
        if (task != null) {
            task.cancel();
        }
    }

    private void expireStaleSessions() {
        sessions.entrySet().removeIf(entry -> {
            final ConversationSession session = entry.getValue();
            final boolean expired = session.isPaused()
                    && Duration.between(session.getLastInteractionTime(), Instant.now()).compareTo(EXPIRY) > 0;
            if (expired) {
                cancelTypewriter(entry.getKey());
                cancelScheduledTask(entry.getKey());
            }
            return expired;
        });
    }

    /**
     * Every few ticks: ends conversations whose player walked out of range (of
     * both the home NPC and the current speaker) or changed world, and keeps
     * talking NPCs turned towards their player.
     */
    private void tickActiveSessions() {
        updateListeners();
        for (final Map.Entry<UUID, ConversationSession> entry : List.copyOf(sessions.entrySet())) {
            final ConversationSession session = entry.getValue();
            if (session.isPaused()) {
                continue;
            }
            final Player player = plugin.getServer().getPlayer(entry.getKey());
            if (player == null) {
                continue;
            }
            // While an NPC of the talk walks a route it may leave the talk radius — that doesn't end the talk.
            final boolean walking = npcManager.getWalker().isMoving(session.getHomeNpcId())
                    || npcManager.getWalker().isMoving(session.getNpcId());
            final boolean inRange = isWithinRange(player, session.getHomeNpcId()) || isWithinRange(player, session.getNpcId());
            if (session.isHoldForPlayer()) {
                // After a walk the talk waits for a player who fell behind instead of ending.
                if (inRange && session.isContinueWhenCaughtUp() && session.getState() == ConversationState.IDLE) {
                    session.clearHold();
                    runFrom(player, session, session.getSequenceId(), session.getMessageIndex() + 1);
                }
                continue;
            }
            if (!walking && !inRange) {
                if (!park(player, session) && !handOver(player, session)) {
                    stopConversation(player);
                }
                continue;
            }
            faceIfEnabled(session.getNpcId(), player);
            if (session.getState() == ConversationState.WAITING_FOR_UNLOCK) {
                tryUnlock(player, session);
            }
        }
    }

    // ------------------------------------------------------------------ locks

    /** Rebuilds a conversation parked at a closed lock (the player walked away and came back). */
    private boolean resumeAtLock(final Player player, final NpcData npc, final PlayerProgressStore.PendingLock pending) {
        final Optional<DialogSequence> sequence = dialogLibrary.get(pending.sequenceId());
        final List<SequenceStep> steps = sequence.map(DialogSequence::runtimeSteps).orElse(List.of());
        if (pending.stepIndex() < 0 || pending.stepIndex() >= steps.size()
                || !(steps.get(pending.stepIndex()) instanceof LockStep lock) || !lock.key().equals(pending.key())) {
            progressStore.clearPendingLock(player, npc.persistentNpcId()); // dialog was edited — forget the spot
            return false;
        }
        leaveConversation(player);
        cancelPreview(player.getUniqueId());
        final ConversationSession session = new ConversationSession(player.getUniqueId(), npc.persistentNpcId(),
                pending.sequenceId(), pending.sequenceIndex());
        session.setMessageIndex(pending.stepIndex());
        session.setNpcId(npcManager.get(pending.speakerId()).isPresent() ? pending.speakerId() : npc.persistentNpcId());
        session.setDiverted(pending.diverted());
        session.setState(ConversationState.WAITING_FOR_UNLOCK);
        sessions.put(player.getUniqueId(), session);
        faceIfEnabled(session.getNpcId(), player);
        if (!tryUnlock(player, session)) {
            sendLockHint(player, session, lock);
        }
        return true;
    }

    /** If the session's lock is open now, continues the dialog after it. */
    private boolean tryUnlock(final Player player, final ConversationSession session) {
        if (session.isPaused() || session.getState() != ConversationState.WAITING_FOR_UNLOCK
                || !(currentStep(session).orElse(null) instanceof LockStep lock)) {
            return false;
        }
        final PlayerProgressStore.PendingLock pending = progressStore.getPendingLock(player, session.getHomeNpcId());
        final String snapshot = pending != null && pending.key().equals(lock.key()) ? pending.snapshot() : blockType(lock);
        if (!isUnlocked(player, lock, snapshot)) {
            return false;
        }
        markUnlocked(player, lock, session.getHomeNpcId());
        session.touch();
        session.setState(ConversationState.IDLE);
        runFrom(player, session, session.getSequenceId(), session.getMessageIndex() + 1);
        return true;
    }

    public boolean isUnlocked(final Player player, final LockStep lock, final String snapshot) {
        if (progressStore.hasFlag(player, lock.flag())) {
            return true;
        }
        if (lock.trigger() != LockStep.Trigger.BLOCK || !lock.hasBlock()) {
            return false;
        }
        final String now = blockType(lock);
        if (now.isEmpty()) {
            return false; // world or chunk not loaded — can't tell, stay locked
        }
        return lock.material().isEmpty() ? !snapshot.isEmpty() && !now.equals(snapshot) : now.equals(lock.material());
    }

    /** Block type at the lock's position, "" if unknown. Never loads a chunk. */
    public String blockType(final LockStep lock) {
        if (lock.trigger() != LockStep.Trigger.BLOCK || !lock.hasBlock()) {
            return "";
        }
        final World world = plugin.getServer().getWorld(lock.world());
        if (world == null || !world.isChunkLoaded(lock.x() >> 4, lock.z() >> 4)) {
            return "";
        }
        return world.getBlockAt(lock.x(), lock.y(), lock.z()).getType().name();
    }

    public void markUnlocked(final Player player, final LockStep lock, final UUID homeNpcId) {
        progressStore.setFlag(player, lock.flag(), true);
        progressStore.clearPendingLock(player, homeNpcId);
    }

    private void sendLockHint(final Player player, final ConversationSession session, final LockStep lock) {
        if (lock.hint().isBlank()) {
            return;
        }
        final NpcData speaker = speakerOf(session);
        final Component hint = ColorUtil.colorize(Placeholders.apply(lock.hint(), player, speaker));
        player.sendMessage(speaker == null ? hint : speaker.displayName().append(Lang.text(": ")).append(hint));
    }

    /**
     * {@code /storm unlock <key> [players]}: opens the lock for these players (it stays open
     * for them — a later lock with this key passes at once). Players waiting at it continue now.
     * With no players given: everyone online currently stuck at this lock.
     */
    public int unlock(final String key, final java.util.Collection<? extends Player> targets) {
        final java.util.Collection<? extends Player> players = targets != null ? targets
                : plugin.getServer().getOnlinePlayers().stream().filter(p -> progressStore.getPendingLockKeys(p).contains(key)).toList();
        for (final Player player : players) {
            progressStore.setFlag(player, LockStep.FLAG_PREFIX + key, true);
            final ConversationSession session = sessions.get(player.getUniqueId());
            if (session != null) {
                tryUnlock(player, session);
            }
        }
        return players.size();
    }

    private boolean isWithinRange(final Player player, final UUID npcId) {
        final Optional<NpcData> npc = npcManager.get(npcId);
        if (npc.isEmpty()) {
            return false;
        }
        final Optional<Entity> live = npcManager.getLiveEntity(npcId);
        final Location npcLocation;
        if (live.isPresent()) {
            npcLocation = live.get().getLocation();
        } else {
            final World world = plugin.getServer().getWorld(npc.get().worldName());
            if (world == null) {
                return false;
            }
            npcLocation = new Location(world, npc.get().x(), npc.get().y(), npc.get().z());
        }
        if (!player.getWorld().equals(npcLocation.getWorld())) {
            return false; // distanceSquared() across worlds throws — and a different world is "out of range" anyway
        }
        final double radius = npc.get().interactionRadius();
        return player.getLocation().distanceSquared(npcLocation) <= radius * radius;
    }

    // ------------------------------------------------------------------ previews

    public void previewStep(final Player player, final DialogSequence sequence, final int index) {
        if (index < 0 || index >= sequence.steps().size() || !(sequence.steps().get(index) instanceof MessageStep message)) {
            return;
        }
        stopConversation(player);
        final int generation = nextPreviewGeneration(player.getUniqueId());
        playPreviewMessage(player, sequence, message, generation, () -> schedulePreview(player, generation, () -> {
            final TypewriterTask shown = previewTypewriters.remove(player.getUniqueId());
            if (shown != null) {
                shown.cancel(); // display time over — hide the held line
            }
        }, Math.max(1L, message.displayDuration().toMillis() / MILLIS_PER_TICK)));
    }

    public void previewSequence(final Player player, final DialogSequence sequence) {
        stopConversation(player);
        final int generation = nextPreviewGeneration(player.getUniqueId());
        previewFrom(player, sequence, 0, generation, 0);
    }

    /** Preview paces itself with each message's own displayDuration; branches/choices are not followed. */
    private void previewFrom(final Player player, final DialogSequence sequence, final int index, final int generation, final int depth) {
        final List<SequenceStep> previewSteps = sequence.runtimeSteps();
        if (!isCurrentPreview(player, generation)) {
            return;
        }
        if (index >= previewSteps.size() || depth > MAX_STEPS_PER_WALK * 4) {
            return;
        }
        final SequenceStep raw = previewSteps.get(index);
        final SequenceStep step = switch (raw) {
            case WalkLineStep line -> line.line();
            case OculusLineStep line -> MessageStep.createDefault(Component.text(TagText.strip(line.text())));
            default -> raw;
        };
        if (step instanceof MessageStep message) {
            playPreviewMessage(player, sequence, message, generation, () -> {
                final long displayTicks = Math.max(1L, message.displayDuration().toMillis() / MILLIS_PER_TICK);
                schedulePreview(player, generation, () -> {
                    final TypewriterTask shown = previewTypewriters.remove(player.getUniqueId());
                    if (shown != null) {
                        shown.cancel(); // display time over — hide the held line
                    }
                    previewFrom(player, sequence, index + 1, generation, depth + 1);
                }, displayTicks);
            });
        } else if (step instanceof WaitStep wait) {
            schedulePreview(player, generation, () -> previewFrom(player, sequence, index + 1, generation, depth + 1),
                    Math.max(1L, wait.millis() / MILLIS_PER_TICK));
        } else {
            previewFrom(player, sequence, index + 1, generation, depth + 1);
        }
    }

    private void playPreviewMessage(final Player player, final DialogSequence sequence, final MessageStep message,
                                    final int generation, final Runnable onComplete) {
        final TypewriterTask previous = previewTypewriters.remove(player.getUniqueId());
        if (previous != null) {
            previous.cancel();
        }
        final MessageStep resolved = message.withComponent(Placeholders.apply(message.component(), player, null));
        final TypewriterTask task = new TypewriterTask(plugin, voiceManager, player, resolved,
                Lang.text(sequence.displayName()), player.getLocation(), true, () -> {
            if (isCurrentPreview(player, generation)) {
                onComplete.run(); // the typewriter stays registered, holding the line until the next one replaces it
            }
        });
        previewTypewriters.put(player.getUniqueId(), task);
        task.start();
    }

    private void schedulePreview(final Player player, final int generation, final Runnable action, final long ticks) {
        final BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            previewTasks.remove(player.getUniqueId());
            if (isCurrentPreview(player, generation)) {
                action.run();
            }
        }, ticks);
        final BukkitTask old = previewTasks.put(player.getUniqueId(), task);
        if (old != null) {
            old.cancel();
        }
    }

    private int nextPreviewGeneration(final UUID playerId) {
        cancelPreview(playerId);
        return previewGeneration.merge(playerId, 1, Integer::sum);
    }

    private boolean isCurrentPreview(final Player player, final int generation) {
        return player.isOnline() && previewGeneration.getOrDefault(player.getUniqueId(), -1) == generation;
    }

    private void cancelPreview(final UUID playerId) {
        previewGeneration.computeIfPresent(playerId, (id, gen) -> gen + 1);
        final TypewriterTask typewriter = previewTypewriters.remove(playerId);
        if (typewriter != null) {
            typewriter.cancel();
        }
        final BukkitTask task = previewTasks.remove(playerId);
        if (task != null) {
            task.cancel();
        }
    }

    public void shutdown() {
        for (final BukkitTask timer : timers) {
            timer.cancel();
        }
        timers.clear();
        for (final TypewriterTask task : activeTypewriters.values()) {
            task.cancel();
        }
        for (final BukkitTask task : scheduledTasks.values()) {
            task.cancel();
        }
        for (final TypewriterTask task : previewTypewriters.values()) {
            task.cancel();
        }
        for (final BukkitTask task : previewTasks.values()) {
            task.cancel();
        }
        activeTypewriters.clear();
        scheduledTasks.clear();
        previewTypewriters.clear();
        previewTasks.clear();
        previewGeneration.clear();
        sessions.clear();
        parked.clear();
        lastClick.clear();
    }
}
