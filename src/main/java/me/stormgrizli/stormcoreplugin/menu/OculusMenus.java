package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.oculus.OculusBindings;
import me.stormgrizli.stormcoreplugin.oculus.OculusBindings.Binding;
import me.stormgrizli.stormcoreplugin.oculus.OculusHook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** The NPCs of the Oculus plugin: their dialogs; position and walking are the screens of {@link NpcMenus}. */
final class OculusMenus {

    private final StormMenus m;

    OculusMenus(final StormMenus menus) {
        this.m = menus;
    }

    void openList(final Player player, final int page) {
        if (!m.require(player, StormMenus.PERM_NPC)) {
            return;
        }
        final List<OculusHook.Npc> npcs = new ArrayList<>(m.oculus().npcs());
        final List<String> known = npcs.stream().map(OculusHook.Npc::id).toList();
        // NPCs that were deleted in Oculus stay listed while they still have dialogs, so they can be cleaned up.
        m.oculus().bindings().boundNpcs().stream().filter(id -> !known.contains(id))
                .forEach(id -> npcs.add(new OculusHook.Npc(id, id, null, null)));
        final Menu menu = new Menu(6, "Oculus NPCs");
        m.fillBottom(menu);
        m.paginate(menu, npcs, page, 45, npc -> {
            final Binding binding = m.oculus().bindings().get(npc.id());
            final int dialogs = binding.dialogs().size();
            final Object patrol = binding.settings().get(NpcData.META_PATROL_ROUTE);
            return Icons.item(!known.contains(npc.id()) ? Material.BARRIER : dialogs > 0 ? Material.ENDER_EYE : Material.ENDER_PEARL,
                    Component.text(npc.name()).color(NamedTextColor.GOLD), "ID: " + npc.id(),
                    !known.contains(npc.id()) ? "⚠ Oculus has no such NPC" : dialogs > 0 ? "Dialogs: " + dialogs : "Plays the dialog of Oculus itself",
                    binding.routes().isEmpty() ? null : "Routes: " + binding.routes().size(),
                    patrol == null ? null : "Patrols: " + patrol,
                    "", "» Click to open");
        }, (p, npc, t) -> openHub(p, npc.id()), this::openList);
        if (npcs.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "Oculus has no NPCs yet", NamedTextColor.GRAY));
        }
        m.rememberList(player, "oculus", page, null);
        m.nav(menu, m::openMain);
        menu.remember(p -> openList(p, page));
        menu.open(player);
    }

    void openHub(final Player player, final String npcId) {
        if (!m.require(player, StormMenus.PERM_NPC)) {
            return;
        }
        final UUID id = OculusBindings.progressId(npcId);
        final NpcData npc = m.npcManager.get(id).orElse(null);
        final Binding binding = m.oculus().bindings().get(npcId);
        final Menu menu = new Menu(3, "NPC: " + npcId);
        m.fill(menu);
        menu.set(4, Icons.item(npc == null ? Material.BARRIER : Material.ENDER_EYE,
                Component.text(npc == null ? npcId : npc.displayNamePlain()).color(NamedTextColor.GOLD), "ID: " + npcId,
                npc == null ? "⚠ Oculus has no such NPC" : null));
        menu.set(11, Icons.category(Material.WRITABLE_BOOK, "Dialogs", "Which sequences this NPC plays,", "in order (one per conversation)",
                binding.dialogs().isEmpty() ? "Plays the dialog of Oculus itself" : "Dialogs: " + binding.dialogs().size()),
                (p, t) -> openNpc(p, npcId, -1));
        if (npc != null) {
            menu.set(13, Icons.category(Material.COMPASS, "Position", "Move here, teleport to the NPC",
                    "Home: " + (int) npc.x() + ", " + (int) npc.y() + ", " + (int) npc.z()), (p, t) -> m.npcs().openPosition(p, id));
            menu.set(15, Icons.category(Material.LEATHER_BOOTS, "Walking", "Routes, patrol, speed",
                    "Routes: " + npc.routes().size()), (p, t) -> m.npcs().openWalking(p, id));
        } else {
            menu.set(15, Icons.danger(Material.BARRIER, "Forget This NPC", "Deletes its dialog list and routes"),
                    (p, t) -> m.confirm(p, "Forget '" + npcId + "'?", "This cannot be undone.", pp -> {
                        m.oculus().bindings().set(npcId, Binding.EMPTY);
                        openList(pp, 0);
                    }, pp -> openHub(pp, npcId)));
        }
        m.nav(menu, p -> openList(p, m.listState(p, "oculus").page()));
        menu.remember(p -> openHub(p, npcId));
        menu.open(player);
    }

    private void openNpc(final Player player, final String npcId, final int selected) {
        if (!m.require(player, StormMenus.PERM_NPC)) {
            return;
        }
        final Binding binding = m.oculus().bindings().get(npcId);
        final List<String> ids = binding.dialogs();
        final Menu menu = new Menu(6, npcId + " › Dialogs");
        m.fillBottom(menu);
        for (int i = 0; i < ids.size() && i < 45; i++) {
            final int index = i;
            final String seq = ids.get(i);
            final boolean exists = m.dialogLibrary.has(seq);
            menu.set(i, Icons.item(i == selected ? Material.ENCHANTED_BOOK : exists ? Material.WRITABLE_BOOK : Material.BARRIER,
                    (i + 1) + ". " + seq, i == selected ? NamedTextColor.GREEN : NamedTextColor.YELLOW,
                    exists ? null : "⚠ Missing from the dialog library",
                    i == selected ? "SELECTED" : "Left-click: select",
                    "Right-click: edit this sequence"), (p, t) -> {
                if (t.isRightClick() && exists && p.hasPermission(StormMenus.PERM_DIALOG)) {
                    p.openInventory(SequenceEditorGuiService.buildSequenceEditor(m.dialogLibrary, seq));
                } else {
                    openNpc(p, npcId, index);
                }
            });
        }
        if (ids.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No dialogs assigned", NamedTextColor.GRAY, "Plays the dialog of Oculus itself"));
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ Add Dialog", "Pick a sequence from the library"),
                (p, t) -> m.pickSequence(p, "Add Dialog", false, 0, pp -> openNpc(pp, npcId, selected),
                        (pp, id) -> change(pp, npcId, list -> list.add(id), ids.size())));
        if (selected >= 0 && selected < ids.size()) {
            menu.set(menu.bottom(2), Icons.danger(Material.RED_DYE, "Remove Selected", ids.get(selected)),
                    (p, t) -> change(p, npcId, list -> {
                        if (selected < list.size()) {
                            list.remove(selected);
                        }
                    }, -1));
            menu.set(menu.bottom(3), Icons.action(Material.SPECTRAL_ARROW, "▲ Move Up"),
                    (p, t) -> change(p, npcId, list -> swap(list, selected, selected - 1), Math.max(0, selected - 1)));
            menu.set(menu.bottom(5), Icons.action(Material.SPECTRAL_ARROW, "▼ Move Down"),
                    (p, t) -> change(p, npcId, list -> swap(list, selected, selected + 1), Math.min(ids.size() - 1, selected + 1)));
        }
        menu.set(menu.bottom(6), Icons.action(Material.REPEATER, "After The Last Dialog: " + binding.endMode(),
                "RESET - start again from the first", "LOOP - repeat the sequences", "STAY_LAST - keep repeating the last one", "",
                "» Click to switch"), (p, t) -> {
            final Binding now = m.oculus().bindings().get(npcId);
            final ConversationEndMode[] modes = ConversationEndMode.values();
            m.oculus().bindings().set(npcId, now.withEndMode(modes[(now.endMode().ordinal() + 1) % modes.length]));
            openNpc(p, npcId, selected);
        });
        m.nav(menu, p -> openHub(p, npcId));
        menu.remember(p -> openNpc(p, npcId, selected));
        menu.open(player);
    }

    private static void swap(final List<String> list, final int a, final int b) {
        if (a < list.size() && b >= 0 && b < list.size()) {
            Collections.swap(list, a, b);
        }
    }

    private void change(final Player player, final String npcId, final Consumer<List<String>> change, final int newSelected) {
        final Binding binding = m.oculus().bindings().get(npcId);
        final List<String> list = new ArrayList<>(binding.dialogs());
        change.accept(list);
        m.oculus().bindings().set(npcId, binding.withDialogs(list));
        openNpc(player, npcId, newSelected);
    }
}
