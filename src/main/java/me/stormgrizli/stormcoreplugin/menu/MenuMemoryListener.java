package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.DialogLibraryListHolder;
import me.stormgrizli.stormcoreplugin.dialog.gui.MessageStepEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.gui.MessageStepEditorHolder;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorHolder;
import me.stormgrizli.stormcoreplugin.dialog.gui.VoiceEditorHolder;
import me.stormgrizli.stormcoreplugin.dialog.gui.VoiceGuiService;
import me.stormgrizli.stormcoreplugin.dialog.gui.VoiceListHolder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;

/**
 * Remembers the last StormCore screen each player opened, so {@code /storm} brings
 * them back to it, and the page/search of the dialog and voice lists, so "Back"
 * returns to the same page. Screens are rebuilt fresh on reopen (never stale);
 * pickers and Yes/No dialogs are not remembered — their parent screen is.
 */
public final class MenuMemoryListener implements Listener {

    private final StormMenus menus;
    private final DialogLibrary dialogLibrary;
    private final VoiceManager voiceManager;

    public MenuMemoryListener(final StormMenus menus, final DialogLibrary dialogLibrary, final VoiceManager voiceManager) {
        this.menus = menus;
        this.dialogLibrary = dialogLibrary;
        this.voiceManager = voiceManager;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(final InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        switch (event.getInventory().getHolder()) {
            case Menu menu when menu.reopener() != null -> menus.rememberScreen(player, menu.reopener());
            case DialogLibraryListHolder list -> {
                menus.rememberList(player, "dialogs", list.getPage(), list.getFilter());
                menus.rememberScreen(player, menus::openDialogList);
            }
            case SequenceEditorHolder editor -> {
                final String id = editor.getSequenceId();
                menus.rememberScreen(player, p -> {
                    if (dialogLibrary.has(id)) {
                        p.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, id));
                    } else {
                        menus.openDialogList(p);
                    }
                });
            }
            case MessageStepEditorHolder step -> {
                final String id = step.getSequenceId();
                final int index = step.getStepIndex();
                menus.rememberScreen(player, p -> {
                    if (!dialogLibrary.has(id)) {
                        menus.openDialogList(p);
                        return;
                    }
                    try {
                        p.openInventory(MessageStepEditorGuiService.buildEditor(dialogLibrary, voiceManager, id, index));
                    } catch (final RuntimeException e) {
                        p.openInventory(SequenceEditorGuiService.buildSequenceEditor(dialogLibrary, id));
                    }
                });
            }
            case VoiceListHolder list -> {
                menus.rememberList(player, "voices", list.getPage(), list.getFilter());
                menus.rememberScreen(player, menus::openVoiceList);
            }
            case VoiceEditorHolder editor -> {
                final String id = editor.getVoiceId();
                menus.rememberScreen(player, p -> {
                    if (voiceManager.hasVoice(id)) {
                        p.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, id));
                    } else {
                        menus.openVoiceList(p);
                    }
                });
            }
            case null, default -> {
                // pickers, confirm dialogs, other plugins' inventories: keep the previous screen
            }
        }
    }
}
