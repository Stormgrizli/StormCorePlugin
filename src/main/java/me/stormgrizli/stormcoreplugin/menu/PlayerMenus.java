package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Players category: online player → reset progress (all / per NPC), story flags
 * (list, add, remove, clear), stop the running conversation.
 */
public final class PlayerMenus {

    private final StormMenus m;

    PlayerMenus(final StormMenus menus) {
        this.m = menus;
    }

    public void openList(final Player viewer, final int page) {
        if (!m.require(viewer, StormMenus.PERM_ADMIN)) {
            return;
        }
        m.rememberList(viewer, "players", page, null);
        final List<Player> online = new ArrayList<>(viewer.getServer().getOnlinePlayers());
        online.sort(Comparator.comparing(p -> p.getName().toLowerCase(Locale.ROOT)));
        final Menu menu = new Menu(6, "Players (" + online.size() + " online)");
        m.fillBottom(menu);
        m.paginate(menu, online, page, 45,
                target -> Icons.head(target, target.getName(),
                        "Story flags: " + m.progress.getFlags(target).size(),
                        m.conversations.getSession(target).isPresent() ? "Talking to an NPC right now" : null,
                        "", "» Click to manage"),
                (p, target, t) -> openPlayer(p, target.getUniqueId()),
                this::openList);
        m.nav(menu, m::openMain);
        menu.remember(pl -> openList(pl, page));
        menu.open(viewer);
    }

    private Player target(final Player viewer, final UUID targetId) {
        if (!m.require(viewer, StormMenus.PERM_ADMIN)) {
            return null;
        }
        final Player target = viewer.getServer().getPlayer(targetId);
        if (target == null) {
            StormMenus.error(viewer, "That player went offline.");
            openList(viewer, m.listState(viewer, "players").page());
        }
        return target;
    }

    public void openPlayer(final Player viewer, final UUID targetId) {
        final Player target = target(viewer, targetId);
        if (target == null) {
            return;
        }
        final Menu menu = new Menu(3, "Player: " + target.getName());
        m.fill(menu);
        menu.set(4, Icons.head(target, target.getName(), "Story flags: " + m.progress.getFlags(target).size()));
        menu.set(10, Icons.category(Material.RED_BANNER, "Story Flags", "Facts remembered by Set Flag steps",
                "and checked by Condition steps", "Flags: " + m.progress.getFlags(target).size()), (p, t) -> openFlags(p, targetId, 0));
        menu.set(12, Icons.category(Material.VILLAGER_SPAWN_EGG, "Progress Per NPC", "See and reset where the player",
                "is in each NPC's dialogs"), (p, t) -> openNpcProgress(p, targetId, 0));
        menu.set(14, Icons.danger(Material.TNT, "Reset All Progress", "Every NPC starts from its first dialog",
                "(flags are kept)"), (p, t) -> m.confirm(p, "Reset all progress of " + target.getName() + "?",
                "Flags are not touched.", pp -> {
                    final Player tg = target(pp, targetId);
                    if (tg != null) {
                        m.conversations.stopConversation(tg);
                        final int removed = m.progress.resetAllProgress(tg);
                        StormMenus.ok(pp, "Reset " + tg.getName() + "'s progress with " + removed + " NPC(s).");
                        openPlayer(pp, targetId);
                    }
                }, pp -> openPlayer(pp, targetId)));
        menu.set(16, Icons.action(Material.BELL, "Stop Conversation", m.conversations.getSession(target).isPresent()
                ? "Ends the talk running right now" : "Not talking to anyone"), (p, t) -> {
            final Player tg = target(p, targetId);
            if (tg != null) {
                m.conversations.stopConversation(tg);
                StormMenus.ok(p, "Conversation of " + tg.getName() + " stopped.");
                openPlayer(p, targetId);
            }
        });
        m.nav(menu, p -> openList(p, m.listState(p, "players").page()));
        menu.remember(pl -> openPlayer(pl, targetId));
        menu.open(viewer);
    }

