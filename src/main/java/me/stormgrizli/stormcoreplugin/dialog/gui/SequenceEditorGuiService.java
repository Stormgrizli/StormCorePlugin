package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class SequenceEditorGuiService {

    private static final int PAGE_SIZE = 45;

    private SequenceEditorGuiService() {
    }

    public static Inventory buildSequenceEditor(final DialogLibrary dialogLibrary, final String sequenceId) {
        final SequenceEditorHolder holder = new SequenceEditorHolder(sequenceId);
        final Inventory inventory = Bukkit.createInventory(holder, 54, Lang.text("Sequence: " + sequenceId).color(NamedTextColor.DARK_PURPLE));
        holder.setInventory(inventory);
        refreshSequenceEditor(inventory, dialogLibrary, holder);
        return inventory;
    }

    public static void refreshSequenceEditor(final Inventory inventory, final DialogLibrary dialogLibrary, final SequenceEditorHolder holder) {
        inventory.clear();
        final DialogSequence sequence = dialogLibrary.get(holder.getSequenceId()).orElse(null);
        if (sequence == null) {
            return;
        }

        final List<SequenceStep> steps = sequence.steps();
        for (int i = 0; i < steps.size() && i < 36; i++) {
            final boolean selected = i == holder.getSelectedIndex();
            inventory.setItem(i, stepIcon(steps.get(i), i + 1, selected));
        }

        inventory.setItem(45, item(Material.LIME_DYE, "\u2795 Add Step", NamedTextColor.GREEN, "Choose a step type"));
        inventory.setItem(46, item(Material.CYAN_DYE, "\uD83D\uDCC4 Duplicate Step", NamedTextColor.AQUA, "Select a step, then click this"));
        inventory.setItem(47, item(Material.BARRIER, "\uD83D\uDDD1 Delete Step", NamedTextColor.RED, "Select a step, then click this"));
        inventory.setItem(48, item(Material.SPECTRAL_ARROW, "\u25B2 Move Up", NamedTextColor.YELLOW, "Select a step, then click this"));
        inventory.setItem(49, item(Material.SPECTRAL_ARROW, "\u25BC Move Down", NamedTextColor.YELLOW, "Select a step, then click this"));
        inventory.setItem(50, item(Material.EMERALD, "\u25B6 Preview Step", NamedTextColor.GREEN, "Plays only the selected step"));
        inventory.setItem(51, item(Material.NETHER_STAR, "\u25B6 Preview Sequence", NamedTextColor.LIGHT_PURPLE, "Plays the full sequence"));
        inventory.setItem(53, item(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY, "Return to the Dialog Library"));
    }

    public static Inventory buildStepTypeSelector(final String sequenceId) {
        final StepTypeSelectorHolder holder = new StepTypeSelectorHolder(sequenceId);
        final Inventory inventory = Bukkit.createInventory(holder, 27, Lang.text("Add Step").color(NamedTextColor.DARK_PURPLE));
        holder.setInventory(inventory);

        inventory.setItem(10, item(Material.WRITABLE_BOOK, "Message", NamedTextColor.WHITE, "Adventure JSON text, typed with sound"));
        inventory.setItem(11, item(Material.CLOCK, "Wait", NamedTextColor.YELLOW, "Pause before the next step"));
        inventory.setItem(12, item(Material.COMMAND_BLOCK, "Console Command", NamedTextColor.RED, "Runs as console (needs stormcore.dialog.console)"));
        inventory.setItem(13, item(Material.PLAYER_HEAD, "Player Command", NamedTextColor.AQUA, "Runs as the interacting player"));
        inventory.setItem(14, item(Material.BOOKSHELF, "Start Sequence", NamedTextColor.LIGHT_PURPLE, "Chains into another sequence"));
        inventory.setItem(15, item(Material.VILLAGER_SPAWN_EGG, "NPC Sequence", NamedTextColor.GREEN, "Makes another NPC speak"));
        inventory.setItem(16, item(Material.OAK_SIGN, "Choice", NamedTextColor.GOLD, "Clickable answers in chat, each can branch"));
        inventory.setItem(19, item(Material.COMPARATOR, "Condition", NamedTextColor.AQUA, "Branch on permission / item / story flag"));
        inventory.setItem(20, item(Material.RED_BANNER, "Set Flag", NamedTextColor.RED, "Remember a story fact on the player"));
        inventory.setItem(23, item(Material.IRON_DOOR, "Lock", NamedTextColor.GOLD, "Wait for a block change or a command block"));
        inventory.setItem(21, item(Material.LEATHER_BOOTS, "Walk", NamedTextColor.YELLOW, "NPC walks a route, can talk on the way"));
        inventory.setItem(22, item(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY, null));
        if (me.stormgrizli.stormcoreplugin.menu.StormMenus.get().oculus() != null) {
            inventory.setItem(24, item(Material.ENDER_EYE, "Oculus Line", NamedTextColor.AQUA, "Text with a camera shot, gesture and tags"));
            inventory.setItem(25, item(Material.SMITHING_TABLE, "Oculus Action", NamedTextColor.AQUA, "The Oculus NPC does something for the player"));
        }
        return inventory;
    }

    public static Inventory buildSequencePicker(final String targetSequenceId, final UUID pendingNpcId, final int page,
                                                final String filter, final DialogLibrary dialogLibrary) {
        final List<String> ids = matchingSequenceIds(dialogLibrary, filter);
        final int totalPages = Math.max(1, (int) Math.ceil(ids.size() / (double) PAGE_SIZE));
        final int clamped = Math.max(0, Math.min(page, totalPages - 1));

        final SequencePickerHolder holder = new SequencePickerHolder(targetSequenceId, pendingNpcId, clamped, filter);
        final Inventory inventory = Bukkit.createInventory(holder, 54, Lang.text("Choose Sequence").color(NamedTextColor.DARK_PURPLE));
        holder.setInventory(inventory);

        final int from = clamped * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            final int index = from + i;
            if (index >= ids.size()) {
                break;
            }
            final DialogSequence seq = dialogLibrary.get(ids.get(index)).orElseThrow();
            inventory.setItem(i, item(Material.WRITTEN_BOOK, seq.id(), NamedTextColor.LIGHT_PURPLE,
                    seq.displayName() + " (" + seq.steps().size() + " steps)"));
        }
        inventory.setItem(45, item(Material.ARROW, "Previous Page", NamedTextColor.GRAY, null));
        inventory.setItem(48, item(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY, null));
        inventory.setItem(49, item(Material.PAPER, "Page " + (clamped + 1) + " / " + totalPages, NamedTextColor.WHITE, null));
        inventory.setItem(53, item(Material.ARROW, "Next Page", NamedTextColor.GRAY, null));
        return inventory;
    }

    public static Inventory buildNpcPicker(final String targetSequenceId, final int page, final String filter, final NpcManager npcManager) {
        final List<NpcData> npcs = matchingNpcs(npcManager, filter);
        final int totalPages = Math.max(1, (int) Math.ceil(npcs.size() / (double) PAGE_SIZE));
        final int clamped = Math.max(0, Math.min(page, totalPages - 1));

        final NpcPickerHolder holder = new NpcPickerHolder(targetSequenceId, clamped, filter);
        final Inventory inventory = Bukkit.createInventory(holder, 54, Lang.text("Choose NPC").color(NamedTextColor.DARK_PURPLE));
        holder.setInventory(inventory);

        final int from = clamped * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            final int index = from + i;
            if (index >= npcs.size()) {
                break;
            }
            final NpcData npc = npcs.get(index);
            final ItemStack icon = new ItemStack(Material.VILLAGER_SPAWN_EGG);
            final ItemMeta meta = icon.getItemMeta();
            meta.displayName(npc.displayName().decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Lang.text("ID: " + npc.internalId()).color(NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                    Lang.text("Click to pick this NPC").color(NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)));
            icon.setItemMeta(meta);
            inventory.setItem(i, icon);
            holder.setNpcAtSlot(i, npc.persistentNpcId());
        }
        inventory.setItem(45, item(Material.ARROW, "Previous Page", NamedTextColor.GRAY, null));
        inventory.setItem(48, item(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY, null));
        inventory.setItem(49, item(Material.PAPER, "Page " + (clamped + 1) + " / " + totalPages, NamedTextColor.WHITE, null));
        inventory.setItem(53, item(Material.ARROW, "Next Page", NamedTextColor.GRAY, null));
        return inventory;
    }

    private static List<String> matchingSequenceIds(final DialogLibrary dialogLibrary, final String filter) {
        final List<String> ids = new ArrayList<>(dialogLibrary.getSortedIds());
        if (filter != null && !filter.isBlank()) {
            final String needle = filter.toLowerCase();
            ids.removeIf(id -> {
                final DialogSequence seq = dialogLibrary.get(id).orElse(null);
                return seq == null || !(id.toLowerCase().contains(needle) || seq.displayName().toLowerCase().contains(needle));
            });
        }
        return ids;
    }

    private static List<NpcData> matchingNpcs(final NpcManager npcManager, final String filter) {
        final List<NpcData> npcs = new ArrayList<>(npcManager.getAllSorted());
        if (filter != null && !filter.isBlank()) {
            final String needle = filter.toLowerCase();
            npcs.removeIf(n -> {
                final String plainName = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                        .plainText().serialize(n.displayName()).toLowerCase();

                final String uuidStr = n.persistentNpcId().toString().toLowerCase();

                return !(plainName.contains(needle) || uuidStr.contains(needle) || n.internalId().contains(needle));
            });
        }
        return npcs;
    }

    private static ItemStack stepIcon(final SequenceStep step, final int number, final boolean selected) {
        final Material material = switch (step.type()) {
            case "message" -> Material.WRITABLE_BOOK;
            case "wait" -> Material.CLOCK;
            case "run_console_command" -> Material.COMMAND_BLOCK;
            case "run_player_command" -> Material.PLAYER_HEAD;
            case "start_sequence" -> Material.BOOKSHELF;
            case "target_npc_sequence" -> Material.VILLAGER_SPAWN_EGG;
            case "choice" -> Material.OAK_SIGN;
            case "condition" -> Material.COMPARATOR;
            case "set_flag" -> Material.RED_BANNER;
            case "walk" -> Material.LEATHER_BOOTS;
            case "lock" -> Material.IRON_DOOR;
            case "oculus_line" -> Material.ENDER_EYE;
            case "oculus_action" -> Material.SMITHING_TABLE;
            default -> Material.PAPER;
        };
        final NamedTextColor color = selected ? NamedTextColor.GOLD : NamedTextColor.WHITE;
        final ItemStack itemStack = new ItemStack(material);
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(Lang.text(number + ". " + step.summary()).color(color).decoration(TextDecoration.ITALIC, false));
        final boolean editable = step instanceof me.stormgrizli.stormcoreplugin.dialog.step.MessageStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.WalkStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.LockStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.ConditionStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.SetFlagStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.OculusLineStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.OculusActionStep
                || step instanceof me.stormgrizli.stormcoreplugin.dialog.step.WaitStep;
        meta.lore(List.of(Lang.text(selected ? "SELECTED" : editable ? "Click to edit, Shift+Click to select" : "Click to select")
                .color(selected ? NamedTextColor.GOLD : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        itemStack.setItemMeta(meta);
        return itemStack;
    }

    private static ItemStack item(final Material material, final String name, final NamedTextColor color, final String loreLine) {
        final ItemStack itemStack = new ItemStack(material);
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(Lang.text(name).color(color).decoration(TextDecoration.ITALIC, false));
        if (loreLine != null) {
            meta.lore(List.of(Lang.text(loreLine).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        }
        itemStack.setItemMeta(meta);
        return itemStack;
    }
}