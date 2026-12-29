package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.AdvanceMode;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.Visibility;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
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

public final class MessageStepEditorGuiService {

    private MessageStepEditorGuiService() {
    }

    public static Inventory buildEditor(final DialogLibrary dialogLibrary, final VoiceManager voiceManager,
                                        final String sequenceId, final int stepIndex) {
        final MessageStepEditorHolder holder = new MessageStepEditorHolder(sequenceId, stepIndex);
        final Inventory inventory = Bukkit.createInventory(holder, 36, Lang.text("Edit Message").color(NamedTextColor.DARK_PURPLE));
        holder.setInventory(inventory);
        refresh(inventory, dialogLibrary, voiceManager, holder);
        return inventory;
    }

    public static void refresh(final Inventory inventory, final DialogLibrary dialogLibrary, final VoiceManager voiceManager,
                               final MessageStepEditorHolder holder) {
        inventory.clear();
        final DialogSequence sequence = dialogLibrary.get(holder.getSequenceId()).orElse(null);
        if (sequence == null || holder.getStepIndex() >= sequence.steps().size()) {
            return;
        }
        if (!(sequence.steps().get(holder.getStepIndex()) instanceof MessageStep step)) {
            return;
        }

        final String plain = PlainTextComponentSerializer.plainText().serialize(step.component());

        inventory.setItem(4, previewItem(step, plain));

        inventory.setItem(10, item(Material.WRITABLE_BOOK, "Edit Text", NamedTextColor.WHITE,
                List.of("Opens the command block JSON importer", "Current: " + truncate(plain, 32))));
        inventory.setItem(11, item(Material.NOTE_BLOCK, "Voice Profile", NamedTextColor.AQUA,
                List.of("Current: " + step.voiceId(), "Click to pick from Voice Editor")));
        inventory.setItem(12, item(Material.CLOCK, "Typing Duration", NamedTextColor.YELLOW,
                List.of("Current: " + step.typingDuration().toMillis() + "ms", "Click to change")));
        inventory.setItem(13, item(Material.CLOCK, "Display Duration", NamedTextColor.YELLOW,
                List.of("Current: " + step.displayDuration().toMillis() + "ms", "Click to change")));
        inventory.setItem(14, item(Material.REPEATER, "Delay After", NamedTextColor.YELLOW,
                List.of("Current: " + step.delayAfter().toMillis() + "ms", "Click to change")));
        inventory.setItem(15, item(Material.ENDER_EYE, "Visibility", NamedTextColor.LIGHT_PURPLE,
                List.of("Current: " + step.visibility(), "Click to cycle: SELF -> RADIUS -> GLOBAL")));
        inventory.setItem(16, item(Material.TARGET, "Radius", NamedTextColor.GREEN,
                List.of("Current: " + step.radius(), "Click to change", "Only used when Visibility = RADIUS")));
        inventory.setItem(19, item(Material.COMPARATOR, "Advance Mode", NamedTextColor.GOLD,
                List.of("Current: " + step.advanceMode(), "Click to cycle: AUTO -> CLICK -> CONDITION")));
        inventory.setItem(20, item(Material.LEVER, "Click Behavior", NamedTextColor.GOLD,
                List.of("Current: " + step.clickBehavior(), "Click to cycle: IGNORE -> REVEAL -> SKIP",
                        "Governs right-clicks WHILE this message is typing")));

        if (me.stormgrizli.stormcoreplugin.menu.StormMenus.get().oculus() != null || !step.gesture().isEmpty()) {
            inventory.setItem(21, item(Material.ARMOR_STAND, "Gesture", NamedTextColor.GOLD,
                    List.of("Current: " + (step.gesture().isEmpty() ? "none" : step.gesture()), "What the NPC does while saying it", "Click to change")));
        }

        inventory.setItem(31, item(Material.LIME_DYE, "Save", NamedTextColor.GREEN, List.of("Changes auto-save")));
        inventory.setItem(33, item(Material.BARRIER, "Delete Step", NamedTextColor.RED,
                List.of("Removes this step from the sequence", "Returns to the Sequence editor")));
        inventory.setItem(35, item(Material.OAK_DOOR, "\u2B05 Back", NamedTextColor.GRAY, List.of()));
    }

    private static ItemStack previewItem(final MessageStep step, final String plain) {
        final ItemStack item = new ItemStack(Material.PAPER);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text("Message").color(NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Lang.text(truncate(plain, 40)).color(NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false),
                Lang.text("Voice: " + step.voiceId()).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Lang.text("Typing: " + (step.typingDuration().toMillis() / 1000.0) + "s").color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Lang.text("Display: " + (step.displayDuration().toMillis() / 1000.0) + "s").color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Lang.text("Radius: " + step.radius()).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Lang.text("Advance: " + step.advanceMode()).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)
        ));
        item.setItemMeta(meta);
        return item;
    }

    private static String truncate(final String s, final int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private static ItemStack item(final Material material, final String name, final NamedTextColor color, final List<String> lore) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.text(name).color(color).decoration(TextDecoration.ITALIC, false));
        if (!lore.isEmpty()) {
            final List<Component> loreComponents = new ArrayList<>();
            for (final String line : lore) {
                loreComponents.add(Lang.text(line).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(loreComponents);
        }
        item.setItemMeta(meta);
        return item;
    }
}