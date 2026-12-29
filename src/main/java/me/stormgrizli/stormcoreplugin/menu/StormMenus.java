package me.stormgrizli.stormcoreplugin.menu;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.StormCorePlugin;
import me.stormgrizli.stormcoreplugin.dialog.AdvanceMode;
import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore;
import me.stormgrizli.stormcoreplugin.dialog.Visibility;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.ChatInputManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.CommandBlockImportManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.DialogLibraryEditorGuiService;
import me.stormgrizli.stormcoreplugin.dialog.gui.VoiceGuiService;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.step.ClickBehavior;
import me.stormgrizli.stormcoreplugin.dialog.step.ConditionStep;
import me.stormgrizli.stormcoreplugin.dialog.step.LockStep;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;
import me.stormgrizli.stormcoreplugin.dialog.step.SetFlagStep;
import me.stormgrizli.stormcoreplugin.oculus.OculusHook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Entry point of the GUI: {@code /storm} opens {@link #openMain}. Holds the shared
 * pieces every screen uses (navigation bar, paging, confirm dialog, chat prompts)
 * and the main + settings screens. NPC and player screens live in
 * {@link NpcMenus} and {@link PlayerMenus}.
 */
public final class StormMenus {

    public static final String PERM_NPC = "stormcore.npc.admin";
    public static final String PERM_DIALOG = "stormcore.dialog.library";
    public static final String PERM_VOICE = "stormcore.voice.admin";
    public static final String PERM_ADMIN = "stormcore.admin";
    public static final String PERM_TEST = "stormcore.dialog.test";
    private static final List<String> ALL_PERMS = List.of(PERM_NPC, PERM_DIALOG, PERM_VOICE, PERM_ADMIN, PERM_TEST);

    private static StormMenus instance;

    final StormCorePlugin plugin;
    final NpcManager npcManager;
    final DialogLibrary dialogLibrary;
    final VoiceManager voiceManager;
    final ConversationManager conversations;
    final PlayerProgressStore progress;
    final ChatInputManager chat;
    final CommandBlockImportManager importer;
    private final NpcMenus npcMenus;
    private final PlayerMenus playerMenus;
    private final WalkStepMenus walkStepMenus;
    private final LockStepMenus lockStepMenus;
    private final StepEditorMenus stepEditorMenus;
    private final AnswerMenus answerMenus;
    private final OculusMenus oculusMenus;
    private final OculusStepMenus oculusStepMenus;
    /** Null without the Oculus plugin. */
    private final OculusHook oculus;
    /** Last screen each player had open (rebuilt fresh on reopen). */
    private final java.util.Map<java.util.UUID, Consumer<Player>> lastScreen = new java.util.concurrent.ConcurrentHashMap<>();
    /** Last page + search filter of each list, per player — so "Back" returns to the same page. */
    private final java.util.Map<String, ListState> listStates = new java.util.concurrent.ConcurrentHashMap<>();

    public record ListState(int page, String filter) {
        static final ListState FIRST = new ListState(0, null);
    }

    public StormMenus(final StormCorePlugin plugin, final NpcManager npcManager, final DialogLibrary dialogLibrary,
                      final VoiceManager voiceManager, final ConversationManager conversations, final PlayerProgressStore progress,
                      final ChatInputManager chat, final CommandBlockImportManager importer, final OculusHook oculus) {
        this.plugin = plugin;
        this.npcManager = npcManager;
        this.dialogLibrary = dialogLibrary;
        this.voiceManager = voiceManager;
        this.conversations = conversations;
        this.progress = progress;
        this.chat = chat;
        this.importer = importer;
        this.npcMenus = new NpcMenus(this);
        this.playerMenus = new PlayerMenus(this);
        this.walkStepMenus = new WalkStepMenus(this);
        this.lockStepMenus = new LockStepMenus(this);
        this.stepEditorMenus = new StepEditorMenus(this);
        this.answerMenus = new AnswerMenus(this);
        this.oculusMenus = new OculusMenus(this);
        this.oculusStepMenus = new OculusStepMenus(this);
        this.oculus = oculus;
        instance = this;
    }

    /** For the older inventory screens (voices, dialog library) that link back into the menu tree. */
    public static StormMenus get() {
        return instance;
    }

    public NpcMenus npcs() {
        return npcMenus;
    }

    public PlayerMenus players() {
        return playerMenus;
    }

    public WalkStepMenus walkSteps() {
        return walkStepMenus;
    }

    public LockStepMenus lockSteps() {
        return lockStepMenus;
    }

    /** Editors of the Choice, Condition, Set Flag and Wait steps. */
    public StepEditorMenus steps() {
        return stepEditorMenus;
    }

    /** The Oculus plugin's NPCs, or null if it isn't installed. */
    public OculusHook oculus() {
        return oculus;
    }

    AnswerMenus answers() {
        return answerMenus;
    }

    OculusMenus oculusNpcs() {
        return oculusMenus;
    }

    public OculusStepMenus oculusSteps() {
        return oculusStepMenus;
    }

    /** /storm: back to where the player left off, or the main menu the first time. */
    public void openLast(final Player player) {
        final Consumer<Player> last = lastScreen.get(player.getUniqueId());
        if (last == null || !canUseAny(player)) {
            openMain(player);
            return;
        }
        try {
            last.accept(player);
        } catch (final RuntimeException e) {
            lastScreen.remove(player.getUniqueId());
            openMain(player);
        }
    }

    void rememberScreen(final Player player, final Consumer<Player> reopen) {
        lastScreen.put(player.getUniqueId(), reopen);
    }

    public void rememberList(final Player player, final String list, final int page, final String filter) {
        listStates.put(player.getUniqueId() + ":" + list, new ListState(page, filter));
    }

    public ListState listState(final Player player, final String list) {
        return listStates.getOrDefault(player.getUniqueId() + ":" + list, ListState.FIRST);
    }

    public static boolean canUseAny(final CommandSender sender) {
        return ALL_PERMS.stream().anyMatch(sender::hasPermission);
    }

    // ------------------------------------------------------------------ main menu

    public void openMain(final Player player) {
        if (!canUseAny(player)) {
            player.sendMessage(Lang.text("You don't have access to StormCore.").color(NamedTextColor.RED));
            return;
        }
        final Menu menu = new Menu(3, "StormCore");
        fill(menu);
        category(menu, player, 10, PERM_NPC, Icons.category(Material.VILLAGER_SPAWN_EGG, "NPCs",
                "Create and edit NPCs:", "look, skin, position,", "dialogs and walking routes"), npcMenus::openLastList);
        category(menu, player, 11, PERM_DIALOG, Icons.category(Material.WRITABLE_BOOK, "Dialogs",
                "The dialog library:", "sequences, messages, choices,", "conditions and steps"),
                p -> openDialogList(p));
        category(menu, player, 12, PERM_VOICE, Icons.category(Material.NOTE_BLOCK, "Voices",
                "Typing sounds for dialogs:", "sound, volume, pitch, speed"),
                p -> openVoiceList(p));
        if (oculus != null) {
            category(menu, player, 13, PERM_NPC, Icons.category(Material.ENDER_EYE, "Oculus NPCs",
                    "NPCs of the Oculus plugin:", "dialogs, position, walking"), p -> oculusMenus.openList(p, listState(p, "oculus").page()));
        }
        category(menu, player, 14, PERM_ADMIN, Icons.category(Material.PLAYER_HEAD, "Players",
                "Story progress of online players:", "reset progress, story flags"), p -> playerMenus.openList(p, listState(p, "players").page()));
        category(menu, player, 16, null, Icons.category(Material.COMPARATOR, "Settings",
                "Reload, dialog test,", "NPC cleanup"), this::openSettings);
        menu.set(22, Icons.item(Material.BARRIER, "Close", NamedTextColor.GRAY), (p, t) -> p.closeInventory());
        menu.remember(pl -> openMain(pl));
        menu.open(player);
    }

    /** Dialog library at the page/filter the player last used. */
    public void openDialogList(final Player player) {
        final ListState state = listState(player, "dialogs");
        player.openInventory(DialogLibraryEditorGuiService.buildListInventory(dialogLibrary, state.page(), state.filter()));
    }

    /** Voice list at the page/filter the player last used. */
    public void openVoiceList(final Player player) {
        final ListState state = listState(player, "voices");
        player.openInventory(VoiceGuiService.buildListInventory(voiceManager, state.page(), state.filter()));
    }

    private void category(final Menu menu, final Player viewer, final int slot, final String permission, final ItemStack icon,
                          final Consumer<Player> open) {
        if (permission != null && !viewer.hasPermission(permission)) {
            menu.set(slot, Icons.item(Material.GRAY_DYE, "Locked", NamedTextColor.DARK_GRAY, "You don't have permission:", permission));
            return;
        }
        menu.set(slot, icon, (p, t) -> open.accept(p));
    }

    // ------------------------------------------------------------------ settings

    public void openSettings(final Player player) {
        final Menu menu = new Menu(3, "Settings");
        fill(menu);
        menu.set(4, Icons.item(Material.BOOK, "StormCore " + plugin.getPluginMeta().getVersion(), NamedTextColor.AQUA,
                "Everything is managed from /storm.", "Console: /storm reload | progress | flag"));
        if (player.hasPermission(PERM_ADMIN)) {
            menu.set(11, Icons.action(Material.CLOCK, "Reload", "Reloads config.yml, dialogs and voices.",
                    "Running conversations are stopped."), (p, t) -> {
                plugin.reloadContent();
                p.sendMessage(Lang.text("StormCore reloaded.").color(NamedTextColor.GREEN));
                openSettings(p);
            });
        }
        if (player.hasPermission(PERM_TEST)) {
            menu.set(13, Icons.action(Material.EMERALD, "Dialog Test", "Plays a short test line to you",
                    "(checks typing, sound and action bar)."), (p, t) -> {
                p.closeInventory();
                playTestDialog(p);
            });
        }
        if (player.hasPermission(PERM_NPC)) {
            menu.set(15, Icons.action(Material.BONE, "Clean Up NPC Entities", "Removes leftover NPC entities",
                    "that no longer have saved data."), (p, t) -> {
                final int removed = npcManager.purgeOrphanEntities();
                p.sendMessage(Lang.text("Removed " + removed + " orphan NPC entit" + (removed == 1 ? "y" : "ies") + ".")
                        .color(NamedTextColor.GREEN));
            });
        }
        if (player.hasPermission(PERM_ADMIN)) {
            final boolean ru = Lang.language().equals("ru");
            menu.set(22, Icons.action(ru ? Material.RED_BANNER : Material.BLUE_BANNER, ru ? "Language: Русский" : "Language: English",
                    "Menus, hints and chat messages.", "Dialog texts you wrote are not changed.", "",
                    "» Click to switch"), (p, t) -> {
                plugin.getConfig().set("language", ru ? "en" : "ru");
                plugin.saveConfig();
                Lang.load(plugin);
                ok(p, ru ? "Language: English" : "Language: Русский");
                openSettings(p);
            });
        }
        nav(menu, this::openMain);
        menu.remember(pl -> openSettings(pl));
        menu.open(player);
    }

    private void playTestDialog(final Player player) {
        final MessageStep step = new MessageStep(
                Lang.text("Hello! This is a dialog system test.").color(NamedTextColor.WHITE),
                "none", Duration.ofSeconds(2), Duration.ofSeconds(3), Visibility.SELF, 10.0,
                AdvanceMode.AUTO, Duration.ZERO, ClickBehavior.IGNORE);
        conversations.previewSequence(player, new DialogSequence("dialogtest-preview", "Bot", List.of(step)));
    }

    // ------------------------------------------------------------------ shared building blocks

    /** Standard bottom bar: Back (left corner) and Main Menu (right corner). */
    void nav(final Menu menu, final Consumer<Player> back) {
        if (back != null) {
            menu.set(menu.bottom(0), Icons.item(Material.OAK_DOOR, "⬅ Back", NamedTextColor.GRAY), (p, t) -> back.accept(p));
        }
        menu.set(menu.bottom(8), Icons.item(Material.NETHER_STAR, "⌂ Main Menu", NamedTextColor.AQUA), (p, t) -> openMain(p));
    }

    void fill(final Menu menu) {
        for (int i = 0; i < menu.size(); i++) {
            menu.set(i, Icons.filler());
        }
    }

    void fillBottom(final Menu menu) {
        for (int c = 0; c < 9; c++) {
            menu.set(menu.bottom(c), Icons.filler());
        }
    }

    @FunctionalInterface
    interface ItemClick<T> {
        void handle(Player player, T item, ClickType type);
    }

    @FunctionalInterface
    interface PageOpener {
        void open(Player player, int page);
    }

    /**
     * Fills slots 0..perPage-1 with one page of {@code items} and puts the page arrows
     * in the bottom bar (columns 3 and 5, page number in 4).
     */
    <T> void paginate(final Menu menu, final List<T> items, final int page, final int perPage,
                      final Function<T, ItemStack> icon, final ItemClick<T> click, final PageOpener reopen) {
        final int pages = Math.max(1, (items.size() + perPage - 1) / perPage);
        final int current = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < perPage; i++) {
            final int index = current * perPage + i;
            if (index >= items.size()) {
                break;
            }
            final T item = items.get(index);
            menu.set(i, icon.apply(item), (p, t) -> click.handle(p, item, t));
        }
        if (pages > 1) {
            if (current > 0) {
                menu.set(menu.bottom(3), Icons.item(Material.ARROW, "◀ Previous Page", NamedTextColor.WHITE), (p, t) -> reopen.open(p, current - 1));
            }
            menu.set(menu.bottom(4), Icons.item(Material.PAPER, "Page " + (current + 1) + " / " + pages, NamedTextColor.WHITE));
            if (current < pages - 1) {
                menu.set(menu.bottom(5), Icons.item(Material.ARROW, "Next Page ▶", NamedTextColor.WHITE), (p, t) -> reopen.open(p, current + 1));
            }
        }
    }

    /** Yes / No screen. */
    void confirm(final Player player, final String question, final String detail, final Consumer<Player> yes, final Consumer<Player> no) {
        final Menu menu = new Menu(3, "Are you sure?");
        fill(menu);
        menu.set(4, Icons.item(Material.PAPER, question, NamedTextColor.GOLD, detail));
        menu.set(11, Icons.item(Material.LIME_WOOL, "Yes", NamedTextColor.GREEN, question), (p, t) -> yes.accept(p));
        menu.set(15, Icons.item(Material.RED_WOOL, "No", NamedTextColor.RED, "Go back without changes"), (p, t) -> no.accept(p));
        menu.open(player);
    }

    /** Closes the menu, asks for one line in chat; "cancel" reopens {@code reopen}. */
    void ask(final Player player, final String question, final BiConsumer<Player, String> onInput, final Consumer<Player> reopen) {
        chat.prompt(player, Lang.text(question).color(NamedTextColor.YELLOW), onInput, () -> reopen.accept(player));
    }

    /** "1500 ms" / "2 s" — also the label of the +/- buttons in {@link #pickNumber}. */
    public static String formatMillis(final long millis) {
        return millis % 1000 == 0 ? millis / 1000 + " s" : millis + " ms";
    }

    public static String formatBlocks(final long blocks) {
        return blocks + " blocks";
    }

    /**
     * A number picked with buttons instead of typing: the value in the middle, minus buttons
     * on the left and plus buttons on the right (one per entry of {@code steps}, at most 4),
     * "Done" in the centre. Nothing is saved until "Done".
     */
    public void pickNumber(final Player player, final String title, final long value, final long min, final long max,
                           final long[] steps, final Function<Long, String> format,
                           final BiConsumer<Player, Long> done, final Consumer<Player> back) {
        final long current = Math.max(min, Math.min(max, value));
        final Menu menu = new Menu(3, title);
        fill(menu);
        menu.set(4, Icons.item(Material.CLOCK, format.apply(current), NamedTextColor.AQUA,
                "From " + format.apply(min) + " to " + format.apply(max)));
        for (int i = 0; i < steps.length && i < 4; i++) {
            final long step = steps[i];
            menu.set(12 - i, Icons.item(Material.RED_STAINED_GLASS_PANE, "-" + format.apply(step), NamedTextColor.RED,
                    "Now: " + format.apply(current)), (p, t) -> pickNumber(p, title, current - step, min, max, steps, format, done, back));
            menu.set(14 + i, Icons.item(Material.LIME_STAINED_GLASS_PANE, "+" + format.apply(step), NamedTextColor.GREEN,
                    "Now: " + format.apply(current)), (p, t) -> pickNumber(p, title, current + step, min, max, steps, format, done, back));
        }
        menu.set(13, Icons.item(Material.LIME_WOOL, "✔ Done", NamedTextColor.GREEN, "Save " + format.apply(current)),
                (p, t) -> done.accept(p, current));
        nav(menu, back);
        menu.open(player);
    }

    /**
     * Picks a dialog sequence from the library, page by page. With {@code allowContinue}
     * a "Just Continue" button delivers "" (= go on with the next step).
     */
    public void pickSequence(final Player player, final String title, final boolean allowContinue, final int page,
                             final Consumer<Player> back, final BiConsumer<Player, String> onPick) {
        final List<String> ids = dialogLibrary.getSortedIds();
        final Menu menu = new Menu(6, title);
        fillBottom(menu);
        paginate(menu, ids, page, 45, id -> {
                    final DialogSequence seq = dialogLibrary.get(id).orElse(null);
                    return Icons.item(Material.WRITTEN_BOOK, Component.text(id).color(NamedTextColor.LIGHT_PURPLE),
                            seq == null ? null : "Name: " + seq.displayName(),
                            seq == null ? null : "Steps: " + seq.steps().size());
                }, (p, id, t) -> onPick.accept(p, id),
                (p, pg) -> pickSequence(p, title, allowContinue, pg, back, onPick));
        if (ids.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "The library is empty", NamedTextColor.GRAY));
        }
        if (allowContinue) {
            menu.set(menu.bottom(1), Icons.action(Material.ARROW, "Just Continue", "No jump: the dialog goes on",
                    "with the next step"), (p, t) -> onPick.accept(p, ""));
        }
        nav(menu, back);
        menu.open(player);
    }

    /** Every story flag the dialogs mention: Set Flag steps, flag conditions and lock flags. */
    public java.util.SortedSet<String> knownFlags() {
        final java.util.SortedSet<String> flags = new java.util.TreeSet<>();
        for (final DialogSequence sequence : dialogLibrary.getAll()) {
            for (final SequenceStep step : sequence.steps()) {
                if (step instanceof SetFlagStep set) {
                    flags.add(set.flag());
                } else if (step instanceof ConditionStep c && c.conditionType() == ConditionStep.Type.FLAG && !c.value().isBlank()) {
                    flags.add(c.value());
                } else if (step instanceof LockStep lock) {
                    flags.add(lock.flag());
                }
            }
        }
        return flags;
    }

    /** Picks one of {@link #knownFlags()} (plus {@code extra}), or a new one typed in chat. */
    public void pickFlag(final Player player, final String title, final java.util.Collection<String> extra, final int page,
                         final Consumer<Player> back, final BiConsumer<Player, String> onPick) {
        final java.util.SortedSet<String> all = knownFlags();
        all.addAll(extra);
        final List<String> flags = new java.util.ArrayList<>(all);
        final Menu menu = new Menu(6, title);
        fillBottom(menu);
        paginate(menu, flags, page, 45, flag -> Icons.item(Material.NAME_TAG, Component.text(flag).color(NamedTextColor.YELLOW),
                        "» Click to choose"), (p, flag, t) -> onPick.accept(p, flag),
                (p, pg) -> pickFlag(p, title, extra, pg, back, onPick));
        if (flags.isEmpty()) {
            menu.set(22, Icons.item(Material.PAPER, "No flags used in dialogs yet", NamedTextColor.GRAY, "Click \"New Flag\" below"));
        }
        menu.set(menu.bottom(1), Icons.action(Material.LIME_DYE, "➕ New Flag", "Type a name in chat, e.g. met_miner"),
                (p, t) -> ask(p, "Flag name (a-z, 0-9, '_', '.', '-'), e.g. met_miner:", (pp, in) -> {
                    final String flag = in.trim().toLowerCase(java.util.Locale.ROOT);
                    if (!PlayerProgressStore.VALID_FLAG.matcher(flag).matches()) {
                        error(pp, "Flag names use a-z, 0-9, '_', '.', '-' (max 48).");
                        pickFlag(pp, title, extra, page, back, onPick);
                        return;
                    }
                    onPick.accept(pp, flag);
                }, pp -> pickFlag(pp, title, extra, page, back, onPick)));
        nav(menu, back);
        menu.open(player);
    }

    boolean require(final Player player, final String permission) {
        if (player.hasPermission(permission)) {
            return true;
        }
        player.sendMessage(Lang.text("You don't have permission (" + permission + ").").color(NamedTextColor.RED));
        player.closeInventory();
        return false;
    }

    static void ok(final Player player, final String message) {
        player.sendMessage(Lang.text(message).color(NamedTextColor.GREEN));
    }

    static void error(final Player player, final String message) {
        player.sendMessage(Lang.text(message).color(NamedTextColor.RED));
    }
}
