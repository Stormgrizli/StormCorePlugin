package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

/** Item builders shared by every menu, so all screens look the same. */
public final class Icons {

    private Icons() {
    }

    public static ItemStack item(final Material material, final String name, final TextColor color, final String... lore) {
        return item(material, Lang.text(name).color(color), lore);
    }

    public static ItemStack item(final Material material, final Component name, final String... lore) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        final List<Component> lines = new ArrayList<>();
        for (final String line : lore) {
            if (line != null) {
                lines.add(Lang.text(line).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
        }
        meta.lore(lines);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    /** A category / sub-menu button (gold title, "Click to open" hint). */
    public static ItemStack category(final Material material, final String name, final String... lore) {
        final String[] lines = new String[lore.length + 2];
        System.arraycopy(lore, 0, lines, 0, lore.length);
        lines[lore.length] = "";
        lines[lore.length + 1] = "» Click to open";
        // (each line is translated in item())
        return item(material, name, NamedTextColor.GOLD, lines);
    }

    public static ItemStack action(final Material material, final String name, final String... lore) {
        return item(material, name, NamedTextColor.YELLOW, lore);
    }

    public static ItemStack danger(final Material material, final String name, final String... lore) {
        return item(material, name, NamedTextColor.RED, lore);
    }

    public static ItemStack toggle(final String name, final boolean on, final String... lore) {
        return item(on ? Material.LIME_DYE : Material.GRAY_DYE, Lang.text(name).append(Component.text(": ")).color(NamedTextColor.YELLOW)
                .append(Lang.text(on ? "ON" : "OFF").color(on ? NamedTextColor.GREEN : NamedTextColor.RED)), lore);
    }

    public static ItemStack head(final OfflinePlayer owner, final String name, final String... lore) {
        final ItemStack item = item(Material.PLAYER_HEAD, name, NamedTextColor.GOLD, lore);
        final SkullMeta meta = (SkullMeta) item.getItemMeta();
        meta.setOwningPlayer(owner);
        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack filler() {
        final ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.empty());
        meta.setHideTooltip(true);
        item.setItemMeta(meta);
        return item;
    }
}
