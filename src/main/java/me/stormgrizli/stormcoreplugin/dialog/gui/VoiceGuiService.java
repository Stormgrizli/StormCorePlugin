package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.VoiceProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class VoiceGuiService {

    private static final int LIST_PAGE_SIZE = 45;
    private static final int SOUNDS_PER_PAGE = 45;

    private VoiceGuiService() {
    }

    public static Inventory buildListInventory(final VoiceManager voiceManager, final int page, final String filter) {
        final List<String> ids = matchingVoiceIds(voiceManager, filter);
        final int totalPages = Math.max(1, (int) Math.ceil(ids.size() / (double) LIST_PAGE_SIZE));
        final int clampedPage = Math.max(0, Math.min(page, totalPages - 1));

        final VoiceListHolder holder = new VoiceListHolder(clampedPage, filter);
        final Inventory inventory = Bukkit.createInventory(holder, 54, Lang.text("Voice Editor"));
        holder.setInventory(inventory);

        final int from = clampedPage * LIST_PAGE_SIZE;
        for (int i = 0; i < LIST_PAGE_SIZE; i++) {
            final int index = from + i;
            if (index >= ids.size()) {
                break;
            }
            inventory.setItem(i, buildVoiceIcon(voiceManager.getVoice(ids.get(index))));
        }

        inventory.setItem(45, namedItem(Material.ARROW, "Previous Page", null));
        inventory.setItem(46, namedItem(Material.HEAVY_CORE, "\u2795 Create Profile", "Click, then type a name in chat"));
        inventory.setItem(47, namedItem(Material.BARRIER, "\uD83D\uDDD1 Toggle Delete Mode", "Click a profile to delete while active"));
        inventory.setItem(48, namedItem(Material.CLOCK, "\u27F3 Reload", "Reload voices.yml from disk"));
        inventory.setItem(49, namedItem(Material.PAPER, "Page " + (clampedPage + 1) + " / " + totalPages, null));
        inventory.setItem(52, namedItem(Material.OAK_DOOR, "\u2B05 Back", "Main menu"));
        inventory.setItem(50, namedItem(Material.COMPASS, "Search", filter == null ? "No filter active" : "Filter: " + filter));
        inventory.setItem(53, namedItem(Material.ARROW, "Next Page", null));

        return inventory;
    }

    private static List<String> matchingVoiceIds(final VoiceManager voiceManager, final String filter) {
        final List<String> ids = new ArrayList<>(voiceManager.getSortedVoiceIds());
        if (filter != null && !filter.isBlank()) {
            final String needle = filter.toLowerCase();
            ids.removeIf(id -> !id.toLowerCase().contains(needle));
        }
        return ids;
    }

    private static ItemStack buildVoiceIcon(final VoiceProfile profile) {
        final ItemStack item = new ItemStack(Material.NOTE_BLOCK);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(profile.id()).color(NamedTextColor.GOLD));
        meta.lore(List.of(
                Lang.text("Sound: " + soundName(profile)).color(NamedTextColor.GRAY),
                Lang.text("Volume: " + profile.volume()).color(NamedTextColor.GRAY),
                Lang.text("Pitch: " + profile.pitch()).color(NamedTextColor.GRAY),
                Lang.text("Interval: " + profile.minimumIntervalMillis() + "ms").color(NamedTextColor.GRAY),
                Lang.text("Shift+Right-Click to delete").color(NamedTextColor.DARK_GRAY)
        ));
        item.setItemMeta(meta);
        return item;
    }

    public static Inventory buildEditorInventory(final VoiceManager voiceManager, final String voiceId) {
        final VoiceEditorHolder holder = new VoiceEditorHolder(voiceId);
        final Inventory inventory = Bukkit.createInventory(holder, 27, Lang.text("Voice: " + voiceId));
        holder.setInventory(inventory);
        refreshEditorInventory(inventory, voiceManager, voiceId);
        return inventory;
    }

    public static void refreshEditorInventory(final Inventory inventory, final VoiceManager voiceManager, final String voiceId) {
        final VoiceProfile profile = voiceManager.getVoice(voiceId);
        inventory.clear();

        inventory.setItem(4, infoItem(profile));

        inventory.setItem(9, namedItem(Material.JUKEBOX, "Change Sound", "Current: " + soundName(profile)));
        inventory.setItem(10, namedItem(Material.PRISMARINE_SHARD, "Increase Volume", "+0.1 -> " + profile.volume()));
        inventory.setItem(11, namedItem(Material.PRISMARINE_CRYSTALS, "Decrease Volume", "-0.1 -> " + profile.volume()));
        inventory.setItem(12, namedItem(Material.INK_SAC, "Increase Pitch", "+0.1 -> " + profile.pitch()));
        inventory.setItem(13, namedItem(Material.GLOW_INK_SAC, "Decrease Pitch", "-0.1 -> " + profile.pitch()));
        inventory.setItem(14, namedItem(Material.COMPASS, "Increase Interval", "+10ms -> " + profile.minimumIntervalMillis()));
        inventory.setItem(15, namedItem(Material.RECOVERY_COMPASS, "Decrease Interval", "-10ms -> " + profile.minimumIntervalMillis()));
        inventory.setItem(16, namedItem(Material.EMERALD, "Test Voice", "Plays a short test dialog"));
        inventory.setItem(17, namedItem(Material.BARRIER, "Reset To Default", "Silent, vol/pitch 1, 100ms"));

        inventory.setItem(19, namedItem(Material.NAME_TAG, "Rename Profile", "Click, then type new name in chat"));
        inventory.setItem(20, namedItem(Material.CYAN_DYE, "Duplicate Profile", "Creates " + profile.id() + "_copy"));
        inventory.setItem(25, namedItem(Material.HONEYCOMB, "Save", "Changes auto-save"));
        inventory.setItem(26, namedItem(Material.ARROW, "Back", null));

    }

    private static ItemStack infoItem(final VoiceProfile profile) {
        final ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(profile.id()).color(NamedTextColor.GOLD));
        meta.lore(List.of(
                Lang.text("Sound: " + soundName(profile)).color(NamedTextColor.GRAY),
                Lang.text("Volume: " + profile.volume()).color(NamedTextColor.GRAY),
                Lang.text("Pitch: " + profile.pitch()).color(NamedTextColor.GRAY),
                Lang.text("Interval: " + profile.minimumIntervalMillis() + "ms").color(NamedTextColor.GRAY)
        ));
        item.setItemMeta(meta);
        return item;
    }

    public static Inventory buildConfirmInventory(final String voiceId, final int returnPage) {
        final VoiceDeleteConfirmHolder holder = new VoiceDeleteConfirmHolder(voiceId, returnPage);
        final Inventory inventory = Bukkit.createInventory(holder, 27, Lang.text("Delete '" + voiceId + "'?"));
        holder.setInventory(inventory);

        inventory.setItem(11, namedItem(Material.LIME_WOOL, "YES", "Permanently delete '" + voiceId + "'"));
        inventory.setItem(15, namedItem(Material.RED_WOOL, "NO", "Cancel"));
        return inventory;
    }

    public static Inventory buildSoundSelectorInventory(final String targetVoiceId, final int page, final String filter) {
        final SoundSelectorHolder holder = new SoundSelectorHolder(targetVoiceId, page, filter);
        final Inventory inventory = Bukkit.createInventory(holder, 54, Lang.text("Select Sound (page " + (page + 1) + ")"));
        holder.setInventory(inventory);
        refreshSoundSelector(inventory, holder);
        return inventory;
    }

    public static void refreshSoundSelector(final Inventory inventory, final SoundSelectorHolder holder) {
        inventory.clear();

        final List<Sound> matches = matchingSounds(holder.getFilter());
        final int from = holder.getPage() * SOUNDS_PER_PAGE;

        for (int i = 0; i < SOUNDS_PER_PAGE; i++) {
            final int index = from + i;
            if (index >= matches.size()) {
                break;
            }
            inventory.setItem(i, namedItem(Material.NOTE_BLOCK, VoiceManager.soundKey(matches.get(index)), "Click to assign"));
        }

        inventory.setItem(45, namedItem(Material.ARROW, "Previous Page", null));
        inventory.setItem(48, namedItem(Material.BARRIER, "Back", null));
        inventory.setItem(49, namedItem(Material.NAME_TAG, "Search", holder.getFilter() == null ? "none" : holder.getFilter()));
        inventory.setItem(53, namedItem(Material.ARROW, "Next Page", null));
    }

    public static List<Sound> matchingSounds(final String filter) {
        final List<Sound> sounds = new ArrayList<>(Registry.SOUNDS.stream().toList());
        sounds.sort(Comparator.comparing(VoiceManager::soundKey));
        if (filter == null || filter.isBlank()) {
            return sounds;
        }
        final String needle = filter.toLowerCase();
        sounds.removeIf(s -> !VoiceManager.soundKey(s).contains(needle));
        return sounds;
    }

    private static String soundName(final VoiceProfile profile) {
        return VoiceManager.soundKey(profile.sound());
    }

    private static ItemStack namedItem(final Material material, final String name, final String loreLine) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(name).color(NamedTextColor.YELLOW));
        if (loreLine != null) {
            meta.lore(List.of(Lang.text(loreLine).color(NamedTextColor.GRAY)));
        }
        item.setItemMeta(meta);
        return item;
    }
}