package me.stormgrizli.stormcoreplugin.oculus;

import derti.oculus.api.NpcLine;
import derti.oculus.api.NpcSession;
import derti.oculus.api.OculusNpcApi;
import me.stormgrizli.stormcoreplugin.dialog.ColorUtil;
import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.Placeholders;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore.PendingLock;
import me.stormgrizli.stormcoreplugin.dialog.npc.ConversationSession.ConversationState;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.ConditionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.LockStep;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusActionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusLineStep;
import me.stormgrizli.stormcoreplugin.dialog.step.RunConsoleCommandStep;
import me.stormgrizli.stormcoreplugin.dialog.step.RunPlayerCommandStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SetFlagStep;
import me.stormgrizli.stormcoreplugin.dialog.step.StartSequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.StepExecutor;
import me.stormgrizli.stormcoreplugin.dialog.step.TargetNpcSequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WaitForWalkStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WaitStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkLineStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One player's talk with one Oculus NPC: walks the steps of a dialog and hands lines, answers
 * and actions to the Oculus session. Clicks, skipping and the camera are Oculus' business.
 * <p>
 * One talk plays one dialog of the NPC's list; the next click on the NPC plays the next one.
 * <p>
 * Nobody can walk while the camera holds the player. So for a Walk step the session is closed and the talk is
 * "away": the NPC walks, says its walking lines on the action bar, and a new session goes on where it arrived.
 * Once the session is closed Oculus calls nothing back, so a talk simply stops where it is and
 * the same dialog starts over next time.
 */
final class OculusTalk {

    private static final int MAX_STEPS_PER_WALK = 64;
    private static final long MILLIS_PER_TICK = 50L;

    /** As near as Oculus wants a player to be. */
    private static final double NEAR = 6.0;
    private static final long NEAR_CHECK_TICKS = 5L;
    /** How long the NPC stands at the end of a walk before it goes on patrolling. */
    private static final long EXPECTED_MILLIS = 5L * 60L * 1000L;

    private final OculusBridge bridge;
    private NpcSession session;
    private final Player player;
    private final String npcId;
    private final String npcName;
    private final UUID progressId;
    /** Position in the NPC's dialog list. */
    private int dialogIndex;
    private boolean away;
    /** The camera shows the player: after an answer or a line of theirs. */
    private boolean onPlayer;
    private long awaySince;
    /** After a walk: what a click on the NPC goes on with, null while it still walks. */
    private Runnable onClick;
    /** Stops the walking line or the wait for the player. */
    private Runnable cancelAway = () -> { };

    OculusTalk(final OculusBridge bridge, final Player player, final String npcId, final String npcName) {
        this.bridge = bridge;
        this.player = player;
        this.npcId = npcId;
        this.npcName = npcName;
        this.progressId = OculusBindings.progressId(npcId);
    }

    void start() {
        final PendingLock pending = bridge.progress.getPendingLock(player, progressId);
        if (pending != null) {
            final List<SequenceStep> steps = bridge.library.get(pending.sequenceId()).map(DialogSequence::runtimeSteps).orElse(List.of());
            if (pending.stepIndex() >= 0 && pending.stepIndex() < steps.size()
                    && steps.get(pending.stepIndex()) instanceof LockStep lock && lock.key().equals(pending.key())) {
                dialogIndex = pending.sequenceIndex();
                walk(pending.sequenceId(), pending.stepIndex());
                return;
            }
            bridge.progress.clearPendingLock(player, progressId); // the dialog was edited
        }
        final List<String> dialogs = bridge.bindings().get(npcId).dialogs();
        dialogIndex = bridge.progress.getProgress(player, progressId);
        if (dialogIndex >= dialogs.size()) {
            dialogIndex = 0;
        }
        walk(dialogs.get(dialogIndex), 0);
    }

    Player player() {
        return player;
    }

    String npcId() {
        return npcId;
    }

    void opened(final NpcSession newSession) {
        session = newSession;
        onPlayer = false;
        away = false;
        onClick = null;
        cancelAway.run();
        cancelAway = () -> { };
    }

    void close() {
        if (away) {
            away = false;
            onClick = null;
            cancelAway.run();
            bridge.forget(this);
        } else {
            session.close();
        }
    }

    // ------------------------------------------------------------------ walking

    /** True between two sessions: the NPC walks or waits for the player. */
    boolean isAway() {
        return away;
    }

    boolean isExpectedBy(final UUID id) {
        return away && progressId.equals(id) && System.currentTimeMillis() - awaySince < EXPECTED_MILLIS;
    }

