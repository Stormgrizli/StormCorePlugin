package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.step.LockStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * GUI for the dialog "Lock" step: the dialog stops until the lock opens — by
 * {@code /storm unlock <key> [players]} (e.g. from a command block) or, for block
 * locks, when a chosen block becomes a chosen type (or changes at all).
 */
public final class LockStepMenus {

    private final StormMenus m;

    LockStepMenus(final StormMenus menus) {
        this.m = menus;
    }

    /** "Lock" in the step type selector: adds a command lock with a fresh key and opens its editor. */
    public void startNew(final Player player, final String sequenceId) {
        final Optional<DialogSequence> sequence = m.dialogLibrary.get(sequenceId);
        if (sequence.isEmpty()) {
            m.openDialogList(player);
            return;
        }
        final List<SequenceStep> steps = new ArrayList<>(sequence.get().steps());
        String base = sequenceId.replaceAll("[^a-z0-9_-]", "_");
        base = base.substring(0, Math.min(base.length(), 34));
        steps.add(LockStep.createDefault(base + "_" + (steps.size() + 1)));
        m.dialogLibrary.save(new DialogSequence(sequence.get().id(), sequence.get().displayName(), steps));
        StormMenus.ok(player, "Lock step added — set it up here.");
        openEditor(player, sequenceId, steps.size() - 1);
    }

