package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Holder for the YES/NO delete-confirmation inventory. */
public final class VoiceDeleteConfirmHolder implements StormGuiHolder {

    private final String voiceId;
    private final int returnPage;
    private Inventory inventory;

    public VoiceDeleteConfirmHolder(final String voiceId, final int returnPage) {
        this.voiceId = voiceId;
        this.returnPage = returnPage;
    }

    public String getVoiceId() {
        return voiceId;
    }

    public int getReturnPage() {
        return returnPage;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}