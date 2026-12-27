package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles clicks on the top-level Dialog Library browser. Rename/Duplicate/
 * Delete/Preview act on whichever sequence was last clicked by that player
 * (single selection, tracked per-player — no multi-select).
 */
public final class DialogLibraryEditorGuiListener implements Listener {

    private final DialogLibrary dialogLibrary;
    private final ConversationManager conversationManager;
    private final ChatInputManager chatInput;
    private final Map<UUID, String> selected = new ConcurrentHashMap<>();

    public DialogLibraryEditorGuiListener(final DialogLibrary dialogLibrary, final ConversationManager conversationManager, final ChatInputManager chatInput) {
        this.dialogLibrary = Objects.requireNonNull(dialogLibrary, "dialogLibrary must not be null");
        this.conversationManager = Objects.requireNonNull(conversationManager, "conversationManager must not be null");
        this.chatInput = Objects.requireNonNull(chatInput, "chatInput must not be null");
    }

    @EventHandler
    public void onInventoryClick(final InventoryClickEvent event) {
        final Object holder = event.getInventory().getHolder();
        if (!(holder instanceof StormGuiHolder) || !StormGuiHolder.isMenuClick(event)) {
            return; // GuiProtectionListener already cancelled it
        }

        if (holder instanceof DialogLibraryListHolder listHolder) {
            event.setCancelled(true);
            handleListClick(event, listHolder);
        } else if (holder instanceof DialogLibraryConfirmHolder confirmHolder) {
            event.setCancelled(true);
            handleConfirmClick(event, confirmHolder);
        }
    }

    private void handleListClick(final InventoryClickEvent event, final DialogLibraryListHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (label) {
            case "Previous Page" -> player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage() - 1, holder.getFilter()));
            case "Next Page" -> player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage() + 1, holder.getFilter()));
            case "\u2795 New Sequence" -> promptNew(player, holder);
            case "\uD83D\uDCC4 Duplicate" -> duplicate(player, holder);
            case "\u270F Rename" -> promptRename(player, holder);
            case "\uD83D\uDD0D Search" -> promptSearch(player, holder);
            case "\u25B6 Preview" -> preview(player, holder);
            case "\uD83D\uDDD1 Delete" -> requestDelete(player, holder);
            case "\u2B05 Back" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().openMain(player);
            default -> {
                if (!dialogLibrary.has(label)) {
                    return;
                }
                if (event.isRightClick() || event.isShiftClick()) {
                    player.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, label));
                    return;
                }
                // Left-click only selects, so Duplicate/Rename/Preview/Delete can be used without leaving the library.
                selected.put(player.getUniqueId(), label.toLowerCase());
                player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter(), label.toLowerCase()));
            }
        }
    }

    private void promptNew(final Player player, final DialogLibraryListHolder holder) {
        chatInput.prompt(player,
                Lang.text("Type the new sequence id (a-z, 0-9, '_' or '-', up to 48 chars).").color(NamedTextColor.YELLOW),
                (p, input) -> {
                    try {
                        final DialogSequence created = dialogLibrary.create(DialogLibrary.normalizeId(input), input.trim());
                        p.sendMessage(Lang.text("Created '" + created.id() + "'.").color(NamedTextColor.GREEN));
                        p.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, created.id()));
                    } catch (final IllegalArgumentException e) {
                        p.sendMessage(Lang.text("Could not create: " + e.getMessage()).color(NamedTextColor.RED));
                        p.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter()));
                    }
                },
                () -> player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter())));
    }

    private void duplicate(final Player player, final DialogLibraryListHolder holder) {
        final String id = requireSelection(player, holder);
        if (id == null) {
            return;
        }
        dialogLibrary.get(id).ifPresent(sequence -> {
            final String newId = generateUniqueId(id);
            dialogLibrary.save(new DialogSequence(newId, sequence.displayName() + " (copy)", sequence.steps()));
            player.sendMessage(Lang.text("Created '" + newId + "'.").color(NamedTextColor.GREEN));
            player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter()));
        });
    }

    private String generateUniqueId(final String rawBase) {
        final String baseId = rawBase.length() > 40 ? rawBase.substring(0, 40) : rawBase;
        String candidate = baseId + "_copy";
        int suffix = 2;
        while (dialogLibrary.has(candidate)) {
            candidate = baseId + "_" + suffix;
            suffix++;
        }
        return candidate;
    }

    private void promptRename(final Player player, final DialogLibraryListHolder holder) {
        final String id = requireSelection(player, holder);
        if (id == null) {
            return;
        }
        chatInput.prompt(player,
                Lang.text("Type the new display name for '" + id + "'.").color(NamedTextColor.YELLOW),
                (p, input) -> {
                    dialogLibrary.get(id).ifPresent(sequence -> {
                        dialogLibrary.save(new DialogSequence(sequence.id(), input, sequence.steps()));
                        p.sendMessage(Lang.text("Renamed.").color(NamedTextColor.GREEN));
                    });
                    p.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter()));
                },
                () -> player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter())));
    }

    private void promptSearch(final Player player, final DialogLibraryListHolder holder) {
        chatInput.prompt(player,
                Lang.text("Type a search term, or 'clear' to reset.").color(NamedTextColor.YELLOW),
                (p, input) -> {
                    final String filter = input.equalsIgnoreCase("clear") ? null : input;
                    p.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, 0, filter));
                },
                () -> player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getPage(), holder.getFilter())));
    }

    private void preview(final Player player, final DialogLibraryListHolder holder) {
        final String id = requireSelection(player, holder);
        if (id == null) {
            return;
        }
        dialogLibrary.get(id).ifPresent(sequence -> {
            player.closeInventory();
            conversationManager.previewSequence(player, sequence);
        });
    }

    private void requestDelete(final Player player, final DialogLibraryListHolder holder) {
        final String id = requireSelection(player, holder);
        if (id == null) {
            return;
        }
        player.openInventory(DialogLibraryEditorGuiService.buildConfirmInventory(id, holder.getPage()));
    }

    private String requireSelection(final Player player, final DialogLibraryListHolder holder) {
        final String id = selected.get(player.getUniqueId());
        if (id == null || !dialogLibrary.has(id)) {
            player.sendMessage(Lang.text("Click a sequence first, then use this button.").color(NamedTextColor.RED));
            return null;
        }
        return id;
    }

    private void handleConfirmClick(final InventoryClickEvent event, final DialogLibraryConfirmHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        if ("YES".equals(label)) {
            dialogLibrary.delete(holder.getSequenceId());
            selected.remove(player.getUniqueId());
            player.sendMessage(Lang.text("Deleted '" + holder.getSequenceId() + "'.").color(NamedTextColor.GREEN));
        }
        player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, holder.getReturnPage(), null));
    }

    private static String displayName(final ItemStack item) {
        if (item == null) {
            return null;
        }
        final ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) {
            return null;
        }
        return Lang.untranslate(PlainTextComponentSerializer.plainText().serialize(meta.displayName()));
    }
}