package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusActionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.OculusLineStep;
import me.stormgrizli.stormcoreplugin.oculus.OculusHook;
import me.stormgrizli.stormcoreplugin.oculus.TagText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Editors of the Oculus Line and Oculus Action steps and of the action of a Choice answer.
 * Shots, gestures, tags and actions are always listed by Oculus itself.
 */
public final class OculusStepMenus {

    /** Oculus shows a gesture for about three seconds. */
    private static final long PREVIEW_TICKS = 70L;
    private static final double PREVIEW_DISTANCE = 32.0;
    /** A tag with a number, like {@code pause:20}. */
    private static final Pattern NUMBER_TAG = Pattern.compile("([^:]+:)(\\d+)");
    private static final int MAX_TAG_NUMBER = 200;
    private static final long[] NUMBER_STEPS = {1, 5, 20};

    private final StormMenus m;

    OculusStepMenus(final StormMenus menus) {
        this.m = menus;
    }

    // ------------------------------------------------------------------ line

    public void startLine(final Player player, final String sequenceId) {
        m.importer.startPlainImport(player, "",
                text -> m.steps().add(player, sequenceId, new OculusLineStep(text, "", ""), true),
                () -> m.steps().backToSequence(player, sequenceId));
    }

    /** Where the edited line is kept: a step of a sequence or a reply to an answer. {@code load} delivers null if it is gone. */
    record LineSlot(String title, Function<Player, OculusLineStep> load, Consumer<UnaryOperator<OculusLineStep>> update,
                    String deleteLabel, Consumer<Player> delete, Consumer<Player> back) {
    }

    void openLine(final Player player, final String sequenceId, final int index) {
        openLine(player, new LineSlot("Oculus Line Step #" + (index + 1),
                p -> m.steps().load(p, sequenceId, index, OculusLineStep.class),
                change -> m.steps().update(sequenceId, index, OculusLineStep.class, change),
                "Delete This Step", p -> m.steps().delete(p, sequenceId, index, OculusLineStep.class, pp -> openLine(pp, sequenceId, index)),
                p -> m.steps().backToSequence(p, sequenceId)));
    }

    void openLine(final Player player, final LineSlot slot) {
        final OculusLineStep step = slot.load().apply(player);
        if (step == null) {
            return;
        }
        final Consumer<Player> reopen = p -> openLine(p, slot);
        final Menu menu = new Menu(3, slot.title());
        m.fill(menu);
        menu.set(4, Icons.item(step.player() ? Material.PLAYER_HEAD : Material.VILLAGER_SPAWN_EGG,
                step.player() ? "Said By: the player" : "Said By: the NPC", NamedTextColor.YELLOW, "» Click to switch"), (p, t) -> {
            slot.update().accept(l -> l.withPlayer(!l.player()));
            reopen.accept(p);
        });
        menu.set(10, Icons.item(Material.WRITABLE_BOOK, "Text", NamedTextColor.GOLD, StepEditorMenus.shorten(step.text()), "",
                "» Click to change (command block)"), (p, t) -> m.importer.startPlainImport(p, step.text(), text -> {
            slot.update().accept(l -> l.withText(text));
            reopen.accept(p);
        }, () -> reopen.accept(p)));
        menu.set(12, Icons.action(Material.NAME_TAG, "Tags In The Text", "Gestures, pauses and speed", "in the middle of the line", "",
                "» Click to edit"), (p, t) -> openTags(p, slot, 0));
        menu.set(14, optionIcon(Material.SPYGLASS, "Camera Shot", step.shot(), shots(),
                        step.player() ? "the player's face" : "the camera stays where it is"),
                (p, t) -> pickOption(p, "Which camera shot?", shots(), Material.SPYGLASS, "Don't Move The Camera", false, 0, reopen, (pp, id) -> {
                    slot.update().accept(l -> l.withShot(id));
                    reopen.accept(pp);
                }));
        menu.set(16, optionIcon(Material.ARMOR_STAND, "Gesture", step.gesture(), gestures(),
                        step.player() ? "the NPC listens" : "he just talks"),
                (p, t) -> pickGesture(p, reopen, (pp, id) -> {
                    slot.update().accept(l -> l.withGesture(id));
                    reopen.accept(pp);
                }));
        if (!step.gesture().isEmpty()) {
            menu.set(menu.bottom(6), Icons.action(Material.EMERALD, "▶ Show Gesture", "The nearest NPC shows it"),
                    (p, t) -> show(p, step.gesture(), reopen));
        }
        menu.set(menu.bottom(4), Icons.danger(Material.BARRIER, slot.deleteLabel()), (p, t) -> slot.delete().accept(p));
        m.nav(menu, slot.back());
        menu.remember(reopen);
        menu.open(player);
    }