    /** The player clicked the NPC while the talk is away. */
    void clicked() {
        if (onClick != null) {
            onClick.run();
        }
    }

    /** False if the step can't run: it is skipped then. */
    private boolean startWalk(final WalkStep walk, final String sequenceId, final int next, final List<SequenceStep> steps) {
        final NpcData walker = walk.npc().isEmpty() ? bridge.npcManager.get(progressId).orElse(null)
                : bridge.npcManager.getByInternalId(walk.npc()).orElse(null);
        if (walker == null) {
            bridge.plugin.getLogger().warning("Walk step in '" + sequenceId + "': NPC '" + walk.npc() + "' not found — skipping.");
            return false;
        }
        final boolean lines = next < steps.size() && steps.get(next) instanceof WalkLineStep;
        try {
            // As long as somebody talks to this NPC the walk is only prepared, see NpcWalker.
            bridge.npcManager.getWalker().walkRoute(walker, walk.route(), walk.endMode(),
                    walk.waitForArrival() ? () -> arrived(sequenceId, next, walk.clickAfterArrival(), walk.waitForPlayer()) : null);
        } catch (final IllegalArgumentException e) {
            bridge.plugin.getLogger().warning("Walk step in '" + sequenceId + "': " + e.getMessage() + " — skipping.");
            return false;
        }
        if (lines || walk.waitForArrival()) {
            away = true;
            awaySince = System.currentTimeMillis();
            session.close();
            if (lines) {
                sayWalking(sequenceId, next);
            }
        }
        return true;
    }

    /** The lines of a Walk step, one after another on the action bar. */
    private void sayWalking(final String sequenceId, final int index) {
        if (!away) {
            return;
        }
        final List<SequenceStep> steps = bridge.library.get(sequenceId).map(DialogSequence::runtimeSteps).orElse(List.of());
        switch (index < steps.size() ? steps.get(index) : null) {
            case WalkLineStep line -> {
                final Location from = bridge.npcManager.place(progressId).orElseGet(player::getLocation);
                final MessageStep message = line.line().withComponent(
                        Placeholders.apply(line.line().component(), player, npcName, npcId));
                cancelAway = bridge.conversations.playAside(player, Component.text(npcName), from, message, () -> sayWalking(sequenceId, index + 1));
            }
            case WaitForWalkStep wait -> {
                final UUID walker = wait.npc().isEmpty() ? progressId
                        : bridge.npcManager.getByInternalId(wait.npc()).map(NpcData::persistentNpcId).orElse(progressId);
                final Runnable onArrive = () -> arrived(sequenceId, index + 1, wait.clickAfterArrival(), wait.waitForPlayer());
                if (!bridge.npcManager.getWalker().whenFinished(walker, onArrive)) {
                    onArrive.run(); // the lines took longer than the walk
                }
            }
            case null, default -> arrived(sequenceId, index, false, true);
        }
    }

    /**
     * @param click         go on when the player clicks the NPC; otherwise as soon as they are near
     * @param waitForPlayer false = without the player there the talk is over
     */
    private void arrived(final String sequenceId, final int next, final boolean click, final boolean waitForPlayer) {
        if (!away || !player.isOnline()) {
            return;
        }
        final List<SequenceStep> steps = bridge.library.get(sequenceId).map(DialogSequence::runtimeSteps).orElse(List.of());
        if (next >= steps.size()) {
            finish(); // nothing is left to say
            return;
        }
        final Runnable goOn = () -> {
            if (bridge.open(this)) {
                bridge.guard(this, () -> walk(sequenceId, next));
            }
        };
        if (!waitForPlayer && !isNear()) {
            close();
            return;
        }
        onClick = goOn;
        if (click) {
            return;
        }
        final BukkitTask task = bridge.plugin.getServer().getScheduler().runTaskTimer(bridge.plugin, () -> {
            if (bridge.conversations.getSession(player).filter(s -> s.getState() != ConversationState.SEQUENCE_COMPLETE).isPresent()) {
                close(); // talks to somebody else now
            } else if (isNear()) {
                goOn.run();
            }
        }, 1L, NEAR_CHECK_TICKS);
        cancelAway = task::cancel;
    }

    private boolean isNear() {
        return bridge.npcManager.place(progressId).filter(place -> place.getWorld().equals(player.getWorld())
                && place.distance(player.getLocation()) <= NEAR).isPresent();
    }

