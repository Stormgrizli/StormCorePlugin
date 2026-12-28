package me.stormgrizli.stormcoreplugin.oculus;

import derti.oculus.api.NpcOption;
import derti.oculus.api.NpcSession;
import derti.oculus.api.OculusNpcApi;
import derti.oculus.api.OculusNpcInteractEvent;
import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Connects StormCore's dialogs to the NPCs of the Oculus plugin. Together with {@link OculusTalk}
 * the only class that touches {@code derti.oculus.api}: call {@link #connect} only while Oculus is enabled.
 */
public final class OculusBridge implements OculusHook, Listener {

    final JavaPlugin plugin;
    final DialogLibrary library;
    final ConversationManager conversations;
    final PlayerProgressStore progress;
    private final OculusBindings bindings;
    private final Map<UUID, OculusTalk> talks = new HashMap<>();

    private OculusBridge(final JavaPlugin plugin, final DialogLibrary library, final ConversationManager conversations,
                         final PlayerProgressStore progress, final OculusBindings bindings) {
        this.plugin = plugin;
        this.library = library;
        this.conversations = conversations;
        this.progress = progress;
        this.bindings = bindings;
    }

    /** Null if this Oculus has no dialog API. */
    public static OculusHook connect(final JavaPlugin plugin, final DialogLibrary library, final ConversationManager conversations,
                                     final PlayerProgressStore progress) {
        final OculusNpcApi api = plugin.getServer().getServicesManager().load(OculusNpcApi.class);
        if (api == null) {
            return null;
        }
        final OculusBindings bindings = new OculusBindings(plugin);
        bindings.load();
        final OculusBridge bridge = new OculusBridge(plugin, library, conversations, progress, bindings);
        plugin.getServer().getPluginManager().registerEvents(bridge, plugin);
        plugin.getLogger().info("Connected to Oculus (dialog API " + api.version() + ", " + api.npcs().size() + " NPCs).");
        return bridge;
    }

    @EventHandler(ignoreCancelled = true)
    public void onNpc(final OculusNpcInteractEvent event) {
        final Player player = event.getPlayer();
        final String npcId = event.getNpcId();
        final OculusBindings.Binding binding = bindings.get(npcId);
        final OculusNpcApi api = api();
        if (binding.dialogs().isEmpty() || api == null) {
            return; // nothing assigned: Oculus plays its own dialog
        }
        event.setCancelled(true);
        final Optional<NpcSession> session = api.open(plugin, player, npcId);
        if (session.isEmpty()) {
            return;
        }
        conversations.leaveForOther(player);
        final OculusTalk talk = new OculusTalk(this, session.get(), npcName(npcId));
        talks.put(player.getUniqueId(), talk);
        session.get().onClose(reason -> talks.remove(player.getUniqueId(), talk));
        try {
            talk.start();
        } catch (final RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Dialog with Oculus NPC '" + npcId + "' failed", e);
            session.get().close();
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
        return api == null ? List.of() : api.npcs().stream().map(n -> new Npc(n.id(), n.name(), n.place())).toList();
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