    public void openEditor(final Player player, final String sequenceId, final int index) {
        if (!m.require(player, StormMenus.PERM_DIALOG)) {
            return;
        }
        final LockStep lock = load(player, sequenceId, index);
        if (lock == null) {
            return;
        }
        final boolean block = lock.trigger() == LockStep.Trigger.BLOCK;
        final Menu menu = new Menu(4, "Lock Step #" + (index + 1) + " (" + sequenceId + ")");
        m.fill(menu);

        menu.set(4, Icons.item(Material.IRON_DOOR, "The dialog stops here", NamedTextColor.AQUA,
                "until this lock is opened. The player may",
                "walk away; when it's open and they talk to",
                "the NPC again, it continues with the next step."));

        menu.set(10, Icons.action(Material.NAME_TAG, "Lock Key: " + lock.key(),
                "Command block: storm unlock " + lock.key() + " @p",
                "Opened locks are also story flags:", lock.flag() + " (usable in Condition steps)", "",
                "» Click to rename"), (p, t) -> m.ask(p, "New lock key (a-z, 0-9, '_', '-', max 40):", (pp, in) -> {
            final String key = in.trim().toLowerCase(Locale.ROOT);
            if (!LockStep.VALID_KEY.matcher(key).matches()) {
                StormMenus.error(pp, "Lock keys use a-z, 0-9, '_' or '-' (max 40).");
            } else {
                update(sequenceId, index, l -> l.withKey(key));
            }
            openEditor(pp, sequenceId, index);
        }, pp -> openEditor(pp, sequenceId, index)));

        menu.set(12, Icons.action(block ? Material.GRASS_BLOCK : Material.COMMAND_BLOCK,
                "Opened By: " + (block ? "Block (or command)" : "Command only"),
                "Command - only storm unlock opens it", "Block - a block change opens it", "(the command works too)", "",
                "» Click to switch"), (p, t) -> {
            update(sequenceId, index, l -> l.withTrigger(block ? LockStep.Trigger.COMMAND : LockStep.Trigger.BLOCK));
            openEditor(p, sequenceId, index);
        });

        menu.set(14, Icons.action(Material.COMMAND_BLOCK, "Get The Command",
                "Puts a clickable line in chat that", "copies the command for a command block"), (p, t) -> {
            p.closeInventory();
            sendCommand(p, lock.key());
        });

        menu.set(16, Icons.action(Material.OAK_SIGN, "Hint While Locked",
                lock.hint().isBlank() ? "None" : "\"" + shorten(lock.hint()) + "\"",
                "What the NPC says when the player", "talks to it while it's still locked", "",
                "» Click to change"), (p, t) -> m.ask(p,
                "Type the hint (MiniMessage or &-colors, %player% works), or '-' for none:", (pp, in) -> {
                    update(sequenceId, index, l -> l.withHint(in.trim().equals("-") ? "" : in));
                    openEditor(pp, sequenceId, index);
                }, pp -> openEditor(pp, sequenceId, index)));

        if (block) {
            menu.set(20, Icons.action(Material.TARGET, lock.hasBlock()
                            ? "Block: " + lock.world() + " " + lock.x() + ", " + lock.y() + ", " + lock.z() : "Block: not set",
                    lock.hasBlock() ? null : "⚠ Set it, or only the command opens it", "",
                    "Left-click: use the block you look at", "Right-click: teleport there"), (p, t) -> {
                if (t.isRightClick()) {
                    final World world = lock.hasBlock() ? p.getServer().getWorld(lock.world()) : null;
                    if (world != null) {
                        p.teleport(new Location(world, lock.x() + 0.5, lock.y() + 1, lock.z() + 0.5, p.getYaw(), p.getPitch()));
                        p.closeInventory();
                    }
                    return;
                }
                final Block target = p.getTargetBlockExact(8);
                if (target == null) {
                    StormMenus.error(p, "Look at a block (up to 8 blocks away), then click again.");
                    return;
                }
                update(sequenceId, index, l -> l.withBlock(target.getWorld().getName(), target.getX(), target.getY(), target.getZ()));
                StormMenus.ok(p, "Lock block set to " + target.getType().name() + " at " + target.getX() + ", " + target.getY() + ", " + target.getZ() + ".");
                openEditor(p, sequenceId, index);
            });

            final Material wanted = lock.material().isEmpty() ? null : Material.matchMaterial(lock.material());
            menu.set(22, Icons.action(wanted != null && wanted.isItem() ? wanted : Material.STRUCTURE_VOID,
                    "Opens When: " + (lock.material().isEmpty() ? "the block changes" : "it becomes " + lock.material()),
                    "e.g. a player places stone there,", "breaks it (AIR), opens a door...", "",
                    "Left-click: the block in your hand", "Shift+Left: AIR (block removed)", "Right-click: any change"), (p, t) -> {
                final String material;
                if (t.isRightClick()) {
                    material = "";
                } else if (t.isShiftClick()) {
                    material = Material.AIR.name();
                } else {
                    final Material hand = p.getInventory().getItemInMainHand().getType();
                    if (!hand.isBlock() || hand.isAir()) {
                        StormMenus.error(p, "Hold the block it should become, then click again.");
                        return;
                    }
                    material = hand.name();
                }
                update(sequenceId, index, l -> l.withMaterial(material));
                openEditor(p, sequenceId, index);
            });
        }

        menu.set(menu.bottom(4), Icons.danger(Material.BARRIER, "Delete This Step"), (p, t) -> m.confirm(p,
                "Delete lock step #" + (index + 1) + "?", "Players stuck at it will continue normally.", pp -> {
                    m.dialogLibrary.get(sequenceId).ifPresent(seq -> {
                        final List<SequenceStep> steps = new ArrayList<>(seq.steps());
                        if (index < steps.size() && steps.get(index) instanceof LockStep) {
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

    private static void sendCommand(final Player player, final String key) {
        final String command = "storm unlock " + key + " @p";
        player.sendMessage(Lang.text("Command for the command block (click to copy):").color(NamedTextColor.GOLD));
        player.sendMessage(Lang.text("  " + command).color(NamedTextColor.AQUA)
                .hoverEvent(HoverEvent.showText(Lang.text("Click to copy").color(NamedTextColor.GRAY)))
                .clickEvent(ClickEvent.copyToClipboard(command)));
        player.sendMessage(Lang.text("@p = nearest player. Without a player it opens for everyone waiting at this lock.")
                .color(NamedTextColor.GRAY));
    }

    private LockStep load(final Player player, final String sequenceId, final int index) {
        final Optional<DialogSequence> sequence = m.dialogLibrary.get(sequenceId);
        if (sequence.isEmpty()) {
            StormMenus.error(player, "That sequence no longer exists.");
            m.openDialogList(player);
            return null;
        }
        if (index < 0 || index >= sequence.get().steps().size() || !(sequence.get().steps().get(index) instanceof LockStep lock)) {
            StormMenus.error(player, "That lock step moved or was deleted.");
            backToSequence(player, sequenceId);
            return null;
        }
        return lock;
    }

    private void update(final String sequenceId, final int index, final UnaryOperator<LockStep> change) {
        m.dialogLibrary.get(sequenceId).ifPresent(seq -> {
            final List<SequenceStep> steps = new ArrayList<>(seq.steps());
            if (index >= 0 && index < steps.size() && steps.get(index) instanceof LockStep lock) {
                steps.set(index, change.apply(lock));
                m.dialogLibrary.save(new DialogSequence(seq.id(), seq.displayName(), steps));
            }
        });
    }

    private void backToSequence(final Player player, final String sequenceId) {
        if (m.dialogLibrary.has(sequenceId)) {
            player.openInventory(SequenceEditorGuiService.buildSequenceEditor(m.dialogLibrary, sequenceId));
        } else {
            m.openDialogList(player);
        }
    }

    private static String shorten(final String text) {
        return text.length() <= 36 ? text : text.substring(0, 36) + "...";
    }
}
