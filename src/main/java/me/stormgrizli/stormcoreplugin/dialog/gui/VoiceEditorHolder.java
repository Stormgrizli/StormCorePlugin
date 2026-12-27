package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * Holder identifying a per-voice editor inventory and carrying which voice
 * id it's currently editing.
 */
public final class VoiceEditorHolder implements StormGuiHolder {

    private final String voiceId;
    private Inventory inventory;

    /**
     * Creates a new editor holder for the given voice id.
     *
     * @param voiceId the voice id being edited, must not be null
     */
    public VoiceEditorHolder(final String voiceId) {
        this.voiceId = voiceId;
    }

    /**
     * Returns the voice id this editor is bound to.
     *
     * @return the voice id
     */
    public String getVoiceId() {
        return voiceId;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}