package me.stormgrizli.stormcoreplugin.oculus;

import derti.oculus.api.NpcLine;
import derti.oculus.api.NpcSession;
import derti.oculus.api.OculusNpcApi;
import me.stormgrizli.stormcoreplugin.dialog.ColorUtil;
import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.Placeholders;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore.PendingLock;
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
import me.stormgrizli.stormcoreplugin.dialog.step.WaitStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkLineStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * One player's talk with one Oculus NPC: walks the steps of a dialog and hands lines, answers
 * and actions to the Oculus session. Clicks, skipping and the camera are Oculus' business.
 * <p>
 * One talk plays one dialog of the NPC's list; the next click on the NPC plays the next one.
 * Once the session is closed Oculus calls nothing back, so a talk simply stops where it is and
 * the same dialog starts over next time.
 */
final class OculusTalk {

    private static final int MAX_STEPS_PER_WALK = 64;
    private static final long MILLIS_PER_TICK = 50L;

    private final OculusBridge bridge;
    private final NpcSession session;
    private final Player player;
    private final String npcId;
    private final String npcName;
    private final UUID progressId;
    /** Position in the NPC's dialog list. */
    private int dialogIndex;

    OculusTalk(final OculusBridge bridge, final NpcSession session, final String npcName) {
        this.bridge = bridge;
        this.session = session;
        this.player = session.player();
        this.npcId = session.npcId();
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

    void close() {
        session.close();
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
                        // Tags in the line work; brackets in a nickname or placeholder must not.
                        final String text = Placeholders.apply(line.text(), player, npcName, npcId, OculusNpcApi::escape);
                        session.say(new NpcLine(text, blankToNull(line.shot()), blankToNull(line.gesture()), null), () -> walk(current, next));
                        return;
                    }
                }
                case MessageStep message -> {
                    if (say(message.component(), current, next)) {
                        return;
                    }
                }
                case WalkLineStep line -> {
                    if (say(line.line().component(), current, next)) {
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
                case WalkStep ignored -> warnSkipped("Walk", current);
                case TargetNpcSequenceStep ignored -> warnSkipped("NPC Sequence", current);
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

    private void warnSkipped(final String step, final String sequenceId) {
        bridge.plugin.getLogger().warning("Dialog '" + sequenceId + "': " + step + " steps don't work with Oculus NPCs — skipped.");
    }

    /** An ordinary message: colors, voice and timing are dropped. False if there is nothing to say. */
    private boolean say(final Component component, final String sequenceId, final int next) {
        final String text = plain(component);
        if (text.isBlank()) {
            return false;
        }
        session.say(NpcLine.of(OculusNpcApi.escape(text)), () -> walk(sequenceId, next));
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
            if (option.action().isEmpty()) {
                go(option.sequenceId(), sequenceId, next);
            } else {
                run(option.toAction(), sequenceId, next);
            }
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
            session.say(NpcLine.of(OculusNpcApi.escape(hint)), session::close);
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
        session.close();
        return null;
    }

    private String plain(final Component component) {
        return Placeholders.apply(PlainTextComponentSerializer.plainText().serialize(component), player, npcName, npcId, value -> value);
    }

    private static String blankToNull(final String id) {
        return id.isBlank() ? null : id;
    }
}
