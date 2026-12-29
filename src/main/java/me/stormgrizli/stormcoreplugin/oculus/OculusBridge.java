package me.stormgrizli.stormcoreplugin.oculus;

import derti.oculus.api.NpcOption;
import derti.oculus.api.NpcSession;
import derti.oculus.api.OculusNpcApi;
import derti.oculus.api.OculusNpcInteractEvent;
import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcBodies;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Connects StormCore's dialogs to the NPCs of the Oculus plugin. Together with {@link OculusTalk}
 * the only class that touches {@code derti.oculus.api}: call {@link #connect} only while Oculus is enabled.
 */
public final class OculusBridge implements OculusHook, Listener {

    private static final int NEEDED_VERSION = 2;

    final JavaPlugin plugin;
    final DialogLibrary library;
    final ConversationManager conversations;
    final PlayerProgressStore progress;
    final NpcManager npcManager;
    final VoiceManager voices;
    private final OculusBindings bindings;
    private final OculusBodies bodies;
    private final Map<UUID, OculusTalk> talks = new HashMap<>();

    private OculusBridge(final JavaPlugin plugin, final DialogLibrary library, final ConversationManager conversations,
                         final PlayerProgressStore progress, final OculusBindings bindings, final NpcManager npcManager,
                         final VoiceManager voices) {
        this.plugin = plugin;
        this.library = library;
        this.conversations = conversations;
        this.progress = progress;
        this.bindings = bindings;
        this.npcManager = npcManager;
        this.voices = voices;
        this.bodies = new OculusBodies(plugin, this::api);
    }

    /** Null if this Oculus has no dialog API or an old one. */
    public static OculusHook connect(final JavaPlugin plugin, final DialogLibrary library, final ConversationManager conversations,
                                     final PlayerProgressStore progress, final NpcManager npcManager, final VoiceManager voices) {
        final OculusNpcApi api = plugin.getServer().getServicesManager().load(OculusNpcApi.class);
        if (api == null || api.version() < NEEDED_VERSION) {
            return null;
        }
        final OculusBindings bindings = new OculusBindings(plugin);
        bindings.load();
        final OculusBridge bridge = new OculusBridge(plugin, library, conversations, progress, bindings, npcManager, voices);
        plugin.getServer().getPluginManager().registerEvents(bridge, plugin);
        plugin.getLogger().info("Connected to Oculus (dialog API " + api.version() + ", " + api.npcs().size() + " NPCs).");
        return bridge;
    }

    @EventHandler(ignoreCancelled = true)
    public void onNpc(final OculusNpcInteractEvent event) {
        final Player player = event.getPlayer();
        final String npcId = event.getNpcId();
        final OculusTalk away = talks.get(player.getUniqueId());
        if (away != null && away.isAway()) {
            if (away.npcId().equals(npcId)) {
                event.setCancelled(true);
                away.clicked();
                return;
            }
            away.close(); // talks to somebody else now
        }
        final OculusBindings.Binding binding = bindings.get(npcId);
        if (binding.dialogs().isEmpty()) {
            return; // nothing assigned: Oculus plays its own dialog
        }
        event.setCancelled(true);
        final OculusTalk talk = new OculusTalk(this, player, npcId, npcName(npcId));
        if (open(talk)) {
            guard(talk, talk::start);
        }
    }

    /** Opens the conversation of Oculus for a talk that begins or goes on after a walk. */
    boolean open(final OculusTalk talk) {
        final OculusNpcApi api = api();
        final Player player = talk.player();
        final NpcSession session = api == null ? null : api.open(plugin, player, talk.npcId()).orElse(null);
        if (session == null) {
            return false;
        }
        conversations.leaveForOther(player);
        talks.put(player.getUniqueId(), talk);
        talk.opened(session);
        session.onClose(reason -> {
            if (!talk.isAway()) {
                talks.remove(player.getUniqueId(), talk);
            }
        });
        return true;
    }

    void forget(final OculusTalk talk) {
        talks.remove(talk.player().getUniqueId(), talk);
    }

    void guard(final OculusTalk talk, final Runnable action) {
        try {
            action.run();
        } catch (final RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Dialog with Oculus NPC '" + talk.npcId() + "' failed", e);
            talk.close();
        }
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        final OculusTalk talk = talks.get(event.getPlayer().getUniqueId());
        if (talk != null && talk.isAway()) {
            talk.close();
        }
    }

    private String npcName(final String npcId) {
        return npcs().stream().filter(n -> n.id().equals(npcId)).map(Npc::name).findFirst().orElse(npcId);
    }

    /** Looked up every time: Oculus may be disabled while the server runs. */
    private OculusNpcApi api() {
        return plugin.getServer().getServicesManager().load(OculusNpcApi.class);
    }

    private List<Option> options(final Function<OculusNpcApi, List<NpcOption>> list) {
        final OculusNpcApi api = api();
        return api == null ? List.of() : list.apply(api).stream().map(o -> new Option(o.id(), o.name())).toList();
    }

    @Override
    public List<Npc> npcs() {
        final OculusNpcApi api = api();
        return api == null ? List.of() : api.npcs().stream().map(n -> new Npc(n.id(), n.name(), n.place(), n.home())).toList();
    }

    @Override
    public List<Option> gestures() {
        return options(OculusNpcApi::gestures);
    }

    @Override
    public List<Option> shots() {
        return options(OculusNpcApi::shots);
    }

    @Override
    public List<Option> actions() {
        return options(OculusNpcApi::actions);
    }

    @Override
    public List<Option> tags() {
        return options(OculusNpcApi::tags);
    }

    @Override
    public boolean preview(final Player player, final String npcId, final String gestureId) {
        final OculusNpcApi api = api();
        return api != null && api.preview(player, npcId, gestureId);
    }

    @Override
    public boolean move(final String npcId, final Location to) {
        final OculusNpcApi api = api();
        return api != null && api.move(npcId, to);
    }

    @Override
    public boolean settle(final String npcId, final Location home) {
        final OculusNpcApi api = api();
        return api != null && api.settle(npcId, home);
    }

    @Override
    public boolean isBusy(final String npcId) {
        final OculusNpcApi api = api();
        return api != null && api.isTalking(npcId);
    }

    @Override
    public boolean isExpected(final UUID progressId) {
        return talks.values().stream().anyMatch(talk -> talk.isExpectedBy(progressId));
    }

    @Override
    public NpcBodies bodies() {
        return bodies;
    }

    @Override
    public OculusBindings bindings() {
        return bindings;
    }

    @Override
    public boolean isTalking(final Player player) {
        return talks.containsKey(player.getUniqueId());
    }

    @Override
    public void stop(final Player player) {
        final OculusTalk talk = talks.get(player.getUniqueId());
        if (talk != null) {
            talk.close();
        }
    }

    @Override
    public void stopAll() {
        List.copyOf(talks.values()).forEach(OculusTalk::close);
    }
}
