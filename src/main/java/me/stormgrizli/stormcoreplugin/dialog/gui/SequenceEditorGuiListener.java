package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import me.stormgrizli.stormcoreplugin.dialog.step.RunConsoleCommandStep;
import me.stormgrizli.stormcoreplugin.dialog.step.RunPlayerCommandStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.StartSequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.TargetNpcSequenceStep;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class SequenceEditorGuiListener implements Listener {

    /** Console-command steps run with full server rights, so creating one needs its own permission. */
    public static final String CONSOLE_PERMISSION = "stormcore.dialog.console";

    private final DialogLibrary dialogLibrary;
    private final NpcManager npcManager;
    private final ConversationManager conversationManager;
    private final ChatInputManager chatInput;
    private final CommandBlockImportManager commandBlockImportManager;
    private final VoiceManager voiceManager;

    public SequenceEditorGuiListener(final DialogLibrary dialogLibrary, final NpcManager npcManager,
                                     final ConversationManager conversationManager, final ChatInputManager chatInput,
                                     final CommandBlockImportManager commandBlockImportManager, final VoiceManager voiceManager) {
        this.dialogLibrary = Objects.requireNonNull(dialogLibrary, "dialogLibrary must not be null");
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
        this.conversationManager = Objects.requireNonNull(conversationManager, "conversationManager must not be null");
        this.chatInput = Objects.requireNonNull(chatInput, "chatInput must not be null");
        this.commandBlockImportManager = Objects.requireNonNull(commandBlockImportManager, "commandBlockImportManager must not be null");
        this.voiceManager = Objects.requireNonNull(voiceManager, "voiceManager must not be null");
    }

    @EventHandler
    public void onInventoryClick(final InventoryClickEvent event) {
        final Object holder = event.getInventory().getHolder();
        if (!(holder instanceof StormGuiHolder) || !StormGuiHolder.isMenuClick(event)) {
            return; // GuiProtectionListener already cancelled it
        }

        if (holder instanceof SequenceEditorHolder editorHolder) {
            event.setCancelled(true);
            handleEditorClick(event, editorHolder);
        } else if (holder instanceof StepTypeSelectorHolder typeHolder) {
            event.setCancelled(true);
            handleTypeSelectorClick(event, typeHolder);
        } else if (holder instanceof SequencePickerHolder pickerHolder) {
            event.setCancelled(true);
            handleSequencePickerClick(event, pickerHolder);
        } else if (holder instanceof NpcPickerHolder npcHolder) {
            event.setCancelled(true);
            handleNpcPickerClick(event, npcHolder);
        }
    }

    private void handleEditorClick(final InventoryClickEvent event, final SequenceEditorHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (stripPrefix(label)) {
            case "Add Step" -> player.openInventory(SequenceEditorGuiService.buildStepTypeSelector(holder.getSequenceId()));
            case "Duplicate Step" -> mutate(player, holder, steps -> {
                final int i = holder.getSelectedIndex();
                if (i >= 0 && i < steps.size()) {
                    steps.add(i + 1, steps.get(i));
                }
            });
            case "Delete Step" -> mutate(player, holder, steps -> {
                final int i = holder.getSelectedIndex();
                if (i >= 0 && i < steps.size()) {
                    steps.remove(i);
                    holder.setSelectedIndex(-1);
                }
            });
            case "Move Up" -> mutate(player, holder, steps -> {
                final int i = holder.getSelectedIndex();
                if (i > 0 && i < steps.size()) {
                    Collections.swap(steps, i, i - 1);
                    holder.setSelectedIndex(i - 1);
                }
            });
            case "Move Down" -> mutate(player, holder, steps -> {
                final int i = holder.getSelectedIndex();
                if (i >= 0 && i < steps.size() - 1) {
                    Collections.swap(steps, i, i + 1);
                    holder.setSelectedIndex(i + 1);
                }
            });
            case "Preview Step" -> previewStep(player, holder);
            case "Preview Sequence" -> previewSequence(player, holder.getSequenceId());
            case "Back" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().openDialogList(player);
            default -> selectStep(event, holder, label);
        }
    }

    /**
     * Left-click a MessageStep row opens the full field editor directly
     * (per requirement: "selecting a MessageStep should open the MessageStep
     * editor"). Shift-click selects without navigating away, preserving
     * Move/Duplicate/Delete for a selected step of any type — including
     * MessageStep — without forcing a detour through its editor first.
     */
    private void selectStep(final InventoryClickEvent event, final SequenceEditorHolder holder, final String label) {
        final int dotIndex = label.indexOf('.');
        if (dotIndex <= 0) {
            return;
        }
        try {
            final int index = Integer.parseInt(label.substring(0, dotIndex)) - 1;
            final DialogSequence sequence = dialogLibrary.get(holder.getSequenceId()).orElse(null);
            if (sequence == null || index < 0 || index >= sequence.steps().size()) {
                return;
            }

            if (!event.isShiftClick() && sequence.steps().get(index) instanceof MessageStep
                    && event.getWhoClicked() instanceof Player player) {
                player.openInventory(MessageStepEditorGuiService.buildEditor(dialogLibrary, voiceManager, holder.getSequenceId(), index));
                return;
            }
            if (!event.isShiftClick() && sequence.steps().get(index) instanceof me.stormgrizli.stormcoreplugin.dialog.step.WalkStep
                    && event.getWhoClicked() instanceof Player player) {
                me.stormgrizli.stormcoreplugin.menu.StormMenus.get().walkSteps().openEditor(player, holder.getSequenceId(), index);
                return;
            }
            if (!event.isShiftClick() && event.getWhoClicked() instanceof Player player
                    && steps().openEditor(player, holder.getSequenceId(), index, sequence.steps().get(index))) {
                return;
            }
            if (!event.isShiftClick() && sequence.steps().get(index) instanceof me.stormgrizli.stormcoreplugin.dialog.step.LockStep
                    && event.getWhoClicked() instanceof Player player) {
                me.stormgrizli.stormcoreplugin.menu.StormMenus.get().lockSteps().openEditor(player, holder.getSequenceId(), index);
                return;
            }

            holder.setSelectedIndex(index);
            SequenceEditorGuiService.refreshSequenceEditor(event.getInventory(), dialogLibrary, holder);
        } catch (final NumberFormatException ignored) {
        }
    }

    private void mutate(final Player player, final SequenceEditorHolder holder, final java.util.function.Consumer<List<SequenceStep>> mutator) {
        dialogLibrary.get(holder.getSequenceId()).ifPresent(sequence -> {
            final List<SequenceStep> steps = new ArrayList<>(sequence.steps());
            mutator.accept(steps);
            dialogLibrary.save(new DialogSequence(sequence.id(), sequence.displayName(), steps));
            SequenceEditorGuiService.refreshSequenceEditor(player.getOpenInventory().getTopInventory(), dialogLibrary, holder);
        });
    }

    private void handleTypeSelectorClick(final InventoryClickEvent event, final StepTypeSelectorHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (stripPrefix(label)) {
            case "Message" -> promptMessage(player, holder.getSequenceId());
            case "Wait" -> steps().startWait(player, holder.getSequenceId());
            case "Console Command" -> {
                if (!player.hasPermission(CONSOLE_PERMISSION)) {
                    player.sendMessage(Lang.text("You need " + CONSOLE_PERMISSION + " to add console commands "
                            + "(they run with full server rights).").color(NamedTextColor.RED));
                    return;
                }
                promptCommand(player, holder.getSequenceId(), true);
            }
            case "Choice" -> steps().startChoice(player, holder.getSequenceId());
            case "Condition" -> steps().startCondition(player, holder.getSequenceId());
            case "Set Flag" -> steps().startFlag(player, holder.getSequenceId());
            case "Walk" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().walkSteps().startNew(player, holder.getSequenceId());
            case "Lock" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().lockSteps().startNew(player, holder.getSequenceId());
            case "Oculus Line" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().oculusSteps().startLine(player, holder.getSequenceId());
            case "Oculus Action" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().oculusSteps().startAction(player, holder.getSequenceId());
            case "Player Command" -> promptCommand(player, holder.getSequenceId(), false);
            case "Start Sequence" -> player.openInventory(SequenceEditorGuiService.buildSequencePicker(holder.getSequenceId(), null, 0, null, dialogLibrary));
            case "NPC Sequence" -> player.openInventory(SequenceEditorGuiService.buildNpcPicker(holder.getSequenceId(), 0, null, npcManager));
            case "Back" -> player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, holder.getSequenceId()));
            default -> { }
        }
    }

    private void promptMessage(final Player player, final String sequenceId) {
        commandBlockImportManager.startImport(player,
                component -> appendStep(player, sequenceId, MessageStep.createDefault(component)),
                () -> player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, sequenceId)));
    }

    private void promptCommand(final Player player, final String sequenceId, final boolean asConsole) {
        chatInput.prompt(player,
                Lang.text("Type the command (no leading slash).").color(NamedTextColor.YELLOW),
                (p, input) -> {
                    final SequenceStep step = asConsole ? new RunConsoleCommandStep(input) : new RunPlayerCommandStep(input);
                    appendStep(p, sequenceId, step);
                },
                () -> player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, sequenceId)));
    }

    private Runnable reopen(final Player player, final String sequenceId) {
        return () -> player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, sequenceId));
    }

    private static me.stormgrizli.stormcoreplugin.menu.StepEditorMenus steps() {
        return me.stormgrizli.stormcoreplugin.menu.StormMenus.get().steps();
    }

    private void appendStep(final Player player, final String sequenceId, final SequenceStep step) {
        dialogLibrary.get(sequenceId).ifPresentOrElse(sequence -> {
            final List<SequenceStep> steps = new ArrayList<>(sequence.steps());
            steps.add(step);
            dialogLibrary.save(new DialogSequence(sequence.id(), sequence.displayName(), steps));
            player.sendMessage(Lang.text("Step added.").color(NamedTextColor.GREEN));
            player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, sequenceId));
        }, () -> player.sendMessage(Lang.text("Sequence no longer exists.").color(NamedTextColor.RED)));
    }

    private void handleNpcPickerClick(final InventoryClickEvent event, final NpcPickerHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (stripPrefix(label)) {
            case "Previous Page" -> player.openInventory(SequenceEditorGuiService.buildNpcPicker(holder.getTargetSequenceId(), holder.getPage() - 1, holder.getFilter(), npcManager));
            case "Next Page" -> player.openInventory(SequenceEditorGuiService.buildNpcPicker(holder.getTargetSequenceId(), holder.getPage() + 1, holder.getFilter(), npcManager));
            case "Back" -> player.openInventory(SequenceEditorGuiService.buildStepTypeSelector(holder.getTargetSequenceId()));
            default -> holder.getNpcAtSlot(event.getRawSlot())
                    .flatMap(npcManager::get)
                    .ifPresent(npc -> player.openInventory(
                            SequenceEditorGuiService.buildSequencePicker(holder.getTargetSequenceId(), npc.persistentNpcId(), 0, null, dialogLibrary)));
        }
    }

    private void handleSequencePickerClick(final InventoryClickEvent event, final SequencePickerHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (stripPrefix(label)) {
            case "Previous Page" -> player.openInventory(SequenceEditorGuiService.buildSequencePicker(
                    holder.getTargetSequenceId(), holder.getPendingNpcId(), holder.getPage() - 1, holder.getFilter(), dialogLibrary));
            case "Next Page" -> player.openInventory(SequenceEditorGuiService.buildSequencePicker(
                    holder.getTargetSequenceId(), holder.getPendingNpcId(), holder.getPage() + 1, holder.getFilter(), dialogLibrary));
            case "Back" -> {
                if (holder.getPendingNpcId() != null) {
                    player.openInventory(SequenceEditorGuiService.buildNpcPicker(holder.getTargetSequenceId(), 0, null, npcManager));
                } else {
                    player.openInventory(SequenceEditorGuiService.buildStepTypeSelector(holder.getTargetSequenceId()));
                }
            }
            default -> {
                if (!dialogLibrary.has(label)) {
                    return;
                }
                final SequenceStep step = holder.getPendingNpcId() != null
                        ? new TargetNpcSequenceStep(holder.getPendingNpcId(), label)
                        : new StartSequenceStep(label);
                appendStep(player, holder.getTargetSequenceId(), step);
            }
        }
    }

    private void previewStep(final Player player, final SequenceEditorHolder holder) {
        dialogLibrary.get(holder.getSequenceId()).ifPresent(sequence -> {
            final int i = holder.getSelectedIndex();
            if (i < 0 || i >= sequence.steps().size()) {
                player.sendMessage(Lang.text("No step selected.").color(NamedTextColor.RED));
                return;
            }
            if (!(sequence.steps().get(i) instanceof MessageStep)) {
                player.sendMessage(Lang.text("Only Message steps can be previewed individually.").color(NamedTextColor.RED));
                return;
            }
            player.closeInventory();
            conversationManager.previewStep(player, sequence, i);
        });
    }

    private void previewSequence(final Player player, final String sequenceId) {
        dialogLibrary.get(sequenceId).ifPresent(sequence -> {
            player.closeInventory();
            conversationManager.previewSequence(player, sequence);
        });
    }

    private static String stripPrefix(final String label) {
        final int spaceIndex = label.indexOf(' ');
        return spaceIndex > 0 && spaceIndex < 3 ? label.substring(spaceIndex + 1) : label;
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