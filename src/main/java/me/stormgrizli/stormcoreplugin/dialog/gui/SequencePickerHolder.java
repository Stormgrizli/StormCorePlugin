package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.UUID;

public final class SequencePickerHolder implements StormGuiHolder {

    private final String targetSequenceId;
    private final UUID pendingNpcId;
    private final int page;
    private final String filter;
    private Inventory inventory;

    public SequencePickerHolder(final String targetSequenceId, final UUID pendingNpcId, final int page, final String filter) {
        this.targetSequenceId = targetSequenceId;
        this.pendingNpcId = pendingNpcId;
        this.page = page;
        this.filter = filter;
    }

    public String getTargetSequenceId() {
        return targetSequenceId;
    }

    public UUID getPendingNpcId() {
        return pendingNpcId;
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