    /** Delivers "" for no gesture. */
    public void pickGesture(final Player player, final Consumer<Player> back, final BiConsumer<Player, String> onPick) {
        pickOption(player, "Which gesture?", gestures(), Material.ARMOR_STAND, "No Gesture", true, 0, back, onPick);
    }

    /** The line cut into words and tags: a tag is put before the clicked piece. */
    private void openTags(final Player player, final LineSlot slot, final int page) {
        final OculusLineStep step = slot.load().apply(player);
        if (step == null) {
            return;
        }
        final String text = step.text();
        final List<OculusHook.Option> tags = tags();
        final List<TagText.Token> tokens = TagText.tokens(text, tags.stream().map(OculusHook.Option::id).toList());
        final Consumer<Player> reopen = p -> openTags(p, slot, page);
        final Menu menu = new Menu(6, "Tags In The Text");
        m.fillBottom(menu);
        m.paginate(menu, tokens, page, 45,
                token -> token.tag()
                        ? Icons.item(Material.NAME_TAG, Component.text(token.value()).color(NamedTextColor.AQUA),
                        "Left-click: put a tag before it", "Right-click: remove")
                        : Icons.item(Material.PAPER, Component.text(token.value()).color(NamedTextColor.WHITE), "Left-click: put a tag before it"),
                (p, token, t) -> {
                    if (!t.isRightClick()) {
                        pickTag(p, slot, text, token.start(), page);
                    } else if (token.tag()) {
                        // The offsets belong to the text shown here; leave a line someone else changed alone.
                        slot.update().accept(l -> l.text().equals(text) ? l.withText(TagText.remove(text, token)) : l);
                        reopen.accept(p);
                    }
                }, (p, pg) -> openTags(p, slot, pg));
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ Tag At The End"),
                (p, t) -> pickTag(p, slot, text, text.length(), page));
        m.nav(menu, p -> openLine(p, slot));
        menu.remember(reopen);
        menu.open(player);
    }

    private void pickTag(final Player player, final LineSlot slot, final String text, final int offset, final int page) {
        final Consumer<Player> back = p -> openTags(p, slot, page);
        final BiConsumer<Player, String> insert = (p, tag) -> {
            slot.update().accept(l -> l.text().equals(text) ? l.withText(TagText.insert(text, offset, tag)) : l);
            back.accept(p);
        };
        pickOption(player, "Which tag?", tags(), Material.NAME_TAG, null, true, 0, back, (p, id) -> {
            final Matcher number = NUMBER_TAG.matcher(id);
            if (!number.matches()) {
                insert.accept(p, id);
                return;
            }
            m.pickNumber(p, "How long?", Long.parseLong(number.group(2)), 1, MAX_TAG_NUMBER, NUMBER_STEPS, ticks -> ticks + " ticks",
                    (pp, ticks) -> insert.accept(pp, number.group(1) + ticks), back);
        });
    }
    // ------------------------------------------------------------------ action

    public void startAction(final Player player, final String sequenceId) {
        pickAction(player, p -> m.steps().backToTypes(p, sequenceId),
                (p, id) -> m.steps().add(p, sequenceId, new OculusActionStep(id, "", "", ""), true));
    }

    void openAction(final Player player, final String sequenceId, final int index) {
        final OculusActionStep step = m.steps().load(player, sequenceId, index, OculusActionStep.class);
        if (step == null) {
            return;
        }
        final Consumer<Player> reopen = p -> openAction(p, sequenceId, index);
        openActionEditor(player, "Oculus Action Step #" + (index + 1), step,
                change -> m.steps().update(sequenceId, index, OculusActionStep.class, change), reopen,
                Icons.danger(Material.BARRIER, "Delete This Step"),
                p -> m.steps().delete(p, sequenceId, index, OculusActionStep.class, reopen),
                p -> m.steps().backToSequence(p, sequenceId));
    }

    /** The action of a Choice answer, shown below the answer. */
    ItemStack answerIcon(final ChoiceStep.Option option) {
        return option.action().isEmpty()
                ? Icons.item(Material.GRAY_DYE, "No action", NamedTextColor.GRAY, "The Oculus NPC does something", "when this answer is picked", "",
                "» Click to choose")
                : optionIcon(Material.SMITHING_TABLE, "Action", option.action(), actions(), "");
    }

    void openAnswer(final Player player, final String sequenceId, final int index, final int answer, final Consumer<Player> back) {
        final ChoiceStep step = m.steps().load(player, sequenceId, index, ChoiceStep.class);
        if (step == null) {
            return;
        }
        if (answer >= step.options().size()) {
            back.accept(player);
            return;
        }
        final Consumer<Player> reopen = p -> openAnswer(p, sequenceId, index, answer, back);
        final Consumer<UnaryOperator<ChoiceStep.Option>> update = change -> m.steps().editOptions(sequenceId, index, options -> {
            if (answer < options.size()) {
                options.set(answer, change.apply(options.get(answer)));
            }
        });
        final ChoiceStep.Option option = step.options().get(answer);
        if (option.action().isEmpty()) {
            pickAction(player, back, (p, id) -> {
                update.accept(o -> o.withAction(o.toAction().withAction(id)));
                reopen.accept(p);
            });
            return;
        }
        openActionEditor(player, "Answer " + (answer + 1) + ": action", option.toAction(),
                change -> update.accept(o -> o.withAction(change.apply(o.toAction()))), reopen,
                Icons.danger(Material.BARRIER, "Remove The Action"), p -> {
                    update.accept(ChoiceStep.Option::withoutAction);
                    back.accept(p);
                }, back);
    }

    private void openActionEditor(final Player player, final String title, final OculusActionStep action,
                                  final Consumer<UnaryOperator<OculusActionStep>> update, final Consumer<Player> reopen,
                                  final ItemStack removeIcon, final Consumer<Player> remove, final Consumer<Player> back) {
        final Menu menu = new Menu(3, title);
        m.fill(menu);
        menu.set(10, optionIcon(Material.SMITHING_TABLE, "Action", action.action(), actions(), ""), (p, t) -> pickAction(p, reopen, (pp, id) -> {
            update.accept(a -> a.withAction(id));
            reopen.accept(pp);
        }));
        branch(menu, 12, Material.LIME_CONCRETE, "If it worked", action.success(), OculusActionStep::withSuccess, update, reopen);
        branch(menu, 14, Material.RED_CONCRETE, "If not possible (no money...)", action.failed(), OculusActionStep::withFailed, update, reopen);
        branch(menu, 16, Material.YELLOW_CONCRETE, "If there was nothing to do", action.cancelled(), OculusActionStep::withCancelled, update, reopen);
        menu.set(menu.bottom(4), removeIcon, (p, t) -> remove.accept(p));
        m.nav(menu, back);
        menu.remember(reopen);
        menu.open(player);
    }

    private void branch(final Menu menu, final int slot, final Material material, final String name, final String target,
                        final java.util.function.BiFunction<OculusActionStep, String, OculusActionStep> with,
                        final Consumer<UnaryOperator<OculusActionStep>> update, final Consumer<Player> reopen) {
        menu.set(slot, m.steps().branchIcon(material, name, target), (p, t) -> m.pickSequence(p, name, true, 0, reopen, (pp, id) -> {
            update.accept(a -> with.apply(a, id));
            reopen.accept(pp);
        }));
    }

    private void pickAction(final Player player, final Consumer<Player> back, final BiConsumer<Player, String> onPick) {
        pickOption(player, "Which action?", actions(), Material.SMITHING_TABLE, null, false, 0, back, onPick);
    }

    // ------------------------------------------------------------------ shared

    private List<OculusHook.Option> list(final Function<OculusHook, List<OculusHook.Option>> list) {
        return m.oculus() == null ? List.of() : list.apply(m.oculus());
    }

    private List<OculusHook.Option> shots() {
        return list(OculusHook::shots);
    }

    private List<OculusHook.Option> gestures() {
        return list(OculusHook::gestures);
    }

    private List<OculusHook.Option> actions() {
        return list(OculusHook::actions);
    }

    private List<OculusHook.Option> tags() {
        return list(OculusHook::tags);
    }

    private static ItemStack optionIcon(final Material material, final String name, final String id, final List<OculusHook.Option> options,
                                        final String none) {
        final String shown = options.stream().filter(o -> o.id().equals(id)).map(OculusHook.Option::name).findFirst().orElse(id);
        final boolean unknown = !id.isEmpty() && options.stream().noneMatch(o -> o.id().equals(id));
        return Icons.item(unknown ? Material.BARRIER : material, name, NamedTextColor.YELLOW, id.isEmpty() ? none : shown,
                unknown ? "⚠ Oculus doesn't know it" : null, "", "» Click to choose");
    }

    /**
     * Picks an entry of one of Oculus' lists.
     *
     * @param none        label of the button that delivers "", null = no such button
     * @param showGesture right-click shows entries that are gestures
     */
    private void pickOption(final Player player, final String title, final List<OculusHook.Option> options, final Material material,
                            final String none, final boolean showGesture, final int page, final Consumer<Player> back,
                            final BiConsumer<Player, String> onPick) {
        final List<String> gestures = showGesture ? gestures().stream().map(OculusHook.Option::id).toList() : List.of();
        final Menu menu = new Menu(6, title);
        m.fillBottom(menu);
        m.paginate(menu, options, page, 45,
                option -> Icons.item(material, Component.text(option.name()).color(NamedTextColor.YELLOW), "ID: " + option.id(), "",
                        "» Click to choose", gestures.contains(option.id()) ? "Right-click: show it" : null),
                (p, option, t) -> {
                    if (t.isRightClick() && gestures.contains(option.id())) {
                        show(p, option.id(), pp -> pickOption(pp, title, options, material, none, showGesture, page, back, onPick));
                    } else {
                        onPick.accept(p, option.id());
                    }
                }, (p, pg) -> pickOption(p, title, options, material, none, showGesture, pg, back, onPick));
        if (options.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "Oculus isn't running", NamedTextColor.GRAY));
        }
        if (none != null) {
            menu.set(menu.bottom(1), Icons.action(Material.ARROW, none), (p, t) -> onPick.accept(p, ""));
        }
        m.nav(menu, back);
        menu.open(player);
    }

    private double distance(final Player player, final NpcData npc) {
        return m.npcManager.place(npc.persistentNpcId()).filter(place -> place.getWorld().equals(player.getWorld()))
                .map(place -> place.distance(player.getLocation())).orElse(Double.MAX_VALUE);
    }

    /** Closes the menu so the nearest NPC can be seen showing the gesture, then opens it again. */
    private void show(final Player player, final String gesture, final Consumer<Player> reopen) {
        final Optional<NpcData> nearest = m.oculus() == null ? Optional.empty() : m.npcManager.getWalkers().stream()
                .filter(n -> distance(player, n) <= PREVIEW_DISTANCE
                        && (m.npcManager.isGuest(n.persistentNpcId()) || n.entityType() == EntityType.MANNEQUIN && NpcManager.wantsBody(n)))
                .min(Comparator.comparingDouble(n -> distance(player, n)));
        final UUID id = nearest.map(NpcData::persistentNpcId).orElse(null);
        final boolean guest = id != null && m.npcManager.isGuest(id);
        if (id == null || m.conversations.isNpcInConversation(id)
                || guest && !m.oculus().preview(player, nearest.get().internalId(), gesture)) {
            StormMenus.error(player, "Stand near an NPC that isn't talking to anyone.");
            return;
        }
        if (!guest) {
            m.oculus().bodies().perform(id, gesture);
        }
        player.closeInventory();
        m.plugin.getServer().getScheduler().runTaskLater(m.plugin, () -> {
            if (!guest && !m.conversations.isNpcInConversation(id)) {
                m.oculus().bodies().perform(id, "");
            }
            if (!player.isOnline()) {
                return;
            }
            final InventoryType open = player.getOpenInventory().getType();
            if (open == InventoryType.CRAFTING || open == InventoryType.CREATIVE) {
                reopen.accept(player);
            }
        }, PREVIEW_TICKS);
    }
}
