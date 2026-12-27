package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.Objects;

/**
 * Redundant backstop on top of {@code invulnerable}/{@code gravity(false)}
 * flags set at spawn — catches damage sources that bypass invulnerable
 * (void, /kill in some cases) and fire application, which is a separate
 * mechanism from fire damage.
 */
public final class NpcProtectionListener implements Listener {

    private final NpcManager npcManager;

    public NpcProtectionListener(final NpcManager npcManager) {
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(final EntityDamageEvent event) {
        if (isNpc(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombust(final EntityCombustEvent event) {
        if (isNpc(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    private boolean isNpc(final Entity entity) {
        return npcManager.resolveNpcId(entity).isPresent();
    }
}