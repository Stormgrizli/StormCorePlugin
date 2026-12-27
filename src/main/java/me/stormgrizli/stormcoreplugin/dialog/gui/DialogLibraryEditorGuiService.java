package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** Builds the top-level Dialog Library browser and its delete-confirmation screen. */
public final class DialogLibraryEditorGuiService {

    private static final int PAGE_SIZE = 36;

    private DialogLibraryEditorGuiService() {
    }

    public static Inventory buildListInventory(final DialogLibrary dialogLibrary, final int page, final String filter) {
        return buildListInventory(dialogLibrary, page, filter, null);
    }

    public static Inventory buildListInventory(final DialogLibrary dialogLibrary, final int page, final String filter, final String selectedId) {
        final List<String> ids = matchingIds(dialogLibrary, filter);
        final int totalPages = Math.max(1, (int) Math.ceil(ids.size() / (double) PAGE_SIZE));
        final int clamped = Math.max(0, Math.min(page, totalPages - 1));

        final DialogLibraryListHolder holder = new DialogLibraryListHolder(clamped, filter);
        final Inventory inventory = Bukkit.createInventory(holder, 54, title(filter, clamped, totalPages));
        holder.setInventory(inventory);

        final int from = clamped * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            final int index = from + i;
            if (index >= ids.size()) {
                break;
            }
            final DialogSequence sequence = dialogLibrary.get(ids.get(index)).orElseThrow();
            inventory.setItem(i, sequenceIcon(sequence, sequence.id().equals(selectedId)));
        }

        inventory.setItem(45, coloredItem(Material.LIME_DYE, "\u2795 New Sequence", NamedTextColor.GREEN, "Create a new dialog sequence"));
        inventory.setItem(46, coloredItem(Material.CYAN_DYE, "\uD83D\uDCC4 Duplicate", NamedTextColor.AQUA, "Select a sequence, then click this"));
        inventory.setItem(47, coloredItem(Material.NAME_TAG, "\u270F Rename", NamedTextColor.YELLOW, "Select a sequence, then click this"));
        inventory.setItem(48, coloredItem(Material.COMPASS, "\uD83D\uDD0D Search", NamedTextColor.WHITE,
                filter == null ? "No filter active" : "Filter: " + filter));
        inventory.setItem(49, coloredItem(Material.ARROW, "Previous Page", NamedTextColor.GRAY, null));
        inventory.setItem(50, coloredItem(Material.EMERALD, "\u25B6 Preview", NamedTextColor.GREEN, "Select a sequence, then click this"));
        inventory.setItem(51, coloredItem(Material.ARROW, "Next Page", NamedTextColor.GRAY, null));
        inventory.setItem(52, coloredItem(Material.BARRIER, "\uD83D\uDDD1 Delete", NamedTextColor.RED, "Select a sequence, then click this"));
        inventory.setItem(53, coloredItem(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY, "Main menu"));

        return inventory;
    }

    public static Inventory buildConfirmInventory(final String sequenceId, final int returnPage) {
        final DialogLibraryConfirmHolder holder = new DialogLibraryConfirmHolder(sequenceId, returnPage);
        final Inventory inventory = Bukkit.createInventory(holder, 27,
                Lang.text("Delete '" + sequenceId + "'?").color(NamedTextColor.RED));
        holder.setInventory(inventory);

        inventory.setItem(11, coloredItem(Material.LIME_WOOL, "YES", NamedTextColor.GREEN, "Permanently delete '" + sequenceId + "'"));
        inventory.setItem(15, coloredItem(Material.RED_WOOL, "NO", NamedTextColor.RED, "Cancel"));
        return inventory;
    }

    private static List<String> matchingIds(final DialogLibrary dialogLibrary, final String filter) {
        final List<String> ids = new ArrayList<>(dialogLibrary.getSortedIds());
        if (filter != null && !filter.isBlank()) {
            final String needle = filter.toLowerCase();
            ids.removeIf(id -> {
                final DialogSequence seq = dialogLibrary.get(id).orElse(null);
                return seq == null || !(id.contains(needle) || seq.displayName().toLowerCase().contains(needle));
            });
        }
        return ids;
    }

    private static Component title(final String filter, final int page, final int totalPages) {
        final String suffix = filter == null ? "" : " [" + filter + "]";
        return Lang.text("Dialog Library" + suffix + " (" + (page + 1) + "/" + totalPages + ")").color(NamedTextColor.DARK_PURPLE);
    }

    private static ItemStack sequenceIcon(final DialogSequence sequence, final boolean selected) {
        final ItemStack item = new ItemStack(selected ? Material.ENCHANTED_BOOK : Material.WRITTEN_BOOK);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(sequence.id()).color(selected ? NamedTextColor.GOLD : NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Lang.text(sequence.displayName()).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Lang.text(sequence.steps().size() + " step(s)").color(NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                Lang.text(selected ? "SELECTED" : "Left-click: select").color(selected ? NamedTextColor.GOLD : NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false),
                Lang.text("Right-click: open editor").color(NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        ));
        item.setItemMeta(meta);
        return item;
    }

    static ItemStack coloredItem(final Material material, final String name, final NamedTextColor color, final String loreLine) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(name).color(color).decoration(TextDecoration.ITALIC, false));
        if (loreLine != null) {
            meta.lore(List.of(Lang.text(loreLine).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        }
        item.setItemMeta(meta);
        return item;
    }
}