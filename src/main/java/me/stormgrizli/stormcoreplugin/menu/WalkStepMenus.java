package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcWalker;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.WalkStep;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * GUI for the dialog "Walk" step: create it (pick NPC → pick route) and edit it later —
 * who walks, which route, wait or not, what happens at the end, and the lines said
 * while walking (typed in through the command block importer, like Message steps).
 */
public final class WalkStepMenus {

    private static final Pattern VALID_ROUTE = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final String SPEAKER = "";

    private final StormMenus m;

    WalkStepMenus(final StormMenus menus) {
        this.m = menus;
    }

    // ------------------------------------------------------------------ create

    /** "Walk" in the step type selector: pick who walks, then the route; the step is added and its editor opens. */
    public void startNew(final Player player, final String sequenceId) {
        pickNpc(player, "New Walk: who walks?", p -> backToSequence(p, sequenceId), (p, npc) -> {
            if (npc == null) {
                pickAnyRoute(p, "New Walk: which route?", pp -> startNew(pp, sequenceId), -1, sequenceId,
                        (pp, route) -> add(pp, sequenceId, new WalkStep(SPEAKER, route, true, NpcWalker.EndMode.STAY)));
            } else {
                pickRoute(p, npc, "New Walk: which route?", pp -> startNew(pp, sequenceId),
                        (pp, route) -> add(pp, sequenceId, new WalkStep(npc.internalId(), route, true, NpcWalker.EndMode.STAY)));
            }
        });
    }

    private void add(final Player player, final String sequenceId, final WalkStep step) {
        final Optional<DialogSequence> sequence = m.dialogLibrary.get(sequenceId);
        if (sequence.isEmpty()) {
            StormMenus.error(player, "That sequence no longer exists.");
            m.openDialogList(player);
            return;
        }
        final List<SequenceStep> steps = new ArrayList<>(sequence.get().steps());
        steps.add(step);
        m.dialogLibrary.save(new DialogSequence(sequence.get().id(), sequence.get().displayName(), steps));
        StormMenus.ok(player, "Walk step added — set it up here.");
        openEditor(player, sequenceId, steps.size() - 1);
    }

    // ------------------------------------------------------------------ edit

