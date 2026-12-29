package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.ConversationEndMode;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcSkin;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcSkinParser;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcWalker;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcWaypoint;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * NPC category of the menu tree:
 * <pre>
 * NPC list → NPC hub ─┬ Appearance   (display name, entity type, skin)
 *                     ├ Position     (move here, teleport, home info)
 *                     ├ Conversation (dialog list, end mode, radius, look at player)
 *                     ├ Walking      (routes → route editor, patrol, speed, go home, stop)
 *                     └ Delete
 * </pre>
 */
public final class NpcMenus {

    private static final Pattern VALID_ROUTE = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int MAX_POINTS = 64;
    private static final double MAX_SEGMENT = 48.0;
    private static final int SHOW_SECONDS = 15;
    private static final double MAX_RADIUS = 64.0;

    private final StormMenus m;
    private final NpcManager npcs;

    NpcMenus(final StormMenus menus) {
        this.m = menus;
        this.npcs = menus.npcManager;
    }

    // ------------------------------------------------------------------ list

    public void openList(final Player player, final int page, final String filter) {
        if (!m.require(player, StormMenus.PERM_NPC)) {
            return;
        }
        final String activeFilter = filter == null || filter.isEmpty() ? null : filter;
        m.rememberList(player, "npcs", page, activeFilter);
        final List<NpcData> list = new ArrayList<>(npcs.getAllSorted());
        if (activeFilter != null) {
            final String needle = activeFilter.toLowerCase(Locale.ROOT);
            list.removeIf(n -> !n.internalId().contains(needle) && !n.displayNamePlain().toLowerCase(Locale.ROOT).contains(needle));
        }
        final Menu menu = new Menu(6, activeFilter == null ? "NPCs (" + list.size() + ")" : "NPCs: \"" + activeFilter + "\"");
        m.fillBottom(menu);
        m.paginate(menu, list, page, 45, this::npcIcon, (p, npc, t) -> openNpc(p, npc.persistentNpcId()),
                (p, pg) -> openList(p, pg, activeFilter));
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ Create NPC",
                "Spawns a mannequin where you look", "(or where you stand).", "Then type its id in chat."), (p, t) -> promptCreate(p));
        menu.set(menu.bottom(7), Icons.action(Material.COMPASS, "🔍 Search", activeFilter == null ? "No filter" : "Filter: " + activeFilter,
                "Right-click: clear filter"), (p, t) -> {
            if (t.isRightClick()) {
                openList(p, 0, "");
                return;
            }
            m.ask(p, "Type part of an NPC id or name:", (pp, in) -> openList(pp, 0, in.trim().isEmpty() ? null : in.trim()),
                    pp -> openList(pp, page, activeFilter));
        });
        m.nav(menu, m::openMain);
        menu.remember(pl -> openList(pl, page, activeFilter));
        menu.open(player);
    }

    /** NPC list at the page/filter the player last used. */
    public void openLastList(final Player player) {
        final StormMenus.ListState state = m.listState(player, "npcs");
        openList(player, state.page(), state.filter());
    }

    private org.bukkit.inventory.ItemStack npcIcon(final NpcData npc) {
        final Object patrol = npc.metadata().get(NpcData.META_PATROL_ROUTE);
        return Icons.item(Material.VILLAGER_SPAWN_EGG, npc.displayName(),
                "ID: " + npc.internalId(),
                "Type: " + npc.entityType(),
                "Position: " + npc.worldName() + " " + (int) npc.x() + ", " + (int) npc.y() + ", " + (int) npc.z(),
                "Dialogs: " + npc.dialogSequenceIds().size() + "   Routes: " + npc.routes().size(),
                patrol == null ? null : "Patrols: " + patrol,
                "",
                "» Click to edit");
    }

    private void promptCreate(final Player player) {
        m.ask(player, "Type an id for the new NPC (a-z, 0-9, '_', '-'), e.g. old_miner:", (p, input) -> {
            final Block target = p.getTargetBlockExact(5);
            final Location location = target != null ? target.getLocation().add(0.5, 1, 0.5) : p.getLocation();
            location.setDirection(p.getLocation().getDirection().multiply(-1));
            try {
                final NpcData npc = npcs.createNpc(location, input.trim().toLowerCase(Locale.ROOT));
                StormMenus.ok(p, "Created NPC '" + npc.internalId() + "'.");
                openNpc(p, npc.persistentNpcId());
            } catch (final IllegalArgumentException e) {
                StormMenus.error(p, "Could not create NPC: " + e.getMessage());
                openLastList(p);
            }
        }, p -> openLastList(p));
    }

    // ------------------------------------------------------------------ hub

    public void openNpc(final Player player, final UUID id) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        if (npcs.isGuest(id)) {
            m.oculusNpcs().openHub(player, npc.internalId());
            return;
        }
        final Menu menu = new Menu(3, "NPC: " + npc.internalId());
        m.fill(menu);
        menu.set(4, npcIcon(npc));
        menu.set(10, Icons.category(Material.ARMOR_STAND, "Appearance",
                "Speaker name, entity type, skin",
                "Skin: " + (npc.skin() == null ? "default" : npc.skin().describe())), (p, t) -> openAppearance(p, id));
        menu.set(12, Icons.category(Material.COMPASS, "Position",
                "Move here, teleport to the NPC",
                "Home: " + (int) npc.x() + ", " + (int) npc.y() + ", " + (int) npc.z()), (p, t) -> openPosition(p, id));
        menu.set(14, Icons.category(Material.WRITABLE_BOOK, "Conversation",
                "Dialogs, end mode, radius,", "turning to the player",
                "Dialogs: " + npc.dialogSequenceIds().size()), (p, t) -> openConversation(p, id));
        menu.set(16, Icons.category(Material.LEATHER_BOOTS, "Walking",
                "Routes, patrol, speed",
                "Routes: " + npc.routes().size()), (p, t) -> openWalking(p, id));
        menu.set(22, Icons.danger(Material.BARRIER, "Delete NPC", "Removes the NPC and all its data"),
                (p, t) -> m.confirm(p, "Delete NPC '" + npc.internalId() + "'?", "This cannot be undone.", pp -> {
                    npcs.removeNpc(id);
                    StormMenus.ok(pp, "NPC '" + npc.internalId() + "' deleted.");
                    openLastList(pp);
                }, pp -> openNpc(pp, id)));
        m.nav(menu, p -> openLastList(p));
        menu.remember(pl -> openNpc(pl, id));
        menu.open(player);
    }

    // ------------------------------------------------------------------ appearance

    private void openAppearance(final Player player, final UUID id) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final Menu menu = new Menu(3, npc.internalId() + " › Appearance");
        m.fill(menu);
        menu.set(11, Icons.item(Material.NAME_TAG, npc.displayName(),
                "Speaker name in dialog lines.", "It is never shown above the NPC.", "",
                "» Click to change (paste JSON / MiniMessage", "  into the command block that appears)"),
                (p, t) -> m.importer.startImport(p, component -> {
                    npcs.updateDisplayName(id, component);
                    StormMenus.ok(p, "Speaker name updated.");
                    openAppearance(p, id);
                }, () -> openAppearance(p, id)));
        menu.set(13, Icons.action(Material.SPAWNER, "Entity Type: " + npc.entityType(),
                "MANNEQUIN shows a player skin.", "Other mobs work too (VILLAGER, ZOMBIE...).", "",
                "» Click to choose"), (p, t) -> openEntityTypes(p, id, 0));
        menu.set(15, Icons.action(Material.PLAYER_HEAD, "Skin: " + (npc.skin() == null ? "default" : npc.skin().describe()),
                npc.skin() != null && !npc.skin().isResolved() ? "⚠ Not applied yet (loading or failed)" : "Only for MANNEQUIN NPCs.", "",
                "» Click, then type the source in chat"), (p, t) -> promptSkin(p, id));
        if (npcs.getBodies() != null) {
            final boolean mannequin = npc.entityType() == EntityType.MANNEQUIN;
            final boolean live = NpcManager.wantsBody(npc);
            menu.set(22, Icons.toggle("Live Animations", live && mannequin, "Breathes, looks around, gets bored,",
                    "shows gestures and bends its knees", "when it walks. Needs the Oculus pack.",
                    mannequin ? null : "Only for MANNEQUIN NPCs."), (p, t) -> {
                if (mannequin) {
                    npcs.setWantsBody(id, !live);
                    openAppearance(p, id);
                }
            });
        }
        m.nav(menu, p -> openNpc(p, id));
        menu.remember(pl -> openAppearance(pl, id));
        menu.open(player);
    }

    /** Every mob type an NPC can be, MANNEQUIN first, then A-Z. */
    private void openEntityTypes(final Player player, final UUID id, final int page) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final List<EntityType> types = new ArrayList<>();
        for (final EntityType type : EntityType.values()) {
            if (NpcManager.isAllowedEntityType(type)) {
                types.add(type);
            }
        }
        types.sort((a, b) -> a.name().equals("MANNEQUIN") ? -1 : b.name().equals("MANNEQUIN") ? 1 : a.name().compareTo(b.name()));
        final Menu menu = new Menu(6, npc.internalId() + " › Entity Type");
        m.fillBottom(menu);
        m.paginate(menu, types, page, 45, type -> {
                    final Material egg = Material.matchMaterial(type.name() + "_SPAWN_EGG");
                    final Material icon = egg != null ? egg : type.name().equals("MANNEQUIN") ? Material.ARMOR_STAND : Material.SPAWNER;
                    final boolean current = type == npc.entityType();
                    return Icons.item(icon, Component.text(type.name()).color(current ? NamedTextColor.GREEN : NamedTextColor.YELLOW),
                            current ? "Current" : null, type.name().equals("MANNEQUIN") ? "Shows a player skin" : null);
                }, (p, type, t) -> {
                    try {
                        npcs.updateEntityType(id, type);
                        StormMenus.ok(p, "Entity type set to " + type + ".");
                    } catch (final IllegalArgumentException e) {
                        StormMenus.error(p, e.getMessage());
                    }
                    openAppearance(p, id);
                },
                (p, pg) -> openEntityTypes(p, id, pg));
        m.nav(menu, p -> openAppearance(p, id));
        menu.remember(pl -> openEntityTypes(pl, id, page));
        menu.open(player);
    }

    private void promptSkin(final Player player, final UUID id) {
        player.closeInventory();
        player.sendMessage(Lang.text("Skin sources:").color(NamedTextColor.GOLD));
        player.sendMessage(Lang.text("  url <link> [slim]  - your own PNG from a direct link").color(NamedTextColor.GRAY));
        player.sendMessage(Lang.text("  file <name.png> [slim]  - PNG in plugins/StormCorePlugin/skins/").color(NamedTextColor.GRAY));
        player.sendMessage(Lang.text("  player <name>  - copy a Minecraft account's skin").color(NamedTextColor.GRAY));
        player.sendMessage(Lang.text("  pack <namespace:path> [slim]  - texture from your resource pack").color(NamedTextColor.GRAY));
        player.sendMessage(Lang.text("  none  - default mannequin look").color(NamedTextColor.GRAY));
        m.ask(player, "Type the skin source:", (p, input) -> {
            try {
                final NpcSkin skin = NpcSkinParser.parse(input);
                if (skin != null && skin.kind() != NpcSkin.Kind.PACK) {
                    p.sendMessage(Lang.text("Loading skin...").color(NamedTextColor.GRAY));
                }
                npcs.setSkin(id, skin, message -> {
                    if (p.isOnline()) {
                        p.sendMessage(Lang.text(message).color(message.startsWith("Skin failed") ? NamedTextColor.RED : NamedTextColor.GREEN));
                    }
                });
            } catch (final IllegalArgumentException e) {
                StormMenus.error(p, e.getMessage());
            }
            openAppearance(p, id);
        }, p -> openAppearance(p, id));
    }

    // ------------------------------------------------------------------ position

    void openPosition(final Player player, final UUID id) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final Menu menu = new Menu(3, npc.internalId() + " › Position");
        m.fill(menu);
        menu.set(11, Icons.action(Material.ENDER_PEARL, "Move Here", "Moves the NPC to where you stand", "and makes it its new home."),
                (p, t) -> {
                    if (npcs.moveNpc(id, p.getLocation())) {
                        StormMenus.ok(p, "NPC moved to your position.");
                    } else {
                        StormMenus.error(p, "Somebody is talking to this NPC right now.");
                    }
                    openPosition(p, id);
                });
        menu.set(13, Icons.action(Material.ENDER_EYE, "Teleport To NPC", "Takes you to the NPC", "(where it stands right now)."),
                (p, t) -> {
                    final Optional<Location> now = npcs.place(id);
                    if (now.isPresent()) {
                        p.teleport(now.get());
                    } else {
                        final World world = p.getServer().getWorld(npc.worldName());
                        if (world == null) {
                            StormMenus.error(p, "World '" + npc.worldName() + "' is not loaded.");
                            return;
                        }
                        p.teleport(new Location(world, npc.x(), npc.y(), npc.z(), npc.yaw(), npc.pitch()));
                    }
                    p.closeInventory();
                });
        menu.set(15, Icons.item(Material.FILLED_MAP, "Home", NamedTextColor.AQUA,
                "World: " + npc.worldName(),
                String.format(Locale.ROOT, "X %.1f  Y %.1f  Z %.1f", npc.x(), npc.y(), npc.z()),
                "Where it spawns after a restart", "and where it walks back to."));
        m.nav(menu, p -> openNpc(p, id));
        menu.remember(pl -> openPosition(pl, id));
        menu.open(player);
    }

    // ------------------------------------------------------------------ conversation

    private void openConversation(final Player player, final UUID id) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final Menu menu = new Menu(3, npc.internalId() + " › Conversation");
        m.fill(menu);
        menu.set(10, Icons.category(Material.BOOKSHELF, "Dialog List",
                "Which sequences this NPC plays,", "in order (one per conversation)",
                "Dialogs: " + npc.dialogSequenceIds().size()), (p, t) -> openDialogs(p, id, -1));
        menu.set(11, Icons.action(Material.REPEATER, "After The Last Dialog: " + npc.conversationEndMode(),
                "RESET - start again from the first", "LOOP - repeat the sequences", "STAY_LAST - keep repeating the last one", "",
                "» Click to switch"), (p, t) -> {
            final ConversationEndMode[] values = ConversationEndMode.values();
            npcs.updateNpc(npc.withConversationEndMode(values[(npc.conversationEndMode().ordinal() + 1) % values.length]));
            openConversation(p, id);
        });
        final boolean pauseOnLeave = npcs.isPauseOnLeave(npc);
        menu.set(13, Icons.action(Material.TARGET, "Talk Radius: " + fmt(npc.interactionRadius()) + " blocks",
                pauseOnLeave ? "Walking further away pauses the talk." : "Walking further away ends the talk.", "",
                "Left-click: +1   Right-click: -1", "Shift: ±5"), (p, t) -> {
            final double step = (t.isShiftClick() ? 5 : 1) * (t.isRightClick() ? -1 : 1);
            npcs.updateNpc(npc.withInteractionRadius(Math.max(1, Math.min(MAX_RADIUS, npc.interactionRadius() + step))));
            openConversation(p, id);
        });
        menu.set(14, Icons.toggle("Pause On Leave", pauseOnLeave,
                "ON - walking away pauses the dialog;", "click the NPC to go on from the same line.",
                "The pause lasts until the server restarts.",
                "OFF - walking away resets the dialog."), (p, t) -> {
            npcs.updateNpc(npc.withMetadata(NpcData.META_PAUSE_ON_LEAVE, !pauseOnLeave));
            openConversation(p, id);
        });
        final boolean look = npcs.isLookAtPlayer(npc, true);
        menu.set(16, Icons.toggle("Turn To Player", look, "Looks at the player while talking"), (p, t) -> {
            npcs.updateNpc(npc.withMetadata(NpcData.META_LOOK_AT_PLAYER, !look));
            if (look) {
                npcs.resetFacing(id);
            }
            openConversation(p, id);
        });
        m.nav(menu, p -> openNpc(p, id));
        menu.remember(pl -> openConversation(pl, id));
        menu.open(player);
    }

    private void openDialogs(final Player player, final UUID id, final int selected) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final List<String> ids = npc.dialogSequenceIds();
        final Menu menu = new Menu(6, npc.internalId() + " › Dialogs");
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
                if (t.isRightClick() && exists) {
                    p.openInventory(SequenceEditorGuiService.buildSequenceEditor(m.dialogLibrary, seq));
                } else {
                    openDialogs(p, id, index);
                }
            });
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ Add Dialog", "Pick a sequence from the library"),
                (p, t) -> openDialogPicker(p, id, 0));
        if (selected >= 0 && selected < ids.size()) {
            menu.set(menu.bottom(2), Icons.danger(Material.RED_DYE, "Remove Selected", ids.get(selected)),
                    (p, t) -> mutateDialogs(p, id, list -> list.remove(selected), -1));
            menu.set(menu.bottom(3), Icons.action(Material.SPECTRAL_ARROW, "▲ Move Up"),
                    (p, t) -> mutateDialogs(p, id, list -> {
                        if (selected > 0) {
                            Collections.swap(list, selected, selected - 1);
                        }
                    }, Math.max(0, selected - 1)));
            menu.set(menu.bottom(5), Icons.action(Material.SPECTRAL_ARROW, "▼ Move Down"),
                    (p, t) -> mutateDialogs(p, id, list -> {
                        if (selected < list.size() - 1) {
                            Collections.swap(list, selected, selected + 1);
                        }
                    }, Math.min(ids.size() - 1, selected + 1)));
        }
        menu.set(menu.bottom(6), Icons.action(Material.EMERALD, "▶ Preview", selected >= 0 ? "Plays the selected dialog" : "Plays the first dialog"),
                (p, t) -> {
                    final int index = selected >= 0 ? selected : 0;
                    if (index < ids.size()) {
                        m.dialogLibrary.get(ids.get(index)).ifPresent(seq -> {
                            p.closeInventory();
                            m.conversations.previewSequence(p, seq);
                        });
                    }
                });
        m.nav(menu, p -> openConversation(p, id));
        menu.remember(pl -> openDialogs(pl, id, selected));
        menu.open(player);
    }

    private void mutateDialogs(final Player player, final UUID id, final Consumer<List<String>> change, final int newSelected) {
        npcs.get(id).ifPresent(npc -> {
            final List<String> list = new ArrayList<>(npc.dialogSequenceIds());
            change.accept(list);
            npcs.updateNpc(npc.withDialogSequenceIds(list));
        });
        openDialogs(player, id, newSelected);
    }

    private void openDialogPicker(final Player player, final UUID id, final int page) {
        if (find(player, id) == null) {
            return;
        }
        final List<DialogSequence> all = m.dialogLibrary.getSortedIds().stream()
                .map(s -> m.dialogLibrary.get(s).orElse(null)).filter(java.util.Objects::nonNull).toList();
        final Menu menu = new Menu(6, "Add Dialog");
        m.fillBottom(menu);
        m.paginate(menu, all, page, 45,
                seq -> Icons.item(Material.WRITABLE_BOOK, seq.id(), NamedTextColor.YELLOW,
                        "Speaker: " + seq.displayName(), seq.steps().size() + " step(s)", "", "» Click to add"),
                (p, seq, t) -> {
                    mutateDialogs(p, id, list -> list.add(seq.id()), find(p, id).dialogSequenceIds().size());
                    StormMenus.ok(p, "Added '" + seq.id() + "'.");
                },
                (p, pg) -> openDialogPicker(p, id, pg));
        if (all.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "The library is empty", NamedTextColor.GRAY,
                    "Create sequences in Main Menu › Dialogs"));
        }
        m.nav(menu, p -> openDialogs(p, id, -1));
        menu.remember(pl -> openDialogPicker(pl, id, page));
        menu.open(player);
    }

    // ------------------------------------------------------------------ walking

    void openWalking(final Player player, final UUID id) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final NpcWalker walker = npcs.getWalker();
        final Object patrol = npc.metadata().get(NpcData.META_PATROL_ROUTE);
        final Menu menu = new Menu(3, npc.internalId() + " › Walking");
        m.fill(menu);
        menu.set(4, Icons.item(Material.CLOCK, walker.isMoving(id) ? "Walking right now" : "Standing", NamedTextColor.AQUA,
                "NPCs walk in straight lines between", "points, so place points around walls.",
                "Steps up 1 block, down up to 3."));
        menu.set(10, Icons.category(Material.MAP, "Routes", "Named point lists the NPC can walk",
                "Routes: " + npc.routes().size()), (p, t) -> openRoutes(p, id, 0));
        menu.set(11, Icons.category(Material.CLOCK, "Patrol",
                "Walk a route forever, stop to talk",
                patrol == null ? "Currently: off" : "Currently: " + patrol + " (" + npc.metadata().getOrDefault(NpcData.META_PATROL_MODE, "LOOP") + ")"),
                (p, t) -> openPatrol(p, id));
        final double speed = speed(npc);
        menu.set(13, Icons.action(Material.SUGAR, "Speed: " + fmt(speed) + " blocks/s",
                "A player walks about 4.3.", "",
                "Left-click: +0.5   Right-click: -0.5"), (p, t) -> {
            final double next = Math.max(NpcWalker.MIN_SPEED_BPS, Math.min(NpcWalker.MAX_SPEED_BPS, speed + (t.isRightClick() ? -0.5 : 0.5)));
            npcs.updateNpc(npc.withMetadata(NpcData.META_WALK_SPEED, next));
            openWalking(p, id);
        });
        menu.set(15, Icons.action(Material.RED_BED, "Go Home", "Walks straight back to its home"), (p, t) -> {
            try {
                walker.walkHome(npc, null);
                StormMenus.ok(p, npc.internalId() + " is walking home.");
            } catch (final IllegalArgumentException e) {
                StormMenus.error(p, e.getMessage());
            }
        });
        menu.set(16, Icons.danger(Material.IRON_BARS, "Stop", "Stops where it is right now", "(a patrol resumes after a restart)"),
                (p, t) -> {
                    walker.cancel(id);
                    StormMenus.ok(p, npc.internalId() + " stopped.");
                    openWalking(p, id);
                });
        m.nav(menu, p -> openNpc(p, id));
        menu.remember(pl -> openWalking(pl, id));
        menu.open(player);
    }

    private void openRoutes(final Player player, final UUID id, final int page) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final Object patrol = npc.metadata().get(NpcData.META_PATROL_ROUTE);
        final List<String> names = new ArrayList<>(npc.routes().keySet());
        Collections.sort(names);
        final Menu menu = new Menu(6, npc.internalId() + " › Routes");
        m.fillBottom(menu);
        m.paginate(menu, names, page, 45,
                name -> Icons.item(name.equals(String.valueOf(patrol)) ? Material.FILLED_MAP : Material.MAP, name, NamedTextColor.YELLOW,
                        npc.routes().get(name).size() + " point(s)",
                        name.equals(String.valueOf(patrol)) ? "Used for patrol" : null, "", "» Click to edit"),
                (p, name, t) -> openRoute(p, id, name, 0),
                (p, pg) -> openRoutes(p, id, pg));
        if (names.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No routes yet", NamedTextColor.GRAY, "Click \"New Route\" below"));
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ New Route", "Type a name, e.g. to_door,",
                "then add points where you stand"), (p, t) -> m.ask(p, "Name of the new route (a-z, 0-9, '_', '-'):", (pp, in) -> {
            final String name = in.trim().toLowerCase(Locale.ROOT);
            if (!VALID_ROUTE.matcher(name).matches()) {
                StormMenus.error(pp, "Route names use a-z, 0-9, '_' or '-' (max 32).");
                openRoutes(pp, id, page);
                return;
            }
            openRoute(pp, id, name, 0);
        }, pp -> openRoutes(pp, id, page)));
        m.nav(menu, p -> openWalking(p, id));
        menu.remember(pl -> openRoutes(pl, id, page));
        menu.open(player);
    }

    void openRoute(final Player player, final UUID id, final String route, final int page) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final List<NpcWaypoint> points = npc.routes().getOrDefault(route, List.of());
        final List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            indexes.add(i);
        }
        final Menu menu = new Menu(6, npc.internalId() + " › " + route);
        for (int s = 36; s < 45; s++) {
            menu.set(s, Icons.filler());
        }
        m.fillBottom(menu);
        m.paginate(menu, indexes, page, 36,
                i -> Icons.item(Material.LIGHTNING_ROD, "Point #" + (i + 1), NamedTextColor.YELLOW,
                        String.format(Locale.ROOT, "%.1f, %.1f, %.1f", points.get(i).x(), points.get(i).y(), points.get(i).z()), "",
                        "Left-click: teleport there", "Shift+Left: move this point to you", "Right-click: remove"),
                (p, i, t) -> clickPoint(p, id, route, i, t, page),
                (p, pg) -> openRoute(p, id, route, pg));
        if (points.isEmpty()) {
            menu.set(13, Icons.item(Material.PAPER, "No points yet", NamedTextColor.GRAY,
                    "Stand where the NPC should walk", "and click \"Add Point Here\".", "The route is saved with its first point."));
        }
        menu.set(37, Icons.action(Material.LIME_DYE, "➕ Add Point Here", "Adds your position as point #" + (points.size() + 1)),
                (p, t) -> addPoint(p, id, route, page));
        menu.set(38, Icons.action(Material.ORANGE_DYE, "Remove Last Point"), (p, t) -> {
            if (!points.isEmpty()) {
                final List<NpcWaypoint> copy = new ArrayList<>(points);
                copy.removeLast();
                npcs.updateRoute(id, route, copy);
            }
            openRoute(p, id, route, page);
        });
        menu.set(40, Icons.action(Material.GLOWSTONE_DUST, "Show Route", "Draws it with particles for " + SHOW_SECONDS + "s",
                "(only you see them, green = home)"), (p, t) -> {
            p.closeInventory();
            showRoute(p, id, route);
        });
        if (!points.isEmpty()) {
            menu.set(41, Icons.action(Material.LEATHER_BOOTS, "▶ Walk It Now", "Choose what happens at the end"),
                    (p, t) -> openWalkEnd(p, id, route, page));
            menu.set(42, Icons.action(Material.CLOCK, "Patrol This Route", "Left-click: loop (last → first)",
                    "Right-click: back and forth"), (p, t) -> {
                npcs.setPatrol(id, route, t.isRightClick() ? NpcWalker.PatrolMode.PINGPONG : NpcWalker.PatrolMode.LOOP);
                StormMenus.ok(p, npc.internalId() + " now patrols '" + route + "'.");
                openRoute(p, id, route, page);
            });
            menu.set(43, Icons.danger(Material.BARRIER, "Delete Route"), (p, t) -> m.confirm(p, "Delete route '" + route + "'?",
                    points.size() + " point(s) will be removed.", pp -> {
                        npcs.updateRoute(id, route, null);
                        StormMenus.ok(pp, "Route '" + route + "' deleted.");
                        openRoutes(pp, id, 0);
                    }, pp -> openRoute(pp, id, route, page)));
        }
        m.nav(menu, p -> openRoutes(p, id, 0));
        menu.remember(pl -> openRoute(pl, id, route, page));
        menu.open(player);
    }

    private void clickPoint(final Player player, final UUID id, final String route, final int index, final ClickType type, final int page) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final List<NpcWaypoint> points = new ArrayList<>(npc.routes().getOrDefault(route, List.of()));
        if (index >= points.size()) {
            openRoute(player, id, route, page);
            return;
        }
        if (type.isRightClick()) {
            points.remove(index);
            npcs.updateRoute(id, route, points);
            openRoute(player, id, route, page);
        } else if (type.isShiftClick()) {
            if (!player.getWorld().getName().equals(npc.worldName())) {
                StormMenus.error(player, "Points must be in the NPC's world (" + npc.worldName() + ").");
                return;
            }
            points.set(index, NpcWaypoint.of(player.getLocation()));
            npcs.updateRoute(id, route, points);
            StormMenus.ok(player, "Point #" + (index + 1) + " moved to you.");
            openRoute(player, id, route, page);
        } else {
            final World world = player.getServer().getWorld(npc.worldName());
            if (world != null) {
                final Location target = points.get(index).toLocation(world);
                target.setDirection(player.getLocation().getDirection());
                player.teleport(target);
                player.closeInventory();
            }
        }
    }

    private void addPoint(final Player player, final UUID id, final String route, final int page) {
        final int count = appendPoint(player, id, route);
        if (count > 0) {
            openRoute(player, id, route, (count - 1) / 36);
        }
    }

    /** Adds the player's position to the end of the route (creating it). Returns the new point count, 0 on failure. */
    int appendPoint(final Player player, final UUID id, final String route) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return 0;
        }
        if (!player.getWorld().getName().equals(npc.worldName())) {
            StormMenus.error(player, "Points must be in the NPC's world (" + npc.worldName() + ").");
            return 0;
        }
        final List<NpcWaypoint> points = new ArrayList<>(npc.routes().getOrDefault(route, List.of()));
        if (points.size() >= MAX_POINTS) {
            StormMenus.error(player, "A route can have at most " + MAX_POINTS + " points.");
            return 0;
        }
        final Location here = player.getLocation();
        final NpcWaypoint previous = points.isEmpty() ? npc.home() : points.getLast();
        final double distance = previous.toLocation(here.getWorld()).distance(here);
        points.add(NpcWaypoint.of(here));
        npcs.updateRoute(id, route, points);
        StormMenus.ok(player, "Point #" + points.size() + " added to '" + route + "'.");
        if (distance > MAX_SEGMENT) {
            player.sendMessage(Lang.text("That's " + (int) distance + " blocks from the previous point — NPCs walk in straight lines, "
                    + "so add points in between around obstacles.").color(NamedTextColor.GOLD));
        }
        return points.size();
    }

    private void openWalkEnd(final Player player, final UUID id, final String route, final int page) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final Menu menu = new Menu(3, "Walk '" + route + "', then...");
        m.fill(menu);
        menu.set(11, Icons.action(Material.OAK_SIGN, "Stay There", "Stays at the last point", "(until a restart or the next walk)"),
                (p, t) -> walk(p, npc, route, NpcWalker.EndMode.STAY));
        menu.set(13, Icons.action(Material.RED_BED, "Come Back", "Walks the route back home"),
                (p, t) -> walk(p, npc, route, NpcWalker.EndMode.RETURN));
        menu.set(15, Icons.action(Material.LODESTONE, "Stay And Make It Home", "The last point becomes its new home"),
                (p, t) -> walk(p, npc, route, NpcWalker.EndMode.SET_HOME));
        m.nav(menu, p -> openRoute(p, id, route, page));
        menu.remember(pl -> openWalkEnd(pl, id, route, page));
        menu.open(player);
    }

    private void walk(final Player player, final NpcData npc, final String route, final NpcWalker.EndMode end) {
        try {
            npcs.getWalker().walkRoute(npc, route, end, null);
            StormMenus.ok(player, npc.internalId() + " is walking '" + route + "'.");
            player.closeInventory();
        } catch (final IllegalArgumentException e) {
            StormMenus.error(player, e.getMessage());
        }
    }

    private void openPatrol(final Player player, final UUID id) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final Object current = npc.metadata().get(NpcData.META_PATROL_ROUTE);
        final List<String> names = new ArrayList<>(npc.routes().keySet());
        Collections.sort(names);
        final Menu menu = new Menu(6, npc.internalId() + " › Patrol");
        m.fillBottom(menu);
        m.paginate(menu, names, 0, 45,
                name -> Icons.item(name.equals(String.valueOf(current)) ? Material.FILLED_MAP : Material.MAP, name,
                        name.equals(String.valueOf(current)) ? NamedTextColor.GREEN : NamedTextColor.YELLOW,
                        npc.routes().get(name).size() + " point(s)",
                        name.equals(String.valueOf(current)) ? "ACTIVE (" + npc.metadata().getOrDefault(NpcData.META_PATROL_MODE, "LOOP") + ")" : null, "",
                        "Left-click: loop (last → first)", "Right-click: back and forth"),
                (p, name, t) -> {
                    npcs.setPatrol(id, name, t.isRightClick() ? NpcWalker.PatrolMode.PINGPONG : NpcWalker.PatrolMode.LOOP);
                    StormMenus.ok(p, npc.internalId() + " now patrols '" + name + "'. It stops while someone talks to it.");
                    openPatrol(p, id);
                },
                (p, pg) -> openPatrol(p, id));
        if (names.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No routes yet", NamedTextColor.GRAY, "Create one in Walking › Routes"));
        }
        if (current != null) {
            menu.set(menu.bottom(1), Icons.danger(Material.RED_DYE, "Patrol Off", "Stops patrolling and walks home"), (p, t) -> {
                npcs.setPatrol(id, null, NpcWalker.PatrolMode.LOOP);
                StormMenus.ok(p, "Patrol off — " + npc.internalId() + " walks back home.");
                openPatrol(p, id);
            });
        }
        m.nav(menu, p -> openWalking(p, id));
        menu.remember(pl -> openPatrol(pl, id));
        menu.open(player);
    }

    /** Draws home + route for the player only: green = home, wax sparks = points, end rods = path. */
    private void showRoute(final Player player, final UUID id, final String route) {
        final NpcData npc = find(player, id);
        if (npc == null) {
            return;
        }
        final List<NpcWaypoint> points = npc.routes().get(route);
        final World world = player.getServer().getWorld(npc.worldName());
        if (points == null || world == null || !world.equals(player.getWorld())) {
            StormMenus.error(player, "Nothing to show (empty route, or you're in another world).");
            return;
        }
        final List<Location> path = new ArrayList<>();
        path.add(npc.home().toLocation(world));
        points.forEach(p -> path.add(p.toLocation(world)));
        final int[] runs = {0};
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = m.plugin.getServer().getScheduler().runTaskTimer(m.plugin, () -> {
            if (!player.isOnline() || runs[0]++ >= SHOW_SECONDS * 2) {
                task[0].cancel();
                return;
            }
            for (int i = 0; i < path.size(); i++) {
                final Location point = path.get(i).clone().add(0, 0.2, 0);
                player.spawnParticle(i == 0 ? Particle.HAPPY_VILLAGER : Particle.WAX_ON, point, 6, 0.15, 0.3, 0.15, 0);
                if (i + 1 < path.size()) {
                    final Location next = path.get(i + 1).clone().add(0, 0.2, 0);
                    final Vector delta = next.toVector().subtract(point.toVector());
                    final int dots = Math.max(1, (int) (delta.length() * 2));
                    for (int d = 1; d < dots; d++) {
                        player.spawnParticle(Particle.END_ROD, point.clone().add(delta.clone().multiply(d / (double) dots)), 1, 0, 0, 0, 0);
                    }
                }
            }
        }, 0L, 10L);
        StormMenus.ok(player, "Showing route '" + route + "' for " + SHOW_SECONDS + "s (green = home).");
    }

    // ------------------------------------------------------------------ helpers

    private NpcData find(final Player player, final UUID id) {
        if (!m.require(player, StormMenus.PERM_NPC)) {
            return null;
        }
        final Optional<NpcData> npc = npcs.get(id);
        if (npc.isEmpty()) {
            StormMenus.error(player, "That NPC no longer exists.");
            openLastList(player);
            return null;
        }
        return npc.get();
    }

    private static double speed(final NpcData npc) {
        try {
            return Double.parseDouble(String.valueOf(npc.metadata().getOrDefault(NpcData.META_WALK_SPEED, NpcWalker.DEFAULT_SPEED_BPS)));
        } catch (final NumberFormatException e) {
            return NpcWalker.DEFAULT_SPEED_BPS;
        }
    }

    private static String fmt(final double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}
