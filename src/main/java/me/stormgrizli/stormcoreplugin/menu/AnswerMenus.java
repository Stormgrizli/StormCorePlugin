package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.dialog.ColorUtil;
import me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusLineStep;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * One answer of a Choice step: its text in the list, what the player says when it is picked, what the NPC
 * replies, and where the dialog goes then.
 */
final class AnswerMenus {

    private static final int MAX_REPLIES = 18;
    private static final int FIRST_REPLY_SLOT = 27;
    /** What fits on a line next to the player's face. */
    private static final int SHORT_LABEL = 30;

    private final StormMenus m;

    AnswerMenus(final StormMenus menus) {
        this.m = menus;
    }

    /** The place of an answer, the same in every callback. */
    private record At(String sequenceId, int index, int answer) {
    }

    void open(final Player player, final String sequenceId, final int index, final int answer) {
        open(player, new At(sequenceId, index, answer));
    }

    private void open(final Player player, final At at) {
        final ChoiceStep.Option option = load(player, at);
        if (option == null) {
            return;
        }
        final Consumer<Player> reopen = p -> open(p, at);
        final String label = plain(option.label());
        final Menu menu = new Menu(6, "Answer " + (at.answer() + 1));
        for (int slot = 0; slot < FIRST_REPLY_SLOT; slot++) {
            menu.set(slot, Icons.filler());
        }
        m.fillBottom(menu);

        menu.set(10, Icons.item(Material.PAPER, "Text In The List", NamedTextColor.GOLD, StepEditorMenus.shorten(label),
                label.length() > SHORT_LABEL ? "⚠ Long: Oculus NPCs show about 30 letters" : null, "",
                "» Click to change (command block)"), (p, t) -> m.importer.startImport(p, component -> {
            change(at, o -> o.withLabel(StepEditorMenus.toText(component)));
            reopen.accept(p);
        }, () -> reopen.accept(p)));
        menu.set(11, Icons.item(Material.WRITABLE_BOOK, "What The Player Says", NamedTextColor.GOLD,
                option.says().isEmpty() ? "The text of the answer" : StepEditorMenus.shorten(option.says()), "",
                "Left: change (command block)", option.says().isEmpty() ? null : "Right-click: same as the answer"), (p, t) -> {
            if (t.isRightClick()) {
                change(at, o -> o.withSays(""));
                reopen.accept(p);
                return;
            }
            m.importer.startPlainImport(p, option.says().isEmpty() ? label : option.says(), text -> {
                change(at, o -> o.withSays(text.trim().equals(label) ? "" : text).withSilent(false));
                reopen.accept(p);
            }, () -> reopen.accept(p));
        });
        menu.set(12, Icons.toggle("Says It Aloud", !option.silent(), "ON - the player says it, then the NPC replies",
                "OFF - the NPC replies at once"), (p, t) -> {
            change(at, o -> o.withSilent(!o.silent()));
            reopen.accept(p);
        });
        final boolean missing = !option.continues() && !m.dialogLibrary.has(option.sequenceId());
        menu.set(14, Icons.action(missing ? Material.BARRIER : option.continues() ? Material.ARROW : Material.BOOKSHELF,
                "After That: " + (!option.continues() ? option.sequenceId() : option.back() ? "the question again" : "continue"),
                missing ? "⚠ No such sequence!" : null, "", "» Click to choose"), (p, t) -> m.pickSequence(p,
                "Answer " + (at.answer() + 1) + " leads to...", true, 0, reopen, (pp, target) -> {
                    change(at, o -> o.withSequenceId(target).withBack(target.isEmpty() && o.back()));
                    reopen.accept(pp);
                }));
        menu.set(15, Icons.toggle("Back To The Question", option.back() && option.continues(),
                "ON - all the answers are shown again", "after the reply"), (p, t) -> {
            change(at, o -> o.continues() ? o.withBack(!o.back()) : o.withSequenceId("").withBack(true));
            reopen.accept(p);
        });
        if (m.oculus() != null || !option.action().isEmpty()) {
            menu.set(16, m.oculusSteps().answerIcon(option),
                    (p, t) -> m.oculusSteps().openAnswer(p, at.sequenceId(), at.index(), at.answer(), reopen));
        }

        final List<OculusLineStep> reply = option.reply();
        menu.set(22, Icons.item(Material.BOOK, "Reply Of The NPC: " + reply.size(), NamedTextColor.GOLD,
                "Lines said after the player,", "one after another, with gestures.", "",
                "Left: edit   Right: remove", "Shift+Left: move up"));
        for (int i = 0; i < reply.size() && i < MAX_REPLIES; i++) {
            final int line = i;
            final OculusLineStep step = reply.get(i);
            menu.set(FIRST_REPLY_SLOT + i, Icons.item(step.player() ? Material.PLAYER_HEAD : Material.PAPER, "Line " + (i + 1),
                    NamedTextColor.YELLOW, StepEditorMenus.shorten(step.text()), step.player() ? "Said By: the player" : null,
                    step.gesture().isEmpty() ? null : "Gesture: " + step.gesture(), "", "Left: edit   Right: remove", "Shift+Left: move up"), (p, t) -> {
                if (t.isRightClick()) {
                    changeReply(at, lines -> lines.remove(line));
                    reopen.accept(p);
                } else if (t.isShiftClick()) {
                    changeReply(at, lines -> {
                        if (line > 0) {
                            Collections.swap(lines, line, line - 1);
                        }
                    });
                    reopen.accept(p);
                } else {
                    openLine(p, at, line);
                }
            });
        }

        menu.set(menu.bottom(1), reply.size() < MAX_REPLIES
                ? Icons.action(Material.LIME_DYE, "➕ Add Reply Line", "Just type the words", "in the command block")
                : Icons.item(Material.GRAY_DYE, "Max " + MAX_REPLIES + " lines", NamedTextColor.DARK_GRAY), (p, t) -> {
            if (reply.size() < MAX_REPLIES) {
                m.importer.startPlainImport(p, "", text -> {
                    changeReply(at, lines -> lines.add(new OculusLineStep(text, "", "")));
                    openLine(p, at, reply.size());
                }, () -> reopen.accept(p));
            }
        });
        m.nav(menu, p -> m.steps().openChoice(p, at.sequenceId(), at.index()));
        menu.remember(reopen);
        menu.open(player);
    }