    public void openEditor(final Player player, final String sequenceId, final int index) {
        if (!m.require(player, StormMenus.PERM_DIALOG)) {
            return;
        }
        final WalkStep step = load(player, sequenceId, index);
        if (step == null) {
            return;
        }
        final NpcData npc = step.npc().isEmpty() ? null : m.npcManager.getByInternalId(step.npc()).orElse(null);
        final boolean routeExists = npc != null && npc.routes().containsKey(step.route());

        final Menu menu = new Menu(6, "Walk Step #" + (index + 1) + " (" + sequenceId + ")");
        for (int s = 18; s < 27; s++) {
            menu.set(s, Icons.filler());
        }
        m.fillBottom(menu);

        // --- settings row
        menu.set(1, Icons.action(Material.VILLAGER_SPAWN_EGG, "Who Walks: " + (step.npc().isEmpty() ? "the speaker" : step.npc()),
                step.npc().isEmpty() ? "Whoever is talking at that moment" : npc == null ? "⚠ No NPC with this id!" : "NPC: " + npc.displayNamePlain(),
                "", "» Click to choose"), (p, t) -> pickNpc(p, "Who walks?", pp -> openEditor(pp, sequenceId, index),
                (pp, picked) -> {
                    update(pp, sequenceId, index, w -> w.withNpc(picked == null ? SPEAKER : picked.internalId()));
                    openEditor(pp, sequenceId, index);
                }));
        menu.set(2, Icons.action(routeExists || npc == null ? Material.MAP : Material.BARRIER, "Route: " + step.route(),
                npc == null ? "The speaker must have a route with this name"
                        : routeExists ? npc.routes().get(step.route()).size() + " point(s)" : "⚠ " + npc.internalId() + " has no route '" + step.route() + "'",
                "", "» Click to choose"), (p, t) -> {
            if (npc == null) {
                pickAnyRoute(p, "Which route?", pp -> openEditor(pp, sequenceId, index), index, sequenceId, (pp, route) -> {
                    update(pp, sequenceId, index, w -> w.withRoute(route));
                    openEditor(pp, sequenceId, index);
                });
            } else {
                pickRoute(p, npc, "Which route?", pp -> openEditor(pp, sequenceId, index), (pp, route) -> {
                    update(pp, sequenceId, index, w -> w.withRoute(route));
                    openEditor(pp, sequenceId, index);
                });
            }
        });
        if (npc != null) {
            menu.set(3, Icons.action(Material.LIGHTNING_ROD, "Edit Route Points", "Opens '" + step.route() + "' of " + npc.internalId(),
                    "(add points where you stand)"), (p, t) -> m.npcs().openRoute(p, npc.persistentNpcId(), step.route(), 0));
            final int count = npc.routes().getOrDefault(step.route(), List.of()).size();
            menu.set(4, Icons.action(Material.LIME_DYE, "➕ Add Point Here", "Adds your position to '" + step.route() + "'",
                    "as point #" + (count + 1), "", "Walk there, open /storm, click again"), (p, t) -> {
                m.npcs().appendPoint(p, npc.persistentNpcId(), step.route());
                openEditor(p, sequenceId, index);
            });
        } else {
            menu.set(3, Icons.action(Material.LIGHTNING_ROD, "Edit Route Points", "The speaker is only known in play,",
                    "so choose whose '" + step.route() + "' to edit"), (p, t) -> pickRouteOwner(p, step.route(),
                    pp -> openEditor(pp, sequenceId, index), (pp, owner) -> m.npcs().openRoute(pp, owner.persistentNpcId(), step.route(), 0)));
            menu.set(4, Icons.action(Material.LIME_DYE, "➕ Add Point Here", "Adds your position to '" + step.route() + "'",
                    "of the NPC you choose", "(then its route editor opens)"), (p, t) -> pickRouteOwner(p, step.route(),
                    pp -> openEditor(pp, sequenceId, index), (pp, owner) -> {
                        if (m.npcs().appendPoint(pp, owner.persistentNpcId(), step.route()) > 0) {
                            m.npcs().openRoute(pp, owner.persistentNpcId(), step.route(), 0);
                        } else {
                            openEditor(pp, sequenceId, index);
                        }
                    }));
        }
        menu.set(5, Icons.toggle("Dialog Waits Until Arrived", step.waitForArrival(),
                step.waitForArrival() ? "The next step runs when the NPC is there" : "The next step runs right away",
                step.lines().isEmpty() ? null : "(the walking lines play first either way)"), (p, t) -> {
            update(p, sequenceId, index, w -> w.withWait(!w.waitForArrival()));
            openEditor(p, sequenceId, index);
        });
        // --- after arriving (only matters while the dialog waits for the arrival)
        final String noEffect = step.waitForArrival() ? null : "(only when the dialog waits until arrived)";
        menu.set(14, Icons.toggle("After Arriving: Wait For Click", step.clickAfterArrival(),
                step.clickAfterArrival() ? "The next line starts when the player clicks the NPC"
                        : "The next line starts by itself (as before)", noEffect), (p, t) -> {
            update(p, sequenceId, index, w -> w.withClickAfterArrival(!w.clickAfterArrival()));
            openEditor(p, sequenceId, index);
        });
        menu.set(15, Icons.toggle("Wait For A Player Who Fell Behind", step.waitForPlayer(),
                step.waitForPlayer() ? "The talk doesn't end if the player is far" : "The talk ends if the player is far",
                step.waitForPlayer() ? (step.clickAfterArrival() ? "until they come and click" : "and goes on once they come close")
                        : "from the NPC when it arrives", noEffect), (p, t) -> {
            update(p, sequenceId, index, w -> w.withWaitForPlayer(!w.waitForPlayer()));
            openEditor(p, sequenceId, index);
        });
        menu.set(6, Icons.action(endIcon(step.endMode()), "At The End: " + endName(step.endMode()),
                "Stay There - stays at the last point", "Come Back - walks back home", "Make It Home - last point becomes its home",
                "", "» Click to switch"), (p, t) -> {
            final NpcWalker.EndMode[] values = NpcWalker.EndMode.values();
            update(p, sequenceId, index, w -> w.withEndMode(values[(w.endMode().ordinal() + 1) % values.length]));
            openEditor(p, sequenceId, index);
        });
        menu.set(7, npc != null && routeExists
                ? Icons.action(Material.EMERALD, "▶ Test Walk", "The NPC walks the route now", "(lines are not played)")
                : Icons.item(Material.GRAY_DYE, "▶ Test Walk", NamedTextColor.DARK_GRAY, "Needs a specific NPC with this route"), (p, t) -> {
            if (npc == null || !routeExists) {
                return;
            }
            try {
                m.npcManager.getWalker().walkRoute(npc, step.route(), step.endMode(), null);
                p.closeInventory();
                StormMenus.ok(p, npc.internalId() + " is walking '" + step.route() + "'.");
            } catch (final IllegalArgumentException e) {
                StormMenus.error(p, e.getMessage());
            }
        });

        // --- lines said while walking
        menu.set(22, Icons.item(Material.WRITABLE_BOOK, "Lines Said While Walking: " + step.lines().size(), NamedTextColor.GOLD,
                "Shown one after another while the NPC walks.",
                "Typed in with the command block, like a Message.", "", "Below: left-click edit text, right-click remove,",
                "shift+left move up"));
        for (int i = 0; i < step.lines().size() && i < WalkStep.MAX_LINES; i++) {
            final int line = i;
            final String plain = PlainTextComponentSerializer.plainText().serialize(step.lines().get(i).component());
            menu.set(27 + i, Icons.item(Material.PAPER, "Line " + (i + 1), NamedTextColor.YELLOW,
                    plain.length() <= 40 ? plain : plain.substring(0, 40) + "...", "",
                    "Left: change text   Right: remove", "Shift+Left: move up"), (p, t) -> {
                if (t.isRightClick()) {
                    editLines(p, sequenceId, index, lines -> lines.remove(line));
                    openEditor(p, sequenceId, index);
                } else if (t.isShiftClick()) {
                    editLines(p, sequenceId, index, lines -> {
                        if (line > 0) {
                            Collections.swap(lines, line, line - 1);
                        }
                    });
                    openEditor(p, sequenceId, index);
                } else {
                    m.importer.startImport(p, component -> {
                        editLines(p, sequenceId, index, lines -> lines.set(line, lines.get(line).withComponent(component)));
                        openEditor(p, sequenceId, index);
                    }, () -> openEditor(p, sequenceId, index));
                }
            });
        }

        // --- bottom bar
        menu.set(menu.bottom(1), step.lines().size() < WalkStep.MAX_LINES
                ? Icons.action(Material.LIME_DYE, "➕ Add Line", "Paste the text into the command block", "that appears (JSON / MiniMessage)")
                : Icons.item(Material.GRAY_DYE, "Max " + WalkStep.MAX_LINES + " lines", NamedTextColor.DARK_GRAY), (p, t) -> {
            if (step.lines().size() >= WalkStep.MAX_LINES) {
                return;
            }
            m.importer.startImport(p, component -> {
                editLines(p, sequenceId, index, lines -> lines.add(WalkStep.newLine(component)));
                StormMenus.ok(p, "Line added.");
                openEditor(p, sequenceId, index);
            }, () -> openEditor(p, sequenceId, index));
        });
        menu.set(menu.bottom(4), Icons.danger(Material.BARRIER, "Delete This Step"), (p, t) -> m.confirm(p,
                "Delete walk step #" + (index + 1) + "?", step.lines().size() + " line(s) inside are deleted too.", pp -> {
                    m.dialogLibrary.get(sequenceId).ifPresent(seq -> {
                        final List<SequenceStep> steps = new ArrayList<>(seq.steps());
                        if (index < steps.size() && steps.get(index) instanceof WalkStep) {
                            steps.remove(index);
                            m.dialogLibrary.save(new DialogSequence(seq.id(), seq.displayName(), steps));
                        }
                    });
                    backToSequence(pp, sequenceId);
                }, pp -> openEditor(pp, sequenceId, index)));
        m.nav(menu, p -> backToSequence(p, sequenceId));
        menu.remember(p -> openEditor(p, sequenceId, index));
        menu.open(player);
    }

