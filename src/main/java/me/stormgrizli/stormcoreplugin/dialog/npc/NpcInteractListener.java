package me.stormgrizli.stormcoreplugin.dialog.npc;

import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Objects;

/**
 * Bridges right-click / quit / join to {@link ConversationManager}.
 * <p>
 * Filters to {@link EquipmentSlot#HAND} because {@link PlayerInteractEntityEvent}
 * fires once per hand for a single physical right-click. Without this
 * filter, every click was processed twice in the same tick — the second
 * pass would see the state {@link ConversationManager} had just set from
 * the first pass and immediately act on it again (e.g. a REVEAL click
 * would reveal the text, then the duplicate event would instantly advance
 * past it before the player could read it).
 */
public final class NpcInteractListener implements Listener {

    private final NpcManager npcManager;
    private final ConversationManager conversationManager;

    public NpcInteractListener(final NpcManager npcManager, final ConversationManager conversationManager) {
        this.npcManager = Objects.requireNonNull(npcManager, "npcManager must not be null");
        this.conversationManager = Objects.requireNonNull(conversationManager, "conversationManager must not be null");
    }

    @EventHandler
    public void onInteract(final PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        npcManager.resolveNpcId(event.getRightClicked())
                .flatMap(npcManager::get)
                .ifPresent(npc -> {
                    event.setCancelled(true);
                    conversationManager.interact(event.getPlayer(), npc);
                });
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        conversationManager.pauseOnQuit(event.getPlayer());
    }

    @EventHandler
    public void onJoin(final PlayerJoinEvent event) {
        conversationManager.resumeOnJoin(event.getPlayer());
    }
}