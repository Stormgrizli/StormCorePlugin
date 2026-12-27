package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.VoiceProfile;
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

/**
 * Standalone "pick a voice and return" GUI. Deliberately separate from
 * {@code VoiceGuiService} (which builds the voice *editor*, not a picker)
 * so this file has no dependency on that class's internal layout and can't
 * be broken by future edits to the voice editor.
 */
public final class VoicePickerGuiService {

    private static final int PAGE_SIZE = 45;

    private VoicePickerGuiService() {
    }

    public static Inventory build(final VoiceManager voiceManager, final String returnSequenceId,
                                  final int returnStepIndex, final int page, final String filter) {
        final List<String> ids = matchingIds(voiceManager, filter);
        final int totalPages = Math.max(1, (int) Math.ceil(ids.size() / (double) PAGE_SIZE));
        final int clamped = Math.max(0, Math.min(page, totalPages - 1));

        final VoicePickerHolder holder = new VoicePickerHolder(returnSequenceId, returnStepIndex, clamped, filter);
        final Inventory inventory = Bukkit.createInventory(holder, 54, Lang.text("Choose Voice").color(NamedTextColor.DARK_PURPLE));
        holder.setInventory(inventory);

        final int from = clamped * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            final int index = from + i;
            if (index >= ids.size()) {
                break;
            }
            inventory.setItem(i, voiceIcon(voiceManager.getVoice(ids.get(index))));
        }

        inventory.setItem(45, item(Material.ARROW, "Previous Page", NamedTextColor.GRAY));
        inventory.setItem(48, item(Material.COMPASS, "\uD83D\uDD0D Search", filter == null ? NamedTextColor.WHITE : NamedTextColor.YELLOW));
        inventory.setItem(49, item(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY));
        inventory.setItem(53, item(Material.ARROW, "Next Page", NamedTextColor.GRAY));
        return inventory;
    }

    private static List<String> matchingIds(final VoiceManager voiceManager, final String filter) {
        final List<String> ids = new ArrayList<>(voiceManager.getSortedVoiceIds());
        if (filter != null && !filter.isBlank()) {
            final String needle = filter.toLowerCase();
            ids.removeIf(id -> !id.toLowerCase().contains(needle));
        }
        return ids;
    }

    private static ItemStack voiceIcon(final VoiceProfile profile) {
        final ItemStack item = new ItemStack(Material.NOTE_BLOCK);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(profile.id()).color(NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Lang.text(profile.sound() == null ? "silent" : VoiceManager.soundKey(profile.sound()))
                .color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack item(final Material material, final String name, final NamedTextColor color) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(name).color(color).decoration(TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }
}