    private void openLine(final Player player, final At at, final int line) {
        m.oculusSteps().openLine(player, new OculusStepMenus.LineSlot("Reply Line " + (line + 1), p -> {
            final ChoiceStep.Option option = load(p, at);
            if (option == null) {
                return null;
            }
            if (line >= option.reply().size()) {
                open(p, at);
                return null;
            }
            return option.reply().get(line);
        }, change -> changeReply(at, lines -> {
            if (line < lines.size()) {
                lines.set(line, change.apply(lines.get(line)));
            }
        }), "Delete This Line", p -> {
            changeReply(at, lines -> {
                if (line < lines.size()) {
                    lines.remove(line);
                }
            });
            open(p, at);
        }, p -> open(p, at)));
    }

    // ------------------------------------------------------------------ helpers

    private ChoiceStep.Option load(final Player player, final At at) {
        final ChoiceStep step = m.steps().load(player, at.sequenceId(), at.index(), ChoiceStep.class);
        if (step == null) {
            return null;
        }
        if (at.answer() >= step.options().size()) {
            m.steps().openChoice(player, at.sequenceId(), at.index());
            return null;
        }
        return step.options().get(at.answer());
    }

    private void change(final At at, final UnaryOperator<ChoiceStep.Option> change) {
        m.steps().editOptions(at.sequenceId(), at.index(), options -> {
            if (at.answer() < options.size()) {
                options.set(at.answer(), change.apply(options.get(at.answer())));
            }
        });
    }

    private void changeReply(final At at, final Consumer<List<OculusLineStep>> change) {
        change(at, option -> {
            final List<OculusLineStep> lines = new ArrayList<>(option.reply());
            change.accept(lines);
            return option.withReply(lines);
        });
    }

    private static String plain(final String stored) {
        return PlainTextComponentSerializer.plainText().serialize(ColorUtil.colorize(stored));
    }
}
