package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Generic "pick a voice, return to caller" holder — used by the MessageStep editor. */
public final class VoicePickerHolder implements StormGuiHolder {

    private final String returnSequenceId;
    private final int returnStepIndex;
    private final int page;
    private final String filter;
    private Inventory inventory;

    public VoicePickerHolder(final String returnSequenceId, final int returnStepIndex, final int page, final String filter) {
        this.returnSequenceId = returnSequenceId;
        this.returnStepIndex = returnStepIndex;
        this.page = page;
        this.filter = filter;
    }

    public String getReturnSequenceId() {
        return returnSequenceId;
    }

    public int getReturnStepIndex() {
        return returnStepIndex;
    }

    public int getPage() {
        return page;
    }

    public String getFilter() {
        return filter;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}