    // ------------------------------------------------------------------ pickers

    /** NPC picker with a "the speaker" option (delivered as null). */
    private void pickNpc(final Player player, final String title, final Consumer<Player> back, final BiConsumer<Player, NpcData> onPick) {
        final List<NpcData> all = m.npcManager.getAllSorted();
        final Menu menu = new Menu(6, title);
        m.fillBottom(menu);
        menu.set(0, Icons.item(Material.PLAYER_HEAD, "The Speaker", NamedTextColor.AQUA,
                "Whoever is talking at that moment", "(handy for reusable dialogs)"), (p, t) -> onPick.accept(p, null));
        for (int i = 0; i < all.size() && i < 44; i++) {
            final NpcData npc = all.get(i);
            menu.set(i + 1, Icons.item(Material.VILLAGER_SPAWN_EGG, npc.displayName(), "ID: " + npc.internalId(),
                    "Routes: " + (npc.routes().isEmpty() ? "none yet" : String.join(", ", npc.routes().keySet()))),
                    (p, t) -> onPick.accept(p, npc));
        }
        m.nav(menu, back);
        menu.open(player);
    }

    /** Whose copy of {@code route} to edit, for steps walked by "the speaker". NPCs that already have it come first. */
    private void pickRouteOwner(final Player player, final String route, final Consumer<Player> back, final BiConsumer<Player, NpcData> onPick) {
        final List<NpcData> all = new ArrayList<>(m.npcManager.getAllSorted());
        all.sort(java.util.Comparator.comparing((NpcData n) -> !n.routes().containsKey(route)));
        final Menu menu = new Menu(6, "Whose route '" + route + "'?");
        m.fillBottom(menu);
        for (int i = 0; i < all.size() && i < 45; i++) {
            final NpcData npc = all.get(i);
            final boolean has = npc.routes().containsKey(route);
            menu.set(i, Icons.item(has ? Material.FILLED_MAP : Material.VILLAGER_SPAWN_EGG, npc.displayName(), "ID: " + npc.internalId(),
                    has ? npc.routes().get(route).size() + " point(s)" : "No such route yet — it will be created"),
                    (p, t) -> onPick.accept(p, npc));
        }
        if (all.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No NPCs yet", NamedTextColor.GRAY));
        }
        m.nav(menu, back);
        menu.open(player);
    }

