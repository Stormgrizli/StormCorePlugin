package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;

import java.util.Objects;

/**
 * Forwards NPC entity removals to {@link NpcManager#handleEntityRemoved}: chunk
 * unloads only drop the runtime binding, anything else (e.g. /kill) respawns the
 * NPC. NPC data is never deleted here — only deleting it in the menu does that.
 */
public final class NpcCleanupListener implements Listener {

    private final NpcManager npcManager;

    public NpcCleanupListener(final NpcManager npcManager) {
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
    }

    @EventHandler
    public void onEntityRemove(final EntityRemoveEvent event) {
        final Entity entity = event.getEntity();
        npcManager.resolveNpcId(entity).ifPresent(npcId -> npcManager.handleEntityRemoved(npcId, entity, event.getCause()));
    }
}
