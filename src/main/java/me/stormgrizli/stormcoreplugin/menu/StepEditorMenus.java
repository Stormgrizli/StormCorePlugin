package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.dialog.ColorUtil;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.ConditionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusActionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusLineStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SetFlagStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WaitStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Button-driven editors for the Choice, Condition, Set Flag and Wait steps — creating
 * them from "Add Step" and changing them later by clicking the step in the sequence editor.
 * Free text (choice question and answers) goes through the command block importer,
 * like Message steps; sequences, flags and numbers are picked from menus.
 */
public final class StepEditorMenus {

    public static final int MAX_CHOICE_OPTIONS = 9;
    private static final long[] MILLIS_STEPS = {100, 500, 1000, 5000};
    private static final long MAX_WAIT = 600_000L;

    private final StormMenus m;

    StepEditorMenus(final StormMenus menus) {
        this.m = menus;
    }

    /** Opens the editor for a step clicked in the sequence editor; false if this class doesn't edit that type. */
    public boolean openEditor(final Player player, final String sequenceId, final int index, final SequenceStep step) {
        switch (step) {
            case ChoiceStep ignored -> openChoice(player, sequenceId, index);
            case ConditionStep ignored -> openCondition(player, sequenceId, index);
            case SetFlagStep ignored -> openFlag(player, sequenceId, index);
            case WaitStep ignored -> editWait(player, sequenceId, index);
            case OculusLineStep ignored -> m.oculusSteps().openLine(player, sequenceId, index);
            case OculusActionStep ignored -> m.oculusSteps().openAction(player, sequenceId, index);
            default -> {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ wait

    public void startWait(final Player player, final String sequenceId) {
        m.pickNumber(player, "New Wait", 1000, 0, MAX_WAIT, MILLIS_STEPS, StormMenus::formatMillis,
                (p, millis) -> add(p, sequenceId, new WaitStep(millis), false),
                p -> backToTypes(p, sequenceId));
    }

    private void editWait(final Player player, final String sequenceId, final int index) {
        final WaitStep step = load(player, sequenceId, index, WaitStep.class);
        if (step == null) {
            return;
        }
        m.pickNumber(player, "Wait Step #" + (index + 1), step.millis(), 0, MAX_WAIT, MILLIS_STEPS, StormMenus::formatMillis,
                (p, millis) -> {
                    update(sequenceId, index, WaitStep.class, w -> new WaitStep(millis));
                    backToSequence(p, sequenceId);
                },
                p -> backToSequence(p, sequenceId));
    }

    // ------------------------------------------------------------------ set flag

    public void startFlag(final Player player, final String sequenceId) {
        m.pickFlag(player, "New Set Flag: which flag?", Set.of(), 0, p -> backToTypes(p, sequenceId),
                (p, flag) -> chooseSetOrClear(p, flag, pp -> startFlag(pp, sequenceId),
                        (pp, value) -> add(pp, sequenceId, new SetFlagStep(flag, value), false)));
    }

    private void chooseSetOrClear(final Player player, final String flag, final Consumer<Player> back,
                                  final BiConsumer<Player, Boolean> onPick) {
        final Menu menu = new Menu(3, "Flag " + flag);
        m.fill(menu);
        menu.set(11, Icons.item(Material.LIME_BANNER, "Set It", NamedTextColor.GREEN, "The player gets the flag"),
                (p, t) -> onPick.accept(p, true));
        menu.set(15, Icons.item(Material.GRAY_BANNER, "Clear It", NamedTextColor.RED, "The flag is removed from the player"),
                (p, t) -> onPick.accept(p, false));
        m.nav(menu, back);
        menu.open(player);
    }

    private void openFlag(final Player player, final String sequenceId, final int index) {
        final SetFlagStep step = load(player, sequenceId, index, SetFlagStep.class);
        if (step == null) {
            return;
        }
        final Menu menu = new Menu(3, "Set Flag Step #" + (index + 1));
        m.fill(menu);
        menu.set(11, Icons.item(Material.NAME_TAG, Component.text(step.flag()).color(NamedTextColor.YELLOW),
                "The story flag", "", "» Click to choose another"), (p, t) -> m.pickFlag(p, "Which flag?", Set.of(), 0,
                pp -> openFlag(pp, sequenceId, index), (pp, flag) -> {
                    update(sequenceId, index, SetFlagStep.class, f -> new SetFlagStep(flag, f.value()));
                    openFlag(pp, sequenceId, index);
                }));
        menu.set(13, Icons.item(step.value() ? Material.LIME_BANNER : Material.GRAY_BANNER,
                step.value() ? "Sets The Flag" : "Clears The Flag", step.value() ? NamedTextColor.GREEN : NamedTextColor.RED,
                "» Click to switch"), (p, t) -> {
            update(sequenceId, index, SetFlagStep.class, f -> new SetFlagStep(f.flag(), !f.value()));
            openFlag(p, sequenceId, index);
        });
        menu.set(15, Icons.danger(Material.BARRIER, "Delete This Step"), (p, t) -> delete(p, sequenceId, index, SetFlagStep.class,
                pp -> openFlag(pp, sequenceId, index)));
        m.nav(menu, p -> backToSequence(p, sequenceId));
        menu.remember(p -> openFlag(p, sequenceId, index));
        menu.open(player);
    }

    // ------------------------------------------------------------------ condition

    /** A check made of a type, a value and (items only) an amount. */
    private record Check(ConditionStep.Type type, String value, int amount) {
    }

    public void startCondition(final Player player, final String sequenceId) {
        chooseCheck(player, "New Condition: check what?", p -> backToTypes(p, sequenceId), (p, check) ->
                add(p, sequenceId, new ConditionStep(check.type(), check.value(), check.amount(), "", ""), true));
    }

    private void chooseCheck(final Player player, final String title, final Consumer<Player> back,
                             final BiConsumer<Player, Check> onPick) {
        final Menu menu = new Menu(3, title);
        m.fill(menu);
        menu.set(11, Icons.action(Material.RED_BANNER, "Has Story Flag", "True if the player has the flag",
                "", "» Click to choose the flag"), (p, t) -> m.pickFlag(p, "Which flag?", Set.of(), 0,
                pp -> chooseCheck(pp, title, back, onPick), (pp, flag) -> onPick.accept(pp, new Check(ConditionStep.Type.FLAG, flag, 1))));
        menu.set(13, Icons.action(Material.CHEST, "Has Item", "True if the player carries the item",
                "", "Hold the item (and amount) in your", "main hand, then click here"), (p, t) -> {
            final ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand.getType().isAir()) {
                StormMenus.error(p, "Hold the item in your main hand first.");
                return;
            }
            onPick.accept(p, new Check(ConditionStep.Type.ITEM, hand.getType().name(), hand.getAmount()));
        });
        menu.set(15, Icons.action(Material.IRON_BARS, "Has Permission", "True if the player has the permission",
                "", "» Click, then type it in chat"), (p, t) -> m.ask(p, "Type the permission, e.g. story.chapter2:", (pp, in) -> {
            final String perm = in.trim();
            if (perm.isEmpty() || perm.contains(" ")) {
                StormMenus.error(pp, "A permission is one word without spaces.");
                chooseCheck(pp, title, back, onPick);
                return;
            }
            onPick.accept(pp, new Check(ConditionStep.Type.PERMISSION, perm, 1));
        }, pp -> chooseCheck(pp, title, back, onPick)));
        m.nav(menu, back);
        menu.open(player);
    }

    private void openCondition(final Player player, final String sequenceId, final int index) {
        final ConditionStep step = load(player, sequenceId, index, ConditionStep.class);
        if (step == null) {
            return;
        }
        final Menu menu = new Menu(3, "Condition Step #" + (index + 1));
        m.fill(menu);
        final Material checkIcon = switch (step.conditionType()) {
            case FLAG -> Material.RED_BANNER;
            case ITEM -> Material.matchMaterial(step.value()) != null && Material.matchMaterial(step.value()).isItem()
                    ? Material.matchMaterial(step.value()) : Material.CHEST;
            case PERMISSION -> Material.IRON_BARS;
        };
        final String checkText = switch (step.conditionType()) {
            case FLAG -> "Has flag " + step.value();
            case ITEM -> "Has " + step.amount() + "x " + step.value();
            case PERMISSION -> "Has permission " + step.value();
        };
        menu.set(10, Icons.action(checkIcon, "Check: " + checkText, "", "» Click to change the check"),
                (p, t) -> chooseCheck(p, "Check what?", pp -> openCondition(pp, sequenceId, index), (pp, check) -> {
                    update(sequenceId, index, ConditionStep.class, c -> new ConditionStep(check.type(), check.value(), check.amount(),
                            c.thenSequenceId(), c.elseSequenceId()));
                    openCondition(pp, sequenceId, index);
                }));
        if (step.conditionType() == ConditionStep.Type.ITEM) {
            menu.set(12, Icons.action(Material.HOPPER, "Amount: " + step.amount(), "Left +1, Right -1", "Shift: ±16"), (p, t) -> {
                final int delta = (t.isShiftClick() ? 16 : 1) * (t.isRightClick() ? -1 : 1);
                update(sequenceId, index, ConditionStep.class, c -> new ConditionStep(c.conditionType(), c.value(),
                        Math.max(1, Math.min(2304, c.amount() + delta)), c.thenSequenceId(), c.elseSequenceId()));
                openCondition(p, sequenceId, index);
            });
        }
        menu.set(14, branchIcon(Material.LIME_CONCRETE, "If TRUE", step.thenSequenceId()), (p, t) -> m.pickSequence(p,
                "If TRUE, go to...", true, 0, pp -> openCondition(pp, sequenceId, index), (pp, target) -> {
                    update(sequenceId, index, ConditionStep.class, c -> new ConditionStep(c.conditionType(), c.value(), c.amount(),
                            target, c.elseSequenceId()));
                    openCondition(pp, sequenceId, index);
                }));
        menu.set(16, branchIcon(Material.RED_CONCRETE, "If FALSE", step.elseSequenceId()), (p, t) -> m.pickSequence(p,
                "If FALSE, go to...", true, 0, pp -> openCondition(pp, sequenceId, index), (pp, target) -> {
                    update(sequenceId, index, ConditionStep.class, c -> new ConditionStep(c.conditionType(), c.value(), c.amount(),
                            c.thenSequenceId(), target));
                    openCondition(pp, sequenceId, index);
                }));
        menu.set(menu.bottom(4), Icons.danger(Material.BARRIER, "Delete This Step"), (p, t) -> delete(p, sequenceId, index,
                ConditionStep.class, pp -> openCondition(pp, sequenceId, index)));
        m.nav(menu, p -> backToSequence(p, sequenceId));
        menu.remember(p -> openCondition(p, sequenceId, index));
        menu.open(player);
    }

    ItemStack branchIcon(final Material material, final String name, final String target) {
        final boolean missing = !target.isEmpty() && !m.dialogLibrary.has(target);
        return Icons.action(missing ? Material.BARRIER : material, name + ": " + (target.isEmpty() ? "continue" : target),
                target.isEmpty() ? "The dialog goes on with the next step" : missing ? "⚠ No such sequence!" : "Jumps to this sequence",
                "", "» Click to choose");
    }

    // ------------------------------------------------------------------ choice

    /** First answer is typed in the command block right away; the editor opens afterwards. */
    public void startChoice(final Player player, final String sequenceId) {
        StormMenus.ok(player, "Type the first answer the player can click.");
        m.importer.startImport(player,
                component -> add(player, sequenceId, new ChoiceStep("", List.of(new ChoiceStep.Option(toText(component), ""))), true),
                () -> backToSequence(player, sequenceId));
    }

    void openChoice(final Player player, final String sequenceId, final int index) {
        final ChoiceStep step = load(player, sequenceId, index, ChoiceStep.class);
        if (step == null) {
            return;
        }
        final Menu menu = new Menu(6, "Choice Step #" + (index + 1));
        for (int s = 9; s < 18; s++) {
            menu.set(s, Icons.filler());
        }
        m.fillBottom(menu);

        menu.set(4, Icons.item(Material.OAK_SIGN, "Question", NamedTextColor.GOLD,
                step.prompt().isBlank() ? "(none — only the answers are shown)" : shorten(plain(step.prompt())), "",
                "Left: change (command block)", step.prompt().isBlank() ? null : "Right-click: remove"), (p, t) -> {
            if (t.isRightClick()) {
                update(sequenceId, index, ChoiceStep.class, c -> new ChoiceStep("", c.options()));
                openChoice(p, sequenceId, index);
            } else {
                m.importer.startImport(p, component -> {
                    update(sequenceId, index, ChoiceStep.class, c -> new ChoiceStep(toText(component), c.options()));
                    openChoice(p, sequenceId, index);
                }, () -> openChoice(p, sequenceId, index));
            }
        });
        menu.set(13, Icons.item(Material.BOOK, "Answers: " + step.options().size() + " / " + MAX_CHOICE_OPTIONS, NamedTextColor.GOLD,
                "Top: the answer, click to write", "the words of the player and the reply", "Below it: where the answer leads"));

        for (int i = 0; i < step.options().size() && i < MAX_CHOICE_OPTIONS; i++) {
            final int option = i;
            final ChoiceStep.Option o = step.options().get(i);
            menu.set(18 + i, Icons.item(Material.PAPER, "Answer " + (i + 1), NamedTextColor.YELLOW, shorten(plain(o.label())),
                    o.silent() ? null : o.says().isEmpty() ? null : "Player: " + shorten(o.says()),
                    o.reply().isEmpty() ? null : "NPC: " + shorten(o.reply().getFirst().text()), "",
                    "Left: edit the answer and the reply", "Right-click: remove", "Shift+Left: move left"), (p, t) -> {
                if (t.isRightClick()) {
                    if (step.options().size() <= 1) {
                        StormMenus.error(p, "A choice needs at least one answer.");
                        return;
                    }
                    editOptions(sequenceId, index, options -> options.remove(option));
                    openChoice(p, sequenceId, index);
                } else if (t.isShiftClick()) {
                    editOptions(sequenceId, index, options -> {
                        if (option > 0) {
                            Collections.swap(options, option, option - 1);
                        }
                    });
                    openChoice(p, sequenceId, index);
                } else {
                    m.answers().open(p, sequenceId, index, option);
                }
            });
            final boolean missing = !o.continues() && !m.dialogLibrary.has(o.sequenceId());
            menu.set(27 + i, Icons.action(missing ? Material.BARRIER : o.continues() ? Material.ARROW : Material.BOOKSHELF,
                    "→ " + (o.continues() ? o.back() ? "the question again" : "continue" : o.sequenceId()),
                    o.continues() && o.back() ? "All the answers are shown again" : o.continues() ? "The dialog goes on with the next step" : missing ? "⚠ No such sequence!" : "Jumps to this sequence",
                    "", "» Click to choose"), (p, t) -> m.pickSequence(p, "Answer " + (option + 1) + " leads to...", true, 0,
                    pp -> openChoice(pp, sequenceId, index), (pp, target) -> {
                        editOptions(sequenceId, index, options -> options.set(option,
                                options.get(option).withSequenceId(target).withBack(false)));
                        openChoice(pp, sequenceId, index);
                    }));
            if (m.oculus() != null || !o.action().isEmpty()) {
                menu.set(36 + i, m.oculusSteps().answerIcon(o), (p, t) -> m.oculusSteps().openAnswer(p, sequenceId, index, option,
                        pp -> openChoice(pp, sequenceId, index)));
            }
        }

        menu.set(menu.bottom(1), step.options().size() < MAX_CHOICE_OPTIONS
                ? Icons.action(Material.LIME_DYE, "➕ Add Answer", "Type the text in the command block")
                : Icons.item(Material.GRAY_DYE, "Max " + MAX_CHOICE_OPTIONS + " answers", NamedTextColor.DARK_GRAY), (p, t) -> {
            if (step.options().size() >= MAX_CHOICE_OPTIONS) {
                return;
            }
            m.importer.startImport(p, component -> {
                editOptions(sequenceId, index, options -> options.add(new ChoiceStep.Option(toText(component), "")));
                StormMenus.ok(p, "Answer added. Now write the reply to it.");
                m.answers().open(p, sequenceId, index, step.options().size());
            }, () -> openChoice(p, sequenceId, index));
        });
        menu.set(menu.bottom(4), Icons.danger(Material.BARRIER, "Delete This Step"), (p, t) -> delete(p, sequenceId, index,
                ChoiceStep.class, pp -> openChoice(pp, sequenceId, index)));
        m.nav(menu, p -> backToSequence(p, sequenceId));
        menu.remember(p -> openChoice(p, sequenceId, index));
        menu.open(player);
    }

    void editOptions(final String sequenceId, final int index, final Consumer<List<ChoiceStep.Option>> change) {
        update(sequenceId, index, ChoiceStep.class, c -> {
            final List<ChoiceStep.Option> options = new ArrayList<>(c.options());
            change.accept(options);
            return options.isEmpty() ? c : new ChoiceStep(c.prompt(), options);
        });
    }

    /** Choice texts are stored as MiniMessage strings (that's what the chat menu parses). */
    static String toText(final Component component) {
        return MiniMessage.miniMessage().serialize(component);
    }

    private static String plain(final String stored) {
        return PlainTextComponentSerializer.plainText().serialize(ColorUtil.colorize(stored));
    }

    static String shorten(final String text) {
        return text.length() <= 40 ? text : text.substring(0, 40) + "...";
    }

    // ------------------------------------------------------------------ helpers

    void add(final Player player, final String sequenceId, final SequenceStep step, final boolean openEditor) {
        final Optional<DialogSequence> sequence = m.dialogLibrary.get(sequenceId);
        if (sequence.isEmpty()) {
            StormMenus.error(player, "That sequence no longer exists.");
            m.openDialogList(player);
            return;
        }
        final List<SequenceStep> steps = new ArrayList<>(sequence.get().steps());
        steps.add(step);
        m.dialogLibrary.save(new DialogSequence(sequence.get().id(), sequence.get().displayName(), steps));
        StormMenus.ok(player, "Step added.");
        if (openEditor) {
            openEditor(player, sequenceId, steps.size() - 1, step);
        } else {
            backToSequence(player, sequenceId);
        }
    }

    <T extends SequenceStep> T load(final Player player, final String sequenceId, final int index, final Class<T> type) {
        if (!m.require(player, StormMenus.PERM_DIALOG)) {
            return null;
        }
        final Optional<DialogSequence> sequence = m.dialogLibrary.get(sequenceId);
        if (sequence.isEmpty()) {
            StormMenus.error(player, "That sequence no longer exists.");
            m.openDialogList(player);
            return null;
        }
        final List<SequenceStep> steps = sequence.get().steps();
        if (index < 0 || index >= steps.size() || !type.isInstance(steps.get(index))) {
            StormMenus.error(player, "That step moved or was deleted.");
            backToSequence(player, sequenceId);
            return null;
        }
        return type.cast(steps.get(index));
    }

    <T extends SequenceStep> void update(final String sequenceId, final int index, final Class<T> type,
                                                 final UnaryOperator<T> change) {
        m.dialogLibrary.get(sequenceId).ifPresent(seq -> {
            final List<SequenceStep> steps = new ArrayList<>(seq.steps());
            if (index >= 0 && index < steps.size() && type.isInstance(steps.get(index))) {
                steps.set(index, change.apply(type.cast(steps.get(index))));
                m.dialogLibrary.save(new DialogSequence(seq.id(), seq.displayName(), steps));
            }
        });
    }

    void delete(final Player player, final String sequenceId, final int index, final Class<? extends SequenceStep> type,
                        final Consumer<Player> cancel) {
        m.confirm(player, "Delete step #" + (index + 1) + "?", "This cannot be undone.", p -> {
            m.dialogLibrary.get(sequenceId).ifPresent(seq -> {
                final List<SequenceStep> steps = new ArrayList<>(seq.steps());
                if (index < steps.size() && type.isInstance(steps.get(index))) {
                    steps.remove(index);
                    m.dialogLibrary.save(new DialogSequence(seq.id(), seq.displayName(), steps));
                }
            });
            backToSequence(p, sequenceId);
        }, cancel);
    }

    void backToSequence(final Player player, final String sequenceId) {
        if (m.dialogLibrary.has(sequenceId)) {
            player.openInventory(SequenceEditorGuiService.buildSequenceEditor(m.dialogLibrary, sequenceId));
        } else {
            m.openDialogList(player);
        }
    }

    void backToTypes(final Player player, final String sequenceId) {
        if (m.dialogLibrary.has(sequenceId)) {
            player.openInventory(SequenceEditorGuiService.buildStepTypeSelector(sequenceId));
        } else {
            m.openDialogList(player);
        }
    }
}
