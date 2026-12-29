package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.AdvanceMode;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.Visibility;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.step.ClickBehavior;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Handles clicks on the MessageStep field editor and the voice picker it
 * opens. Every small numeric/enum edit routes through {@link ChatInputManager}
 * or an in-place cycle; text content routes through
 * {@link CommandBlockImportManager}; voice selection routes through
 * {@link VoicePickerGuiService} — no anvils, no ad-hoc chat-JSON, and no
 * parallel/duplicate editor: this is the single MessageStep editor.
 */
public final class MessageStepEditorGuiListener implements Listener {

    private final DialogLibrary dialogLibrary;
    private final VoiceManager voiceManager;
    private final ChatInputManager chatInput;
    private final CommandBlockImportManager commandBlockImportManager;

    public MessageStepEditorGuiListener(final DialogLibrary dialogLibrary, final VoiceManager voiceManager,
                                        final ChatInputManager chatInput, final CommandBlockImportManager commandBlockImportManager) {
        this.dialogLibrary = Objects.requireNonNull(dialogLibrary, "dialogLibrary must not be null");
        this.voiceManager = Objects.requireNonNull(voiceManager, "voiceManager must not be null");
        this.chatInput = Objects.requireNonNull(chatInput, "chatInput must not be null");
        this.commandBlockImportManager = Objects.requireNonNull(commandBlockImportManager, "commandBlockImportManager must not be null");
    }

    @EventHandler
    public void onInventoryClick(final InventoryClickEvent event) {
        final Object holder = event.getInventory().getHolder();
        if (!(holder instanceof StormGuiHolder) || !StormGuiHolder.isMenuClick(event)) {
            return; // GuiProtectionListener already cancelled it
        }
        if (holder instanceof MessageStepEditorHolder editorHolder) {
            event.setCancelled(true);
            handleEditorClick(event, editorHolder);
        } else if (holder instanceof VoicePickerHolder pickerHolder) {
            event.setCancelled(true);
            handlePickerClick(event, pickerHolder);
        }
    }