    /**
     * Runs steps until one has to wait for Oculus. A command may end the session (a teleport does);
     * the instant steps after it still run, so a dialog ending with "/spawn" counts as finished.
     */
    private void walk(final String startSequence, final int startIndex) {
        String sequenceId = startSequence;
        int index = startIndex;
        for (int guard = 0; guard < MAX_STEPS_PER_WALK; guard++) {
            if (!player.isOnline()) {
                return;
            }
            final DialogSequence sequence = bridge.library.get(sequenceId).orElse(null);
            if (sequence == null) {
                bridge.plugin.getLogger().warning("Dialog sequence '" + sequenceId + "' (Oculus NPC '" + npcId + "') does not exist.");
                session.close();
                return;
            }
            final List<SequenceStep> steps = sequence.runtimeSteps();
            if (index >= steps.size()) {
                sequenceId = finish();
                if (sequenceId == null) {
                    return;
                }
                index = 0;
                continue;
            }
            final String current = sequenceId;
            final int next = index + 1;
            String jump = "";
            switch (steps.get(index)) {
                case OculusLineStep line -> {
                    if (!line.text().isBlank()) {
                        say(line, () -> walk(current, next));
                        return;
                    }
                }
                case MessageStep message -> {
                    if (say(message.component(), message.gesture(), current, next)) {
                        return;
                    }
                }
                case WalkLineStep line -> {
                    if (say(line.line().component(), line.line().gesture(), current, next)) {
                        return;
                    }
                }
                case ChoiceStep choice -> {
                    ask(choice, current, next);
                    return;
                }
                case OculusActionStep action -> {
                    run(action, current, next);
                    return;
                }
                case WaitStep wait -> {
                    bridge.plugin.getServer().getScheduler().runTaskLater(bridge.plugin, () -> {
                        if (session.isOpen()) {
                            walk(current, next);
                        }
                    }, Math.max(1L, wait.millis() / MILLIS_PER_TICK));
                    return;
                }
                case LockStep lock -> {
                    if (!passLock(lock, current, index)) {
                        return;
                    }
                }
                case ConditionStep condition -> jump = bridge.conversations.evaluate(condition, player)
                        ? condition.thenSequenceId() : condition.elseSequenceId();
                case StartSequenceStep start -> jump = start.sequenceId();
                case SetFlagStep flag -> bridge.progress.setFlag(player, flag.flag(), flag.value());
                case RunConsoleCommandStep command -> StepExecutor.execute(command, player, npcName, npcId, bridge.plugin);
                case RunPlayerCommandStep command -> StepExecutor.execute(command, player, npcName, npcId, bridge.plugin);
                case WalkStep walk -> {
                    if (startWalk(walk, current, next, steps) && away) {
                        return;
                    }
                }
                case TargetNpcSequenceStep ignored -> bridge.plugin.getLogger().warning("Dialog '" + current
                        + "': NPC Sequence steps don't work with Oculus NPCs — skipped.");
                default -> { }
            }
            if (jump.isEmpty()) {
                index = next;
            } else {
                sequenceId = jump;
                index = 0;
            }
        }
        bridge.plugin.getLogger().warning("Dialog of Oculus NPC '" + npcId + "' ran " + MAX_STEPS_PER_WALK
                + " instant steps without anything to wait on — stopping.");
        session.close();
    }

    private void say(final OculusLineStep line, final Runnable then) {
        // Tags in the line work; brackets in a nickname or placeholder must not.
        final String text = Placeholders.apply(line.text(), player, npcName, npcId, OculusNpcApi::escape);
        if (line.player()) {
            onPlayer = line.shot().isEmpty();
            session.say(new NpcLine(text, line.shot().isEmpty() ? "player" : line.shot(),
                    line.gesture().isEmpty() ? "stand" : line.gesture(), player.getName()), then);
        } else {
            session.say(new NpcLine(text, shot(line.shot()), blankToNull(line.gesture()), null), then);
        }
    }

    /** "The camera stays" would leave it on the player's face while the NPC talks. */
    private String shot(final String wanted) {
        final boolean turn = wanted.isEmpty() && onPlayer;
        onPlayer = false;
        return turn ? "npc" : blankToNull(wanted);
    }

    private void sayAll(final List<OculusLineStep> lines, final Runnable then) {
        if (lines.isEmpty()) {
            then.run();
        } else {
            say(lines.getFirst(), () -> sayAll(lines.subList(1, lines.size()), then));
        }
    }