    private void openFlags(final Player viewer, final UUID targetId, final int page) {
        final Player target = target(viewer, targetId);
        if (target == null) {
            return;
        }
        final List<String> flags = new ArrayList<>(m.progress.getFlags(target));
        flags.sort(String::compareTo);
        final Menu menu = new Menu(6, target.getName() + " › Flags");
        m.fillBottom(menu);
        m.paginate(menu, flags, page, 45,
                flag -> Icons.item(Material.NAME_TAG, flag, NamedTextColor.YELLOW, "", "Right-click: remove"),
                (p, flag, t) -> {
                    if (!t.isRightClick()) {
                        return;
                    }
                    final Player tg = target(p, targetId);
                    if (tg != null) {
                        m.progress.setFlag(tg, flag, false);
                        StormMenus.ok(p, "Removed flag '" + flag + "'.");
                        openFlags(p, targetId, page);
                    }
                },
                (p, pg) -> openFlags(p, targetId, pg));
        if (flags.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No flags", NamedTextColor.GRAY));
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ Add Flag", "Pick one used in dialogs", "or create a new one"),
                (p, t) -> m.pickFlag(p, "Add flag to " + target.getName(), java.util.Set.of(), 0, pp -> openFlags(pp, targetId, page),
                        (pp, flag) -> {
                            final Player tg = target(pp, targetId);
                            if (tg == null) {
                                return;
                            }
                            m.progress.setFlag(tg, flag, true);
                            StormMenus.ok(pp, "Set flag '" + flag + "' for " + tg.getName() + ".");
                            openFlags(pp, targetId, page);
                        }));
        if (!flags.isEmpty()) {
            menu.set(menu.bottom(2), Icons.danger(Material.LAVA_BUCKET, "Clear All Flags"), (p, t) -> m.confirm(p,
                    "Clear all flags of " + target.getName() + "?", flags.size() + " flag(s) will be removed.", pp -> {
                        final Player tg = target(pp, targetId);
                        if (tg != null) {
                            m.progress.clearFlags(tg);
                            StormMenus.ok(pp, "All flags cleared.");
                            openFlags(pp, targetId, 0);
                        }
                    }, pp -> openFlags(pp, targetId, page)));
        }
        m.nav(menu, p -> openPlayer(p, targetId));
        menu.remember(pl -> openFlags(pl, targetId, page));
        menu.open(viewer);
    }

    private void openNpcProgress(final Player viewer, final UUID targetId, final int page) {
        final Player target = target(viewer, targetId);
        if (target == null) {
            return;
        }
        final List<NpcData> npcs = m.npcManager.getAllSorted();
        final Menu menu = new Menu(6, target.getName() + " › Progress");
        m.fillBottom(menu);
        m.paginate(menu, npcs, page, 45,
                npc -> {
                    final int done = Math.min(m.progress.getProgress(target, npc.persistentNpcId()), npc.dialogSequenceIds().size());
                    return Icons.item(done > 0 ? Material.WRITABLE_BOOK : Material.BOOK, npc.displayName(),
                            "ID: " + npc.internalId(),
                            "Next dialog: " + (done + 1) + " of " + npc.dialogSequenceIds().size(),
                            "", done > 0 ? "Right-click: reset to the first dialog" : "At the start");
                },
                (p, npc, t) -> {
                    if (!t.isRightClick()) {
                        return;
                    }
                    final Player tg = target(p, targetId);
                    if (tg != null) {
                        m.conversations.stopConversation(tg);
                        m.progress.resetProgress(tg, npc.persistentNpcId());
                        StormMenus.ok(p, "Reset " + tg.getName() + "'s progress with " + npc.internalId() + ".");
                        openNpcProgress(p, targetId, page);
                    }
                },
                (p, pg) -> openNpcProgress(p, targetId, pg));
        m.nav(menu, p -> openPlayer(p, targetId));
        menu.remember(pl -> openNpcProgress(pl, targetId, page));
        menu.open(viewer);
    }
}