    private void handleEditorClick(final InventoryClickEvent event, final MessageStepEditorHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        final MessageStep current = currentStep(holder);
        if (current == null) {
            player.closeInventory();
            return;
        }

        switch (label) {
            case "Edit Text" -> commandBlockImportManager.startImport(player,
                    component -> {
                        replace(holder, withComponent(current, component));
                        player.openInventory(MessageStepEditorGuiService.buildEditor(dialogLibrary, voiceManager, holder.getSequenceId(), holder.getStepIndex()));
                    },
                    () -> player.openInventory(MessageStepEditorGuiService.buildEditor(dialogLibrary, voiceManager, holder.getSequenceId(), holder.getStepIndex())));
            case "Voice Profile" -> player.openInventory(VoicePickerGuiService.build(
                    voiceManager, holder.getSequenceId(), holder.getStepIndex(), 0, null));
            case "Typing Duration" -> promptMillis(player, holder, "Typing Duration",
                    millis -> withTyping(current, Duration.ofMillis(millis)), current.typingDuration().toMillis());
            case "Display Duration" -> promptMillis(player, holder, "Display Duration",
                    millis -> withDisplay(current, Duration.ofMillis(millis)), current.displayDuration().toMillis());
            case "Delay After" -> promptMillis(player, holder, "Delay After",
                    millis -> withDelay(current, Duration.ofMillis(millis)), current.delayAfter().toMillis());
            case "Radius" -> promptRadius(player, holder, r -> withRadius(current, r), current.radius());
            case "Visibility" -> {
                replace(holder, withVisibility(current, cycle(current.visibility())));
                MessageStepEditorGuiService.refresh(event.getInventory(), dialogLibrary, voiceManager, holder);
            }
            case "Advance Mode" -> {
                replace(holder, withAdvance(current, cycle(current.advanceMode())));
                MessageStepEditorGuiService.refresh(event.getInventory(), dialogLibrary, voiceManager, holder);
            }
            case "Click Behavior" -> {
                replace(holder, withClickBehavior(current, cycle(current.clickBehavior())));
                MessageStepEditorGuiService.refresh(event.getInventory(), dialogLibrary, voiceManager, holder);
            }
            case "Gesture" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().oculusSteps().pickGesture(player,
                    p -> reopenEditor(p, holder), (p, gesture) -> {
                        replace(holder, current.withGesture(gesture));
                        reopenEditor(p, holder);
                    });
            case "Delete Step" -> deleteStep(player, holder);
            case "Save" -> player.sendMessage(Lang.text("Already saved.").color(NamedTextColor.GRAY));
            case "\u2B05 Back" -> player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, holder.getSequenceId()));
            default -> { }
        }
    }

    private void deleteStep(final Player player, final MessageStepEditorHolder holder) {
        dialogLibrary.get(holder.getSequenceId()).ifPresent(sequence -> {
            if (holder.getStepIndex() >= sequence.steps().size()) {
                return;
            }
            final List<SequenceStep> steps = new ArrayList<>(sequence.steps());
            steps.remove(holder.getStepIndex());
            dialogLibrary.save(new DialogSequence(sequence.id(), sequence.displayName(), steps));
        });
        player.sendMessage(Lang.text("Step deleted.").color(NamedTextColor.GREEN));
        player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, holder.getSequenceId()));
    }

    private void handlePickerClick(final InventoryClickEvent event, final VoicePickerHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (label) {
            case "Previous Page" -> player.openInventory(VoicePickerGuiService.build(
                    voiceManager, holder.getReturnSequenceId(), holder.getReturnStepIndex(), holder.getPage() - 1, holder.getFilter()));
            case "Next Page" -> player.openInventory(VoicePickerGuiService.build(
                    voiceManager, holder.getReturnSequenceId(), holder.getReturnStepIndex(), holder.getPage() + 1, holder.getFilter()));
            case "\uD83D\uDD0D Search" -> chatInput.prompt(player,
                    Lang.text("Type a search term, or 'clear' to reset.").color(NamedTextColor.YELLOW),
                    (p, input) -> {
                        final String filter = input.equalsIgnoreCase("clear") ? null : input;
                        p.openInventory(VoicePickerGuiService.build(voiceManager, holder.getReturnSequenceId(), holder.getReturnStepIndex(), 0, filter));
                    },
                    () -> player.openInventory(VoicePickerGuiService.build(voiceManager, holder.getReturnSequenceId(), holder.getReturnStepIndex(), holder.getPage(), holder.getFilter())));
            case "\u2B05 Back" -> player.openInventory(MessageStepEditorGuiService.buildEditor(
                    dialogLibrary, voiceManager, holder.getReturnSequenceId(), holder.getReturnStepIndex()));
            default -> {
                if (voiceManager.hasVoice(label)) {
                    applyVoiceSelection(player, holder, label);
                }
            }
        }
    }

    private void applyVoiceSelection(final Player player, final VoicePickerHolder holder, final String voiceId) {
        dialogLibrary.get(holder.getReturnSequenceId()).ifPresent(sequence -> {
            if (holder.getReturnStepIndex() >= sequence.steps().size()
                    || !(sequence.steps().get(holder.getReturnStepIndex()) instanceof MessageStep step)) {
                return;
            }
            final MessageStep updated = new MessageStep(step.component(), voiceId, step.typingDuration(), step.displayDuration(),
                    step.visibility(), step.radius(), step.advanceMode(), step.delayAfter(), step.clickBehavior(), step.gesture());
            saveStep(sequence, holder.getReturnStepIndex(), updated);
        });
        player.sendMessage(Lang.text("Voice set to '" + voiceId + "'.").color(NamedTextColor.GREEN));
        player.openInventory(MessageStepEditorGuiService.buildEditor(dialogLibrary, voiceManager, holder.getReturnSequenceId(), holder.getReturnStepIndex()));
    }

    private void promptMillis(final Player player, final MessageStepEditorHolder holder, final String label,
                              final java.util.function.LongFunction<MessageStep> updater, final long current) {
        me.stormgrizli.stormcoreplugin.menu.StormMenus.get().pickNumber(player, label, current, 0, 600_000L,
                new long[]{100, 500, 1000, 5000}, me.stormgrizli.stormcoreplugin.menu.StormMenus::formatMillis,
                (p, millis) -> {
                    replace(holder, updater.apply(millis));
                    reopenEditor(p, holder);
                },
                p -> reopenEditor(p, holder));
    }

    private void promptRadius(final Player player, final MessageStepEditorHolder holder,
                              final java.util.function.DoubleFunction<MessageStep> updater, final double current) {
        me.stormgrizli.stormcoreplugin.menu.StormMenus.get().pickNumber(player, "Radius", Math.round(current), 1, (long) MessageStep.MAX_RADIUS,
                new long[]{1, 5, 10, 50}, me.stormgrizli.stormcoreplugin.menu.StormMenus::formatBlocks,
                (p, blocks) -> {
                    replace(holder, updater.apply(blocks));
                    reopenEditor(p, holder);
                },
                p -> reopenEditor(p, holder));
    }

    private void reopenEditor(final Player player, final MessageStepEditorHolder holder) {
        player.openInventory(MessageStepEditorGuiService.buildEditor(dialogLibrary, voiceManager, holder.getSequenceId(), holder.getStepIndex()));
    }

    private MessageStep currentStep(final MessageStepEditorHolder holder) {
        return dialogLibrary.get(holder.getSequenceId())
                .filter(seq -> holder.getStepIndex() < seq.steps().size())
                .map(seq -> seq.steps().get(holder.getStepIndex()))
                .filter(MessageStep.class::isInstance)
                .map(MessageStep.class::cast)
                .orElse(null);
    }

    private void replace(final MessageStepEditorHolder holder, final MessageStep updated) {
        dialogLibrary.get(holder.getSequenceId()).ifPresent(sequence -> saveStep(sequence, holder.getStepIndex(), updated));
    }

    private void saveStep(final DialogSequence sequence, final int index, final MessageStep updated) {
        final List<SequenceStep> steps = new ArrayList<>(sequence.steps());
        steps.set(index, updated);
        dialogLibrary.save(new DialogSequence(sequence.id(), sequence.displayName(), steps));
    }

    private static MessageStep withComponent(final MessageStep s, final Component c) {
        return new MessageStep(c, s.voiceId(), s.typingDuration(), s.displayDuration(), s.visibility(), s.radius(), s.advanceMode(), s.delayAfter(), s.clickBehavior(), s.gesture());
    }

    private static MessageStep withTyping(final MessageStep s, final Duration d) {
        return new MessageStep(s.component(), s.voiceId(), d, s.displayDuration(), s.visibility(), s.radius(), s.advanceMode(), s.delayAfter(), s.clickBehavior(), s.gesture());
    }

    private static MessageStep withDisplay(final MessageStep s, final Duration d) {
        return new MessageStep(s.component(), s.voiceId(), s.typingDuration(), d, s.visibility(), s.radius(), s.advanceMode(), s.delayAfter(), s.clickBehavior(), s.gesture());
    }

    private static MessageStep withDelay(final MessageStep s, final Duration d) {
        return new MessageStep(s.component(), s.voiceId(), s.typingDuration(), s.displayDuration(), s.visibility(), s.radius(), s.advanceMode(), d, s.clickBehavior(), s.gesture());
    }

    private static MessageStep withRadius(final MessageStep s, final double r) {
        return new MessageStep(s.component(), s.voiceId(), s.typingDuration(), s.displayDuration(), s.visibility(), r, s.advanceMode(), s.delayAfter(), s.clickBehavior(), s.gesture());
    }

    private static MessageStep withVisibility(final MessageStep s, final Visibility v) {
        return new MessageStep(s.component(), s.voiceId(), s.typingDuration(), s.displayDuration(), v, s.radius(), s.advanceMode(), s.delayAfter(), s.clickBehavior(), s.gesture());
    }

    private static MessageStep withAdvance(final MessageStep s, final AdvanceMode a) {
        return new MessageStep(s.component(), s.voiceId(), s.typingDuration(), s.displayDuration(), s.visibility(), s.radius(), a, s.delayAfter(), s.clickBehavior(), s.gesture());
    }

    private static MessageStep withClickBehavior(final MessageStep s, final ClickBehavior c) {
        return new MessageStep(s.component(), s.voiceId(), s.typingDuration(), s.displayDuration(), s.visibility(), s.radius(), s.advanceMode(), s.delayAfter(), c, s.gesture());
    }

    private static Visibility cycle(final Visibility v) {
        final Visibility[] values = Visibility.values();
        return values[(v.ordinal() + 1) % values.length];
    }

    private static AdvanceMode cycle(final AdvanceMode a) {
        final AdvanceMode[] values = AdvanceMode.values();
        return values[(a.ordinal() + 1) % values.length];
    }

    private static ClickBehavior cycle(final ClickBehavior c) {
        final ClickBehavior[] values = ClickBehavior.values();
        return values[(c.ordinal() + 1) % values.length];
    }

    private static String displayName(final ItemStack item) {
        if (item == null) {
            return null;
        }
        final ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) {
            return null;
        }
        return Lang.untranslate(PlainTextComponentSerializer.plainText().serialize(meta.displayName()));
    }
}