    private void pickRoute(final Player player, final NpcData npc, final String title, final Consumer<Player> back,
                           final BiConsumer<Player, String> onPick) {
        final List<String> names = new ArrayList<>(npc.routes().keySet());
        Collections.sort(names);
        final Menu menu = new Menu(6, title);
        m.fillBottom(menu);
        for (int i = 0; i < names.size() && i < 45; i++) {
            final String name = names.get(i);
            menu.set(i, Icons.item(Material.MAP, name, NamedTextColor.YELLOW, npc.routes().get(name).size() + " point(s)"),
                    (p, t) -> onPick.accept(p, name));
        }
        if (names.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, npc.internalId() + " has no routes yet", NamedTextColor.GRAY,
                    "Use \"New Route\" below — the step", "will use it; add its points later."));
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ New Route", "Type a name; add its points later",
                "with \"Edit Route Points\""), (p, t) -> m.ask(p, "Name of the new route (a-z, 0-9, '_', '-'):", (pp, in) -> {
            final String name = in.trim().toLowerCase(Locale.ROOT);
            if (!VALID_ROUTE.matcher(name).matches()) {
                StormMenus.error(pp, "Route names use a-z, 0-9, '_' or '-' (max 32).");
                pickRoute(pp, npc, title, back, onPick);
                return;
            }
            onPick.accept(pp, name);
        }, pp -> pickRoute(pp, npc, title, back, onPick)));
        m.nav(menu, back);
        menu.open(player);
    }

    /**
     * For "the speaker" the NPC isn't known while editing: lists every route name any NPC has
     * (the speaker needs a route with that name). "New Route" still takes a typed name.
     */
    private void pickAnyRoute(final Player player, final String title, final Consumer<Player> back, final int index,
                              final String sequenceId, final BiConsumer<Player, String> onPick) {
        final java.util.SortedMap<String, List<String>> owners = new java.util.TreeMap<>();
        for (final NpcData npc : m.npcManager.getAllSorted()) {
            for (final String route : npc.routes().keySet()) {
                owners.computeIfAbsent(route, r -> new ArrayList<>()).add(npc.internalId());
            }
        }
        final List<String> names = new ArrayList<>(owners.keySet());
        final Menu menu = new Menu(6, title);
        m.fillBottom(menu);
        for (int i = 0; i < names.size() && i < 45; i++) {
            final String name = names.get(i);
            final List<String> npcs = owners.get(name);
            menu.set(i, Icons.item(Material.MAP, net.kyori.adventure.text.Component.text(name).color(NamedTextColor.YELLOW),
                    "NPCs with this route:", npcs.size() <= 4 ? String.join(", ", npcs) : String.join(", ", npcs.subList(0, 4)) + " +" + (npcs.size() - 4)),
                    (p, t) -> onPick.accept(p, name));
        }
        if (names.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No NPC has routes yet", NamedTextColor.GRAY,
                    "Use \"New Route\" below and add", "its points on the NPC later."));
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ New Route", "Type a name; the speaking NPC",
                "needs a route with that name"), (p, t) -> askRouteName(p, sequenceId, index, null));
        m.nav(menu, back);
        menu.open(player);
    }

    /** For "the speaker" the NPC isn't known while editing, so the route name is typed. index -1 = new step. */
    private void askRouteName(final Player player, final String sequenceId, final int index, final String current) {
        m.ask(player, "Route name the speaking NPC should walk (a-z, 0-9, '_', '-')" + (current == null ? ":" : ", now '" + current + "':"),
                (p, in) -> {
                    final String name = in.trim().toLowerCase(Locale.ROOT);
                    if (!VALID_ROUTE.matcher(name).matches()) {
                        StormMenus.error(p, "Route names use a-z, 0-9, '_' or '-' (max 32).");
                        askRouteName(p, sequenceId, index, current);
                        return;
                    }
                    if (index < 0) {
                        add(p, sequenceId, new WalkStep(SPEAKER, name, true, NpcWalker.EndMode.STAY));
                    } else {
                        update(p, sequenceId, index, w -> w.withRoute(name));
                        openEditor(p, sequenceId, index);
                    }
                },
                p -> {
                    if (index < 0) {
                        backToSequence(p, sequenceId);
                    } else {
                        openEditor(p, sequenceId, index);
                    }
                });
    }

    // ------------------------------------------------------------------ helpers

    private WalkStep load(final Player player, final String sequenceId, final int index) {
        final Optional<DialogSequence> sequence = m.dialogLibrary.get(sequenceId);
        if (sequence.isEmpty()) {
            StormMenus.error(player, "That sequence no longer exists.");
            m.openDialogList(player);
            return null;
        }
        if (index < 0 || index >= sequence.get().steps().size() || !(sequence.get().steps().get(index) instanceof WalkStep walk)) {
            StormMenus.error(player, "That walk step moved or was deleted.");
            backToSequence(player, sequenceId);
            return null;
        }
        return walk;
    }

    private void update(final Player player, final String sequenceId, final int index, final UnaryOperator<WalkStep> change) {
        m.dialogLibrary.get(sequenceId).ifPresent(seq -> {
            final List<SequenceStep> steps = new ArrayList<>(seq.steps());
            if (index >= 0 && index < steps.size() && steps.get(index) instanceof WalkStep walk) {
                steps.set(index, change.apply(walk));
                m.dialogLibrary.save(new DialogSequence(seq.id(), seq.displayName(), steps));
            }
        });
    }

    private void editLines(final Player player, final String sequenceId, final int index, final Consumer<List<MessageStep>> change) {
        update(player, sequenceId, index, w -> {
            final List<MessageStep> lines = new ArrayList<>(w.lines());
            change.accept(lines);
            return w.withLines(lines);
        });
    }

    private void backToSequence(final Player player, final String sequenceId) {
        if (m.dialogLibrary.has(sequenceId)) {
            player.openInventory(SequenceEditorGuiService.buildSequenceEditor(m.dialogLibrary, sequenceId));
        } else {
            m.openDialogList(player);
        }
    }

    private static Material endIcon(final NpcWalker.EndMode mode) {
        return switch (mode) {
            case STAY -> Material.OAK_SIGN;
            case RETURN -> Material.RED_BED;
            case SET_HOME -> Material.LODESTONE;
        };
    }

    private static String endName(final NpcWalker.EndMode mode) {
        return switch (mode) {
            case STAY -> "Stay There";
            case RETURN -> "Come Back";
            case SET_HOME -> "Make It Home";
        };
    }
}
