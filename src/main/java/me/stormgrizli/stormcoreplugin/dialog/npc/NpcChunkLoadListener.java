package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;

import java.util.Objects;

/**
 * Feeds newly-loaded chunk entities to {@link NpcManager#onChunkEntitiesLoad}
 * so NPCs whose chunk wasn't loaded at server startup get bound to their
 * real, previously-persisted entity as soon as it becomes available,
 * instead of never being bound or having a duplicate spawned for them.
 */
public final class NpcChunkLoadListener implements Listener {

    private final NpcManager npcManager;

    public NpcChunkLoadListener(final NpcManager npcManager) {
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
    }

    @EventHandler
    public void onEntitiesLoad(final EntitiesLoadEvent event) {
        npcManager.onChunkEntitiesLoad(event.getChunk(), event.getEntities());
    }
}