    /** An ordinary message: colors, voice and timing are dropped. False if there is nothing to say. */
    private boolean say(final Component component, final String gesture, final String sequenceId, final int next) {
        final String text = plain(component);
        if (text.isBlank()) {
            return false;
        }
        session.say(new NpcLine(OculusNpcApi.escape(text), shot(""), blankToNull(gesture), null), () -> walk(sequenceId, next));
        return true;
    }

    private void ask(final ChoiceStep choice, final String sequenceId, final int next) {
        List<ChoiceStep.Option> options = choice.options();
        if (options.size() > NpcSession.MAX_OPTIONS) {
            bridge.plugin.getLogger().warning("Dialog '" + sequenceId + "': only " + NpcSession.MAX_OPTIONS + " answers fit, the rest is left out.");
            options = options.subList(0, NpcSession.MAX_OPTIONS);
        }
        final List<ChoiceStep.Option> shown = options;
        final String prompt = choice.prompt().isBlank() ? null : OculusNpcApi.escape(plain(ColorUtil.colorize(choice.prompt())));
        session.ask(prompt, shown.stream().map(o -> plain(ColorUtil.colorize(o.label()))).toList(), picked -> {
            final ChoiceStep.Option option = shown.get(picked);
            onPlayer = true;
            final List<OculusLineStep> lines = new ArrayList<>();
            if (!option.silent()) {
                lines.add(new OculusLineStep(option.says().isEmpty() ? OculusNpcApi.escape(plain(ColorUtil.colorize(option.label())))
                        : option.says(), "", "", true));
            }
            lines.addAll(option.reply());
            lines.removeIf(line -> line.text().isBlank());
            final int after = option.back() ? next - 1 : next;
            sayAll(lines, () -> {
                if (option.action().isEmpty()) {
                    go(option.sequenceId(), sequenceId, after);
                } else {
                    run(option.toAction(), sequenceId, after);
                }
            });
        });
    }

    private void run(final OculusActionStep action, final String sequenceId, final int next) {
        session.run(action.action(), result -> go(switch (result) {
            case SUCCESS -> action.success();
            case FAILED -> action.failed();
            case CANCELLED -> action.cancelled();
        }, sequenceId, next));
    }

    /** Jumps to {@code target}, or with a blank one goes on in the current dialog. */
    private void go(final String target, final String sequenceId, final int next) {
        if (target.isEmpty()) {
            walk(sequenceId, next);
        } else {
            walk(target, 0);
        }
    }

    /** True if the lock is open. Otherwise the spot is saved, the hint is said and the talk ends. */
    private boolean passLock(final LockStep lock, final String sequenceId, final int index) {
        final PendingLock stored = bridge.progress.getPendingLock(player, progressId);
        final boolean sameSpot = stored != null && stored.key().equals(lock.key())
                && stored.sequenceId().equals(sequenceId) && stored.stepIndex() == index;
        final String snapshot = sameSpot ? stored.snapshot() : bridge.conversations.blockType(lock);
        if (bridge.conversations.isUnlocked(player, lock, snapshot)) {
            bridge.conversations.markUnlocked(player, lock, progressId);
            return true;
        }
        bridge.progress.setPendingLock(player, progressId,
                new PendingLock(lock.key(), sequenceId, index, dialogIndex, progressId, false, snapshot));
        final String hint = lock.hint().isBlank() ? "" : plain(ColorUtil.colorize(lock.hint()));
        if (hint.isBlank()) {
            session.close();
        } else {
            session.say(new NpcLine(OculusNpcApi.escape(hint), shot(""), null, null), session::close);
        }
        return false;
    }

    /** The dialog is over: saves progress. Returns the dialog to go on with at once (LOOP), else closes the talk. */
    private String finish() {
        final OculusBindings.Binding binding = bridge.bindings().get(npcId);
        final int count = binding.dialogs().size();
        final boolean last = dialogIndex + 1 >= count;
        if (count > 0) {
            dialogIndex = !last ? dialogIndex + 1 : switch (binding.endMode()) {
                case RESET, LOOP -> 0;
                case STAY_LAST -> count - 1;
            };
            bridge.progress.setProgress(player, progressId, dialogIndex);
            if (last && binding.endMode() == ConversationEndMode.LOOP && session.isOpen()) {
                return binding.dialogs().getFirst();
            }
        }
        close();
        return null;
    }

    private String plain(final Component component) {
        return Placeholders.apply(PlainTextComponentSerializer.plainText().serialize(component), player, npcName, npcId, value -> value);
    }

    private static String blankToNull(final String id) {
        return id.isBlank() ? null : id;
    }
}
